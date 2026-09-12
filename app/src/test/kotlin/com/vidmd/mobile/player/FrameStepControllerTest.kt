package com.vidmd.mobile.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FrameStepControllerTest {

    @Test
    fun `a second step request is dropped while one is in flight`() = runTest {
        val calls = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val controller = FrameStepController(scope = this) { command ->
            calls.add(command)
            gate.await()
        }

        controller.nextFrame()
        runCurrent() // let the launched coroutine run up to gate.await()
        controller.nextFrame() // dropped: still in flight
        assertTrue(controller.isStepInFlight)
        assertEquals(listOf("frame-step"), calls)

        gate.complete(Unit)
    }

    @Test
    fun `a new step is accepted once the previous one completes`() = runTest(UnconfinedTestDispatcher()) {
        val calls = mutableListOf<String>()
        val controller = FrameStepController(scope = this) { command -> calls.add(command) }

        controller.nextFrame()
        controller.prevFrame()

        assertEquals(listOf("frame-step", "frame-back-step"), calls)
        assertFalse(controller.isStepInFlight)
    }
}
