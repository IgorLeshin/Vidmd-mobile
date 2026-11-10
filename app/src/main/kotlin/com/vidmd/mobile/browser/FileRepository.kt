package com.vidmd.mobile.browser

import android.content.Context
import android.os.storage.StorageManager
import com.vidmd.mobile.mediascan.VideoSniffer
import java.io.File

/**
 * One-level directory listing, not the desktop's recursive scan_folder() — there's no
 * playlist here, just "browse to a file and open it" (this MVP's scope).
 *
 * Requires MANAGE_EXTERNAL_STORAGE (checked by the caller before listDir is used) so
 * this can use plain java.io.File instead of SAF/DocumentFile.
 */
class FileRepository {

    companion object {
        /**
         * One root per mounted storage volume (primary "internal storage" first, then any SD
         * card / USB drive), so the browser isn't limited to
         * Environment.getExternalStorageDirectory()'s primary volume.
         * StorageVolume.directory (API 30+) is null for a volume that isn't mounted.
         */
        fun listStorageRoots(context: Context): List<File> =
            context.getSystemService(StorageManager::class.java).storageVolumes
                .sortedByDescending { it.isPrimary }
                .mapNotNull { it.directory }

        /** Digit / non-digit runs for [naturalCompare] — compiled once, not per comparison. */
        private val NATURAL_PARTS = Regex("(\\d+|\\D+)")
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
        val partsA = NATURAL_PARTS.findAll(a.lowercase()).map { it.value }.toList()
        val partsB = NATURAL_PARTS.findAll(b.lowercase()).map { it.value }.toList()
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
