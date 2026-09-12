package com.vidmd.mobile.player

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeFormatTest {

    @Test
    fun `formats seconds and minutes without an hour component`() {
        assertEquals("00:00", fmtMs(0))
        assertEquals("00:05", fmtMs(5_000))
        assertEquals("01:05", fmtMs(65_000))
        assertEquals("59:59", fmtMs(59 * 60_000 + 59_000))
    }

    @Test
    fun `switches to H-MM-SS past one hour with no leading zero on the hour`() {
        assertEquals("1:00:00", fmtMs(3_600_000))
        assertEquals("2:03:04", fmtMs(2 * 3_600_000 + 3 * 60_000 + 4_000))
    }
}
