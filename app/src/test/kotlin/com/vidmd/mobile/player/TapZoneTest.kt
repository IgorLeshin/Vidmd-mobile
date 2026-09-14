package com.vidmd.mobile.player

import org.junit.Assert.assertEquals
import org.junit.Test

class TapZoneTest {

    @Test
    fun `splits width into three equal zones`() {
        assertEquals(TapZone.LEFT, zoneOf(0f, 300))
        assertEquals(TapZone.LEFT, zoneOf(99f, 300))
        assertEquals(TapZone.CENTER, zoneOf(100f, 300))
        assertEquals(TapZone.CENTER, zoneOf(199f, 300))
        assertEquals(TapZone.RIGHT, zoneOf(200f, 300))
        assertEquals(TapZone.RIGHT, zoneOf(299f, 300))
    }
}
