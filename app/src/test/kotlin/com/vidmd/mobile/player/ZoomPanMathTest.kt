package com.vidmd.mobile.player

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.abs

class ZoomPanMathTest {

    private fun assertClose(expected: Double, actual: Double, tolerance: Double = 1e-9) {
        assertEquals(expected, actual, tolerance)
    }

    /**
     * Where mpv shows video point [u] (fraction of the video from its center) along one axis,
     * in window fractions from the window's center — `video-pan` being a fraction of the
     * zoomed video (mpv's aspect.c).
     */
    private fun screenPos(u: Double, zoom: Double, pan: Double, fit: Double = 1.0) = zoom * fit * (u + pan)

    @Test
    fun `videoZoomLog2 matches log base 2`() {
        assertClose(0.0, ZoomPanMath.videoZoomLog2(1.0))
        assertClose(1.0, ZoomPanMath.videoZoomLog2(2.0))
        assertClose(3.0, ZoomPanMath.videoZoomLog2(8.0))
    }

    @Test
    fun `maxPan is in fractions of the zoomed video`() {
        assertClose(0.0, ZoomPanMath.maxPan(1.0))
        assertClose(0.25, ZoomPanMath.maxPan(2.0))
        assertClose(0.4375, ZoomPanMath.maxPan(8.0))
    }

    @Test
    fun `at maxPan the video edge sits exactly at the window edge`() {
        for (fit in listOf(1.0, 0.6, 0.3)) {
            for (zoom in listOf(1.5, 2.0, 4.0, 8.0, 16.0)) {
                if (zoom * fit <= 1.0) continue
                val m = ZoomPanMath.maxPan(zoom, fit)
                // Panned right as far as allowed: the video's left edge is at the window's left edge.
                assertClose(-0.5, screenPos(-0.5, zoom, m, fit))
                assertClose(0.5, screenPos(0.5, zoom, -m, fit))
            }
        }
    }

    @Test
    fun `no pan along an axis where the zoomed video still fits the window`() {
        // A landscape video on a portrait screen fills 0.3 of its height: at zoom 3 it's 0.9.
        assertClose(0.0, ZoomPanMath.maxPan(3.0, 0.3))
        val panned = ZoomPanMath.panBy(ZoomPanState(zoom = 3.0), dxFrac = 0.1, dyFrac = 0.1, fit = VideoFit(1.0, 0.3))
        assertClose(0.0, panned.panY)
        assertClose(0.1 / 3.0, panned.panX)
    }

    @Test
    fun `drag moves the picture exactly with the finger`() {
        val fit = VideoFit(1.0, 0.5)
        val state = ZoomPanState(zoom = 4.0)
        val moved = ZoomPanMath.panBy(state, dxFrac = 0.1, dyFrac = -0.05, fit = fit)
        val u = 0.05 // a video point near the center
        assertClose(0.1, screenPos(u, 4.0, moved.panX, fit.x) - screenPos(u, 4.0, state.panX, fit.x))
        assertClose(-0.05, screenPos(u, 4.0, moved.panY, fit.y) - screenPos(u, 4.0, state.panY, fit.y))
    }

    @Test
    fun `panBy clamps to the window edge`() {
        val panned = ZoomPanMath.panBy(ZoomPanState(zoom = 2.0), dxFrac = 1.0, dyFrac = -1.0)
        assertClose(0.25, panned.panX)
        assertClose(-0.25, panned.panY)
    }

    @Test
    fun `pinch keeps the point under the fingers in place`() {
        val fit = VideoFit(1.0, 0.6)
        val before = ZoomPanState(zoom = 2.0, panX = 0.05, panY = -0.02)
        val focusX = 0.2
        val focusY = -0.1
        // The video points under the focus before the step...
        val ux = focusX / (before.zoom * fit.x) - before.panX
        val uy = focusY / (before.zoom * fit.y) - before.panY
        val after = ZoomPanMath.zoomAt(before, factor = 1.5, focusXFrac = focusX, focusYFrac = focusY, fit = fit)
        // ...are still under it after.
        assertClose(3.0, after.zoom)
        assertClose(focusX, screenPos(ux, after.zoom, after.panX, fit.x))
        assertClose(focusY, screenPos(uy, after.zoom, after.panY, fit.y))
    }

    @Test
    fun `zoomAt increases zoom and keeps result within bounds`() {
        val zoomedIn = ZoomPanMath.zoomAt(ZoomPanState(), factor = 1.25, focusXFrac = 0.1, focusYFrac = 0.0)
        assertClose(1.25, zoomedIn.zoom)

        val overCap = ZoomPanMath.zoomAt(ZoomPanState(zoom = ZoomPanState.MAX_ZOOM), factor = 2.0, focusXFrac = 0.0, focusYFrac = 0.0)
        assertClose(ZoomPanState.MAX_ZOOM, overCap.zoom)
    }

    @Test
    fun `zoomAt snaps pan to zero once zoom returns to 1`() {
        val state = ZoomPanState(zoom = 1.25, panX = 0.05, panY = 0.02)
        val zoomedOut = ZoomPanMath.zoomAt(state, factor = 1.0 / 1.25, focusXFrac = 0.0, focusYFrac = 0.0)
        assertClose(1.0, zoomedOut.zoom)
        assertClose(0.0, zoomedOut.panX)
        assertClose(0.0, zoomedOut.panY)
    }

    @Test
    fun `zooming out pulls a dragged edge back to the window edge`() {
        val atEdge = ZoomPanMath.panBy(ZoomPanState(zoom = 4.0), dxFrac = 10.0, dyFrac = 0.0)
        val zoomedOut = ZoomPanMath.zoomAt(atEdge, factor = 0.5, focusXFrac = 0.0, focusYFrac = 0.0)
        assertClose(ZoomPanMath.maxPan(2.0), zoomedOut.panX)
    }

    @Test
    fun `VideoFit follows the video and view shapes`() {
        // 16:9 video on a portrait 9:16 screen: full width, a band of (9/16)/(16/9) of the height.
        val portrait = VideoFit.of(16.0 / 9.0, 1080, 1920)
        assertClose(1.0, portrait.x)
        assertClose((9.0 / 16.0) / (16.0 / 9.0), portrait.y)
        // A portrait video on a landscape screen: full height, narrower.
        val landscape = VideoFit.of(9.0 / 16.0, 1920, 1080)
        assertClose((9.0 / 16.0) / (16.0 / 9.0), landscape.x)
        assertClose(1.0, landscape.y)
        // Unknown aspect or no size yet → treated as filling the view.
        assertEquals(VideoFit.FILL, VideoFit.of(null, 1080, 1920))
        assertEquals(VideoFit.FILL, VideoFit.of(16.0 / 9.0, 0, 0))
    }

    @Test
    fun `reset returns default state`() {
        val reset = ZoomPanMath.reset()
        assertClose(1.0, reset.zoom)
        assertClose(0.0, reset.panX)
        assertClose(0.0, reset.panY)
    }

    @Test
    fun `zoomAt result never exceeds max zoom bound in magnitude`() {
        var state = ZoomPanState()
        repeat(50) {
            state = ZoomPanMath.zoomAt(state, factor = 1.25, focusXFrac = 0.3, focusYFrac = 0.3)
        }
        assert(abs(state.zoom - ZoomPanState.MAX_ZOOM) < 1e-9)
    }
}
