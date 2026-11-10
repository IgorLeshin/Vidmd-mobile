package com.vidmd.mobile.player

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vidmd.mobile.diag.DiagLog
import com.vidmd.mobile.mpv.MpvBackend
import com.vidmd.mobile.mpv.NoOpMpvBackend
import com.vidmd.mobile.settings.AppSettings
import com.vidmd.mobile.vmde.VmdeException
import com.vidmd.mobile.vmde.VmdeFormat
import com.vidmd.mobile.vmde.VmdeHeader
import com.vidmd.mobile.vmde.VmdeSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private const val POSITION_POLL_INTERVAL_MS = 200L
private const val AUTO_HIDE_DELAY_MS = 2000L

/**
 * TODO(Phase 0 spike): swap NoOpMpvBackend() for the real mpv-android-backed implementation
 * once MPVLib/MPVView are vendored (see MpvBackend's doc comment) — nothing else here should
 * need to change, since PlayerScreen only talks to MpvController.
 */
class PlayerViewModel(
    application: Application,
    backend: MpvBackend = NoOpMpvBackend(),
) : AndroidViewModel(application) {

    private val settings = AppSettings(application)

    val controller = MpvController(backend, viewModelScope)

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    val isPlaying: StateFlow<Boolean> = controller.isPlaying
    val isLooping: StateFlow<Boolean> = controller.isLooping
    val zoomPan: StateFlow<ZoomPanState> = controller.zoomPan

    // Full control row: visible while paused, auto-hides ~2s after playback resumes. Driven off
    // isPlaying itself (not the tap that caused it) so it behaves the same whether playback
    // started from open(), a tap, or the play/pause button.
    private val _controlsVisible = MutableStateFlow(false)
    val controlsVisible: StateFlow<Boolean> = _controlsVisible.asStateFlow()
    private val controlsTimer = AutoHideTimer(viewModelScope, AUTO_HIDE_DELAY_MS) { _controlsVisible.value = false }

    // Seek bar (+ timecode): shown on its own for a couple seconds on a single tap while
    // playing, or continuously alongside the full row while paused (see PlayerScreen).
    private val _seekBarVisible = MutableStateFlow(false)
    val seekBarVisible: StateFlow<Boolean> = _seekBarVisible.asStateFlow()
    private val seekBarTimer = AutoHideTimer(viewModelScope, AUTO_HIDE_DELAY_MS) { _seekBarVisible.value = false }

    // Protected (.vmde) files — see open(). isProtectedFile drives the "hide from Recents" flag
    // in PlayerScreen; protectedState drives the PIN / error dialogs.
    private val _protectedState = MutableStateFlow<ProtectedFileState>(ProtectedFileState.None)
    val protectedState: StateFlow<ProtectedFileState> = _protectedState.asStateFlow()
    private val _isProtectedFile = MutableStateFlow(false)
    val isProtectedFile: StateFlow<Boolean> = _isProtectedFile.asStateFlow()

    private var currentPath: String? = null
    private var currentHeader: VmdeHeader? = null
    private var protectedLoaded = false     // a protected file is unlocked and loaded in mpv
    private var resumeMs: Long? = null      // where to reopen after the session was locked
    private var openJob: Job? = null

    private val tapClassifier = TapGestureClassifier(viewModelScope) { zone, tapCount ->
        dispatch(interpretTap(zone, tapCount, isPlaying.value, zoomPan.value.zoom > ZoomPanState.MIN_ZOOM))
    }

    init {
        viewModelScope.launch {
            while (true) {
                _positionMs.value = controller.positionMs() ?: _positionMs.value
                _durationMs.value = controller.durationMs() ?: _durationMs.value
                delay(POSITION_POLL_INTERVAL_MS)
            }
        }
        viewModelScope.launch {
            isPlaying.collect { playing ->
                _controlsVisible.value = true
                if (playing) controlsTimer.restart() else controlsTimer.cancel()
            }
        }
    }

    fun attachBackend(backend: MpvBackend) = controller.attachBackend(backend)

    /**
     * Opens [path]. A protected file (recognized by its magic, any extension) must be unlocked
     * first — the desktop's `ensure_unlocked()` before `loadfile`: mpv opens the stream on its
     * own threads, where no PIN can be asked, so the key has to be in the session key ring
     * before the backend resolves the path to a proxy descriptor.
     */
    fun open(path: String) {
        // Coming back from Settings recomposes PlayerScreen: its LaunchedEffect calls open()
        // again while the new mpv view's attachBackend() already reloads the same file — a
        // second load here would open (and leak) another proxy descriptor for nothing.
        if (path == currentPath) return
        currentPath = path
        resumeMs = null
        load(path)
    }

    private fun load(path: String) {
        openJob?.cancel()
        protectedLoaded = false
        openJob = viewModelScope.launch {
            val file = File(path)
            val header: Result<VmdeHeader>? = withContext(Dispatchers.IO) {
                if (VmdeFormat.isVmde(file)) runCatching { VmdeFormat.readHeader(file) } else null
            }
            if (header == null) {
                _isProtectedFile.value = false
                _protectedState.value = ProtectedFileState.None
                controller.open(path)
                return@launch
            }
            _isProtectedFile.value = true
            val h = header.getOrElse { e ->
                _protectedState.value = ProtectedFileState.Error(file.name, describe(e))
                return@launch
            }
            currentHeader = h
            // A PIN entered earlier this session may already unlock it (PBKDF2 if new salt).
            val key = withContext(Dispatchers.Default) { VmdeSession.keyRing.keyFor(h) }
            if (key != null) {
                key.fill(0)
                playUnlocked(path)
            } else {
                _protectedState.value = ProtectedFileState.PinRequired(file.name)
            }
        }
    }

    fun submitPin(pin: String) {
        val path = currentPath ?: return
        val header = currentHeader ?: return
        val state = _protectedState.value as? ProtectedFileState.PinRequired ?: return
        if (state.checking) return
        val chars = pin.trim().toCharArray()     // desktop strips the PIN too
        if (chars.isEmpty()) {
            _protectedState.value = state.copy(wrongPin = true)
            return
        }
        _protectedState.value = state.copy(wrongPin = false, checking = true)
        openJob?.cancel()
        openJob = viewModelScope.launch {
            // withContext waits for the (non-cancellable) PBKDF2 to finish even if this job is
            // cancelled, so the PIN chars are only wiped once nothing reads them anymore.
            val key = try {
                withContext(Dispatchers.Default) { VmdeSession.keyRing.tryPin(chars, header) }
            } finally {
                chars.fill('\u0000')
            }
            if (key != null) {
                key.fill(0)
                playUnlocked(path)
            } else {
                _protectedState.value = state.copy(wrongPin = true, checking = false)
            }
        }
    }

    private fun playUnlocked(path: String) {
        _protectedState.value = ProtectedFileState.None
        val start = resumeMs
        resumeMs = null
        protectedLoaded = true
        controller.open(path, startMs = start, paused = start != null)
    }

    /**
     * The app went to the background or the screen locked (not a config change, not in-app
     * navigation). For a protected file: remember the position, unload it — mpv closes the
     * proxy descriptor and drops its decrypted demuxer cache — and wipe every PIN and key, so
     * coming back asks for the PIN again and reopens (paused) where it was.
     */
    fun onAppBackgrounded() {
        if (!_isProtectedFile.value) return
        val path = currentPath ?: return
        DiagLog.log("player") { "app backgrounded: unloading protected file (loaded=$protectedLoaded), locking session" }
        openJob?.cancel()
        if (protectedLoaded) {
            resumeMs = controller.positionMs() ?: _positionMs.value
            protectedLoaded = false
            controller.stop()
        }
        // Stop mpv first, then cut off the keys: the other way round mpv would hit read errors
        // on a stream it still has open. (MainActivity.onStop locks too — idempotent.)
        VmdeSession.lock()
        if (_protectedState.value !is ProtectedFileState.Error) {
            _protectedState.value = ProtectedFileState.PinRequired(File(path).name)
        }
    }

    private fun describe(e: Throwable): String = when (e) {
        is VmdeException -> "файл повреждён или создан неподдерживаемой версией программы"
        is IOException -> "ошибка чтения файла"
        else -> e.javaClass.simpleName
    }

    fun togglePlayPause() = controller.togglePlayPause()

    fun toggleLoop() = controller.toggleLoop()

    fun nextFrame() = controller.nextFrame()

    fun prevFrame() = controller.prevFrame()

    fun onScale(factor: Double, focusXFrac: Double, focusYFrac: Double) =
        controller.onScale(factor, focusXFrac, focusYFrac)

    fun onDrag(dxFrac: Double, dyFrac: Double) = controller.onDrag(dxFrac, dyFrac)

    fun resetZoom() = controller.resetZoom()

    fun onTap(zone: TapZone) = tapClassifier.registerTap(zone)

    fun onSeekBarDragStart() = seekBarTimer.cancel()

    fun onSeekBarDragEnd() {
        _seekBarVisible.value = true
        seekBarTimer.restart()
    }

    fun seekTo(ms: Long) {
        controller.seekTo(ms)
        // Optimistic: don't wait out the next ~200ms poll tick, or the bar visibly snaps back
        // to the pre-seek position for a moment.
        _positionMs.value = ms
    }

    fun jumpBack() = jumpBy(-settings.jumpSeconds * 1000L)

    fun jumpForward() = jumpBy(settings.jumpSeconds * 1000L)

    private fun jumpBy(deltaMs: Long) {
        controller.seekBy(deltaMs)
        // Optimistic, same reasoning as seekTo(); clamped since mpv itself would clamp to
        // [0, duration] on a jump past either end, and our cached value should track that.
        val duration = _durationMs.value
        _positionMs.value = (_positionMs.value + deltaMs).coerceIn(0L, if (duration > 0) duration else Long.MAX_VALUE)
    }

    private fun dispatch(action: TapAction) {
        when (action) {
            TapAction.TogglePlayPause -> togglePlayPause()
            TapAction.PrevFrame -> prevFrame()
            TapAction.NextFrame -> nextFrame()
            TapAction.ResetZoom -> resetZoom()
            TapAction.JumpBack -> jumpBack()
            TapAction.JumpForward -> jumpForward()
            TapAction.ShowSeekBar -> {
                _seekBarVisible.value = true
                seekBarTimer.restart()
            }
        }
    }
}
