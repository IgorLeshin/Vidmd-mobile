package com.vidmd.mobile.browser

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

class FileRepositoryTest {

    @Test
    fun `directories come first, then files in natural order`() {
        val dir = Files.createTempDirectory("vidmd-repo-test").toFile()
        try {
            listOf("clip10.mp4", "clip2.mp4", "clip1.mp4").forEach { dir.resolve(it).createNewFile() }
            dir.resolve("zzz_folder").mkdir()
            dir.resolve("aaa_folder").mkdir()

            val entries = FileRepository().listDir(dir)

            assertEquals(
                listOf("aaa_folder", "zzz_folder", "clip1.mp4", "clip2.mp4", "clip10.mp4"),
                entries.map { it.name },
            )
            assertEquals(listOf(true, true, false, false, false), entries.map { it.isDirectory })
            assertEquals(listOf(false, false, true, true, true), entries.map { it.isVideo })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `vmde files are listed as protected videos`() {
        val dir = Files.createTempDirectory("vidmd-repo-test").toFile()
        try {
            dir.resolve("a.vmde").createNewFile()
            dir.resolve("b.mp4").createNewFile()

            val entries = FileRepository().listDir(dir)

            assertEquals(listOf("a.vmde", "b.mp4"), entries.map { it.name })
            assertEquals(listOf(true, true), entries.map { it.isVideo })
            assertEquals(listOf(true, false), entries.map { it.isProtected })
        } finally {
            dir.deleteRecursively()
        }
    }
}
