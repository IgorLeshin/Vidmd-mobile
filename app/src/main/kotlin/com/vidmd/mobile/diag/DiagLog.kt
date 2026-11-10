package com.vidmd.mobile.diag

import android.content.Context
import android.os.Build
import android.os.Environment
import android.util.Log
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Opt-in diagnostic log (Settings → "Диагностический лог") — the mobile counterpart of the
 * desktop's `player/debug_log.py`, written to a plain text file the user can copy off the phone
 * without adb: `Download/Vidmd/vidmd_diag_<timestamp>.log`.
 *
 * Contents are timings, counters, mpv's own log lines and thread dumps — never video data,
 * PINs, keys or file names (every line goes through [Redact.paths] on the writer thread, as a
 * safety net for paths in mpv's messages and exception texts). Callers on hot / foreign
 * threads (mpv's event thread, the proxy-fd thread) only enqueue a string; one daemon thread
 * does the redaction, the disk writes and a flush after every batch, so the file is complete
 * even if the app is killed while frozen.
 */
object DiagLog {
    private const val TAG = "VidmdDiag"

    @Volatile
    var enabled: Boolean = false
        private set

    @Volatile
    var currentFile: File? = null
        private set

    private val queue = LinkedBlockingQueue<String>()
    private var writerThread: Thread? = null
    private val startNs = System.nanoTime()

    val directory: File
        get() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Vidmd")

    /** Turns logging on (new file each time) or off. Safe to call repeatedly. */
    @Synchronized
    fun setEnabled(context: Context, on: Boolean) {
        if (on == enabled) return
        if (!on) {
            log("diag", "logging stopped")
            enabled = false
            return
        }
        val dir = directory
        dir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        currentFile = File(dir, "vidmd_diag_$stamp.log")
        enabled = true
        ensureWriter()
        val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
        log(
            "diag",
            "logging started: app ${pkg.versionName} (${pkg.longVersionCode}), " +
                "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), " +
                "ABIs ${Build.SUPPORTED_ABIS.joinToString()}, cores ${Runtime.getRuntime().availableProcessors()}, " +
                "max heap ${Runtime.getRuntime().maxMemory() / (1024 * 1024)} MiB",
        )
    }

    fun log(tag: String, message: String) {
        if (!enabled) return
        val ms = (System.nanoTime() - startNs) / 1_000_000
        val line = "%d.%03d [%s] %s: %s".format(Locale.US, ms / 1000, ms % 1000, Thread.currentThread().name, tag, message)
        queue.offer(line)
    }

    /** Lazily built message — skipped entirely (no string building) while logging is off. */
    inline fun log(tag: String, message: () -> String) {
        if (enabled) log(tag, message())
    }

    @Synchronized
    private fun ensureWriter() {
        if (writerThread?.isAlive == true) return
        writerThread = Thread({ writeLoop() }, "vidmd-diag-writer").apply {
            isDaemon = true
            start()
        }
    }

    private fun writeLoop() {
        var out: BufferedWriter? = null
        var outFile: File? = null
        while (true) {
            val first = try {
                queue.poll(1, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                return
            } ?: continue
            val raw = ArrayList<String>()
            raw.add(first)
            queue.drainTo(raw)
            val batch = raw.map(Redact::paths)
            try {
                val target = currentFile ?: continue
                if (target != outFile) {
                    out?.close()
                    out = BufferedWriter(OutputStreamWriter(FileOutputStream(target, true), Charsets.UTF_8))
                    outFile = target
                }
                for (line in batch) {
                    out!!.write(line)
                    out.newLine()
                }
                out!!.flush()
            } catch (e: Exception) {
                Log.w(TAG, "cannot write diag log: $e")
            }
            for (line in batch) Log.i(TAG, line)
        }
    }
}
