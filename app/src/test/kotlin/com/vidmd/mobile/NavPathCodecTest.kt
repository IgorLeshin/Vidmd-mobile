package com.vidmd.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class NavPathCodecTest {

    private val tricky = listOf(
        "/storage/emulated/0/Movies/clip.mp4",
        "/storage/emulated/0/a+b.mp4",
        "/storage/emulated/0/50%off.mp4",
        "/storage/emulated/0/100%25.mp4",
        "/storage/emulated/0/My Videos/клип №1 (final)?#&=.mkv",
        "/storage/1234-ABCD/😀/x.vmde",
    )

    @Test
    fun `round-trips paths with characters URL decoding would mangle`() {
        for (path in tricky) assertEquals(path, NavPathCodec.decode(NavPathCodec.encode(path)))
    }

    @Test
    fun `encoded form is unchanged by URL decoding, as Navigation applies it`() {
        for (path in tricky) {
            val encoded = NavPathCodec.encode(path)
            assertTrue(encoded, encoded.all { it.isLetterOrDigit() || it == '-' || it == '_' })
            assertEquals(encoded, URLDecoder.decode(encoded, "UTF-8"))
        }
    }

    @Test
    fun `garbage decodes to null instead of throwing`() {
        assertNull(NavPathCodec.decode("not base64 %%"))
    }
}
