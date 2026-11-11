package com.vidmd.mobile.mpv

import com.vidmd.mobile.diag.DiagLog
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
 *
 * Every MPVLib call goes through [VidmdMpvView.ifAlive]: once the view is released (or a newer
 * view took over mpv) calls are dropped instead of reaching a destroyed instance — e.g. a
 * delayed tap or a frame-step finishing on a background dispatcher after leaving the screen.
 */
class MpvJniBackend(
    private val view: VidmdMpvView,
    private val uriResolver: MpvUriResolver = MpvUriResolver(view.context.applicationContext),
) : MpvBackend, MPVLib.EventObserver {

    @Volatile private var positionMs: Long? = null
    @Volatile private var durationMs: Long? = null
    @Volatile private var paused: Boolean = true
    @Volatile private var released = false
    @Volatile private var aspect: Double? = null
    @Volatile private var rotate: Long = 0

    // Diagnostics: throttles the chatty demuxer-cache-duration property.
    @Volatile private var lastCacheLogMs = 0L

    init {
        MPVLib.addObserver(this)
    }

    override fun loadFile(path: String, startMs: Long?) {
        if (released) return
        // Resolved here, at load time (not stored): a protected file's proxy descriptor is
        // single-use, so every (re)load needs a fresh one.
        val uri = uriResolver.resolve(path) ?: return
        val protected = MpvUriResolver.ownedFd(uri) != null
        val options = MpvLoadOptions.forStart(startMs)
        DiagLog.log(TAG) {
            "loadfile protected=$protected scheme=${uri.substringBefore("://", "path")} size=${java.io.File(path).length()} start=$startMs options=$options"
        }
        view.playFile(uri, options)
    }

    override fun command(vararg args: String) {
        timed("command ${args.joinToString(" ")}", alwaysLog = true) { view.ifAlive { MPVLib.command(arrayOf(*args)) } }
    }

    override fun setPropertyDouble(name: String, value: Double) {
        // Pinch/pan fire these many times per second — only log when one is slow.
        timed("set $name=$value", alwaysLog = false) { view.ifAlive { MPVLib.setPropertyDouble(name, value) } }
    }

    override fun setPropertyString(name: String, value: String) {
        timed("set $name=$value", alwaysLog = true) { view.ifAlive { MPVLib.setPropertyString(name, value) } }
    }

    /**
     * Diagnostics: how long the calling thread (often main) was blocked inside MPVLib — a
     * mpv_command waits for mpv's core, so a long time here is a UI freeze in the making.
     */
    private inline fun timed(what: String, alwaysLog: Boolean, block: () -> Unit) {
        if (!DiagLog.enabled) {
            block()
            return
        }
        val t0 = System.nanoTime()
        block()
        val ms = (System.nanoTime() - t0) / 1_000_000
        if (ms >= BLOCKED_MS) {
            DiagLog.log(TAG, "BLOCKED $ms ms in $what")
        } else if (alwaysLog) {
            DiagLog.log(TAG, "$what ($ms ms)")
        }
    }

    override fun observePositionMs(): Long? = positionMs

    override fun observeDurationMs(): Long? = durationMs

    override fun isPaused(): Boolean = paused

    override fun videoAspect(): Double? {
        val a = aspect ?: return null
        // mpv's VO applies the rotation, and zoom/pan act on the rotated picture.
        return if (rotate % 180 == 90L) 1.0 / a else a
    }

    override fun setPaused(paused: Boolean) {
        this.paused = paused
        view.ifAlive { MPVLib.setPropertyBoolean("pause", paused) }
    }

    override fun seekTo(ms: Long) {
        // "exact" over the faster keyframe-snapping default: this app's whole point is
        // frame-accurate review, so a scrub landing exactly where the user let go matters more
        // than shaving a few hundred ms off a seek that only fires once per drag release.
        command("seek", (ms / 1000.0).toString(), "absolute+exact")
    }

    override fun seekBy(deltaMs: Long) {
        // "relative", not "current cached position ± delta": mpv tracks its own authoritative
        // position, so repeated quick jumps (e.g. tapping ±3s a few times in a row, faster than
        // the ~200ms position-poll tick) can't drift from staleness in our cached positionMs.
        command("seek", (deltaMs / 1000.0).toString(), "relative+exact")
    }

    /** Call once this backend is no longer in use (e.g. leaving PlayerScreen). */
    fun release() {
        released = true
        MPVLib.removeObserver(this)
    }

    // MPVLib.EventObserver — called on mpv's event thread; only cache values, never call back
    // into MPVLib or touch the UI from here.
    // Diagnostics only enqueue a string (DiagLog never blocks), so they're fine here too.
    override fun eventProperty(property: String) {
        if (property == "video-params/aspect") aspect = null
        DiagLog.log(TAG) { "prop $property = (unavailable)" }
    }

    override fun eventProperty(property: String, value: Long) {
        if (property == "video-params/rotate") rotate = value
        DiagLog.log(TAG) { "prop $property = $value" }
    }

    override fun eventProperty(property: String, value: Boolean) {
        if (property == "pause") paused = value
        DiagLog.log(TAG) { "prop $property = $value" }
    }

    override fun eventProperty(property: String, value: String) {
        DiagLog.log(TAG) { "prop $property = $value" }
    }

    override fun eventProperty(property: String, value: Double) {
        when (property) {
            "time-pos" -> positionMs = (value * 1000).toLong()
            "video-params/aspect" -> {
                aspect = value.takeIf { it > 0.0 }
                DiagLog.log(TAG) { "prop $property = $value" }
            }
            "duration/full" -> {
                durationMs = (value * 1000).toLong()
                DiagLog.log(TAG) { "prop $property = $value" }
            }
            "demuxer-cache-duration" -> if (DiagLog.enabled) {
                val now = System.currentTimeMillis()
                if (now - lastCacheLogMs >= 1000) {
                    lastCacheLogMs = now
                    DiagLog.log(TAG, "prop $property = %.1f".format(java.util.Locale.US, value))
                }
            }
            else -> DiagLog.log(TAG) { "prop $property = $value" }
        }
    }

    override fun event(eventId: Int) {
        DiagLog.log(TAG) { "event ${eventName(eventId)}" }
    }

    private fun eventName(id: Int): String = when (id) {
        MPVLib.MpvEvent.MPV_EVENT_START_FILE -> "start-file"
        MPVLib.MpvEvent.MPV_EVENT_FILE_LOADED -> "file-loaded"
        MPVLib.MpvEvent.MPV_EVENT_END_FILE -> "end-file"
        MPVLib.MpvEvent.MPV_EVENT_SEEK -> "seek"
        MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> "playback-restart"
        MPVLib.MpvEvent.MPV_EVENT_IDLE -> "idle"
        MPVLib.MpvEvent.MPV_EVENT_SHUTDOWN -> "shutdown"
        else -> "#$id"
    }

    private companion object {
        const val TAG = "mpvcmd"
        const val BLOCKED_MS = 100L
    }
}
