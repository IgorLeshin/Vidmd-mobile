package com.vidmd.mobile.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Port of the single-step-in-flight guard around frame-step/frame-back-step in the
 * desktop's player/video_widget.py (_frame_step/_step_in_flight/_on_step_done).
 *
 * The desktop's 2s reactive watchdog and 500ms periodic watchdog were added in response
 * to a specific mpv hang observed there; deliberately not ported for the Android MVP —
 * add them only if the same hang shows up here. Note that a step stuck inside mpv would also
 * hold up leaving the player screen: destroying mpv waits for it (see MpvGate).
 *
 * [runStep] is expected to call MPVLib.command("frame-step"/"frame-back-step") — the
 * blocking JNI call is what represents "in flight" via the coroutine Job.
 */
class FrameStepController(
    private val scope: CoroutineScope,
    private val runStep: suspend (command: String) -> Unit,
) {
    private var job: Job? = null

    val isStepInFlight: Boolean
        get() = job?.isActive == true

    fun nextFrame() = step("frame-step")

    fun prevFrame() = step("frame-back-step")

    private fun step(command: String) {
        if (isStepInFlight) return
        job = scope.launch { runStep(command) }
    }
}
