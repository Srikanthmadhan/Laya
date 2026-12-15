package com.example.laya

import android.app.Application
import com.example.laya.playback.player.LayaDiagnostics
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class LayaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        LayaDiagnostics.startPersistence(this)
    }
}
