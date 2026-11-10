package com.vidmd.mobile.settings

import android.content.Context

const val DEFAULT_JUMP_SECONDS = 3

/** Thin SharedPreferences wrapper — the Android analogue of the desktop's player/settings.py around QSettings. */
class AppSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Seconds a jump-back/jump-forward tap or button moves the playhead. Always a positive int. */
    var jumpSeconds: Int
        get() = prefs.getInt(KEY_JUMP_SECONDS, DEFAULT_JUMP_SECONDS).takeIf { it > 0 } ?: DEFAULT_JUMP_SECONDS
        set(value) = prefs.edit().putInt(KEY_JUMP_SECONDS, value.coerceAtLeast(1)).apply()

    /** Diagnostic log to Download/Vidmd (see diag/DiagLog). */
    var diagLogEnabled: Boolean
        get() = prefs.getBoolean(KEY_DIAG_LOG, false)
        set(value) = prefs.edit().putBoolean(KEY_DIAG_LOG, value).apply()

    private companion object {
        const val PREFS_NAME = "vidmd_settings"
        const val KEY_JUMP_SECONDS = "jump_seconds"
        const val KEY_DIAG_LOG = "diag_log"
    }
}
