package com.vidmd.mobile.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vidmd.mobile.R

/** Same blue the desktop's playlist uses for protected entries (QColor(60, 130, 220)). */
private val PROTECTED_COLOR = Color(0xFF3C82DC)

/** Browses one directory level at a time (no recursive scan — this MVP has no playlist). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    onOpenVideo: (path: String) -> Unit,
    viewModel: BrowserViewModel = viewModel(),
) {
    val currentDir by viewModel.currentDir.collectAsState()
    val entries by viewModel.entries.collectAsState()
    // Derived from the already-collected State (not viewModel's raw StateFlow.value) so Compose
    // actually recomposes the arrow's visibility when the directory changes — reading a plain
    // property backed by StateFlow.value directly inside a composable isn't a tracked read and
    // silently goes stale, which is what made the "up" arrow not work before this fix.
    val canGoUp = currentDir != null

    BackHandler(enabled = canGoUp) { viewModel.goUp() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(currentDir?.let { dir -> dir.name.ifEmpty { dir.path } } ?: stringResource(R.string.browser_storage_title)) },
                navigationIcon = {
                    if (canGoUp) {
                        IconButton(onClick = viewModel::goUp) {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.cd_up))
                        }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
            items(entries, key = { it.path }) { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (entry.isDirectory) {
                                viewModel.open(entry)
                            } else if (entry.isVideo) {
                                onOpenVideo(entry.path)
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val icon = when {
                        entry.isDirectory -> Icons.Filled.Folder
                        entry.isProtected -> Icons.Filled.Lock
                        entry.isVideo -> Icons.Filled.Movie
                        else -> Icons.AutoMirrored.Filled.InsertDriveFile
                    }
                    val name = when (val root = entry.storageRoot) {
                        null -> entry.name
                        StorageRoot.Internal -> stringResource(R.string.browser_root_internal)
                        is StorageRoot.Removable -> root.number
                            ?.let { stringResource(R.string.browser_root_removable_n, it) }
                            ?: stringResource(R.string.browser_root_removable)
                    }
                    if (entry.isProtected) {
                        Icon(icon, contentDescription = stringResource(R.string.cd_protected_video), tint = PROTECTED_COLOR)
                        Text(name, color = PROTECTED_COLOR)
                    } else {
                        Icon(icon, contentDescription = null)
                        Text(name)
                    }
                }
            }
        }
    }
}
