package com.vidmd.mobile

import android.app.Application
import com.vidmd.mobile.diag.DiagLog
import com.vidmd.mobile.diag.MainThreadWatchdog
import com.vidmd.mobile.settings.AppSettings

class VidmdApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (AppSettings(this).diagLogEnabled) {
            DiagLog.setEnabled(this, true)
            MainThreadWatchdog.start()
        }
    }
}
