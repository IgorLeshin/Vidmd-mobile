package com.vidmd.mobile.mpv

import android.content.Context
import android.os.ParcelFileDescriptor
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.vidmd.mobile.diag.DiagLog
import com.vidmd.mobile.diag.Redact
import `is`.xyz.mpv.MPVLib

/**
 * Trimmed port of mpv-android's BaseMPVView + the slice of MPVView's initOptions() this app
 * needs, self-written rather than copied — the upstream classes pull in SharedPreferences,
 * track/playlist/media-session management and other unrelated features (see Utils.kt) that
 * this MVP has no use for. Only MPVLib.kt is vendored verbatim (it's the piece the native
 * .so is hard-linked to). Owns the mpv lifecycle tied to this Surface: create/init on
 * [initialize], attach/detach on the surface callbacks, destroy on [shutdown].
 */
class VidmdMpvView(context: Context) : SurfaceView(context), SurfaceHolder.Callback {

    private var pendingFilePath: String? = null
    private var pendingFileOptions: String? = null
    private var surfaceReady = false

    // Diagnostics: mpv's own log lines → DiagLog (only while the diagnostic log is on).
    private val mpvLogObserver = object : MPVLib.LogObserver {
        override fun logMessage(prefix: String, level: Int, text: String) {
            DiagLog.log("mpv") { "[$prefix] ${Redact.paths(text.trimEnd())}" }
        }
    }
    private var mpvLogAttached = false

    fun initialize() {
        // Otherwise the display dims/locks mid-playback like it would for any idle screen —
        // Android has no idea a video is playing on this Surface. Android propagates this
        // flag up to the window automatically while the view stays attached & visible, so it
        // stops applying once PlayerScreen is left and this view is disposed.
        keepScreenOn = true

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
        MPVLib.setOptionString("idle", "once")
        MPVLib.setOptionString("save-position-on-quit", "no")

        // DOUBLE, not INT64 (whole seconds): reopening a protected file after the app was
        // backgrounded resumes at this cached position, and a review tool should land back on
        // the same frame, not up to a second earlier.
        MPVLib.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("duration/full", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)

        if (DiagLog.enabled) {
            // Is mpv treating the stream as network (cache + buffering pauses)? What is the
            // file like? Logged by MpvJniBackend's observer callbacks.
            for ((name, format) in DIAG_PROPERTIES) MPVLib.observeProperty(name, format)
            MPVLib.addLogObserver(mpvLogObserver)
            mpvLogAttached = true
        }

        holder.addCallback(this)
    }

    /**
     * Loads immediately if the surface already exists, otherwise stashes for surfaceCreated.
     * [options] is mpv's per-file option list for loadfile (e.g. `start=12.5`), or null.
     */
    fun playFile(path: String, options: String? = null) {
        if (surfaceReady) {
            loadNow(path, options)
        } else {
            discardPending()
            pendingFilePath = path
            pendingFileOptions = options
        }
    }

    fun shutdown() {
        holder.removeCallback(this)
        if (mpvLogAttached) {
            MPVLib.removeLogObserver(mpvLogObserver)
            mpvLogAttached = false
        }
        discardPending()
        MPVLib.destroy()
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
        MpvUriResolver.ownedFd(path)?.let { fd ->
            try {
                ParcelFileDescriptor.adoptFd(fd).close()
            } catch (_: Exception) {
            }
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        MPVLib.attachSurface(holder.surface)
        MPVLib.setOptionString("force-window", "yes")
        surfaceReady = true
        val path = pendingFilePath
        if (path != null) {
            loadNow(path, pendingFileOptions)
            pendingFilePath = null
            pendingFileOptions = null
        } else {
            // Re-attaching to an already-loaded file (e.g. after screen lock/unlock destroyed
            // and recreated the Surface) — surfaceDestroyed() forced vo="null" to disable
            // rendering safely, so it must be restored here or playback continues decoding with
            // no video output (black screen, but otherwise "alive": audio keeps playing, the
            // position poll keeps advancing).
            MPVLib.setPropertyString("vo", "gpu")
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        MPVLib.setPropertyString("android-surface-size", "${width}x$height")
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
        MPVLib.setPropertyString("vo", "null")
        MPVLib.setOptionString("force-window", "no")
        MPVLib.detachSurface()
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
