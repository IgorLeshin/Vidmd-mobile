package com.vidmd.mobile.diag

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Detects a frozen UI without adb: pings the main thread every [PING_MS]; if a ping hasn't run
 * for [STUCK_MS], dumps every Java thread's stack into [DiagLog] (and again every
 * [REDUMP_MS] while it stays stuck). The main thread's stack shows what it's blocked in — e.g.
 * a `MPVLib.command` waiting on mpv's core — and the `vmde-proxy` thread's shows whether a
 * read callback is in progress. Native mpv threads aren't visible to Java, but the Java side
 * of the picture is usually enough to tell who waits for whom.
 *
 * Only runs while [DiagLog] is enabled. Also installs an uncaught-exception hook so a crash's
 * stack lands in the same file before the default handler kills the process.
 */
object MainThreadWatchdog {
    private const val PING_MS = 500L
    private const val STUCK_MS = 2_000L
    private const val REDUMP_MS = 5_000L
    private const val MAX_FRAMES = 40

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var lastPong = SystemClock.uptimeMillis()
    @Volatile private var pingPending = false
    private var thread: Thread? = null
    private var crashHookInstalled = false

    @Synchronized
    fun start() {
        installCrashHook()
        if (thread?.isAlive == true) return
        lastPong = SystemClock.uptimeMillis()
        thread = Thread({ loop() }, "vidmd-watchdog").apply {
            isDaemon = true
            start()
        }
    }

    private fun loop() {
        var lastDump = 0L
        var stuckReported = false
        while (DiagLog.enabled) {
            if (!pingPending) {
                pingPending = true
                mainHandler.post {
                    lastPong = SystemClock.uptimeMillis()
                    pingPending = false
                }
            }
            try {
                Thread.sleep(PING_MS)
            } catch (_: InterruptedException) {
                return
            }
            val now = SystemClock.uptimeMillis()
            val stuckFor = now - lastPong
            if (stuckFor >= STUCK_MS) {
                if (!stuckReported || now - lastDump >= REDUMP_MS) {
                    DiagLog.log("watchdog", "MAIN THREAD STUCK for $stuckFor ms — thread dump follows")
                    dumpThreads()
                    lastDump = now
                    stuckReported = true
                }
            } else if (stuckReported) {
                DiagLog.log("watchdog", "main thread responsive again")
                stuckReported = false
            }
        }
        synchronized(this) { thread = null }
    }

    private fun dumpThreads() {
        val all = Thread.getAllStackTraces()
        // Main thread first, then the ones that matter for playback, then the rest.
        val order = all.keys.sortedBy {
            when {
                it === Looper.getMainLooper().thread -> 0
                it.name.startsWith("vmde") -> 1
                it.name.startsWith("DefaultDispatcher") -> 2
                else -> 3
            }
        }
        for (t in order) {
            val frames = all[t] ?: continue
            if (frames.isEmpty()) continue
            val sb = StringBuilder("thread \"${t.name}\" state=${t.state}")
            frames.take(MAX_FRAMES).forEach { sb.append("\n    at ").append(it) }
            if (frames.size > MAX_FRAMES) sb.append("\n    … ${frames.size - MAX_FRAMES} more")
            DiagLog.log("watchdog", sb.toString())
        }
    }

    private fun installCrashHook() {
        if (crashHookInstalled) return
        crashHookInstalled = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            DiagLog.log("crash", "uncaught in \"${t.name}\": ${e.stackTraceToString()}")
            // Give the writer thread a moment to flush before the process dies.
            try {
                Thread.sleep(300)
            } catch (_: InterruptedException) {
            }
            previous?.uncaughtException(t, e)
        }
    }
}
