package com.vidmd.mobile.mpv

import android.content.Context
import android.os.ParcelFileDescriptor
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.vidmd.mobile.diag.DiagLog
import com.vidmd.mobile.vmde.VmdeSession
import `is`.xyz.mpv.MPVLib

/**
 * Trimmed port of mpv-android's BaseMPVView + the slice of MPVView's initOptions() this app
 * needs, self-written rather than copied — the upstream classes pull in SharedPreferences,
 * track/playlist/media-session management and other unrelated features (see Utils.kt) that
 * this MVP has no use for. Only MPVLib.kt is vendored verbatim (it's the piece the native
 * .so is hard-linked to). Owns the mpv lifecycle tied to this Surface: create/init on
 * [initialize], attach/detach on the surface callbacks, destroy on [shutdown] — all through
 * [MpvGate], since MPVLib is one process-wide instance that outlives no view.
 */
class VidmdMpvView(context: Context) : SurfaceView(context), SurfaceHolder.Callback {

    private var pendingFilePath: String? = null
    private var pendingFileOptions: String? = null
    private var surfaceReady = false

    // Diagnostics: mpv's own log lines → DiagLog (only while the diagnostic log is on). DiagLog
    // strips file paths from every line before writing it (mpv names the opened file).
    private val mpvLogObserver = object : MPVLib.LogObserver {
        override fun logMessage(prefix: String, level: Int, text: String) {
            DiagLog.log("mpv") { "[$prefix] ${text.trimEnd()}" }
        }
    }
    private var mpvLogAttached = false

    /**
     * Creates and configures the mpv instance and makes this view its owner (a previous view
     * still holding mpv is torn down first — see [MpvGate]).
     */
    fun initialize() {
        // Otherwise the display dims/locks mid-playback like it would for any idle screen —
        // Android has no idea a video is playing on this Surface. Android propagates this
        // flag up to the window automatically while the view stays attached & visible, so it
        // stops applying once PlayerScreen is left and this view is disposed.
        keepScreenOn = true
        MpvGate.claim(this) { create() }
        holder.addCallback(this)
    }

    private fun create() {
        MPVLib.create(context.applicationContext)

        MPVLib.setOptionString("config", "no")
        MPVLib.setOptionString("gpu-context", "android")
        MPVLib.setOptionString("opengl-es", "yes")
        MPVLib.setOptionString("vo", "gpu")
        // mpv's own manual: frame-back-step "can be very slow, sometimes it does not work at
        // all, especially with ... hardware decoding enabled." Confirmed on-device: with
        // hwdec on, backward stepping froze badly. This app's core use case is frame-accurate
        // review, so software decode (reliable stepping) wins over hwdec (smoother normal
        // playback, weaker on backward steps) — revisit with a runtime hwdec toggle if forward
        // playback turns out too slow on weaker devices.
        MPVLib.setOptionString("hwdec", "no")
        MPVLib.setOptionString("ao", "audiotrack,opensles")
        MPVLib.setOptionString("input-default-bindings", "yes")
        // The vmde:// stream for protected files (see VmdeStreamPlugin / vmde_stream.c). mpv
        // waits for scripts to initialize before loading anything, so the protocol is
        // registered by the time the first loadfile runs.
        VmdeStreamPlugin.path(context)?.let { MPVLib.setOptionString("scripts", it) }

        MPVLib.init()

        MPVLib.setOptionString("force-window", "no")
        // idle=yes: mpv stays alive with no file loaded — after `stop` (a protected file is
        // unloaded when the app is backgrounded and reloaded after the PIN) or a failed load.
        // mpv-android's idle=once would make the core quit once the first file is done.
        MPVLib.setOptionString("idle", "yes")
        // At the end of the file (loop off) stay paused on the last frame instead of unloading
        // it: a review tool should still allow stepping back, seeking and replaying from there.
        MPVLib.setOptionString("keep-open", "yes")
        MPVLib.setOptionString("save-position-on-quit", "no")

        // DOUBLE, not INT64 (whole seconds): coming back from Settings and reopening a protected
        // file after the app was backgrounded resume at this cached position, and a review tool
        // should land back on the same frame, not up to a second earlier.
        MPVLib.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("duration/full", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
        // Displayed aspect + rotation of the video: bound zoom/pan (see ZoomPanMath.VideoFit).
        MPVLib.observeProperty("video-params/aspect", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("video-params/rotate", MPVLib.MpvFormat.MPV_FORMAT_INT64)

        if (DiagLog.enabled) {
            // Is mpv treating the stream as network (cache + buffering pauses)? What is the
            // file like? Logged by MpvJniBackend's observer callbacks.
            for ((name, format) in DIAG_PROPERTIES) MPVLib.observeProperty(name, format)
            MPVLib.addLogObserver(mpvLogObserver)
            mpvLogAttached = true
        }
    }

    /** Runs [block] (an MPVLib call) only while this view owns mpv; null otherwise. */
    fun <T> ifAlive(block: () -> T): T? = MpvGate.ifOwner(this, block)

    /**
     * Loads immediately if the surface already exists, otherwise stashes for surfaceCreated.
     * [options] is mpv's per-file option list for loadfile (e.g. `start=12.5`), or null.
     */
    fun playFile(path: String, options: String? = null) {
        val handled = ifAlive {
            if (surfaceReady) {
                loadNow(path, options)
            } else {
                discardPending()
                pendingFilePath = path
                pendingFileOptions = options
            }
        }
        // Released, or replaced by a newer view: mpv will never see this path.
        if (handled == null) closeOwnedFd(path)
    }

    /** Destroys mpv if this view still owns it. Call once, when the view is disposed. */
    fun shutdown() {
        holder.removeCallback(this)
        MpvGate.release(this)
    }

    /** Called by [MpvGate] under its write lock: from [shutdown], or when a newer view claims mpv. */
    internal fun teardown() {
        holder.removeCallback(this)
        surfaceReady = false
        if (mpvLogAttached) {
            MPVLib.removeLogObserver(mpvLogObserver)
            mpvLogAttached = false
        }
        discardPending()
        MPVLib.destroy()
        // mpv has closed every stream it had open. A protected source still registered belongs
        // to a proxy descriptor mpv never opened (a loadfile that didn't get that far) — nothing
        // can read it anymore, so wipe its key now instead of at the next session lock.
        VmdeSession.closeAllSources()
    }

    private fun loadNow(path: String, options: String?) {
        // mpv >= 0.38 syntax: loadfile <url> <flags> <index> <options> (index -1 = unused).
        val cmd = if (options == null) arrayOf("loadfile", path) else arrayOf("loadfile", path, "replace", "-1", options)
        MPVLib.command(cmd)
    }

    /**
     * Drops a stashed path that will never reach mpv. A protected file's `vmde://N` / `fdclose://N`
     * was meant to be closed by mpv — since mpv never sees it, close it here or the proxy
     * descriptor (and its decryption key) would stay alive until the process dies.
     */
    private fun discardPending() {
        val path = pendingFilePath ?: return
        pendingFilePath = null
        pendingFileOptions = null
        closeOwnedFd(path)
    }

    private fun closeOwnedFd(uri: String) {
        MpvUriResolver.ownedFd(uri)?.let { fd ->
            if (uri.startsWith(MpvUriResolver.VMDE_PREFIX)) VmdeStreamPlugin.forgetFd(fd)
            try {
                ParcelFileDescriptor.adoptFd(fd).close()
            } catch (_: Exception) {
            }
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        ifAlive {
            MPVLib.attachSurface(holder.surface)
            MPVLib.setOptionString("force-window", "yes")
            // surfaceDestroyed() forced vo="null" to disable rendering safely; restore it on every
            // (re)attach — with or without a stashed file to load — or after a screen lock/unlock
            // playback would continue decoding with no video output (black screen, while audio
            // and the position poll stay "alive"). On the first attach this re-sets the default.
            MPVLib.setPropertyString("vo", "gpu")
            surfaceReady = true
            val path = pendingFilePath
            if (path != null) {
                val options = pendingFileOptions
                pendingFilePath = null
                pendingFileOptions = null
                loadNow(path, options)
            }
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        ifAlive { MPVLib.setPropertyString("android-surface-size", "${width}x$height") }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
        ifAlive {
            MPVLib.setPropertyString("vo", "null")
            MPVLib.setOptionString("force-window", "no")
            MPVLib.detachSurface()
        }
    }

    private companion object {
        val DIAG_PROPERTIES = listOf(
            "demuxer-via-network" to MPVLib.MpvFormat.MPV_FORMAT_FLAG,
            "paused-for-cache" to MPVLib.MpvFormat.MPV_FORMAT_FLAG,
            "cache-buffering-state" to MPVLib.MpvFormat.MPV_FORMAT_INT64,
            "demuxer-cache-duration" to MPVLib.MpvFormat.MPV_FORMAT_DOUBLE,
            "demuxer-cache-idle" to MPVLib.MpvFormat.MPV_FORMAT_FLAG,
            "seeking" to MPVLib.MpvFormat.MPV_FORMAT_FLAG,
            "file-format" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
            "video-codec" to MPVLib.MpvFormat.MPV_FORMAT_STRING,
            "width" to MPVLib.MpvFormat.MPV_FORMAT_INT64,
            "height" to MPVLib.MpvFormat.MPV_FORMAT_INT64,
            "container-fps" to MPVLib.MpvFormat.MPV_FORMAT_DOUBLE,
            "video-bitrate" to MPVLib.MpvFormat.MPV_FORMAT_DOUBLE,
            "file-size" to MPVLib.MpvFormat.MPV_FORMAT_INT64,
            "frame-drop-count" to MPVLib.MpvFormat.MPV_FORMAT_INT64,
            "decoder-frame-drop-count" to MPVLib.MpvFormat.MPV_FORMAT_INT64,
        )
    }
}
