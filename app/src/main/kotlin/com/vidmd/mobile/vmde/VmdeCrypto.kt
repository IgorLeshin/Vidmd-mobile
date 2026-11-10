package com.vidmd.mobile.vmde

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.security.auth.DestroyFailedException
import javax.security.auth.Destroyable

/** Key derivation + keystream — the desktop's `derive_key` / `key_check_value` / `_crypt_at`. */
object VmdeCrypto {
    const val KEY_SIZE = 32
    private val KEY_CHECK_LABEL = "vidmd-key-check-v1".toByteArray(Charsets.US_ASCII)

    /**
     * PBKDF2-HMAC-SHA256(UTF-8(pin), salt, iterations) → 32 bytes, as the desktop's
     * `hashlib.pbkdf2_hmac('sha256', pin.encode('utf-8'), …)`.
     *
     * An ASCII PIN (the usual case) goes through the platform's native `SecretKeyFactory`
     * (fast — 600 000 iterations). `PBEKeySpec` takes chars, not bytes, and how a provider turns
     * non-ASCII chars into bytes isn't something to rely on, so any other PIN uses the explicit
     * UTF-8 implementation below (same result, just slower).
     */
    fun deriveKey(pin: CharArray, salt: ByteArray, iterations: Int): ByteArray =
        if (pin.all { it.code < 0x80 }) {
            val spec = PBEKeySpec(pin, salt, iterations, KEY_SIZE * 8)
            try {
                val secret = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec)
                try {
                    secret.encoded
                } finally {
                    destroyQuietly(secret)
                }
            } finally {
                spec.clearPassword()
            }
        } else {
            pbkdf2Utf8(pin, salt, iterations)
        }

    /** RFC 8018 PBKDF2 with HMAC-SHA256, single 32-byte output block, password as UTF-8. */
    internal fun pbkdf2Utf8(pin: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val encoded: ByteBuffer = Charsets.UTF_8.newEncoder().encode(CharBuffer.wrap(pin))
        val password = ByteArray(encoded.remaining()).also { encoded.get(it) }
        if (encoded.hasArray()) encoded.array().fill(0)
        try {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(password, "HmacSHA256"))
            mac.update(salt)
            var u = mac.doFinal(byteArrayOf(0, 0, 0, 1))
            val t = u.copyOf()
            for (i in 1 until iterations) {
                u = mac.doFinal(u)
                for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            return t
        } finally {
            password.fill(0)
        }
    }

    /** Best effort: most providers' keys can't be destroyed (the default throws) — then GC it is. */
    private fun destroyQuietly(key: Destroyable) {
        try {
            key.destroy()
        } catch (_: DestroyFailedException) {
        }
    }

    fun keyCheckValue(key: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(KEY_CHECK_LABEL).copyOf(16)
    }

    /** Constant-time comparison of [key]'s check value with the header's. */
    fun keyMatches(key: ByteArray, header: VmdeHeader): Boolean =
        MessageDigest.isEqual(keyCheckValue(key), header.keyCheck)

    /** `(iv + block) mod 2^128`, both as 16-byte big-endian. */
    internal fun counterBlock(iv: ByteArray, block: Long): ByteArray {
        require(block >= 0) { "negative block $block" }
        val out = iv.copyOf()
        // Add the 64-bit block index byte by byte from the least significant end; the carry
        // ripples up through all 16 bytes and a carry out of byte 0 is dropped (mod 2^128) —
        // same as the desktop's `(int.from_bytes(iv, 'big') + block) % (1 << 128)`.
        var carry = 0
        for (i in 15 downTo 0) {
            val shift = 8 * (15 - i)
            val add = if (shift < 64) ((block ushr shift) and 0xFF).toInt() else 0
            val sum = (out[i].toInt() and 0xFF) + add + carry
            out[i] = sum.toByte()
            carry = sum ushr 8
        }
        return out
    }
}

/**
 * Decrypts payload bytes at arbitrary offsets (CTR mode: encryption == decryption). One
 * instance per stream; not thread-safe (the proxy-fd callbacks run on a single handler thread).
 *
 * Key hygiene, as far as the JCA allows: `SecretKeySpec` copies the key and the provider's
 * cipher keeps its own expanded key, and neither can be wiped from outside. [close] drops the
 * spec and re-keys the cipher with zeros, so the real key is left only in unreachable garbage
 * until the GC reclaims it.
 */
class VmdeKeystream(key: ByteArray, private val iv: ByteArray) {
    private var keySpec: SecretKeySpec? = SecretKeySpec(key, "AES")
    private val cipher: Cipher = Cipher.getInstance("AES/CTR/NoPadding")
    private val skipBuf = ByteArray(16)

    /** XOR `buf[off, off+len)` in place with the keystream starting at payload [offset]. */
    fun crypt(offset: Long, buf: ByteArray, off: Int, len: Int) {
        if (len <= 0) return
        val spec = checkNotNull(keySpec) { "keystream closed" }
        val block = offset ushr 4
        val skip = (offset and 15).toInt()
        cipher.init(Cipher.ENCRYPT_MODE, spec, IvParameterSpec(VmdeCrypto.counterBlock(iv, block)))
        if (skip != 0) cipher.update(skipBuf, 0, skip, ByteArray(skip))
        val n = cipher.update(buf, off, len, buf, off)
        check(n == len) { "AES/CTR produced $n of $len bytes" }
    }

    /** Forgets the key (see the class comment for how far that goes); [crypt] fails afterwards. */
    fun close() {
        if (keySpec == null) return
        keySpec = null
        val zeros = ByteArray(VmdeCrypto.KEY_SIZE)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(zeros, "AES"), IvParameterSpec(ByteArray(16)))
    }
}
