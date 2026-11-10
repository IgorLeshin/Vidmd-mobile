package com.vidmd.mobile.player

import com.vidmd.mobile.mpv.MpvBackend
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
 * VidmdMpvView — mirrors how mpv can only attach to a Surface once one exists.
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

    private var lastRequestedPath: String? = null
    private var lastRequestedStartMs: Long? = null

    // frame-step/frame-back-step block on mpv's core (seek + re-decode) — run off the main
    // thread, same reasoning as the desktop's command_async wrapping (see FrameStepController).
    val frameStep = FrameStepController(scope) { command ->
        withContext(Dispatchers.Default) { backend.command(command) }
    }

    fun attachBackend(newBackend: MpvBackend) {
        backend = newBackend
        lastRequestedPath?.let { newBackend.loadFile(it, lastRequestedStartMs) }
        newBackend.setPropertyString("loop-file", if (_isLooping.value) "inf" else "no")
    }

    /**
     * Loads [path]. [startMs] starts playback there instead of at 0; [paused] loads it paused
     * (used when a protected file is reopened after the app was backgrounded).
     */
    fun open(path: String, startMs: Long? = null, paused: Boolean = false) {
        lastRequestedPath = path
        lastRequestedStartMs = startMs
        if (paused) backend.setPaused(true)
        backend.loadFile(path, startMs)
        _isPlaying.value = !paused
    }

    /**
     * Unloads the current file (mpv closes its stream — for a protected file that releases the
     * proxy descriptor and drops mpv's demuxer cache of decrypted data).
     */
    fun stop() {
        lastRequestedPath = null
        lastRequestedStartMs = null
        // The view starts mpv with idle=once: once a file has played, ending the playlist makes
        // mpv quit, and nothing could be loaded into this instance again. Stay idle instead so
        // the file can be reopened after the PIN is re-entered.
        backend.setPropertyString("idle", "yes")
        backend.command("stop")
        _isPlaying.value = false
    }

    fun togglePlayPause() {
        val nowPaused = !backend.isPaused()
        backend.setPaused(nowPaused)
        _isPlaying.value = !nowPaused
    }

    fun toggleLoop() {
        val looping = !_isLooping.value
        _isLooping.value = looping
        backend.setPropertyString("loop-file", if (looping) "inf" else "no")
    }

    fun nextFrame() = frameStep.nextFrame()

    fun prevFrame() = frameStep.prevFrame()

    fun positionMs(): Long? = backend.observePositionMs()

    fun durationMs(): Long? = backend.observeDurationMs()

    fun seekTo(ms: Long) = backend.seekTo(ms)

    fun seekBy(deltaMs: Long) = backend.seekBy(deltaMs)

    /** Pinch-zoom step; focus fractions are the gesture centroid relative to the view center. */
    fun onScale(factor: Double, focusXFrac: Double, focusYFrac: Double) {
        _zoomPan.value = ZoomPanMath.zoomAt(_zoomPan.value, factor, focusXFrac, focusYFrac)
        applyView()
    }

    /** Drag-to-pan; only meaningful once zoom > 1 (PlayerScreen gates this). */
    fun onDrag(dxFrac: Double, dyFrac: Double) {
        _zoomPan.value = ZoomPanMath.panBy(_zoomPan.value, dxFrac, dyFrac)
        applyView()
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
