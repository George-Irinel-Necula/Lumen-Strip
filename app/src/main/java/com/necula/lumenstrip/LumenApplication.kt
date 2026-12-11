package com.necula.lumenstrip

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class LumenApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DebugLog.init(this)
        BatteryLog.init(this)
    }

    /** One controller for the whole process: UI and background service share it. */
    val controller: LedController by lazy {
        LedController(this, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
    }
}
