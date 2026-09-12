package com.vidmd.mobile.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vidmd.mobile.mpv.MpvJniBackend
import com.vidmd.mobile.mpv.VidmdMpvView

/**
 * Video surface + gesture layer + a minimal control bar (play/pause, prev/next frame,
 * reset-zoom, timecode) — the desktop's VideoWidget + the transport/frame-nav blocks of
 * control_bar.py, trimmed to the plan's MVP scope (no seek bar, volume, speed, AB-loop).
 */
@Composable
fun PlayerScreen(
    path: String,
    viewModel: PlayerViewModel = viewModel(),
) {
    val isPlaying by viewModel.isPlaying.collectAsState()
    val zoomPan by viewModel.zoomPan.collectAsState()
    val positionMs by viewModel.positionMs.collectAsState()
    val durationMs by viewModel.durationMs.collectAsState()

    LaunchedEffect(path) { viewModel.open(path) }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                VidmdMpvView(context).apply {
                    initialize()
                    viewModel.attachBackend(MpvJniBackend(this))
                }
            },
            onRelease = { view -> view.shutdown() },
        )

        // NOTE: two separate pointerInput gesture detectors on one node can fight over event
        // consumption (double-tap vs. transform gestures) — revisit once this has been tried
        // on a real device (pinch-zoom + double-tap-to-reset over the mpv Surface).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        if (zoom != 1f) {
                            val focusXFrac = (centroid.x / size.width) - 0.5f
                            val focusYFrac = (centroid.y / size.height) - 0.5f
                            viewModel.onScale(zoom.toDouble(), focusXFrac.toDouble(), focusYFrac.toDouble())
                        }
                        if (zoomPan.zoom > ZoomPanState.MIN_ZOOM) {
                            viewModel.onDrag((pan.x / size.width).toDouble(), (pan.y / size.height).toDouble())
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { viewModel.resetZoom() })
                },
        )

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            IconButton(onClick = viewModel::prevFrame) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous frame", tint = Color.White)
            }
            IconButton(onClick = viewModel::togglePlayPause) {
                Icon(
                    if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = Color.White,
                )
            }
            IconButton(onClick = viewModel::nextFrame) {
                Icon(Icons.Filled.SkipNext, contentDescription = "Next frame", tint = Color.White)
            }
            IconButton(onClick = viewModel::resetZoom) {
                Icon(Icons.Filled.ZoomOutMap, contentDescription = "Reset zoom", tint = Color.White)
            }
            Text(
                text = "${fmtMs(positionMs)} / ${fmtMs(durationMs)}",
                color = Color.White,
                modifier = Modifier.align(Alignment.CenterVertically).padding(start = 8.dp),
            )
        }
    }
}
