package com.vidmd.mobile.mediascan

import android.webkit.MimeTypeMap
import com.vidmd.mobile.vmde.VmdeFormat
import java.io.File
import java.io.IOException

/**
 * Port of the desktop's player/media_scan.py: is_video_file() + probe_video_content().
 * Extension check first (cheap, no disk I/O); magic-byte sniffing as a fallback for files
 * with an unknown/renamed extension so a plain container still opens regardless of its name.
 */
object VideoSniffer {

    val KNOWN_VIDEO_EXTS: Set<String> = setOf(
        "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm",
        "ts", "m2ts", "m4v", "3gp", "ogv", "mpg", "mpeg",
        "m2v", "mts", "vob", "rm", "rmvb", "divx", "xvid",
        VmdeFormat.EXTENSION,
    )

    /** Result of [probeVideoContent]: is it playable, and is it a protected `.vmde` file. */
    data class Probe(val isVideo: Boolean, val isProtected: Boolean)

    fun isVideoFile(name: String): Boolean = extensionOf(name) in KNOWN_VIDEO_EXTS

    /** By extension only — no disk I/O (the browser's cheap path, like isVideoFile). */
    fun isProtectedByName(name: String): Boolean = extensionOf(name) == VmdeFormat.EXTENSION

    /**
     * For files whose extension isn't in [KNOWN_VIDEO_EXTS]: MIME by extension, then the
     * 16-byte magic sniff. A protected file under any extension is detected here by its
     * `VIDMDENC` magic (like the desktop's probe_video_content()).
     */
    fun probeVideoContent(file: File): Probe {
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extensionOf(file.name))
        if (mime != null && mime.startsWith("video/")) return Probe(isVideo = true, isProtected = false)

        val header = try {
            file.inputStream().use { it.readNBytes(16) }
        } catch (_: IOException) {
            return Probe(isVideo = false, isProtected = false)
        }
        return Probe(isVideo = matchesKnownContainer(header), isProtected = VmdeFormat.hasMagic(header))
    }

    /** Same 16-byte magic signatures as probe_video_content() in media_scan.py. */
    internal fun matchesKnownContainer(header: ByteArray): Boolean {
        val n = header.size

        // Protected Vidmd file (.vmde under any extension)
        if (VmdeFormat.hasMagic(header)) return true

        // MP4 / MOV / M4V: ftyp / wide / mdat / moov at offset 4
        if (n >= 8 && header.regionMatches(4, "ftyp") ||
            n >= 8 && header.regionMatches(4, "wide") ||
            n >= 8 && header.regionMatches(4, "mdat") ||
            n >= 8 && header.regionMatches(4, "moov")
        ) return true

        // MKV / WebM: EBML header
        if (n >= 4 && header[0] == 0x1A.toByte() && header[1] == 0x45.toByte() &&
            header[2] == 0xDF.toByte() && header[3] == 0xA3.toByte()
        ) return true

        // AVI: "RIFF"....'AVI '
        if (n >= 12 && header.regionMatches(0, "RIFF") && header.regionMatches(8, "AVI ")) return true

        // MPEG-PS / MPEG video
        if (n >= 4 && (
                (header[0] == 0x00.toByte() && header[1] == 0x00.toByte() && header[2] == 0x01.toByte() && header[3] == 0xBA.toByte()) ||
                    (header[0] == 0x00.toByte() && header[1] == 0x00.toByte() && header[2] == 0x01.toByte() && header[3] == 0xB3.toByte())
                )
        ) return true

        // FLV
        if (n >= 4 && header.regionMatches(0, "FLV") && header[3] == 0x01.toByte()) return true

        // WMV / ASF
        if (n >= 4 && header[0] == 0x30.toByte() && header[1] == 0x26.toByte() &&
            header[2] == 0xB2.toByte() && header[3] == 0x75.toByte()
        ) return true

        return false
    }

    private fun ByteArray.regionMatches(offset: Int, ascii: String): Boolean {
        if (offset + ascii.length > size) return false
        for (i in ascii.indices) {
            if (this[offset + i] != ascii[i].code.toByte()) return false
        }
        return true
    }

    private fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()
}
