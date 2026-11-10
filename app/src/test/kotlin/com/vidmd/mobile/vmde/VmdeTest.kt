package com.vidmd.mobile.vmde

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.random.Random

/**
 * Cross-compatibility with the desktop's `player/vmde.py`: the fixtures under
 * `src/test/resources/vmde/` were produced by the desktop's own `encrypt_file()` from
 * `plain.bin` (70 001 random bytes — deliberately not a multiple of the AES block):
 *  - `pin1234.vmde` — PIN "1234", salt 00..0f, 1 000 iterations
 *  - `pin_unicode.vmde` — PIN "пароль-ü" (non-ASCII → UTF-8 PBKDF2 path), 1 000 iterations
 *  - `pin1234_default_iter.vmde` — PIN "1234", the real 600 000 iterations
 * Mirrors the read-side cases of the desktop's tests/test_vmde.py.
 */
class VmdeTest {

    private fun fixture(name: String): File = File(javaClass.getResource("/vmde/$name")!!.toURI())

    private val plain: ByteArray by lazy { fixture("plain.bin").readBytes() }

    private fun unlockedRing(pin: String, file: String): VmdeKeyRing {
        val ring = VmdeKeyRing()
        assertNotNull(ring.tryPin(pin.toCharArray(), VmdeFormat.readHeader(fixture(file))))
        return ring
    }

    @After
    fun tearDown() = VmdeSession.lock()

    // ---- header ---------------------------------------------------------------------------

    @Test
    fun `parses the desktop header`() {
        val h = VmdeFormat.readHeader(fixture("pin1234.vmde"))
        assertEquals(70001L, h.origSize)
        assertEquals(".mp4", h.origExt)
        assertEquals(1000, h.iterations)
        assertArrayEquals(ByteArray(16) { it.toByte() }, h.salt)
        assertEquals(VmdeFormat.HEADER_SIZE + 70001L, fixture("pin1234.vmde").length())
    }

    @Test
    fun `recognized by magic regardless of extension`() {
        val tmp = Files.createTempFile("renamed", ".mp4").toFile()
        try {
            fixture("pin1234.vmde").copyTo(tmp, overwrite = true)
            assertTrue(VmdeFormat.isVmde(tmp))
            assertFalse(VmdeFormat.isVmde(fixture("plain.bin")))
            assertFalse(VmdeFormat.isVmde(File("does-not-exist.vmde")))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `rejects bad magic, unsupported version and corrupt fields`() {
        val good = fixture("pin1234.vmde").readBytes().copyOf(VmdeFormat.HEADER_SIZE)
        VmdeHeader.parse(good)   // sanity

        assertThrows(VmdeException::class.java) { VmdeHeader.parse(good.copyOf().also { it[0] = 'X'.code.toByte() }) }
        assertThrows(VmdeException::class.java) { VmdeHeader.parse(good.copyOf(40)) }
        assertThrows(VmdeException::class.java) {
            VmdeHeader.parse(good.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putShort(8, 2) })
        }
        assertThrows(VmdeException::class.java) { VmdeHeader.parse(good.copyOf().also { it[10] = 2 }) }
        assertThrows(VmdeException::class.java) { VmdeHeader.parse(good.copyOf().also { it[72] = 33 }) }
        assertThrows(VmdeException::class.java) {
            VmdeHeader.parse(good.copyOf().also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(12, 0) })
        }
    }

    // ---- crypto primitives ----------------------------------------------------------------

    @Test
    fun `pbkdf2 matches the published SHA-256 test vector on both code paths`() {
        val expected = "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b"
        val salt = "salt".toByteArray()
        assertEquals(expected, VmdeCrypto.deriveKey("password".toCharArray(), salt, 1).hex())
        assertEquals(expected, VmdeCrypto.pbkdf2Utf8("password".toCharArray(), salt, 1).hex())
        assertEquals(
            VmdeCrypto.deriveKey("1234".toCharArray(), salt, 50).hex(),
            VmdeCrypto.pbkdf2Utf8("1234".toCharArray(), salt, 50).hex(),
        )
    }

    @Test
    fun `counter block adds with carry and wraps mod 2^128`() {
        val iv = ByteArray(16).also { it[15] = 0xFF.toByte() }
        assertEquals("00000000000000000000000000000100", VmdeCrypto.counterBlock(iv, 1).hex())
        val allFf = ByteArray(16) { 0xFF.toByte() }
        assertEquals("00000000000000000000000000000000", VmdeCrypto.counterBlock(allFf, 1).hex())
        // carry out of the low 64 bits into the high half
        val lowFf = ByteArray(16).also { for (i in 8..15) it[i] = 0xFF.toByte() }
        assertEquals("00000000000000010000000000000000", VmdeCrypto.counterBlock(lowFf, 1).hex())
        assertEquals("000102030405060708090a0b0c0d0e0f", VmdeCrypto.counterBlock(ByteArray(16) { it.toByte() }, 0).hex())
    }

    // ---- key ring -------------------------------------------------------------------------

    @Test
    fun `wrong PIN is rejected, right PIN is remembered for the session`() {
        val header = VmdeFormat.readHeader(fixture("pin1234.vmde"))
        val ring = VmdeKeyRing()
        assertFalse(ring.hasPins())
        assertNull(ring.tryPin("0000".toCharArray(), header))
        assertFalse(ring.hasPins())
        assertNotNull(ring.tryPin("1234".toCharArray(), header))
        assertTrue(ring.hasPins())
        assertNotNull(ring.keyFor(header, cachedOnly = true))
    }

    @Test
    fun `clear forgets PINs and keys`() {
        val header = VmdeFormat.readHeader(fixture("pin1234.vmde"))
        val ring = unlockedRing("1234", "pin1234.vmde")
        ring.clear()
        assertFalse(ring.hasPins())
        assertNull(ring.keyFor(header))
    }

    @Test
    fun `several PINs per session, each unlocks its own files`() {
        val ring = unlockedRing("1234", "pin1234.vmde")
        val unicode = VmdeFormat.readHeader(fixture("pin_unicode.vmde"))
        assertNull(ring.keyFor(unicode))
        assertNotNull(ring.tryPin("пароль-ü".toCharArray(), unicode))
        assertNotNull(ring.keyFor(unicode))
        assertNotNull(ring.keyFor(VmdeFormat.readHeader(fixture("pin1234.vmde"))))
    }

    @Test
    fun `a known PIN derives the key for a new salt on demand, but not with cachedOnly`() {
        val ring = unlockedRing("1234", "pin1234.vmde")
        val otherSalt = VmdeFormat.readHeader(fixture("pin1234_default_iter.vmde"))   // 600 000 iterations
        assertNull(ring.keyFor(otherSalt, cachedOnly = true))
        assertNotNull(ring.keyFor(otherSalt))
        assertNotNull(ring.keyFor(otherSalt, cachedOnly = true))
    }

    @Test
    fun `a PIN checked while the session was locked is discarded`() {
        val header = VmdeFormat.readHeader(fixture("pin1234.vmde"))
        lateinit var ring: VmdeKeyRing
        ring = VmdeKeyRing { pin, salt, iterations ->
            ring.clear()          // lock lands while "PBKDF2" runs
            VmdeCrypto.deriveKey(pin, salt, iterations)
        }
        assertNull(ring.tryPin("1234".toCharArray(), header))
        assertFalse(ring.hasPins())
    }

    // ---- reader ---------------------------------------------------------------------------

    @Test
    fun `decrypts byte-identical to the original, at random unaligned offsets`() {
        for (name in listOf("pin1234.vmde", "pin_unicode.vmde")) {
            val pin = if (name == "pin1234.vmde") "1234" else "пароль-ü"
            VmdeSource.open(fixture(name), unlockedRing(pin, name)).use { src ->
                assertEquals(plain.size.toLong(), src.size)
                val all = ByteArray(plain.size)
                assertEquals(plain.size, src.read(0, plain.size, all))
                assertArrayEquals("$name full read", plain, all)

                val rnd = Random(42)
                repeat(300) {
                    val off = rnd.nextInt(plain.size)
                    val len = rnd.nextInt(1, 5000)
                    val buf = ByteArray(len)
                    val n = src.read(off.toLong(), len, buf)
                    assertEquals(minOf(len, plain.size - off), n)
                    assertArrayEquals("$name @$off+$len", plain.copyOfRange(off, off + n), buf.copyOf(n))
                }
            }
        }
    }

    @Test
    fun `reads at or past EOF return nothing`() {
        VmdeSource.open(fixture("pin1234.vmde"), unlockedRing("1234", "pin1234.vmde")).use { src ->
            val buf = ByteArray(64)
            assertEquals(0, src.read(plain.size.toLong(), 64, buf))
            assertEquals(0, src.read(plain.size + 1000L, 64, buf))
            assertEquals(1, src.read(plain.size - 1L, 64, buf))
            assertEquals(plain.last(), buf[0])
        }
    }

    @Test
    fun `opening without a known PIN fails`() {
        assertThrows(VmdeLockedException::class.java) {
            VmdeSource.open(fixture("pin1234.vmde"), VmdeKeyRing())
        }
        assertThrows(VmdeException::class.java) {
            VmdeSource.open(fixture("plain.bin"), unlockedRing("1234", "pin1234.vmde"))
        }
    }

    @Test
    fun `session lock wipes keys and cuts off open streams`() {
        val header = VmdeFormat.readHeader(fixture("pin1234.vmde"))
        assertNotNull(VmdeSession.keyRing.tryPin("1234".toCharArray(), header))
        val src = VmdeSession.openSource(fixture("pin1234.vmde"))
        val buf = ByteArray(16)
        assertEquals(16, src.read(0, 16, buf))

        VmdeSession.lock()

        assertThrows(IOException::class.java) { src.read(0, 16, buf) }
        assertFalse(VmdeSession.keyRing.hasPins())
        assertThrows(VmdeLockedException::class.java) { VmdeSession.openSource(fixture("pin1234.vmde")) }
    }

    @Test
    fun `lock listeners run before keys are wiped and streams cut off`() {
        val header = VmdeFormat.readHeader(fixture("pin1234.vmde"))
        assertNotNull(VmdeSession.keyRing.tryPin("1234".toCharArray(), header))
        val src = VmdeSession.openSource(fixture("pin1234.vmde"))
        var sawPins = false
        var readWhileLocking = -1
        val listener = {
            sawPins = VmdeSession.keyRing.hasPins()
            readWhileLocking = src.read(0, 16, ByteArray(16))
        }
        VmdeSession.addLockListener(listener)
        try {
            VmdeSession.lock()
        } finally {
            VmdeSession.removeLockListener(listener)
        }
        assertTrue(sawPins)
        assertEquals(16, readWhileLocking)
    }

    @Test
    fun `closeAllSources cuts off streams but keeps the PINs`() {
        val header = VmdeFormat.readHeader(fixture("pin1234.vmde"))
        assertNotNull(VmdeSession.keyRing.tryPin("1234".toCharArray(), header))
        val src = VmdeSession.openSource(fixture("pin1234.vmde"))

        VmdeSession.closeAllSources()

        assertThrows(IOException::class.java) { src.read(0, 16, ByteArray(16)) }
        assertTrue(VmdeSession.keyRing.hasPins())
        VmdeSession.openSource(fixture("pin1234.vmde")).close()
    }

    @Test
    fun `a closed keystream refuses to decrypt`() {
        val ks = VmdeKeystream(ByteArray(32) { 7 }, ByteArray(16))
        ks.crypt(0, ByteArray(16), 0, 16)
        ks.close()
        assertThrows(IllegalStateException::class.java) { ks.crypt(0, ByteArray(16), 0, 16) }
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
}
