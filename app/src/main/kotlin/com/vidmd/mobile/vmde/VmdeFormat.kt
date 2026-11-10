package com.vidmd.mobile.vmde

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Protected-video format (`*.vmde`) — port of the desktop's `player/vmde.py` (read side only:
 * this app plays protected files but never creates or decrypts them to disk). Pure JVM, no
 * Android types, so it is unit-tested against fixtures produced by the desktop's own code
 * (`app/src/test/resources/vmde/`).
 *
 * A `.vmde` file is the original video byte-for-byte, AES-256-CTR-encrypted, behind a fixed
 * 4 KiB header. Header layout (little-endian, zero-padded to [HEADER_SIZE]):
 *
 * ```
 *  0   8   magic        "VIDMDENC"
 *  8   2   version      u16 (1)
 * 10   1   cipher       u8  (1 = AES-256-CTR, 128-bit big-endian counter)
 * 11   1   kdf          u8  (1 = PBKDF2-HMAC-SHA256)
 * 12   4   iterations   u32
 * 16  16   salt
 * 32  16   iv           initial counter block for payload byte 0
 * 48  16   key_check    HMAC-SHA256(key, "vidmd-key-check-v1")[:16]
 * 64   8   orig_size    u64 plaintext length
 * 72   1   ext_len      u8
 * 73   n   orig_ext     UTF-8, e.g. ".mp4"
 * ```
 *
 * The file is recognized by its magic, never by its extension.
 */
object VmdeFormat {
    val MAGIC: ByteArray = "VIDMDENC".toByteArray(Charsets.US_ASCII)
    const val VERSION = 1
    const val CIPHER_AES256_CTR = 1
    const val KDF_PBKDF2_SHA256 = 1
    const val HEADER_SIZE = 4096
    const val MAX_EXT_LEN = 32
    const val EXTENSION = "vmde"

    /** Fixed part of the header (magic … ext_len), followed by orig_ext. */
    internal const val FIXED_SIZE = 73

    /** True if [header] (the first bytes of a file) starts with the `.vmde` magic. */
    fun hasMagic(header: ByteArray): Boolean {
        if (header.size < MAGIC.size) return false
        for (i in MAGIC.indices) if (header[i] != MAGIC[i]) return false
        return true
    }

    /** True if [file] starts with the `.vmde` magic (extension is irrelevant). */
    fun isVmde(file: File): Boolean = try {
        file.inputStream().use { hasMagic(it.readNBytes(MAGIC.size)) }
    } catch (_: IOException) {
        false
    }

    @Throws(IOException::class, VmdeException::class)
    fun readHeader(file: File): VmdeHeader =
        file.inputStream().use { VmdeHeader.parse(it.readNBytes(HEADER_SIZE)) }
}

/** Malformed or unsupported `.vmde` file. */
open class VmdeException(message: String) : Exception(message)

class VmdeHeader(
    val iterations: Int,
    val salt: ByteArray,
    val iv: ByteArray,
    val keyCheck: ByteArray,
    val origSize: Long,
    val origExt: String,
) {
    companion object {
        @Throws(VmdeException::class)
        fun parse(data: ByteArray): VmdeHeader {
            if (data.size < VmdeFormat.FIXED_SIZE || !VmdeFormat.hasMagic(data)) throw VmdeException("not a .vmde file")
            val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            buf.position(8)
            val version = buf.short.toInt() and 0xFFFF
            val cipher = buf.get().toInt() and 0xFF
            val kdf = buf.get().toInt() and 0xFF
            if (version != VmdeFormat.VERSION || cipher != VmdeFormat.CIPHER_AES256_CTR ||
                kdf != VmdeFormat.KDF_PBKDF2_SHA256
            ) {
                throw VmdeException("unsupported .vmde version $version/$cipher/$kdf")
            }
            val iterations = buf.int.toLong() and 0xFFFFFFFFL
            val salt = ByteArray(16).also { buf.get(it) }
            val iv = ByteArray(16).also { buf.get(it) }
            val keyCheck = ByteArray(16).also { buf.get(it) }
            val origSize = buf.long
            val extLen = buf.get().toInt() and 0xFF
            // Iterations > Int.MAX_VALUE can't be passed to PBEKeySpec and would take hours
            // anyway — treat like any other corrupt header. origSize < 0 = u64 overflow.
            if (extLen > VmdeFormat.MAX_EXT_LEN || iterations < 1 || iterations > Int.MAX_VALUE ||
                origSize < 0 || data.size < VmdeFormat.FIXED_SIZE + extLen
            ) {
                throw VmdeException("corrupt .vmde header")
            }
            val ext = String(data, VmdeFormat.FIXED_SIZE, extLen, Charsets.UTF_8)
            return VmdeHeader(iterations.toInt(), salt, iv, keyCheck, origSize, ext)
        }
    }
}
