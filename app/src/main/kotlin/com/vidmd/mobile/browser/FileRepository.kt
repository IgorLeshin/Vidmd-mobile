package com.vidmd.mobile.browser

import android.content.Context
import com.vidmd.mobile.mediascan.VideoSniffer
import java.io.File

/**
 * One-level directory listing, not the desktop's recursive scan_folder() — there's no
 * playlist here, just "browse to a file and open it" (see plan's MVP scope).
 *
 * Requires MANAGE_EXTERNAL_STORAGE (checked by the caller before listDir is used) so
 * this can use plain java.io.File instead of SAF/DocumentFile.
 */
class FileRepository {

    companion object {
        /**
         * One root per mounted storage volume (primary "internal storage" plus any SD card),
         * so the browser isn't limited to Environment.getExternalStorageDirectory()'s primary
         * volume. getExternalFilesDirs() needs no permission and returns
         * ".../Android/data/<pkg>/files" on each volume; climbing four parents from there
         * lands on the volume's root — the same trick many apps use instead of the
         * StorageVolume/StorageManager API, which needs reflection or API 30+ to get a path.
         */
        fun listStorageRoots(context: Context): List<File> =
            context.getExternalFilesDirs(null)
                .filterNotNull()
                .mapNotNull { appFilesDir ->
                    var root = appFilesDir
                    repeat(4) { root = root.parentFile ?: return@mapNotNull null }
                    root
                }
    }

    fun listDir(dir: File): List<FileEntry> {
        val children = dir.listFiles() ?: return emptyList()
        return children
            .map { file -> toEntry(file) }
            .sortedWith(
                compareBy<FileEntry> { !it.isDirectory }
                    .then(Comparator { a, b -> naturalCompare(a.name, b.name) })
            )
    }

    private fun toEntry(file: File): FileEntry {
        // Same cheap-first order as before: a known extension never costs a disk read, so a
        // protected file renamed to e.g. ".mp4" lists as a plain video (PlayerViewModel still
        // recognizes it by magic when it's opened). Only unknown extensions get sniffed.
        val probe = when {
            file.isDirectory -> VideoSniffer.Probe(isVideo = false, isProtected = false)
            VideoSniffer.isVideoFile(file.name) ->
                VideoSniffer.Probe(isVideo = true, isProtected = VideoSniffer.isProtectedByName(file.name))
            else -> VideoSniffer.probeVideoContent(file)
        }
        return FileEntry(
            path = file.absolutePath,
            name = file.name,
            isDirectory = file.isDirectory,
            isVideo = probe.isVideo,
            isProtected = probe.isProtected,
        )
    }

    /** Splits into digit/non-digit runs so "clip2" sorts before "clip10". */
    private fun naturalCompare(a: String, b: String): Int {
        val partsA = Regex("(\\d+|\\D+)").findAll(a.lowercase()).map { it.value }.toList()
        val partsB = Regex("(\\d+|\\D+)").findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(partsA.size, partsB.size)) {
            val pa = partsA[i]
            val pb = partsB[i]
            val numA = pa.toLongOrNull()
            val numB = pb.toLongOrNull()
            val cmp = if (numA != null && numB != null) numA.compareTo(numB) else pa.compareTo(pb)
            if (cmp != 0) return cmp
        }
        return partsA.size.compareTo(partsB.size)
    }
}
