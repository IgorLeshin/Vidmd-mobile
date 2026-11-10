package com.vidmd.mobile.diag

import org.junit.Assert.assertEquals
import org.junit.Test

class RedactTest {
    @Test
    fun `hides file paths and names`() {
        assertEquals("Opening <path>", Redact.paths("Opening /storage/emulated/0/chatgpt/4_МК_080826.logx"))
        assertEquals("Opening done: <path>", Redact.paths("Opening done: file:///sdcard/ab.mp4 ok"))
        assertEquals("Opening fdclose://161", Redact.paths("Opening fdclose://161"))
        assertEquals("seek from 1 to 2", Redact.paths("seek from 1 to 2"))
    }

    @Test
    fun `names with spaces are hidden completely`() {
        assertEquals("Opening <path>", Redact.paths("Opening /storage/emulated/0/My Videos/secret clip.mp4"))
        assertEquals("open '<path>' failed", Redact.paths("open '/storage/emulated/0/a b/c d.mp4' failed"))
    }

    @Test
    fun `each line of a multi-line message is handled on its own`() {
        assertEquals(
            "java.io.FileNotFoundException: <path>\n    at Foo.bar(Foo.kt:1)",
            Redact.paths("java.io.FileNotFoundException: /storage/emulated/0/x y.mp4: open failed\n    at Foo.bar(Foo.kt:1)"),
        )
    }
}
