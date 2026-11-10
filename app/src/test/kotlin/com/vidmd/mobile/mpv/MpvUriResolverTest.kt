package com.vidmd.mobile.mpv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MpvUriResolverTest {

    @Test
    fun `both protected schemes own their fd`() {
        assertEquals(161, MpvUriResolver.ownedFd("vmde://161"))
        assertEquals(42, MpvUriResolver.ownedFd("fdclose://42"))
    }

    @Test
    fun `plain paths and malformed fds own nothing`() {
        assertNull(MpvUriResolver.ownedFd("/storage/emulated/0/Movies/clip.mp4"))
        assertNull(MpvUriResolver.ownedFd("vmde://"))
        assertNull(MpvUriResolver.ownedFd("vmde://12x"))
    }
}
