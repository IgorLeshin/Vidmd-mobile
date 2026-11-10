package com.vidmd.mobile.mpv

import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Guards the one process-wide mpv instance. MPVLib is a singleton over a single native handle,
 * but views come and go independently:
 *
 * - a new [VidmdMpvView] can be created while the previous one still exists (Navigation keeps
 *   the outgoing screen composed during its exit animation), so its `MPVLib.create()` would run
 *   before the old view's `destroy()` — and that late `destroy()` would then kill the new
 *   instance;
 * - a call can still be on its way into MPVLib after the view was released (a frame-step
 *   running on a background dispatcher, a delayed tap) — into a destroyed handle.
 *
 * So: exactly one view owns mpv at a time. [claim] tears down a previous owner before creating
 * the new instance; a released or superseded view's calls are dropped by [ifOwner]. Every
 * MPVLib call runs under the read lock (calls don't block each other), create/destroy under the
 * write lock — destroy waits for a frame-step that is still inside `MPVLib.command`, instead of
 * pulling the handle out from under it.
 */
internal object MpvGate {
    private val lock = ReentrantReadWriteLock()
    private var owner: VidmdMpvView? = null     // written only under the write lock

    /** Makes [view] the owner: tears down a previous owner still alive, then runs [create]. */
    fun claim(view: VidmdMpvView, create: () -> Unit) = lock.write {
        owner?.let { if (it !== view) it.teardown() }
        owner = view
        create()
    }

    /** Destroys mpv if [view] still owns it; no-op for a view a newer one already replaced. */
    fun release(view: VidmdMpvView) = lock.write {
        if (owner === view) {
            view.teardown()
            owner = null
        }
    }

    /** Runs [block] (an MPVLib call) only while [view] owns mpv; returns null otherwise. */
    fun <T> ifOwner(view: VidmdMpvView, block: () -> T): T? = lock.read {
        if (owner === view) block() else null
    }

    fun isOwner(view: VidmdMpvView): Boolean = lock.read { owner === view }
}
