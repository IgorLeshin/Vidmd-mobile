package com.vidmd.mobile.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Fires [onHide] once [hideAfterMs] passes without a [restart] — backs the controls/seek-bar auto-hide. */
class AutoHideTimer(
    private val scope: CoroutineScope,
    private val hideAfterMs: Long = 2000,
    private val onHide: () -> Unit,
) {
    private var job: Job? = null

    fun restart() {
        job?.cancel()
        job = scope.launch {
            delay(hideAfterMs)
            onHide()
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }
}
