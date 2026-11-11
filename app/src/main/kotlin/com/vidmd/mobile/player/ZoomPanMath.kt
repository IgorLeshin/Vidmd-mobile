package com.vidmd.mobile.player

import kotlin.math.ln

/**
 * Zoom/pan state as handed to mpv. Pan is in mpv's own unit for `video-pan-x/y`: a fraction of
 * the *scaled* (zoomed) video's size — not of the window (see [ZoomPanMath]).
 */
data class ZoomPanState(
    val zoom: Double = 1.0,   // linear factor, clamped to [MIN_ZOOM, MAX_ZOOM]
    val panX: Double = 0.0,   // fraction of the zoomed video's width
    val panY: Double = 0.0,   // fraction of the zoomed video's height
) {
    companion object {
        const val MIN_ZOOM = 1.0
        const val MAX_ZOOM = 16.0
    }
}

/**
 * How much of the window the video fills at zoom 1, per axis (1.0 = edge to edge): mpv fits
 * the video into the window keeping its aspect, so e.g. a landscape video on a portrait phone
 * is [x] = 1.0 but [y] well below 1 (black bars above and below).
 */
data class VideoFit(val x: Double = 1.0, val y: Double = 1.0) {
    companion object {
        val FILL = VideoFit()

        /**
         * [videoAspect] = displayed width / height (after rotation); unknown (no file yet) →
         * [FILL], which only makes the pan bounds looser, never tighter.
         */
        fun of(videoAspect: Double?, viewWidth: Int, viewHeight: Int): VideoFit {
            if (videoAspect == null || videoAspect <= 0.0 || viewWidth <= 0 || viewHeight <= 0) return FILL
            val viewAspect = viewWidth.toDouble() / viewHeight
            return if (videoAspect >= viewAspect) {
                VideoFit(x = 1.0, y = viewAspect / videoAspect)
            } else {
                VideoFit(x = videoAspect / viewAspect, y = 1.0)
            }
        }
    }
}

/**
 * Pinch-zoom / drag-pan math, kept free of mpv/Android types so it is unit-testable.
 *
 * mpv's `video-pan-*` is a fraction of the zoomed video (its manual; confirmed on-device — the
 * desktop's `video_widget.py`, which this was first ported from, treats it as a fraction of the
 * window, and so did this code: the picture ran `zoom`× faster than the finger and could be
 * dragged off-screen). Along one axis, in window fractions measured from the window's center,
 * a video point `u` (fraction of the video from its center) is shown at
 *
 *     s = zoom · fit · (u + pan)
 *
 * which gives all three rules below: a drag of `d` moves the picture by exactly `d`; the edge
 * (`u = ±½`) stops at the window's edge; the point under the pinch centroid stays put.
 */
object ZoomPanMath {

    /** mpv's video-zoom property expects log2 of the linear factor. */
    fun videoZoomLog2(zoom: Double): Double = if (zoom > 0) ln(zoom) / ln(2.0) else 0.0

    /**
     * Largest |pan| before a video edge would come inside the window along an axis where the
     * video fills [fit] of the window. 0 while the zoomed video still fits within the window
     * along that axis — it then stays centered, like at zoom 1.
     */
    fun maxPan(zoom: Double, fit: Double = 1.0): Double {
        val shown = zoom * fit
        return if (shown <= 1.0) 0.0 else 0.5 - 0.5 / shown
    }

    fun clampPan(state: ZoomPanState, fit: VideoFit = VideoFit.FILL): ZoomPanState {
        val mx = maxPan(state.zoom, fit.x)
        val my = maxPan(state.zoom, fit.y)
        return state.copy(
            panX = state.panX.coerceIn(-mx, mx),
            panY = state.panY.coerceIn(-my, my),
        )
    }

    /**
     * Applies a pinch-zoom step around a focus point (window fractions from the window's
     * center): pan is adjusted so the point under the fingers stays where it is, then clamped.
     */
    fun zoomAt(
        state: ZoomPanState,
        factor: Double,
        focusXFrac: Double,
        focusYFrac: Double,
        fit: VideoFit = VideoFit.FILL,
    ): ZoomPanState {
        val newZoom = (state.zoom * factor).coerceIn(ZoomPanState.MIN_ZOOM, ZoomPanState.MAX_ZOOM)
        if (newZoom <= ZoomPanState.MIN_ZOOM) return reset()
        val k = 1.0 / newZoom - 1.0 / state.zoom
        return clampPan(
            state.copy(
                zoom = newZoom,
                panX = state.panX + k * focusXFrac / fit.x,
                panY = state.panY + k * focusYFrac / fit.y,
            ),
            fit,
        )
    }

    /** Drag-to-pan by a delta in window fractions: the picture follows the finger 1:1. */
    fun panBy(state: ZoomPanState, dxFrac: Double, dyFrac: Double, fit: VideoFit = VideoFit.FILL): ZoomPanState =
        clampPan(
            state.copy(
                panX = state.panX + dxFrac / (state.zoom * fit.x),
                panY = state.panY + dyFrac / (state.zoom * fit.y),
            ),
            fit,
        )

    fun reset(): ZoomPanState = ZoomPanState()
}
