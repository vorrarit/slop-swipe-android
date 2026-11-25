package com.bitfactory.swipekeyboard

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.init(this)
    }
}
