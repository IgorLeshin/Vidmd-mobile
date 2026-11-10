package com.vidmd.mobile.diag

/** Strips file paths (and so file names) from text before it goes into the diagnostic log. */
object Redact {
    private val PATH = Regex("""(?:file://)?/(?:storage|sdcard|mnt|data|proc)/[^\s'"]*""")

    /** mpv's own log lines name the opened file ("Opening /storage/…/clip.mp4") — hide it. */
    fun paths(text: String): String = PATH.replace(text, "<path>")
}
