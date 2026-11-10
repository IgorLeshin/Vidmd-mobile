package com.vidmd.mobile.mpv

import android.content.Context
import android.util.Log
import java.io.File

/**
 * The `vmde://<fd>` mpv C plugin (`libvmdestream.so`, built from src/main/cpp/vmde_stream.c).
 *
 * It forwards mpv's reads to the proxy descriptor in pieces of at most 64 KiB. Without it mpv
 * gets `fdclose://<fd>`, which FFmpeg can't classify as a local file — it then reads ~16 MiB
 * after every jump between the audio and video regions of an MP4 (see the C file's header).
 *
 * The plugin only opens descriptors registered with [allowFd] (once each) — see the C file. The
 * app loads the same .so itself for that; mpv's dlopen() of [path] then gets the same instance.
 */
object VmdeStreamPlugin {
    const val LIB_NAME = "libvmdestream.so"
    private const val TAG = "VmdeStreamPlugin"

    /** The .so loaded into the app too (needed for [allowFd]); false → use the fdclose:// fallback. */
    private val loaded: Boolean by lazy {
        try {
            System.loadLibrary("vmdestream")
            true
        } catch (e: UnsatisfiedLinkError) {
            Log.w(TAG, "plugin not loadable, protected files fall back to fdclose://: $e")
            false
        }
    }

    /** Absolute path of the extracted plugin, or null when it can't be used (fallback: fdclose://). */
    fun path(context: Context): String? =
        File(context.applicationInfo.nativeLibraryDir, LIB_NAME).takeIf { it.isFile && loaded }?.absolutePath

    /** Lets the plugin open `vmde://[fd]` once. Call right before handing that URL to mpv. */
    fun allowFd(fd: Int) = nativeAllowFd(fd)

    /** [fd] is being closed without mpv having opened it — take it off the list. */
    fun forgetFd(fd: Int) {
        if (loaded) nativeForgetFd(fd)
    }

    @JvmStatic private external fun nativeAllowFd(fd: Int)

    @JvmStatic private external fun nativeForgetFd(fd: Int)
}
