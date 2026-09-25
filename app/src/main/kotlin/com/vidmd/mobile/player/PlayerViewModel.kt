package com.vidmd.mobile.player

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vidmd.mobile.mpv.MpvBackend
import com.vidmd.mobile.mpv.NoOpMpvBackend
import com.vidmd.mobile.settings.AppSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val POSITION_POLL_INTERVAL_MS = 200L
private const val AUTO_HIDE_DELAY_MS = 2000L

/**
 * TODO(Phase 0 spike): swap NoOpMpvBackend() for the real mpv-android-backed implementation
 * once MPVLib/MPVView are vendored (see MpvBackend's doc comment) — nothing else here should
 * need to change, since PlayerScreen only talks to MpvController.
 */
class PlayerViewModel(
    application: Application,
    backend: MpvBackend = NoOpMpvBackend(),
) : AndroidViewModel(application) {

    private val settings = AppSettings(application)

    val controller = MpvController(backend, viewModelScope)

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    val isPlaying: StateFlow<Boolean> = controller.isPlaying
    val isLooping: StateFlow<Boolean> = controller.isLooping
    val zoomPan: StateFlow<ZoomPanState> = controller.zoomPan

    // Full control row: visible while paused, auto-hides ~2s after playback resumes. Driven off
    // isPlaying itself (not the tap that caused it) so it behaves the same whether playback
    // started from open(), a tap, or the play/pause button.
    private val _controlsVisible = MutableStateFlow(false)
    val controlsVisible: StateFlow<Boolean> = _controlsVisible.asStateFlow()
    private val controlsTimer = AutoHideTimer(viewModelScope, AUTO_HIDE_DELAY_MS) { _controlsVisible.value = false }

    // Seek bar (+ timecode): shown on its own for a couple seconds on a single tap while
    // playing, or continuously alongside the full row while paused (see PlayerScreen).
    private val _seekBarVisible = MutableStateFlow(false)
    val seekBarVisible: StateFlow<Boolean> = _seekBarVisible.asStateFlow()
    private val seekBarTimer = AutoHideTimer(viewModelScope, AUTO_HIDE_DELAY_MS) { _seekBarVisible.value = false }

    private val tapClassifier = TapGestureClassifier(viewModelScope) { zone, tapCount ->
        dispatch(interpretTap(zone, tapCount, isPlaying.value, zoomPan.value.zoom > ZoomPanState.MIN_ZOOM))
    }

    init {
        viewModelScope.launch {
            while (true) {
                _positionMs.value = controller.positionMs() ?: _positionMs.value
                _durationMs.value = controller.durationMs() ?: _durationMs.value
                delay(POSITION_POLL_INTERVAL_MS)
            }
        }
        viewModelScope.launch {
            isPlaying.collect { playing ->
                _controlsVisible.value = true
                if (playing) controlsTimer.restart() else controlsTimer.cancel()
            }
        }
    }

    fun attachBackend(backend: MpvBackend) = controller.attachBackend(backend)

    fun open(path: String) = controller.open(path)

    fun togglePlayPause() = controller.togglePlayPause()

    fun toggleLoop() = controller.toggleLoop()

    fun nextFrame() = controller.nextFrame()

    fun prevFrame() = controller.prevFrame()

    fun onScale(factor: Double, focusXFrac: Double, focusYFrac: Double) =
        controller.onScale(factor, focusXFrac, focusYFrac)

    fun onDrag(dxFrac: Double, dyFrac: Double) = controller.onDrag(dxFrac, dyFrac)

    fun resetZoom() = controller.resetZoom()

    fun onTap(zone: TapZone) = tapClassifier.registerTap(zone)

    fun onSeekBarDragStart() = seekBarTimer.cancel()

    fun onSeekBarDragEnd() {
        _seekBarVisible.value = true
        seekBarTimer.restart()
    }

    fun seekTo(ms: Long) {
        controller.seekTo(ms)
        // Optimistic: don't wait out the next ~200ms poll tick, or the bar visibly snaps back
        // to the pre-seek position for a moment.
        _positionMs.value = ms
    }

    fun jumpBack() = jumpBy(-settings.jumpSeconds * 1000L)

    fun jumpForward() = jumpBy(settings.jumpSeconds * 1000L)

    private fun jumpBy(deltaMs: Long) {
        controller.seekBy(deltaMs)
        // Optimistic, same reasoning as seekTo(); clamped since mpv itself would clamp to
        // [0, duration] on a jump past either end, and our cached value should track that.
        val duration = _durationMs.value
        _positionMs.value = (_positionMs.value + deltaMs).coerceIn(0L, if (duration > 0) duration else Long.MAX_VALUE)
    }

    private fun dispatch(action: TapAction) {
        when (action) {
            TapAction.TogglePlayPause -> togglePlayPause()
            TapAction.PrevFrame -> prevFrame()
            TapAction.NextFrame -> nextFrame()
            TapAction.ResetZoom -> resetZoom()
            TapAction.JumpBack -> jumpBack()
            TapAction.JumpForward -> jumpForward()
            TapAction.ShowSeekBar -> {
                _seekBarVisible.value = true
                seekBarTimer.restart()
            }
        }
    }
}
