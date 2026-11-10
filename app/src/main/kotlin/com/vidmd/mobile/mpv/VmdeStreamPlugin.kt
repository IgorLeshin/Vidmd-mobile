package com.vidmd.mobile.mpv

import android.content.Context
import java.io.File

/**
 * The `vmde://<fd>` mpv C plugin (`libvmdestream.so`, built from src/main/cpp/vmde_stream.c).
 *
 * It forwards mpv's reads to the proxy descriptor in pieces of at most 64 KiB. Without it mpv
 * gets `fdclose://<fd>`, which FFmpeg can't classify as a local file — it then reads ~16 MiB
 * after every jump between the audio and video regions of an MP4 (see the C file's header).
 */
object VmdeStreamPlugin {
    const val LIB_NAME = "libvmdestream.so"

    /** Absolute path of the extracted plugin, or null when it isn't there (fallback: fdclose://). */
    fun path(context: Context): String? =
        File(context.applicationInfo.nativeLibraryDir, LIB_NAME).takeIf { it.isFile }?.absolutePath
}
