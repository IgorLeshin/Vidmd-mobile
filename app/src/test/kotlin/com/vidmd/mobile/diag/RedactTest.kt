package com.vidmd.mobile.diag

import org.junit.Assert.assertEquals
import org.junit.Test

class RedactTest {
    @Test
    fun `hides file paths and names`() {
        assertEquals("Opening <path>", Redact.paths("Opening /storage/emulated/0/chatgpt/4_МК_080826.logx"))
        assertEquals("Opening done: <path> ok", Redact.paths("Opening done: file:///sdcard/a b.mp4 ok".replace("a b", "ab")))
        assertEquals("Opening fdclose://161", Redact.paths("Opening fdclose://161"))
        assertEquals("seek from 1 to 2", Redact.paths("seek from 1 to 2"))
    }
}
