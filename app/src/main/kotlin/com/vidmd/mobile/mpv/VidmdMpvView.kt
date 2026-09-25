package com.vidmd.mobile.mpv

import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView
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
    private var surfaceReady = false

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

        MPVLib.init()

        MPVLib.setOptionString("force-window", "no")
        MPVLib.setOptionString("idle", "once")
        MPVLib.setOptionString("save-position-on-quit", "no")

        MPVLib.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_INT64)
        MPVLib.observeProperty("duration/full", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
        MPVLib.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)

        holder.addCallback(this)
    }

    /** Loads immediately if the surface already exists, otherwise stashes for surfaceCreated. */
    fun playFile(path: String) {
        if (surfaceReady) {
            MPVLib.command(arrayOf("loadfile", path))
        } else {
            pendingFilePath = path
        }
    }

    fun shutdown() {
        holder.removeCallback(this)
        MPVLib.destroy()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        MPVLib.attachSurface(holder.surface)
        MPVLib.setOptionString("force-window", "yes")
        surfaceReady = true
        val path = pendingFilePath
        if (path != null) {
            MPVLib.command(arrayOf("loadfile", path))
            pendingFilePath = null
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
}
