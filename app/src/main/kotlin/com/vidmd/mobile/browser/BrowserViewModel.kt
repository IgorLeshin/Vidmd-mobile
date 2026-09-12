package com.vidmd.mobile.browser

import android.os.Environment
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class BrowserViewModel(
    private val repository: FileRepository = FileRepository(),
    startDir: File = Environment.getExternalStorageDirectory(),
) : ViewModel() {

    private val _currentDir = MutableStateFlow(startDir)
    val currentDir: StateFlow<File> = _currentDir.asStateFlow()

    private val _entries = MutableStateFlow<List<FileEntry>>(emptyList())
    val entries: StateFlow<List<FileEntry>> = _entries.asStateFlow()

    init {
        refresh()
    }

    val canGoUp: Boolean
        get() = _currentDir.value.parentFile != null

    fun open(entry: FileEntry) {
        if (entry.isDirectory) {
            _currentDir.value = File(entry.path)
            refresh()
        }
        // Non-directory taps are handled by the caller (navigate to PlayerScreen with entry.path).
    }

    fun goUp() {
        _currentDir.value.parentFile?.let { parent ->
            _currentDir.value = parent
            refresh()
        }
    }

    private fun refresh() {
        val dir = _currentDir.value
        viewModelScope.launch {
            val listed = withContext(Dispatchers.IO) { repository.listDir(dir) }
            _entries.value = listed
        }
    }
}
