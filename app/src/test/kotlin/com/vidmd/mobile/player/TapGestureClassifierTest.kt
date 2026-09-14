package com.vidmd.mobile.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TapGestureClassifierTest {

    @Test
    fun `taps within the debounce window collapse into one classification`() = runTest {
        val classified = mutableListOf<Pair<TapZone, Int>>()
        val classifier = TapGestureClassifier(scope = this, debounceMs = 300) { zone, count ->
            classified.add(zone to count)
        }

        classifier.registerTap(TapZone.LEFT)
        advanceTimeBy(100)
        classifier.registerTap(TapZone.CENTER)
        advanceTimeBy(100)
        classifier.registerTap(TapZone.CENTER)
        advanceTimeBy(301)

        assertEquals(listOf(TapZone.CENTER to 3), classified)
    }

    @Test
    fun `counter resets after firing so the next tap starts a fresh count`() = runTest {
        val classified = mutableListOf<Pair<TapZone, Int>>()
        val classifier = TapGestureClassifier(scope = this, debounceMs = 300) { zone, count ->
            classified.add(zone to count)
        }

        classifier.registerTap(TapZone.LEFT)
        advanceTimeBy(301)
        classifier.registerTap(TapZone.RIGHT)
        advanceTimeBy(301)

        assertEquals(listOf(TapZone.LEFT to 1, TapZone.RIGHT to 1), classified)
    }

    @Test
    fun `a tap arriving after the debounce window does not accumulate with the previous one`() = runTest {
        val classified = mutableListOf<Pair<TapZone, Int>>()
        val classifier = TapGestureClassifier(scope = this, debounceMs = 300) { zone, count ->
            classified.add(zone to count)
        }

        classifier.registerTap(TapZone.CENTER)
        advanceTimeBy(301) // classifier already fired (1 tap) before the second arrives
        classifier.registerTap(TapZone.CENTER)
        advanceTimeBy(301)

        assertEquals(listOf(TapZone.CENTER to 1, TapZone.CENTER to 1), classified)
    }
}
