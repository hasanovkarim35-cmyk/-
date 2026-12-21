package com.huwigpt.theme

import android.app.Application

class HuwiGptApp : Application() {

    lateinit var crashReporter: CrashReporter
        private set

    override fun onCreate() {
        super.onCreate()
        crashReporter = CrashReporter(this)
        crashReporter.installGlobalHandler()
    }
}
