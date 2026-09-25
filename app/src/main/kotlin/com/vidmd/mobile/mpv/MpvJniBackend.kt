package com.vidmd.mobile.mpv

import `is`.xyz.mpv.MPVLib

/**
 * Real MpvBackend, wired to the vendored MPVLib plus a [VidmdMpvView] for the Surface
 * lifecycle (loadFile() goes through the view so it can stash the path until the surface is
 * ready — see VidmdMpvView.playFile()).
 *
 * position/duration/pause are cached from MPVLib's property-change events (delivered on mpv's
 * own event thread) instead of read with blocking getProperty* calls here — the same reasoning
 * as the desktop's "never call mpv_get_property from the Qt main thread" rule (see the desktop
 * CLAUDE.md's Critical threading constraint): a blocking get during a backward seek can race
 * mpv's render thread and deadlock. command()/setPropertyDouble()/setPaused() are still direct
 * calls, matching how mpv-android itself calls them straight from the UI thread.
 */
class MpvJniBackend(private val view: VidmdMpvView) : MpvBackend, MPVLib.EventObserver {

    @Volatile private var positionMs: Long? = null
    @Volatile private var durationMs: Long? = null
    @Volatile private var paused: Boolean = true

    init {
        MPVLib.addObserver(this)
    }

    override fun loadFile(path: String) {
        view.playFile(path)
    }

    override fun command(vararg args: String) {
        MPVLib.command(arrayOf(*args))
    }

    override fun setPropertyDouble(name: String, value: Double) {
        MPVLib.setPropertyDouble(name, value)
    }

    override fun setPropertyString(name: String, value: String) {
        MPVLib.setPropertyString(name, value)
    }

    override fun observePositionMs(): Long? = positionMs

    override fun observeDurationMs(): Long? = durationMs

    override fun isPaused(): Boolean = paused

    override fun setPaused(paused: Boolean) {
        this.paused = paused
        MPVLib.setPropertyBoolean("pause", paused)
    }

    override fun seekTo(ms: Long) {
        // "exact" over the faster keyframe-snapping default: this app's whole point is
        // frame-accurate review, so a scrub landing exactly where the user let go matters more
        // than shaving a few hundred ms off a seek that only fires once per drag release.
        MPVLib.command(arrayOf("seek", (ms / 1000.0).toString(), "absolute+exact"))
    }

    override fun seekBy(deltaMs: Long) {
        // "relative", not "current cached position ± delta": mpv tracks its own authoritative
        // position, so repeated quick jumps (e.g. tapping ±3s a few times in a row, faster than
        // the ~200ms position-poll tick) can't drift from staleness in our cached positionMs.
        MPVLib.command(arrayOf("seek", (deltaMs / 1000.0).toString(), "relative+exact"))
    }

    /** Call once this backend is no longer in use (e.g. leaving PlayerScreen). */
    fun release() {
        MPVLib.removeObserver(this)
    }

    // MPVLib.EventObserver — called on mpv's event thread; only cache values, never call back
    // into MPVLib or touch the UI from here.
    override fun eventProperty(property: String) {}

    override fun eventProperty(property: String, value: Long) {
        if (property == "time-pos") positionMs = value * 1000
    }

    override fun eventProperty(property: String, value: Boolean) {
        if (property == "pause") paused = value
    }

    override fun eventProperty(property: String, value: String) {}

    override fun eventProperty(property: String, value: Double) {
        if (property == "duration/full") durationMs = (value * 1000).toLong()
    }

    override fun event(eventId: Int) {}
}
