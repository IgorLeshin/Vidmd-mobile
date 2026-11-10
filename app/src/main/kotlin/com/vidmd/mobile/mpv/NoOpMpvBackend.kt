package com.vidmd.mobile.mpv

import android.util.Log

/**
 * Placeholder backend used while no mpv view exists: before PlayerScreen's AndroidView creates
 * the real VidmdMpvView and swaps in MpvJniBackend via MpvController.attachBackend() (a Surface
 * has to exist before mpv can attach to it), and again after that view is disposed
 * (MpvController.detachBackend(), e.g. while Settings is shown). Lets PlayerViewModel be
 * constructed and the rest of the UI render without a real mpv instance.
 */
class NoOpMpvBackend : MpvBackend {
    private var paused = true

    override fun loadFile(path: String, startMs: Long?) {
        Log.w(TAG, "loadFile ignored — no mpv view attached")
    }

    override fun command(vararg args: String) {
        Log.w(TAG, "command(${args.joinToString(" ")}) ignored — no backend")
    }

    override fun setPropertyDouble(name: String, value: Double) {
        Log.w(TAG, "setPropertyDouble($name=$value) ignored — no backend")
    }

    override fun setPropertyString(name: String, value: String) {
        Log.w(TAG, "setPropertyString($name=$value) ignored — no backend")
    }

    override fun observePositionMs(): Long? = null

    override fun observeDurationMs(): Long? = null

    override fun isPaused(): Boolean = paused

    override fun setPaused(paused: Boolean) {
        this.paused = paused
    }

    override fun seekTo(ms: Long) {
        Log.w(TAG, "seekTo($ms) ignored — no backend")
    }

    override fun seekBy(deltaMs: Long) {
        Log.w(TAG, "seekBy($deltaMs) ignored — no backend")
    }

    companion object {
        private const val TAG = "NoOpMpvBackend"
    }
}
