package com.vidmd.mobile.vmde

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import com.vidmd.mobile.diag.DiagLog
import com.vidmd.mobile.diag.IoStats
import java.io.File
import java.io.IOException

/**
 * Hands a protected file to mpv as an ordinary seekable file descriptor — the Android analogue
 * of the desktop's `vidmd://` stream protocol (`player/vmde_stream.py`).
 *
 * [StorageManager.openProxyFileDescriptor] gives a real fd whose reads the kernel (AppFuse)
 * routes back into this process as `onRead(offset, size, buffer)`; each one decrypts straight
 * into the kernel's buffer via [VmdeSource]. mpv gets `vmde://<fd>` (read through the
 * vmde_stream.c plugin in ≤ 64 KiB pieces — see VmdeStreamPlugin), sees a plain seekable
 * stream of the original size, and every player feature (seek, frame-back-step, loop) works as
 * with the unencrypted file. Plaintext is never written anywhere — no temp file, no cache.
 *
 * Threading: all callbacks run on one dedicated [HandlerThread], never the main thread — mpv
 * reads the fd from its own demuxer thread, and if the main thread ever read it while the
 * callbacks were also bound to the main looper it would deadlock. Callbacks only do file I/O +
 * AES (no MPVLib calls), same rule as the desktop's stream callbacks.
 */
object VmdeProxyFd {

    private val handler: Handler by lazy {
        Handler(HandlerThread("vmde-proxy").apply { start() }.looper)
    }

    /**
     * Opens [file] (its key must already be in [VmdeSession.keyRing]) and returns a detached fd
     * that the caller hands to mpv as `vmde://<fd>` (see MpvUriResolver) — mpv then owns and closes it, which
     * fires `onRelease` and closes the [VmdeSource].
     */
    @Throws(IOException::class, VmdeException::class)
    fun open(context: Context, file: File): Int {
        val source = VmdeSession.openSource(file)
        try {
            val storage = context.getSystemService(StorageManager::class.java)
            val pfd = storage.openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY,
                Callback(source),
                handler,
            )
            val fd = pfd.detachFd()
            DiagLog.log(TAG) { "open fd=$fd plaintext size=${source.size} ext=${source.header.origExt}" }
            return fd
        } catch (e: Throwable) {
            source.close()
            throw e
        }
    }

    private class Callback(private val source: VmdeSource) : ProxyFileDescriptorCallback() {
        private val stats = IoStats()
        private val id = nextId++

        override fun onGetSize(): Long = source.size

        override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
            val t0 = System.nanoTime()
            val got = try {
                source.read(offset, size, data)
            } catch (e: IOException) {
                // After VmdeSession.lock() closed the source, or a real I/O failure.
                DiagLog.log(TAG) { "#$id read error at $offset+$size: ${e.message}" }
                throw ErrnoException("onRead", OsConstants.EIO)
            }
            if (DiagLog.enabled) {
                val ns = System.nanoTime() - t0
                if (ns > IoStats.SLOW_NS) {
                    DiagLog.log(
                        TAG,
                        "#$id SLOW read %.0f ms (file %.0f / aes %.0f) off=%d size=%d got=%d".format(
                            ns / 1e6, source.lastFileNs / 1e6, source.lastCryptNs / 1e6, offset, size, got,
                        ),
                    )
                }
                stats.record(offset, size, got, ns, source.lastFileNs, source.lastCryptNs)
                    ?.let { DiagLog.log(TAG, "#$id $it") }
            }
            return got
        }

        override fun onRelease() {
            DiagLog.log(TAG) { "#$id close: ${stats.totals()}" }
            source.close()
        }
    }

    private const val TAG = "VmdeIO"
    private var nextId = 1      // only touched on the proxy thread / open() caller — diagnostics only
}
