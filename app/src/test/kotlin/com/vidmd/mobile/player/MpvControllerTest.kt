package com.vidmd.mobile.player

import com.vidmd.mobile.mpv.MpvBackend
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MpvControllerTest {

    private class FakeBackend : MpvBackend {
        val loads = mutableListOf<Pair<String, Long?>>()
        val commands = mutableListOf<List<String>>()
        val doubles = mutableMapOf<String, Double>()
        val strings = mutableMapOf<String, String>()
        var position: Long? = null
        var pausedFlag = true
        var aspect: Double? = null

        override fun loadFile(path: String, startMs: Long?) { loads += path to startMs }
        override fun command(vararg args: String) { commands += args.toList() }
        override fun setPropertyDouble(name: String, value: Double) { doubles[name] = value }
        override fun setPropertyString(name: String, value: String) { strings[name] = value }
        override fun observePositionMs(): Long? = position
        override fun observeDurationMs(): Long? = null
        override fun isPaused(): Boolean = pausedFlag
        override fun setPaused(paused: Boolean) { pausedFlag = paused }
        override fun seekTo(ms: Long) {}
        override fun seekBy(deltaMs: Long) {}
        override fun videoAspect(): Double? = aspect
    }

    @Test
    fun `rotating the screen re-clamps pan to the new bounds`() {
        val backend = FakeBackend().apply { aspect = 16.0 / 9.0 }
        val controller = MpvController(backend, TestScope())
        controller.onViewportSize(1920, 1080)          // landscape: the video fills the screen
        controller.onScale(4.0, 0.0, 0.0)
        controller.onDrag(0.0, 10.0)                    // drag down as far as it goes
        assertEquals(ZoomPanMath.maxPan(4.0), controller.zoomPan.value.panY, 1e-9)

        controller.onViewportSize(1080, 1920)          // portrait: the video is a band across it
        val fitY = VideoFit.of(16.0 / 9.0, 1080, 1920).y
        assertEquals(ZoomPanMath.maxPan(4.0, fitY), controller.zoomPan.value.panY, 1e-9)
        assertEquals(controller.zoomPan.value.panY, backend.doubles["video-pan-y"]!!, 1e-9)
    }

    @Test
    fun `reattach resumes at the detached position, paused state, zoom and loop`() {
        val first = FakeBackend()
        val controller = MpvController(first, TestScope())
        controller.open("/v.mp4")
        controller.onScale(2.0, 0.0, 0.0)
        controller.toggleLoop()
        controller.togglePlayPause()        // pause
        first.position = 12_345

        controller.detachBackend(first, fallbackPositionMs = 0)
        val second = FakeBackend().apply { pausedFlag = false }
        controller.attachBackend(second)

        assertEquals(listOf("/v.mp4" to 12_345L), second.loads)
        assertTrue(second.pausedFlag)
        assertFalse(controller.isPlaying.value)
        assertEquals("inf", second.strings["loop-file"])
        assertEquals(1.0, second.doubles["video-zoom"]!!, 1e-9)   // log2(2)
    }

    @Test
    fun `detach falls back to the polled position when mpv never reported one`() {
        val first = FakeBackend()
        val controller = MpvController(first, TestScope())
        controller.open("/v.mp4")

        controller.detachBackend(first, fallbackPositionMs = 4_000)

        assertEquals(4_000L, controller.resumePositionMs())
    }

    @Test
    fun `detaching a backend that is no longer current changes nothing`() {
        val first = FakeBackend()
        val second = FakeBackend()
        val controller = MpvController(first, TestScope())
        controller.attachBackend(second)
        controller.open("/v.mp4")
        second.position = 1_000

        controller.detachBackend(first, fallbackPositionMs = null)
        controller.seekBy(1)    // must still reach `second`
        assertEquals(1_000L, controller.resumePositionMs())
    }

    @Test
    fun `nothing is reloaded after stop`() {
        val first = FakeBackend()
        val controller = MpvController(first, TestScope())
        controller.open("/v.vmde")
        controller.stop()
        controller.detachBackend(first, fallbackPositionMs = null)

        val second = FakeBackend()
        controller.attachBackend(second)

        assertTrue(second.loads.isEmpty())
        assertNull(controller.resumePositionMs())
        assertEquals(listOf(listOf("stop")), first.commands)
    }

    @Test
    fun `play state follows mpv pausing on its own, e_g_ at the end of the file`() {
        val backend = FakeBackend()
        val controller = MpvController(backend, TestScope())
        controller.open("/v.mp4")
        assertTrue(controller.isPlaying.value)

        backend.pausedFlag = true               // keep-open: mpv paused on the last frame
        controller.syncPlayState()

        assertFalse(controller.isPlaying.value)
    }

    @Test
    fun `open always sets the pause flag explicitly`() {
        val backend = FakeBackend().apply { pausedFlag = true }
        val controller = MpvController(backend, TestScope())
        controller.open("/v.mp4")
        assertFalse(backend.pausedFlag)
    }
}
