package com.vidmd.mobile.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AutoHideTimerTest {

    @Test
    fun `fires onHide after hideAfterMs`() = runTest {
        var hideCount = 0
        val timer = AutoHideTimer(scope = this, hideAfterMs = 2000) { hideCount++ }

        timer.restart()
        advanceTimeBy(1999)
        assertEquals(0, hideCount)
        advanceTimeBy(2)
        assertEquals(1, hideCount)
    }

    @Test
    fun `restart before it fires pushes the deadline back out`() = runTest {
        var hideCount = 0
        val timer = AutoHideTimer(scope = this, hideAfterMs = 2000) { hideCount++ }

        timer.restart()
        advanceTimeBy(1500)
        timer.restart() // resets the countdown
        advanceTimeBy(1500)
        assertEquals(0, hideCount)
        advanceTimeBy(501)
        assertEquals(1, hideCount)
    }

    @Test
    fun `cancel prevents onHide from firing`() = runTest {
        var hideCount = 0
        val timer = AutoHideTimer(scope = this, hideAfterMs = 2000) { hideCount++ }

        timer.restart()
        advanceTimeBy(1000)
        timer.cancel()
        advanceTimeBy(2000)
        assertEquals(0, hideCount)
    }
}
