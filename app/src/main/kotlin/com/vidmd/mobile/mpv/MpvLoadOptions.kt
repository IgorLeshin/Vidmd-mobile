package com.vidmd.mobile.mpv

/** Per-file option list for `loadfile` (mpv's comma-separated `key=value` form). */
object MpvLoadOptions {
    /**
     * `start=<seconds>` to open at [startMs] (resume after the app was backgrounded), or null
     * when there is nothing to pass. Double.toString() is locale-independent ("12.5", never "12,5").
     */
    fun forStart(startMs: Long?): String? = startMs?.let { "start=${it / 1000.0}" }
}
