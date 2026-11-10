package com.vidmd.mobile.mpv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MpvLoadOptionsTest {

    @Test
    fun `no start means no options`() {
        assertNull(MpvLoadOptions.forStart(null))
    }

    @Test
    fun `start is in seconds with a dot`() {
        assertEquals("start=12.5", MpvLoadOptions.forStart(12_500))
        assertEquals("start=222.933", MpvLoadOptions.forStart(222_933))
        assertEquals("start=0.0", MpvLoadOptions.forStart(0))
    }
}
