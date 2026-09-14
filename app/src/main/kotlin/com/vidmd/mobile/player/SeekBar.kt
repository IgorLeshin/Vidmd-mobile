package com.vidmd.mobile.player

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * Drag-to-seek bar + timecode. While dragging, shows the in-progress drag value instead of
 * [positionMs] so the ~200ms position poll (see PlayerViewModel) doesn't fight the user's
 * finger — the same distinguishing-user-drag-from-programmatic-update idea as the desktop's
 * ProgressBar._user_seeking, just kept local to this composable instead of threaded through
 * the ViewModel, since the ViewModel only needs to know about visibility, not the drag itself.
 */
@Composable
fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    onDragStart: () -> Unit,
    onDragEnd: (ms: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }

    val displayedMs = if (isDragging) dragValue.toLong() else positionMs

    Row(modifier = modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Slider(
            value = if (isDragging) dragValue else positionMs.toFloat(),
            onValueChange = { value ->
                if (!isDragging) {
                    isDragging = true
                    onDragStart()
                }
                dragValue = value
            },
            onValueChangeFinished = {
                onDragEnd(dragValue.toLong())
                isDragging = false
            },
            valueRange = 0f..max(durationMs, 1L).toFloat(),
            enabled = durationMs > 0,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "${fmtMs(displayedMs)} / ${fmtMs(durationMs)}",
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.width(96.dp).padding(start = 4.dp),
        )
    }
}
