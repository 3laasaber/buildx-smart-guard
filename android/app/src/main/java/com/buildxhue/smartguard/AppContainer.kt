package com.buildxhue.smartguard

import android.content.Context
import com.buildxhue.smartguard.data.ble.BleScanner
import com.buildxhue.smartguard.data.ble.SmartGuardBleClient
import com.buildxhue.smartguard.data.cloud.CloudRepository
import com.buildxhue.smartguard.data.db.AppDatabase
import com.buildxhue.smartguard.data.demo.DemoSource
import com.buildxhue.smartguard.data.local.LocalWifiClient
import com.buildxhue.smartguard.data.prefs.SettingsRepository
import com.buildxhue.smartguard.data.repo.HistoryRepository
import com.buildxhue.smartguard.data.repo.LiveMonitor
import com.buildxhue.smartguard.notify.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Manual dependency container (no DI framework needed for an app this size). */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsRepository(appContext)
    val database = AppDatabase.build(appContext)
    val history = HistoryRepository(database.readingDao(), database.eventDao())
    val notifier = Notifier(appContext, settings)
    val cloud = CloudRepository(appContext, scope)
    val bleScanner = BleScanner(appContext)
    val ble = SmartGuardBleClient(appContext, scope)
    val local = LocalWifiClient(appContext, scope)
    val demo = DemoSource(scope)
    val live = LiveMonitor(appContext, scope, ble, local, demo, cloud, history, notifier, settings)

    fun start() {
        scope.launch {
            history.purge(settings.settings.first().retentionDays)
            cloud.start()
        }
    }
}
