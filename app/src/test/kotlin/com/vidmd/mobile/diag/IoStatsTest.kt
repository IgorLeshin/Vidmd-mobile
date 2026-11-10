package com.vidmd.mobile.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IoStatsTest {

    private var now = 0L
    private fun stats() = IoStats(intervalNs = 1_000_000_000L, clock = { now })

    @Test
    fun `summary only once per interval`() {
        val s = stats()
        assertNull(s.record(0, 131072, 131072, 1_000_000, 500_000, 400_000))
        now = 500_000_000
        assertNull(s.record(131072, 131072, 131072, 1_000_000, 500_000, 400_000))
        now = 1_000_000_000
        val line = s.record(262144, 131072, 131072, 2_000_000, 1_000_000, 900_000)
        assertNotNull(line)
        assertTrue(line, line!!.contains("3 reads (0 seeks)"))
        assertTrue(line, line.contains("size 128..128 KiB"))
        // next interval starts empty
        now = 1_100_000_000
        assertNull(s.record(393216, 4096, 4096, 1_000, 500, 400))
    }

    @Test
    fun `counts non-sequential reads as seeks and slow callbacks`() {
        val s = stats()
        s.record(0, 100, 100, 1_000, 0, 0)
        s.record(100, 100, 100, 1_000, 0, 0)        // sequential
        s.record(5000, 100, 100, IoStats.SLOW_NS + 1, 0, 0)   // seek + slow
        s.record(5100, 100, 50, 1_000, 0, 0)       // sequential
        s.record(0, 100, 100, 1_000, 0, 0)         // seek back
        assertEquals(5L, s.reads)
        assertEquals(450L, s.bytes)
        assertEquals(2L, s.randomReads)
        assertEquals(1L, s.slowReads)
        assertTrue(s.totals(), s.totals().startsWith("5 reads"))
    }
}
