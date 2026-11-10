package com.vidmd.mobile.vmde

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** No PIN known to the session unlocks this file. */
class VmdeLockedException(path: String) : VmdeException("no known PIN unlocks $path")

/**
 * Random-access, in-memory-decrypting reader over a `.vmde` file — the desktop's `VmdeReader`,
 * but positional (`read(offset, …)`) because that's what Android's proxy file descriptor asks
 * for. Plaintext only ever exists in the caller's buffer; nothing is written anywhere.
 *
 * [close] wipes the key (this copy, and [VmdeKeystream.close] for the cipher's — see there for
 * the JCA's limits) and makes every later [read] fail — [VmdeSession.lock] uses that to cut off
 * a stream mpv still holds open.
 */
class VmdeSource private constructor(
    private val path: String,
    private val channel: FileChannel,
    val header: VmdeHeader,
    private val key: ByteArray,
) : Closeable {

    val size: Long get() = header.origSize

    private val keystream = VmdeKeystream(key, header.iv)
    private var closed = false

    /** Diagnostics: time the last [read] spent in file I/O and in AES (nanoseconds). */
    var lastFileNs = 0L
        private set
    var lastCryptNs = 0L
        private set

    /**
     * Decrypts up to [size] plaintext bytes at [offset] into `data[0, …)`; returns the count
     * (0 at/after EOF; less than asked only if the file is truncated).
     */
    @Synchronized
    @Throws(IOException::class)
    fun read(offset: Long, size: Int, data: ByteArray): Int {
        if (closed) throw IOException("vmde source closed")
        if (offset < 0) throw IOException("negative offset")
        lastFileNs = 0
        lastCryptNs = 0
        val want = minOf(size.toLong(), this.size - offset, data.size.toLong()).toInt()
        if (want <= 0) return 0
        val t0 = System.nanoTime()
        val buf = ByteBuffer.wrap(data, 0, want)
        var got = 0
        while (got < want) {
            val n = channel.read(buf, VmdeFormat.HEADER_SIZE + offset + got)
            if (n < 0) break
            got += n
        }
        val t1 = System.nanoTime()
        keystream.crypt(offset, data, 0, got)
        lastFileNs = t1 - t0
        lastCryptNs = System.nanoTime() - t1
        return got
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        key.fill(0)
        keystream.close()
        try {
            channel.close()
        } catch (_: IOException) {
        }
        VmdeSession.unregister(this)
    }

    override fun toString(): String = "VmdeSource(${File(path).name})"

    companion object {
        /** Opens [file] with a key from [keyRing] (cached keys only — never runs PBKDF2). */
        @Throws(IOException::class, VmdeException::class)
        fun open(file: File, keyRing: VmdeKeyRing): VmdeSource {
            val raf = RandomAccessFile(file, "r")
            try {
                val headerBytes = ByteArray(VmdeFormat.HEADER_SIZE)
                val n = raf.read(headerBytes)
                val header = VmdeHeader.parse(if (n > 0) headerBytes.copyOf(n) else ByteArray(0))
                val key = keyRing.keyFor(header, cachedOnly = true)
                    ?: throw VmdeLockedException(file.path)
                return VmdeSource(file.path, raf.channel, header, key)
            } catch (e: Throwable) {
                raf.close()
                throw e
            }
        }
    }
}

/**
 * Process-wide protected-files session: the PIN key ring plus every stream currently open.
 * [lock] is the "forget everything" switch (app backgrounded / screen locked).
 */
object VmdeSession {
    val keyRing = VmdeKeyRing()

    private val open = LinkedHashSet<VmdeSource>()

    /** Opens a stream for [file] and tracks it so [lock] can cut it off. */
    @Throws(IOException::class, VmdeException::class)
    fun openSource(file: File): VmdeSource {
        val source = VmdeSource.open(file, keyRing)
        synchronized(open) { open.add(source) }
        return source
    }

    internal fun unregister(source: VmdeSource) {
        synchronized(open) { open.remove(source) }
    }

    private val lockListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    /**
     * [listener] runs at the start of every [lock], *before* keys are wiped and streams cut
     * off — so a player can unload its protected file first (otherwise mpv would hit read
     * errors on a stream it still has open). Runs on the thread calling [lock] (the main thread).
     */
    fun addLockListener(listener: () -> Unit) {
        lockListeners.add(listener)
    }

    fun removeLockListener(listener: () -> Unit) {
        lockListeners.remove(listener)
    }

    /** Wipes all PINs and keys and closes every open stream (their reads fail from now on). */
    fun lock() {
        lockListeners.forEach { it() }
        keyRing.clear()
        closeAllSources()
    }

    /**
     * Closes every open stream but keeps the PINs — for when nothing can be reading them
     * anymore (mpv was destroyed), so a leftover source doesn't hold its key until [lock].
     */
    fun closeAllSources() {
        val toClose = synchronized(open) { open.toList() }
        toClose.forEach { it.close() }
    }
}
