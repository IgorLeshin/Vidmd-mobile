package com.vidmd.mobile.player

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vidmd.mobile.R
import com.vidmd.mobile.mpv.MpvJniBackend
import com.vidmd.mobile.mpv.VidmdMpvView

/**
 * Video surface + gesture layer + a bottom overlay (seek bar/timecode, and — while paused — a
 * full control row: open-browser, jump back, prev frame, play/pause, next frame, jump forward,
 * loop, reset-zoom, settings) — the desktop's
 * VideoWidget + the transport/frame-nav blocks of control_bar.py, trimmed to this app's scope
 * (no volume, speed, AB-loop). Tap handling and auto-hide timing live in PlayerViewModel (see
 * TapAction/TapGestureClassifier/AutoHideTimer) — this composable only renders state and
 * forwards raw gestures.
 */
@Composable
fun PlayerScreen(
    path: String,
    onBrowse: () -> Unit,
    onSettings: () -> Unit,
) {
    // Compose's default (factory-less) viewModel() only knows how to supply Application/
    // SavedStateHandle constructor params — it has no idea how to satisfy PlayerViewModel's
    // extra MpvBackend param, and silently fails to construct the ViewModel at all (crashing
    // the moment a video is opened). An explicit factory sidesteps that guesswork entirely.
    val application = LocalContext.current.applicationContext as Application
    val viewModel: PlayerViewModel = viewModel(
        factory = viewModelFactory { initializer { PlayerViewModel(application) } },
    )

    val isPlaying by viewModel.isPlaying.collectAsState()
    val isLooping by viewModel.isLooping.collectAsState()
    val zoomPan by viewModel.zoomPan.collectAsState()
    val positionMs by viewModel.positionMs.collectAsState()
    val durationMs by viewModel.durationMs.collectAsState()
    val controlsVisible by viewModel.controlsVisible.collectAsState()
    val seekBarVisible by viewModel.seekBarVisible.collectAsState()
    val protectedState by viewModel.protectedState.collectAsState()
    val isProtectedFile by viewModel.isProtectedFile.collectAsState()

    LaunchedEffect(path) { viewModel.open(path) }

    val activity = LocalContext.current.findActivity()

    // A protected video's frame must not end up in the Recents card (the system snapshots the
    // window when the app is left). Screenshots stay allowed — only the Recents snapshot is
    // suppressed, and only while a protected file is open on this screen.
    DisposableEffect(activity, isProtectedFile) {
        activity?.setRecentsScreenshotEnabled(!isProtectedFile)
        onDispose { activity?.setRecentsScreenshotEnabled(true) }
    }

    // Backgrounded / screen locked → pause a plain file; forget the PIN and unload a protected
    // one. Observes the *activity's* lifecycle, not the nav entry's: navigating to Settings also
    // stops the nav entry, and that must not count as leaving the app. Config changes are
    // ignored too.
    DisposableEffect(activity) {
        val owner = activity as? LifecycleOwner
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onAppForegrounded()
                Lifecycle.Event.ON_STOP ->
                    if (activity?.isChangingConfigurations != true) viewModel.onAppBackgrounded()
                else -> Unit
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        var jniBackend by remember { mutableStateOf<MpvJniBackend?>(null) }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                VidmdMpvView(context).apply {
                    initialize()
                    val backend = MpvJniBackend(this)
                    jniBackend = backend
                    viewModel.attachBackend(backend)
                }
            },
            onRelease = { view ->
                // Detach first: the ViewModel outlives this view (e.g. while Settings is shown)
                // and must neither call into the destroyed mpv nor keep the view (and with it
                // the Activity) alive; it also remembers where to resume on the next attach.
                jniBackend?.let {
                    viewModel.detachBackend(it)
                    it.release()
                }
                view.shutdown()
            },
        )

        // NOTE: two separate pointerInput gesture detectors on one node can fight over event
        // consumption — validated empirically on-device though: a tap without movement doesn't
        // get consumed by detectTransformGestures, so it reaches the tap detector below fine.
        Box(
            modifier = Modifier
                .fillMaxSize()
                // Same size as the mpv view above (both fill this Box).
                .onSizeChanged { viewModel.onViewportSize(it.width, it.height) }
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
                    detectTapGestures(onTap = { offset -> viewModel.onTap(zoneOf(offset.x, size.width)) })
                },
        )

        // In portrait, the system nav bar/gesture area sits right where this bar would — without
        // this padding it renders (and receives touches) underneath it and looks unresponsive.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            if (controlsVisible || seekBarVisible) {
                SeekBar(
                    positionMs = positionMs,
                    durationMs = durationMs,
                    onDragStart = viewModel::onSeekBarDragStart,
                    onDragEnd = { ms -> viewModel.seekTo(ms); viewModel.onSeekBarDragEnd() },
                )
            }
            if (controlsVisible) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    IconButton(onClick = onBrowse) {
                        Icon(Icons.Filled.Folder, contentDescription = stringResource(R.string.cd_open_browser), tint = Color.White)
                    }
                    IconButton(onClick = viewModel::jumpBack) {
                        Icon(Icons.Filled.FastRewind, contentDescription = stringResource(R.string.cd_jump_back), tint = Color.White)
                    }
                    IconButton(onClick = viewModel::prevFrame) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = stringResource(R.string.cd_prev_frame), tint = Color.White)
                    }
                    IconButton(onClick = viewModel::togglePlayPause) {
                        Icon(
                            if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = stringResource(if (isPlaying) R.string.cd_pause else R.string.cd_play),
                            tint = Color.White,
                        )
                    }
                    IconButton(onClick = viewModel::nextFrame) {
                        Icon(Icons.Filled.SkipNext, contentDescription = stringResource(R.string.cd_next_frame), tint = Color.White)
                    }
                    IconButton(onClick = viewModel::jumpForward) {
                        Icon(Icons.Filled.FastForward, contentDescription = stringResource(R.string.cd_jump_forward), tint = Color.White)
                    }
                    IconButton(onClick = viewModel::toggleLoop) {
                        Icon(
                            Icons.Filled.Repeat,
                            contentDescription = stringResource(if (isLooping) R.string.cd_loop_off else R.string.cd_loop_on),
                            tint = if (isLooping) Color.Cyan else Color.White,
                        )
                    }
                    IconButton(onClick = viewModel::resetZoom) {
                        Icon(Icons.Filled.ZoomOutMap, contentDescription = stringResource(R.string.cd_reset_zoom), tint = Color.White)
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.cd_settings), tint = Color.White)
                    }
                }
            }
        }
    }

    when (val state = protectedState) {
        is ProtectedFileState.PinRequired -> PinDialog(
            state = state,
            onSubmit = viewModel::submitPin,
            onCancel = onBrowse,
        )
        is ProtectedFileState.Error -> AlertDialog(
            onDismissRequest = onBrowse,
            title = { Text(stringResource(R.string.protected_title)) },
            text = {
                val reason = when (val r = state.reason) {
                    ProtectedFileError.Corrupt -> stringResource(R.string.protected_reason_corrupt)
                    ProtectedFileError.ReadError -> stringResource(R.string.protected_reason_read_error)
                    is ProtectedFileError.Other -> r.name
                }
                Text(stringResource(R.string.protected_open_failed, state.fileName, reason))
            },
            confirmButton = { TextButton(onClick = onBrowse) { Text(stringResource(R.string.ok)) } },
        )
        ProtectedFileState.None -> Unit
    }
}

/** PIN prompt for a protected file — the desktop's `vmde_ui._ask_pin()` / `ensure_unlocked()`. */
@Composable
private fun PinDialog(
    state: ProtectedFileState.PinRequired,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    // A failed attempt clears the field, like the desktop's re-prompt.
    LaunchedEffect(state.wrongPin) { if (state.wrongPin) pin = "" }
    LaunchedEffect(Unit) { focus.requestFocus() }

    val submit = { if (!state.checking) onSubmit(pin) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.protected_title)) },
        text = {
            Column {
                if (state.wrongPin) Text(stringResource(R.string.pin_wrong), color = Color(0xFFE53935))
                Text(stringResource(R.string.pin_prompt, state.fileName))
                Spacer(Modifier.size(12.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it },
                    enabled = !state.checking,
                    singleLine = true,
                    label = { Text(stringResource(R.string.pin_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.focusRequester(focus),
                )
                if (state.checking) {
                    Spacer(Modifier.size(12.dp))
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = submit, enabled = !state.checking) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
