package com.vidmd.mobile.browser

data class FileEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val isVideo: Boolean,
    /** Protected `.vmde` file — by extension, or by magic when the extension is unknown. */
    val isProtected: Boolean = false,
    /** Set on the storage picker's entries: shown by this label (localized in the UI), not [name]. */
    val storageRoot: StorageRoot? = null,
)

/** Kind of a mounted volume in the storage picker (BrowserViewModel.currentDir == null). */
sealed interface StorageRoot {
    data object Internal : StorageRoot

    /** [number] is null when there's a single removable volume. */
    data class Removable(val number: Int?) : StorageRoot
}
