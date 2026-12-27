package com.reelpilot.app

import android.app.Application
import com.reelpilot.app.utils.AppRuntime

class ReelPilotApplication : Application() {
    lateinit var runtime: AppRuntime
        private set
    override fun onCreate() {
        super.onCreate()
        runtime = AppRuntime(this)
    }
}
