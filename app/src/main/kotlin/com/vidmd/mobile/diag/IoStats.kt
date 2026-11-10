package com.vidmd.mobile.diag

import java.util.Locale

/**
 * Per-stream read statistics for a protected file's proxy descriptor — the desktop's `_Stats`
 * in `vmde_stream.py`, plus a once-per-interval summary. Pure (no Android), clock injected, so
 * it's unit-tested; [com.vidmd.mobile.vmde.VmdeProxyFd] feeds it from the proxy-fd thread
 * (single-threaded, no locking needed).
 *
 * The summary answers "where does the time go": `busy` = share of wall time spent inside our
 * callback (file read + AES). Low busy + low throughput ⇒ the cost is outside our code (FUSE
 * round-trips, mpv waiting/buffering); high busy ⇒ our read path is the bottleneck.
 */
class IoStats(
    private val intervalNs: Long = 1_000_000_000L,
    private val clock: () -> Long = System::nanoTime,
) {
    // totals for the stream's lifetime
    var reads = 0L; private set
    var bytes = 0L; private set
    var randomReads = 0L; private set     // offset != end of the previous read (a seek)
    var slowReads = 0L; private set
    var maxReadNs = 0L; private set
    private var totalNs = 0L
    private var fileNsTotal = 0L
    private var cryptNsTotal = 0L

    // current interval
    private var winStart = clock()
    private var winReads = 0
    private var winBytes = 0L
    private var winRandom = 0
    private var winNs = 0L
    private var winFileNs = 0L
    private var winCryptNs = 0L
    private var winMaxNs = 0L
    private var winMinSize = Int.MAX_VALUE
    private var winMaxSize = 0

    private var nextSequential = -1L

    /**
     * Records one callback. Returns a summary line when an interval has elapsed (the caller
     * logs it), else null.
     */
    fun record(offset: Long, requested: Int, got: Int, totalNs: Long, fileNs: Long, cryptNs: Long): String? {
        reads++
        bytes += got
        this.totalNs += totalNs
        fileNsTotal += fileNs
        cryptNsTotal += cryptNs
        if (totalNs > maxReadNs) maxReadNs = totalNs
        if (totalNs > SLOW_NS) slowReads++
        val random = nextSequential >= 0 && offset != nextSequential
        if (random) {
            randomReads++
            winRandom++
        }
        nextSequential = offset + got

        winReads++
        winBytes += got
        winNs += totalNs
        winFileNs += fileNs
        winCryptNs += cryptNs
        if (totalNs > winMaxNs) winMaxNs = totalNs
        if (requested < winMinSize) winMinSize = requested
        if (requested > winMaxSize) winMaxSize = requested

        val now = clock()
        val elapsed = now - winStart
        if (elapsed < intervalNs) return null
        val line = String.format(
            Locale.US,
            "%.1fs: %d reads (%d seeks), %.2f MB, %.1f MB/s, size %d..%d KiB, " +
                "cb avg %.2f ms max %.1f ms (file %.0f%% / aes %.0f%%), busy %.0f%%",
            elapsed / 1e9, winReads, winRandom, winBytes / 1e6, winBytes / 1e6 / (elapsed / 1e9),
            winMinSize / 1024, winMaxSize / 1024,
            winNs / 1e6 / winReads, winMaxNs / 1e6,
            pct(winFileNs, winNs), pct(winCryptNs, winNs), pct(winNs, elapsed),
        )
        winStart = now
        winReads = 0; winBytes = 0; winRandom = 0; winNs = 0; winFileNs = 0; winCryptNs = 0
        winMaxNs = 0; winMinSize = Int.MAX_VALUE; winMaxSize = 0
        return line
    }

    /** Lifetime summary, logged when the stream closes (desktop's `vmde close` line). */
    fun totals(): String = String.format(
        Locale.US,
        "%d reads, %.1f MB, %d seeks, cb time %.2f s (file %.2f s, aes %.2f s), max cb %.1f ms, slow (>%d ms) %d",
        reads, bytes / 1e6, randomReads, totalNs / 1e9, fileNsTotal / 1e9, cryptNsTotal / 1e9,
        maxReadNs / 1e6, SLOW_NS / 1_000_000, slowReads,
    )

    private fun pct(part: Long, whole: Long) = if (whole > 0) part * 100.0 / whole else 0.0

    companion object {
        /** A callback slower than this is logged on its own (desktop: `_SLOW_MS`). */
        const val SLOW_NS = 50_000_000L
    }
}
