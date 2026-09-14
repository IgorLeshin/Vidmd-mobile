package com.vidmd.mobile.player

import org.junit.Assert.assertEquals
import org.junit.Test

class TapActionTest {

    @Test
    fun `single tap center always shows the seek bar`() {
        for (playing in listOf(true, false)) {
            for (zoomed in listOf(true, false)) {
                assertEquals(TapAction.ShowSeekBar, interpretTap(TapZone.CENTER, 1, playing, zoomed))
            }
        }
    }

    @Test
    fun `single tap left steps back while paused, jumps back while playing`() {
        assertEquals(TapAction.PrevFrame, interpretTap(TapZone.LEFT, 1, isPlaying = false, isZoomed = false))
        assertEquals(TapAction.JumpBack, interpretTap(TapZone.LEFT, 1, isPlaying = true, isZoomed = false))
    }

    @Test
    fun `single tap right steps forward while paused, jumps forward while playing`() {
        assertEquals(TapAction.NextFrame, interpretTap(TapZone.RIGHT, 1, isPlaying = false, isZoomed = false))
        assertEquals(TapAction.JumpForward, interpretTap(TapZone.RIGHT, 1, isPlaying = true, isZoomed = false))
    }

    @Test
    fun `double tap center toggles play-pause regardless of state`() {
        for (playing in listOf(true, false)) {
            for (zoomed in listOf(true, false)) {
                assertEquals(TapAction.TogglePlayPause, interpretTap(TapZone.CENTER, 2, playing, zoomed))
            }
        }
    }

    @Test
    fun `double tap left or right always jumps, regardless of play state`() {
        for (playing in listOf(true, false)) {
            assertEquals(TapAction.JumpBack, interpretTap(TapZone.LEFT, 2, playing, isZoomed = false))
            assertEquals(TapAction.JumpForward, interpretTap(TapZone.RIGHT, 2, playing, isZoomed = false))
        }
    }

    @Test
    fun `triple tap center resets zoom only when zoomed in`() {
        assertEquals(TapAction.ResetZoom, interpretTap(TapZone.CENTER, 3, isPlaying = true, isZoomed = true))
        assertEquals(TapAction.ResetZoom, interpretTap(TapZone.CENTER, 3, isPlaying = false, isZoomed = true))
    }

    @Test
    fun `triple tap center without zoom falls back to play-pause instead of doing nothing`() {
        assertEquals(TapAction.TogglePlayPause, interpretTap(TapZone.CENTER, 3, isPlaying = true, isZoomed = false))
    }

    @Test
    fun `triple tap left or right still jumps, zoom is irrelevant off-center`() {
        assertEquals(TapAction.JumpBack, interpretTap(TapZone.LEFT, 3, isPlaying = true, isZoomed = true))
        assertEquals(TapAction.JumpForward, interpretTap(TapZone.RIGHT, 3, isPlaying = true, isZoomed = true))
    }

    @Test
    fun `four or more taps still resolve, never left unclassified`() {
        assertEquals(TapAction.ResetZoom, interpretTap(TapZone.CENTER, 4, isPlaying = true, isZoomed = true))
        assertEquals(TapAction.TogglePlayPause, interpretTap(TapZone.CENTER, 5, isPlaying = true, isZoomed = false))
        assertEquals(TapAction.JumpBack, interpretTap(TapZone.LEFT, 5, isPlaying = false, isZoomed = false))
    }
}
