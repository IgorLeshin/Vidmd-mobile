package com.vidmd.mobile.player

/** Port of the desktop's _fmt_ms(): "MM:SS", or "H:MM:SS" once past an hour (no leading zero on H). */
fun fmtMs(ms: Long): String {
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}
