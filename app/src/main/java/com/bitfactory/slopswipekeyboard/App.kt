package com.bitfactory.slopswipekeyboard

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.init(this)
    }
}
