package com.vidmd.mobile.player

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Pure port of the zoom/pan math in the desktop's player/video_widget.py
 * (_apply_view / _clamp_pan / wheelEvent). Kept free of any mpv/Android
 * dependency so it can be unit tested and reused by both the gesture
 * handler and MpvController.
 */
data class ZoomPanState(
    val zoom: Double = 1.0,   // linear factor, clamped to [MIN_ZOOM, MAX_ZOOM]
    val panX: Double = 0.0,   // fraction of the video widget's size
    val panY: Double = 0.0,
) {
    companion object {
        const val MIN_ZOOM = 1.0
        const val MAX_ZOOM = 8.0
    }
}

object ZoomPanMath {

    /** mpv's video-zoom property expects log2 of the linear factor. */
    fun videoZoomLog2(zoom: Double): Double = if (zoom > 0) ln(zoom) / ln(2.0) else 0.0

    /** Max pan offset (as a size fraction) before the picture would go off-screen. */
    fun maxPan(zoom: Double): Double = max(0.0, (zoom - ZoomPanState.MIN_ZOOM) / 2.0)

    fun clampPan(state: ZoomPanState): ZoomPanState {
        val m = maxPan(state.zoom)
        return state.copy(
            panX = state.panX.coerceIn(-m, m),
            panY = state.panY.coerceIn(-m, m),
        )
    }

    /**
     * Applies a pinch-zoom step around a focus point (as a fraction offset from center,
     * matching desktop's wheelEvent-to-cursor math), re-centering pan so the point under
     * the fingers stays put, then clamps.
     */
    fun zoomAt(state: ZoomPanState, factor: Double, focusXFrac: Double, focusYFrac: Double): ZoomPanState {
        val newZoom = state.zoom.times(factor).coerceIn(ZoomPanState.MIN_ZOOM, ZoomPanState.MAX_ZOOM)
        if (newZoom <= ZoomPanState.MIN_ZOOM) {
            return ZoomPanState(zoom = ZoomPanState.MIN_ZOOM, panX = 0.0, panY = 0.0)
        }
        val k = 1.0 - newZoom / state.zoom
        val panned = state.copy(
            zoom = newZoom,
            panX = state.panX + k * (focusXFrac - state.panX),
            panY = state.panY + k * (focusYFrac - state.panY),
        )
        return clampPan(panned)
    }

    /** Drag-to-pan by a size-fraction delta, then clamp. */
    fun panBy(state: ZoomPanState, dxFrac: Double, dyFrac: Double): ZoomPanState =
        clampPan(state.copy(panX = state.panX + dxFrac, panY = state.panY + dyFrac))

    fun reset(): ZoomPanState = ZoomPanState()
}
