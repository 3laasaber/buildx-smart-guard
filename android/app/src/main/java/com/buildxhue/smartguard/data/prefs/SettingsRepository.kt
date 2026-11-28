package com.buildxhue.smartguard.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, DARK, LIGHT }

data class AppSettings(
    val onboardingDone: Boolean = false,
    val localOnly: Boolean = false,
    val theme: ThemeMode = ThemeMode.DARK,
    val notificationsEnabled: Boolean = true,
    val notifyWarnings: Boolean = true,
    val notifyDanger: Boolean = true,
    val notifyConnectivity: Boolean = true,
    val notifyRecovery: Boolean = true,
    val notifySensorErrors: Boolean = true,
    /** Watch cloud alerts from a foreground service (fallback when no push backend is deployed). */
    val inAppCloudMonitoring: Boolean = true,
    /** Owner confirmed the Cloud Functions push backend is deployed (Blaze) — avoids duplicate alerts. */
    val pushBackendDeployed: Boolean = false,
    val autoReconnect: Boolean = true,
    val backgroundBleMonitoring: Boolean = true,
    val retentionDays: Int = 30,
    val lastDeviceId: String? = null,
)

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private object K {
        val onboarding = booleanPreferencesKey("onboarding_done")
        val localOnly = booleanPreferencesKey("local_only")
        val theme = stringPreferencesKey("theme")
        val notif = booleanPreferencesKey("notif_enabled")
        val nWarn = booleanPreferencesKey("notif_warnings")
        val nDanger = booleanPreferencesKey("notif_danger")
        val nConn = booleanPreferencesKey("notif_connectivity")
        val nRec = booleanPreferencesKey("notif_recovery")
        val nSens = booleanPreferencesKey("notif_sensor")
        val inApp = booleanPreferencesKey("in_app_cloud")
        val push = booleanPreferencesKey("push_backend")
        val reconnect = booleanPreferencesKey("auto_reconnect")
        val bg = booleanPreferencesKey("bg_ble")
        val retention = intPreferencesKey("retention_days")
        val lastDevice = stringPreferencesKey("last_device")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p -> p.toSettings() }

    private fun Preferences.toSettings() = AppSettings(
        onboardingDone = this[K.onboarding] ?: false,
        localOnly = this[K.localOnly] ?: false,
        theme = this[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK,
        notificationsEnabled = this[K.notif] ?: true,
        notifyWarnings = this[K.nWarn] ?: true,
        notifyDanger = this[K.nDanger] ?: true,
        notifyConnectivity = this[K.nConn] ?: true,
        notifyRecovery = this[K.nRec] ?: true,
        notifySensorErrors = this[K.nSens] ?: true,
        inAppCloudMonitoring = this[K.inApp] ?: true,
        pushBackendDeployed = this[K.push] ?: false,
        autoReconnect = this[K.reconnect] ?: true,
        backgroundBleMonitoring = this[K.bg] ?: true,
        retentionDays = this[K.retention] ?: 30,
        lastDeviceId = this[K.lastDevice],
    )

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val n = transform(p.toSettings())
            p[K.onboarding] = n.onboardingDone
            p[K.localOnly] = n.localOnly
            p[K.theme] = n.theme.name
            p[K.notif] = n.notificationsEnabled
            p[K.nWarn] = n.notifyWarnings
            p[K.nDanger] = n.notifyDanger
            p[K.nConn] = n.notifyConnectivity
            p[K.nRec] = n.notifyRecovery
            p[K.nSens] = n.notifySensorErrors
            p[K.inApp] = n.inAppCloudMonitoring
            p[K.push] = n.pushBackendDeployed
            p[K.reconnect] = n.autoReconnect
            p[K.bg] = n.backgroundBleMonitoring
            p[K.retention] = n.retentionDays
            if (n.lastDeviceId != null) p[K.lastDevice] = n.lastDeviceId else p.remove(K.lastDevice)
        }
    }
}
