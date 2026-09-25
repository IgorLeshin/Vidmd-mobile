package com.vidmd.mobile.mpv

/**
 * The surface MpvController needs from the actual mpv binding. Kept as an interface so the
 * rest of the app (gestures, frame-step guard, UI, ViewModel) can be built and unit-tested
 * independently of the native binding.
 *
 * [MpvJniBackend] is the real implementation, wired to mpv-android's vendored MPVLib (JNI over
 * libmpv, at package `is.xyz.mpv` — see MPVLib.kt's header for why) plus [VidmdMpvView] for the
 * Surface lifecycle. [NoOpMpvBackend] is a placeholder usable before a Surface exists.
 */
interface MpvBackend {
    fun loadFile(path: String)
    fun command(vararg args: String)
    fun setPropertyDouble(name: String, value: Double)
    fun setPropertyString(name: String, value: String)
    fun observePositionMs(): Long?
    fun observeDurationMs(): Long?
    fun isPaused(): Boolean
    fun setPaused(paused: Boolean)
    fun seekTo(ms: Long)
    fun seekBy(deltaMs: Long)
}
