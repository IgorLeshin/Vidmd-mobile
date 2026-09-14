package com.vidmd.mobile.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val MIN_JUMP_SECONDS = 1
private const val MAX_JUMP_SECONDS = 60

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val settings = AppSettings(application)

    private val _jumpSeconds = MutableStateFlow(settings.jumpSeconds)
    val jumpSeconds: StateFlow<Int> = _jumpSeconds.asStateFlow()

    fun setJumpSeconds(value: Int) {
        val clamped = value.coerceIn(MIN_JUMP_SECONDS, MAX_JUMP_SECONDS)
        settings.jumpSeconds = clamped
        _jumpSeconds.value = clamped
    }
}
