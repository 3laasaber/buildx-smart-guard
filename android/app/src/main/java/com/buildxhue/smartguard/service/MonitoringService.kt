package com.buildxhue.smartguard.service

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.SmartGuardApp
import com.buildxhue.smartguard.core.alarm.DisplayState
import com.buildxhue.smartguard.data.repo.LiveMode
import com.buildxhue.smartguard.notify.Channels
import com.buildxhue.smartguard.notify.Notifier
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps monitoring alive while the app is in the background:
 *  - an active BLE session (type connectedDevice), and/or
 *  - in-app watching of cloud alerts when no push backend is deployed (type dataSync).
 *
 * Android may still stop background work (battery optimisation, force-stop, Android 15's dataSync
 * time limit). This is best-effort monitoring, NOT guaranteed emergency delivery.
 */
class MonitoringService : LifecycleService() {

    companion object {
        private const val ID = 4201
        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, MonitoringService::class.java)) }
        }
        fun stop(context: Context) { context.stopService(Intent(context, MonitoringService::class.java)) }
    }

    private var cloudJob: Job? = null
    private val startedAt = System.currentTimeMillis()
    private val seenAlerts = HashSet<String>()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val c = (application as SmartGuardApp).container
        val type = if (Build.VERSION.SDK_INT >= 29) {
            if (c.live.state.value.mode == LiveMode.BLE) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else 0
        runCatching { ServiceCompat.startForeground(this, ID, build(getString(R.string.monitoring_starting)), type) }
            .onFailure { stopSelf(); return START_NOT_STICKY }

        lifecycleScope.launch {
            c.live.state.collectLatest { s ->
                val ctx = Notifier.localized(this@MonitoringService)
                val text = when (s.mode) {
                    LiveMode.NONE -> ctx.getString(R.string.monitoring_cloud_only)
                    else -> "${s.deviceName ?: ""} · " + ctx.getString(stateLabel(s.status.state))
                }
                NotificationManagerCompat.from(this@MonitoringService).let { nm ->
                    runCatching { nm.notify(ID, build(text)) }
                }
            }
        }
        startCloudWatch()
        return START_STICKY
    }

    /** Without the Blaze push backend, watch cloud alerts for all of the user's devices and notify locally. */
    private fun startCloudWatch() {
        if (cloudJob != null) return
        val c = (application as SmartGuardApp).container
        if (!c.cloud.available) return
        cloudJob = lifecycleScope.launch {
            val s = c.settings.settings.first()
            if (!s.inAppCloudMonitoring || s.pushBackendDeployed) return@launch
            c.cloud.devices().collectLatest { devices ->
                devices.forEach { d ->
                    launch {
                        c.cloud.alerts(d.id, 20).collectLatest { list ->
                            // Only alerts newer than this service start (minus a small margin) and not yet shown.
                            list.filter { it.ts > maxOf(startedAt, c.cloud.serverNow() - 5 * 60_000) - 60_000 && seenAlerts.add("${d.id}/${it.id}") }
                                .forEach { a -> c.notifier.notifyCloudAlert(d.id, d.name, a.type, a.severity, a.smokeRaw, a.waterPct) }
                        }
                    }
                }
            }
        }
    }

    private fun build(text: String): Notification =
        NotificationCompat.Builder(this, Channels.MONITORING)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(Notifier.localized(this).getString(R.string.monitoring_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text + "\n" + Notifier.localized(this).getString(R.string.monitoring_disclaimer)))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(Notifier.deviceIntent(this, null))
            .build()
}

fun stateLabel(s: DisplayState): Int = when (s) {
    DisplayState.NORMAL -> R.string.state_normal
    DisplayState.WARMUP -> R.string.state_warmup
    DisplayState.WARNING -> R.string.state_warning
    DisplayState.DANGER -> R.string.state_danger
    DisplayState.CRITICAL -> R.string.state_critical
    DisplayState.SENSOR_ERROR -> R.string.state_sensor_error
    DisplayState.STALE -> R.string.state_stale
    DisplayState.CONNECTING -> R.string.state_connecting
    DisplayState.DISCONNECTED -> R.string.state_disconnected
}
