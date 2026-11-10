package com.vidmd.mobile.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.vidmd.mobile.diag.DiagLog
import com.vidmd.mobile.diag.MainThreadWatchdog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val MIN_JUMP_SECONDS = 1
private const val MAX_JUMP_SECONDS = 60

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val settings = AppSettings(application)

    private val _jumpSeconds = MutableStateFlow(settings.jumpSeconds)
    val jumpSeconds: StateFlow<Int> = _jumpSeconds.asStateFlow()

    private val _diagLogEnabled = MutableStateFlow(settings.diagLogEnabled)
    val diagLogEnabled: StateFlow<Boolean> = _diagLogEnabled.asStateFlow()

    private val _diagLogFile = MutableStateFlow(DiagLog.currentFile?.name)
    val diagLogFile: StateFlow<String?> = _diagLogFile.asStateFlow()

    fun setJumpSeconds(value: Int) {
        val clamped = value.coerceIn(MIN_JUMP_SECONDS, MAX_JUMP_SECONDS)
        settings.jumpSeconds = clamped
        _jumpSeconds.value = clamped
    }

    fun setDiagLogEnabled(on: Boolean) {
        settings.diagLogEnabled = on
        DiagLog.setEnabled(getApplication(), on)
        if (on) MainThreadWatchdog.start()
        _diagLogEnabled.value = on
        _diagLogFile.value = DiagLog.currentFile?.name
    }
}
