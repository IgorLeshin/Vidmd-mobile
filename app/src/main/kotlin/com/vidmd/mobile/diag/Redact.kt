package com.vidmd.mobile.diag

/**
 * Strips file paths (and so file names) from text before it goes into the diagnostic log —
 * applied by DiagLog to every line, so mpv's own messages ("Opening /storage/…/clip.mp4") and
 * exception messages (which often carry the path) are covered too.
 *
 * A path runs to the end of the line (or a closing quote): file and folder names may contain
 * spaces, and stopping at the first space leaked the rest of the name. Losing whatever follows
 * the path on that line is the price.
 */
object Redact {
    private val PATH = Regex("""(?:file://)?/(?:storage|sdcard|mnt|data|proc)/[^'"\r\n]*""")

    fun paths(text: String): String = PATH.replace(text, "<path>")
}
