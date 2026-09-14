package com.vidmd.mobile.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Groups raw taps (from Compose's detectTapGestures(onTap = ...), which fires per-tap with no
 * built-in double/triple-tap grouping once onDoubleTap isn't supplied) into a single/double/
 * triple-tap classification. Same shape as FrameStepController: a CoroutineScope-driven guard
 * around a suspend-ish callback, here re-armed on every tap instead of guarding one in-flight
 * op. Debounce-only: taps more than [debounceMs] apart start a fresh count.
 */
class TapGestureClassifier(
    private val scope: CoroutineScope,
    private val debounceMs: Long = 300,
    private val onClassified: (zone: TapZone, tapCount: Int) -> Unit,
) {
    private var tapCount = 0
    private var lastZone: TapZone = TapZone.CENTER
    private var debounceJob: Job? = null

    fun registerTap(zone: TapZone) {
        tapCount++
        lastZone = zone
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(debounceMs)
            val count = tapCount
            tapCount = 0
            onClassified(lastZone, count)
        }
    }
}
