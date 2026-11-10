package com.vidmd.mobile.mpv

import android.content.Context
import android.util.Log
import com.vidmd.mobile.vmde.VmdeFormat
import com.vidmd.mobile.vmde.VmdeProxyFd
import java.io.File

/**
 * Maps a filesystem path to what mpv should `loadfile` — the desktop's `vmde_stream.mpv_path()`.
 * Plain files pass through; protected (`.vmde` magic, any extension) files get a fresh proxy
 * descriptor each call (an fd is single-use: mpv closes it when the file is unloaded), as
 * `vmde://<fd>` when the [VmdeStreamPlugin] is installed, else `fdclose://<fd>`. Returns `null`
 * when the file can't be opened — e.g. no PIN unlocks it, which PlayerViewModel normally rules
 * out before ever calling loadFile.
 */
class MpvUriResolver(private val context: Context) {

    private val usePlugin = VmdeStreamPlugin.path(context) != null

    fun resolve(path: String): String? {
        val file = File(path)
        if (!VmdeFormat.isVmde(file)) return path
        return try {
            val fd = VmdeProxyFd.open(context, file)
            if (usePlugin) {
                VmdeStreamPlugin.allowFd(fd)
                VMDE_PREFIX + fd
            } else {
                FD_CLOSE_PREFIX + fd
            }
        } catch (e: Exception) {
            // No file name (protected files' names stay out of logs), never key material.
            Log.w(TAG, "cannot open protected file: ${e.javaClass.simpleName}")
            null
        }
    }

    companion object {
        const val FD_CLOSE_PREFIX = "fdclose://"
        const val VMDE_PREFIX = "vmde://"
        private const val TAG = "MpvUriResolver"

        /** The proxy fd a resolved URI owns, or null for a plain path. */
        fun ownedFd(uri: String): Int? = when {
            uri.startsWith(VMDE_PREFIX) -> uri.removePrefix(VMDE_PREFIX).toIntOrNull()
            uri.startsWith(FD_CLOSE_PREFIX) -> uri.removePrefix(FD_CLOSE_PREFIX).toIntOrNull()
            else -> null
        }
    }
}
