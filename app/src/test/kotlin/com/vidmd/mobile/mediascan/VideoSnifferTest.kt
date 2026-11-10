package com.vidmd.mobile.mediascan

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mirrors tests/test_media_scan.py on the desktop for the pure byte-matching logic.
 *
 * probeVideoContent() itself also consults android.webkit.MimeTypeMap, which isn't
 * available to a plain JVM unit test without Robolectric — exercised instead via
 * matchesKnownContainer(), the part that doesn't touch the Android framework.
 */
class VideoSnifferTest {

    @Test
    fun `isVideoFile matches known extensions case-insensitively`() {
        assertTrue(VideoSniffer.isVideoFile("clip.MP4"))
        assertTrue(VideoSniffer.isVideoFile("clip.mkv"))
        assertFalse(VideoSniffer.isVideoFile("clip.xyz"))
        assertFalse(VideoSniffer.isVideoFile("no_extension"))
    }

    @Test
    fun `detects mp4 via ftyp box`() {
        val header = byteArrayOf(0, 0, 0, 0x18) + "ftyp".toByteArray() + "isom".toByteArray()
        assertTrue(VideoSniffer.matchesKnownContainer(header))
    }

    @Test
    fun `detects mkv via EBML signature`() {
        val header = byteArrayOf(0x1A, 0x45.toByte(), 0xDF.toByte(), 0xA3.toByte(), 0, 0, 0, 0)
        assertTrue(VideoSniffer.matchesKnownContainer(header))
    }

    @Test
    fun `detects avi via RIFF AVI signature`() {
        val header = "RIFF".toByteArray() + byteArrayOf(0, 0, 0, 0) + "AVI ".toByteArray()
        assertTrue(VideoSniffer.matchesKnownContainer(header))
    }

    @Test
    fun `detects mpeg-ps signature`() {
        val header = byteArrayOf(0x00, 0x00, 0x01, 0xBA.toByte(), 0, 0, 0, 0)
        assertTrue(VideoSniffer.matchesKnownContainer(header))
    }

    @Test
    fun `detects flv signature`() {
        val header = "FLV".toByteArray() + byteArrayOf(0x01, 0, 0, 0, 0)
        assertTrue(VideoSniffer.matchesKnownContainer(header))
    }

    @Test
    fun `detects wmv asf signature`() {
        val header = byteArrayOf(0x30, 0x26, 0xB2.toByte(), 0x75, 0, 0, 0, 0)
        assertTrue(VideoSniffer.matchesKnownContainer(header))
    }

    @Test
    fun `rejects unrelated content`() {
        val header = "hello world!!!!".toByteArray()
        assertFalse(VideoSniffer.matchesKnownContainer(header))
    }

    @Test
    fun `rejects header shorter than the signature it would need`() {
        val header = byteArrayOf(0x1A, 0x45.toByte())
        assertFalse(VideoSniffer.matchesKnownContainer(header))
    }

    @Test
    fun `protected vmde files are videos, by extension and by magic`() {
        assertTrue(VideoSniffer.isVideoFile("secret.VMDE"))
        assertTrue(VideoSniffer.isProtectedByName("secret.vmde"))
        assertFalse(VideoSniffer.isProtectedByName("clip.mp4"))
        val header = "VIDMDENC".toByteArray() + byteArrayOf(1, 0, 1, 1, 0, 0, 0, 0)
        assertTrue(VideoSniffer.matchesKnownContainer(header))
    }
}
