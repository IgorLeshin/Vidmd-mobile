package com.vidmd.mobile.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vidmd.mobile.mpv.MpvBackend
import com.vidmd.mobile.mpv.NoOpMpvBackend
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val POSITION_POLL_INTERVAL_MS = 200L

/**
 * TODO(Phase 0 spike): swap NoOpMpvBackend() for the real mpv-android-backed implementation
 * once MPVLib/MPVView are vendored (see MpvBackend's doc comment) — nothing else here should
 * need to change, since PlayerScreen only talks to MpvController.
 */
class PlayerViewModel(
    backend: MpvBackend = NoOpMpvBackend(),
) : ViewModel() {

    val controller = MpvController(backend, viewModelScope)

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    val isPlaying: StateFlow<Boolean> = controller.isPlaying
    val zoomPan: StateFlow<ZoomPanState> = controller.zoomPan

    init {
        viewModelScope.launch {
            while (true) {
                _positionMs.value = controller.positionMs() ?: _positionMs.value
                _durationMs.value = controller.durationMs() ?: _durationMs.value
                delay(POSITION_POLL_INTERVAL_MS)
            }
        }
    }

    fun attachBackend(backend: MpvBackend) = controller.attachBackend(backend)

    fun open(path: String) = controller.open(path)

    fun togglePlayPause() = controller.togglePlayPause()

    fun nextFrame() = controller.nextFrame()

    fun prevFrame() = controller.prevFrame()

    fun onScale(factor: Double, focusXFrac: Double, focusYFrac: Double) =
        controller.onScale(factor, focusXFrac, focusYFrac)

    fun onDrag(dxFrac: Double, dyFrac: Double) = controller.onDrag(dxFrac, dyFrac)

    fun resetZoom() = controller.resetZoom()
}
