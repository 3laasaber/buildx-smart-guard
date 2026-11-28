package com.buildxhue.smartguard

import android.app.Application
import com.buildxhue.smartguard.notify.Notifier

class SmartGuardApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Notifier.createChannels(this)
        container.start()
    }
}
