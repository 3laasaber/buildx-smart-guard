package com.buildxhue.smartguard.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.buildxhue.smartguard.MainActivity
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.core.alarm.AlertEvent
import com.buildxhue.smartguard.core.alarm.AlertType
import com.buildxhue.smartguard.core.protocol.DataSource
import com.buildxhue.smartguard.data.ble.BlePermissions
import com.buildxhue.smartguard.data.prefs.AppSettings
import com.buildxhue.smartguard.data.prefs.SettingsRepository
import kotlinx.coroutines.flow.first

/** Same FNV-1a key as backend/functions/src/notify.ts tokenKey(). */
fun tokenKey(token: String): String {
    var h = 0x811c9dc5.toInt()
    for (ch in token) { h = h xor ch.code; h *= 0x01000193 }
    return "t" + Integer.toHexString(h) + Integer.toHexString(token.length)
}

object Channels {
    const val CRITICAL = "critical"
    const val DANGER = "danger"
    const val WARNING = "warning"
    const val CONNECTIVITY = "connectivity"
    const val RECOVERY = "recovery"
    const val MONITORING = "monitoring"
}

class Notifier(private val context: Context, private val settings: SettingsRepository) {

    companion object {
        fun createChannels(context: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = context.getSystemService(NotificationManager::class.java)
            fun ch(id: String, nameRes: Int, importance: Int, vibrate: Boolean) =
                NotificationChannel(id, context.getString(nameRes), importance).apply {
                    enableVibration(vibrate)
                    if (vibrate) vibrationPattern = longArrayOf(0, 600, 200, 600, 200, 900)
                }
            nm.createNotificationChannels(listOf(
                ch(Channels.CRITICAL, R.string.channel_critical, NotificationManager.IMPORTANCE_HIGH, true),
                ch(Channels.DANGER, R.string.channel_danger, NotificationManager.IMPORTANCE_HIGH, true),
                ch(Channels.WARNING, R.string.channel_warning, NotificationManager.IMPORTANCE_DEFAULT, true),
                ch(Channels.CONNECTIVITY, R.string.channel_connectivity, NotificationManager.IMPORTANCE_DEFAULT, false),
                ch(Channels.RECOVERY, R.string.channel_recovery, NotificationManager.IMPORTANCE_LOW, false),
                ch(Channels.MONITORING, R.string.channel_monitoring, NotificationManager.IMPORTANCE_LOW, false),
            ))
        }

        /** Context in the app's chosen language (per-app locale), for strings built outside an Activity. */
        fun localized(context: Context): Context {
            val locales = AppCompatDelegate.getApplicationLocales()
            if (locales.isEmpty) return context
            val cfg = Configuration(context.resources.configuration)
            cfg.setLocale(locales[0])
            return context.createConfigurationContext(cfg)
        }

        fun deviceIntent(context: Context, deviceId: String?): PendingIntent {
            val i = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (deviceId != null) data = Uri.parse("buildxsg://device/$deviceId")
            }
            return PendingIntent.getActivity(context, deviceId.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }

    private fun allowed(s: AppSettings, type: AlertType, severity: Int): Boolean {
        if (!s.notificationsEnabled) return false
        return when (type) {
            AlertType.CONNECTION_LOST, AlertType.CONNECTION_RESTORED -> s.notifyConnectivity
            AlertType.ALARM_CLEARED -> s.notifyRecovery
            AlertType.SENSOR_FAILURE -> s.notifySensorErrors
            AlertType.DEVICE_RESTARTED -> false
            else -> when { severity >= 3 -> true; severity == 2 -> s.notifyDanger; else -> s.notifyWarnings }
        }
    }

    /** Local notification for an event detected by the app itself (BLE / local Wi-Fi / demo session). */
    suspend fun notifyLocal(deviceId: String, deviceName: String, e: AlertEvent) {
        val s = settings.settings.first()
        if (!allowed(s, e.type, e.severity.code) || !BlePermissions.hasNotifications(context)) return
        val c = localized(context)
        val title = (if (e.source == DataSource.DEMO) c.getString(R.string.demo_prefix) + " " else "") + c.getString(alertTitle(e.type, e.severity.code))
        val body = buildString {
            append(deviceName)
            e.smokeRaw?.takeIf { e.type == AlertType.SMOKE_ALARM || e.type == AlertType.SMOKE_WARNING || e.type == AlertType.SEVERITY_ESCALATION }
                ?.let { append(" · ").append(c.getString(R.string.smoke_raw_value, it)) }
            e.waterPercent?.takeIf { e.type == AlertType.WATER_ALARM }?.let { append(" · ").append(c.getString(R.string.water_value, it)) }
            append("\n").append(c.getString(R.string.notification_source_local))
        }
        post(deviceId, e.type.name, channelFor(e.type, e.severity.code), title, body, e.severity.code)
    }

    /** Notification raised by the in-app cloud monitor (no push backend). Labelled as such. */
    suspend fun notifyCloudAlert(deviceId: String, deviceName: String, type: String, severity: Int, smokeRaw: Int?, waterPct: Int?) {
        val s = settings.settings.first()
        if (!s.notificationsEnabled || !BlePermissions.hasNotifications(context)) return
        if (severity == 2 && !s.notifyDanger) return
        if (severity == 1 && !s.notifyWarnings && type != "sensor_error") return
        if (type == "recovered" && !s.notifyRecovery) return
        if (type == "sensor_error" && !s.notifySensorErrors) return
        val c = localized(context)
        val titleRes = cloudTitle(type)
        val body = buildString {
            append(deviceName)
            if (type.startsWith("smoke") && smokeRaw != null) append(" · ").append(c.getString(R.string.smoke_raw_value, smokeRaw))
            if (type == "water_leak" && waterPct != null) append(" · ").append(c.getString(R.string.water_value, waterPct))
            append("\n").append(c.getString(R.string.notification_source_in_app))
        }
        val channel = when { type == "recovered" -> Channels.RECOVERY; severity >= 3 -> Channels.CRITICAL; severity == 2 -> Channels.DANGER; else -> Channels.WARNING }
        post(deviceId, type, channel, c.getString(titleRes), body, severity)
    }

    fun post(deviceId: String, tagType: String, channel: String, title: String, body: String, severity: Int) {
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(title)
            .setContentText(body.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(if (severity >= 2) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(if (severity >= 2) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
            .setColor(context.getColor(when (severity) { 3 -> R.color.sg_critical; 2 -> R.color.sg_red; 1 -> R.color.sg_amber; else -> R.color.sg_emerald }))
            .setAutoCancel(true)
            .setContentIntent(deviceIntent(context, deviceId))
            .build()
        // One notification per device+type: updates replace instead of stacking (anti-spam).
        runCatching { NotificationManagerCompat.from(context).notify("$deviceId/$tagType", 1, n) }
    }

    private fun channelFor(t: AlertType, sev: Int) = when (t) {
        AlertType.CONNECTION_LOST, AlertType.CONNECTION_RESTORED -> Channels.CONNECTIVITY
        AlertType.ALARM_CLEARED -> Channels.RECOVERY
        else -> when { sev >= 3 -> Channels.CRITICAL; sev == 2 -> Channels.DANGER; else -> Channels.WARNING }
    }
}

fun alertTitle(t: AlertType, sev: Int): Int = when (t) {
    AlertType.SMOKE_WARNING -> R.string.alert_smoke_warning
    AlertType.SMOKE_ALARM -> if (sev >= 3) R.string.alert_smoke_critical else R.string.alert_smoke_danger
    AlertType.WATER_ALARM -> R.string.alert_water
    AlertType.HUMIDITY_ALARM -> R.string.alert_humidity
    AlertType.TEMPERATURE_ALARM -> R.string.alert_temperature
    AlertType.SENSOR_FAILURE -> R.string.alert_sensor_error
    AlertType.SEVERITY_ESCALATION -> R.string.alert_escalation
    AlertType.ALARM_CLEARED -> R.string.alert_recovered
    AlertType.CONNECTION_LOST -> R.string.alert_connection_lost
    AlertType.CONNECTION_RESTORED -> R.string.alert_connection_restored
    AlertType.DEVICE_RESTARTED -> R.string.alert_device_restarted
}

fun cloudTitle(type: String): Int = when (type) {
    "smoke_warning" -> R.string.alert_smoke_warning
    "smoke_danger" -> R.string.alert_smoke_danger
    "smoke_critical" -> R.string.alert_smoke_critical
    "water_leak" -> R.string.alert_water
    "high_humidity" -> R.string.alert_humidity
    "high_temperature" -> R.string.alert_temperature
    "sensor_error" -> R.string.alert_sensor_error
    "recovered" -> R.string.alert_recovered
    "device_offline" -> R.string.alert_device_offline
    "device_reconnected" -> R.string.alert_connection_restored
    else -> R.string.alert_generic
}
