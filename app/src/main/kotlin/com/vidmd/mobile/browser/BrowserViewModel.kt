package com.vidmd.mobile.browser

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * currentDir == null means "storage picker" — the virtual top level listing each mounted
 * volume (see FileRepository.listStorageRoots), since a single Environment.getExternalStorageDirectory()
 * root only ever pointed at internal storage and never surfaced an SD card. Listings run on
 * [Dispatchers.IO] (unknown extensions are sniffed by reading the file's first bytes).
 */
class BrowserViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = FileRepository()
    private val roots: List<File> by lazy { FileRepository.listStorageRoots(getApplication()) }

    private val _currentDir = MutableStateFlow<File?>(null)
    val currentDir: StateFlow<File?> = _currentDir.asStateFlow()

    private val _entries = MutableStateFlow<List<FileEntry>>(emptyList())
    val entries: StateFlow<List<FileEntry>> = _entries.asStateFlow()

    init {
        refresh()
    }

    fun open(entry: FileEntry) {
        if (entry.isDirectory) {
            _currentDir.value = File(entry.path)
            refresh()
        }
        // Non-directory taps are handled by the caller (navigate to PlayerScreen with entry.path).
    }

    fun goUp() {
        val dir = _currentDir.value ?: return
        _currentDir.value = if (isStorageRoot(dir)) null else dir.parentFile
        refresh()
    }

    private fun isStorageRoot(dir: File): Boolean = roots.any { it.absolutePath == dir.absolutePath }

    private var refreshJob: Job? = null

    private fun refresh() {
        val dir = _currentDir.value
        // Cancel a listing still in flight: a slow folder finishing late must not overwrite the
        // listing of the folder the user has moved on to.
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _entries.value = withContext(Dispatchers.IO) {
                if (dir == null) rootEntries() else repository.listDir(dir)
            }
        }
    }

    private fun rootEntries(): List<FileEntry> =
        roots.mapIndexed { index, root ->
            val kind = when {
                index == 0 -> StorageRoot.Internal
                roots.size == 2 -> StorageRoot.Removable(null)
                else -> StorageRoot.Removable(index)
            }
            FileEntry(
                path = root.absolutePath,
                name = root.name,
                isDirectory = true,
                isVideo = false,
                storageRoot = kind,
            )
        }
}
