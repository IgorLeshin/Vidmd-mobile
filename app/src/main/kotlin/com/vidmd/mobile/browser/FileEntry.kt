package com.vidmd.mobile.browser

data class FileEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val isVideo: Boolean,
    /** Protected `.vmde` file — by extension, or by magic when the extension is unknown. */
    val isProtected: Boolean = false,
)
