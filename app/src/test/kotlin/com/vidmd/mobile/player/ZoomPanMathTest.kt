package com.vidmd.mobile.player

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.abs

class ZoomPanMathTest {

    private fun assertClose(expected: Double, actual: Double, tolerance: Double = 1e-9) {
        assertEquals(expected, actual, tolerance)
    }

    @Test
    fun `videoZoomLog2 matches log base 2`() {
        assertClose(0.0, ZoomPanMath.videoZoomLog2(1.0))
        assertClose(1.0, ZoomPanMath.videoZoomLog2(2.0))
        assertClose(3.0, ZoomPanMath.videoZoomLog2(8.0))
    }

    @Test
    fun `maxPan grows linearly with zoom above 1`() {
        assertClose(0.0, ZoomPanMath.maxPan(1.0))
        assertClose(0.5, ZoomPanMath.maxPan(2.0))
        assertClose(3.5, ZoomPanMath.maxPan(8.0))
    }

    @Test
    fun `clampPan bounds pan to maxPan for current zoom`() {
        val state = ZoomPanState(zoom = 2.0, panX = 10.0, panY = -10.0)
        val clamped = ZoomPanMath.clampPan(state)
        assertClose(0.5, clamped.panX)
        assertClose(-0.5, clamped.panY)
    }

    @Test
    fun `zoomAt increases zoom and keeps result within bounds`() {
        val state = ZoomPanState()
        val zoomedIn = ZoomPanMath.zoomAt(state, factor = 1.25, focusXFrac = 0.1, focusYFrac = 0.0)
        assertClose(1.25, zoomedIn.zoom)

        val overCap = ZoomPanMath.zoomAt(state.copy(zoom = 8.0), factor = 2.0, focusXFrac = 0.0, focusYFrac = 0.0)
        assertClose(8.0, overCap.zoom)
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
    fun `panBy moves and clamps`() {
        val state = ZoomPanState(zoom = 2.0)
        val panned = ZoomPanMath.panBy(state, dxFrac = 1.0, dyFrac = -1.0)
        assertClose(0.5, panned.panX)
        assertClose(-0.5, panned.panY)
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
