package com.vidmd.mobile.player

import com.vidmd.mobile.mpv.MpvBackend
import com.vidmd.mobile.mpv.NoOpMpvBackend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Combines the mpv backend with the ported zoom/pan math (ZoomPanMath, from
 * player/video_widget.py) and the frame-step guard (FrameStepController). This is the
 * Android analogue of desktop's VideoWidget: it owns view state and issues mpv
 * commands/properties, while PlayerScreen only renders and forwards gestures/taps.
 *
 * [backend] starts as a placeholder (NoOpMpvBackend, before a Surface exists) and is swapped
 * for the real MpvJniBackend via [attachBackend] once PlayerScreen's AndroidView creates the
 * VidmdMpvView — mirrors how mpv can only attach to a Surface once one exists. When that view
 * goes away (e.g. navigating to Settings destroys it) [detachBackend] swaps the placeholder back
 * in and remembers position + pause, so the next [attachBackend] resumes the file where it was
 * instead of from the start, with zoom/pan and loop re-applied.
 */
class MpvController(
    private var backend: MpvBackend,
    scope: CoroutineScope,
) {
    private val _zoomPan = MutableStateFlow(ZoomPanMath.reset())
    val zoomPan: StateFlow<ZoomPanState> = _zoomPan.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isLooping = MutableStateFlow(false)
    val isLooping: StateFlow<Boolean> = _isLooping.asStateFlow()

    // What a reattached backend must reload: the file, where to start, paused or not.
    private var lastRequestedPath: String? = null
    private var lastRequestedStartMs: Long? = null
    private var lastRequestedPaused = false

    // What bounds zoom/pan: the view's size and the video's aspect (the last one mpv reported —
    // kept while detached, when the placeholder backend can't tell).
    private var viewWidth = 0
    private var viewHeight = 0
    private var lastVideoAspect: Double? = null
    private var fit = VideoFit.FILL

    // frame-step/frame-back-step block on mpv's core (seek + re-decode) — run off the main
    // thread, same reasoning as the desktop's command_async wrapping (see FrameStepController).
    val frameStep = FrameStepController(scope) { command ->
        withContext(Dispatchers.Default) { backend.command(command) }
    }

    /** True while a file is (supposed to be) loaded — between [open] and [stop]. */
    val hasFile: Boolean get() = lastRequestedPath != null

    fun attachBackend(newBackend: MpvBackend) {
        backend = newBackend
        lastRequestedPath?.let { path ->
            newBackend.setPaused(lastRequestedPaused)
            newBackend.loadFile(path, lastRequestedStartMs)
            _isPlaying.value = !lastRequestedPaused
        }
        newBackend.setPropertyString("loop-file", if (_isLooping.value) "inf" else "no")
        applyView()
    }

    /**
     * [oldBackend]'s view is gone (mpv destroyed with it). Remembers where the file was so the
     * next [attachBackend] resumes there, and stops sending anything to the dead backend.
     * [fallbackPositionMs] is used if the backend never reported a position.
     */
    fun detachBackend(oldBackend: MpvBackend, fallbackPositionMs: Long?) {
        if (backend !== oldBackend) return
        if (lastRequestedPath != null) {
            lastRequestedStartMs = oldBackend.observePositionMs() ?: fallbackPositionMs ?: lastRequestedStartMs
            lastRequestedPaused = oldBackend.isPaused()
        }
        backend = NoOpMpvBackend()
    }

    /**
     * Loads [path]. [startMs] starts playback there instead of at 0; [paused] loads it paused
     * (used when a protected file is reopened after the app was backgrounded).
     */
    fun open(path: String, startMs: Long? = null, paused: Boolean = false) {
        lastRequestedPath = path
        lastRequestedStartMs = startMs
        lastRequestedPaused = paused
        // Always set explicitly: mpv's pause flag outlives a `stop`, so a file reopened unpaused
        // after a paused one would otherwise stay paused.
        backend.setPaused(paused)
        backend.loadFile(path, startMs)
        _isPlaying.value = !paused
    }

    /**
     * Unloads the current file (mpv closes its stream — for a protected file that releases the
     * proxy descriptor and drops mpv's demuxer cache of decrypted data). mpv runs with
     * idle=yes, so it stays alive and the file can be reopened after the PIN is re-entered.
     */
    fun stop() {
        lastRequestedPath = null
        lastRequestedStartMs = null
        backend.command("stop")
        _isPlaying.value = false
    }

    fun togglePlayPause() {
        val nowPaused = !backend.isPaused()
        backend.setPaused(nowPaused)
        _isPlaying.value = !nowPaused
    }

    fun pause() {
        backend.setPaused(true)
        _isPlaying.value = false
    }

    /**
     * Pulls the play state from mpv (called from the position poll): mpv also pauses on its own —
     * at the end of the file (keep-open), or after the file was reloaded — and the play/pause
     * icon, auto-hide and tap actions must follow that, not just the user's own toggles.
     */
    fun syncPlayState() {
        refreshFit()
        if (!hasFile) return
        _isPlaying.value = !backend.isPaused()
    }

    fun toggleLoop() {
        val looping = !_isLooping.value
        _isLooping.value = looping
        backend.setPropertyString("loop-file", if (looping) "inf" else "no")
    }

    fun nextFrame() = frameStep.nextFrame()

    fun prevFrame() = frameStep.prevFrame()

    fun positionMs(): Long? = backend.observePositionMs()

    /**
     * Where the current file is, for reopening it later: mpv's position, or — while detached
     * (no view) or before mpv reported one — the position it is going to be loaded at.
     */
    fun resumePositionMs(): Long? = backend.observePositionMs() ?: lastRequestedStartMs

    fun durationMs(): Long? = backend.observeDurationMs()

    fun seekTo(ms: Long) = backend.seekTo(ms)

    fun seekBy(deltaMs: Long) = backend.seekBy(deltaMs)

    /** The video view's size in pixels (pinch/drag fractions are relative to it). */
    fun onViewportSize(width: Int, height: Int) {
        viewWidth = width
        viewHeight = height
        refreshFit()
    }

    /**
     * Pinch-zoom step; focus fractions are the gesture centroid relative to the view center,
     * in view-size fractions.
     */
    fun onScale(factor: Double, focusXFrac: Double, focusYFrac: Double) {
        refreshFit()
        _zoomPan.value = ZoomPanMath.zoomAt(_zoomPan.value, factor, focusXFrac, focusYFrac, fit)
        applyView()
    }

    /** Drag-to-pan by view-size fractions; only meaningful once zoom > 1 (PlayerScreen gates this). */
    fun onDrag(dxFrac: Double, dyFrac: Double) {
        refreshFit()
        _zoomPan.value = ZoomPanMath.panBy(_zoomPan.value, dxFrac, dyFrac, fit)
        applyView()
    }

    /**
     * Recomputes how much of the view the video fills; when that changed (screen rotated, a
     * video of another shape loaded) re-clamps pan so no edge is left dragged inside the view.
     */
    private fun refreshFit() {
        backend.videoAspect()?.let { lastVideoAspect = it }
        val newFit = VideoFit.of(lastVideoAspect, viewWidth, viewHeight)
        if (newFit == fit) return
        fit = newFit
        val clamped = ZoomPanMath.clampPan(_zoomPan.value, fit)
        if (clamped != _zoomPan.value) {
            _zoomPan.value = clamped
            applyView()
        }
    }

    fun resetZoom() {
        _zoomPan.value = ZoomPanMath.reset()
        applyView()
    }

    private fun applyView() {
        val state = _zoomPan.value
        backend.setPropertyDouble("video-zoom", ZoomPanMath.videoZoomLog2(state.zoom))
        backend.setPropertyDouble("video-pan-x", state.panX)
        backend.setPropertyDouble("video-pan-y", state.panY)
    }
}
