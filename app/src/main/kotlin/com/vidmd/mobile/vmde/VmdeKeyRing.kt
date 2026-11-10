package com.vidmd.mobile.vmde

/**
 * Session-only store of the PINs the user has entered — port of the desktop's `KeyRing`.
 * Nothing here is ever persisted; [clear] wipes the PINs and derived keys (called when the app
 * goes to the background or the screen locks, see [VmdeSession.lock]).
 *
 * Derived keys are cached per (pin, salt, iterations) so the slow PBKDF2 runs once per salt —
 * files encrypted with the same collection salt unlock instantly after the first one.
 * Thread-safe: used from the UI (PIN prompt, via a background dispatcher) and from the
 * proxy-fd thread (opening a stream).
 *
 * Returned keys are always fresh copies the caller owns (and should wipe when done).
 */
class VmdeKeyRing(
    private val derive: (CharArray, ByteArray, Int) -> ByteArray = VmdeCrypto::deriveKey,
) {
    private class PinEntry(val id: Int, val chars: CharArray)

    private data class CacheKey(val pinId: Int, val salt: List<Byte>, val iterations: Int)

    private val lock = Any()
    private val pins = ArrayList<PinEntry>()        // most recently added first
    private val keys = HashMap<CacheKey, ByteArray>()
    private var nextId = 1
    private var generation = 0                       // bumped by clear()

    fun hasPins(): Boolean = synchronized(lock) { pins.isNotEmpty() }

    fun clear() = synchronized(lock) {
        pins.forEach { it.chars.fill('\u0000') }
        pins.clear()
        keys.values.forEach { it.fill(0) }
        keys.clear()
        generation++
    }

    /**
     * The key that unlocks [header], or `null` if no known PIN does. May run PBKDF2 for a salt
     * not seen yet (slow) — call off the main thread unless [cachedOnly].
     */
    fun keyFor(header: VmdeHeader, cachedOnly: Boolean = false): ByteArray? {
        val snapshot = synchronized(lock) { pins.map { PinEntry(it.id, it.chars.copyOf()) } to generation }
        try {
            for (pin in snapshot.first) {
                val key = keyOf(pin, header, snapshot.second, cachedOnly) ?: continue
                if (VmdeCrypto.keyMatches(key, header)) return key
                key.fill(0)
            }
            return null
        } finally {
            snapshot.first.forEach { it.chars.fill('\u0000') }
        }
    }

    /** Checks one PIN against [header]; remembers it (and its key) on success. Slow (PBKDF2). */
    fun tryPin(pin: CharArray, header: VmdeHeader): ByteArray? {
        val gen = synchronized(lock) { generation }
        val key = derive(pin, header.salt, header.iterations)
        if (!VmdeCrypto.keyMatches(key, header)) {
            key.fill(0)
            return null
        }
        synchronized(lock) {
            if (gen != generation) {      // the session was locked while PBKDF2 ran
                key.fill(0)
                return null
            }
            val existing = pins.firstOrNull { it.chars.contentEquals(pin) }
            val entry = existing ?: PinEntry(nextId++, pin.copyOf())
            pins.remove(entry)
            pins.add(0, entry)
            keys[cacheKey(entry.id, header)] = key.copyOf()
        }
        return key
    }

    private fun keyOf(pin: PinEntry, header: VmdeHeader, gen: Int, cachedOnly: Boolean): ByteArray? {
        val ck = cacheKey(pin.id, header)
        synchronized(lock) { keys[ck]?.let { return it.copyOf() } }
        if (cachedOnly) return null
        val key = derive(pin.chars, header.salt, header.iterations)   // slow — outside the lock
        synchronized(lock) {
            if (gen == generation) keys[ck] = key.copyOf()
        }
        return key
    }

    private fun cacheKey(pinId: Int, header: VmdeHeader) =
        CacheKey(pinId, header.salt.toList(), header.iterations)
}
