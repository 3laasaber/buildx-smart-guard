package com.buildxhue.smartguard.ui

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.buildxhue.smartguard.SmartGuardApp
import com.buildxhue.smartguard.core.remote.NotificationItem
import com.buildxhue.smartguard.data.cloud.DeviceSummary
import com.buildxhue.smartguard.data.prefs.AppSettings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val c = (app as SmartGuardApp).container

    val settings: StateFlow<AppSettings?> = c.settings.settings.map<AppSettings, AppSettings?> { it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val user = c.cloud.user
    val cloudAvailable = c.cloud.available
    val cloudConnected = c.cloud.connected
    /** null while loading. */
    val devices: StateFlow<List<DeviceSummary>?> = c.cloud.devices().map<List<DeviceSummary>, List<DeviceSummary>?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val notifications: StateFlow<List<NotificationItem>> = c.cloud.notifications()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val live = c.live.state

    fun update(t: (AppSettings) -> AppSettings) = viewModelScope.launch { c.settings.update(t) }

    fun setLanguage(tag: String) {
        AppCompatDelegate.setApplicationLocales(if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag))
        viewModelScope.launch { c.cloud.setLanguage(if (tag == "ar") "ar" else "en") }
    }

    fun currentLanguage(): String = AppCompatDelegate.getApplicationLocales().toLanguageTags().take(2)

    fun signOut() = viewModelScope.launch { c.live.stop(); c.cloud.signOut() }
    fun markRead(id: String) = viewModelScope.launch { runCatching { c.cloud.markRead(id) } }
    fun deleteNotification(id: String) = viewModelScope.launch { runCatching { c.cloud.deleteNotification(id) } }

    fun syncNotificationPrefs(s: AppSettings) = viewModelScope.launch {
        runCatching {
            c.cloud.saveNotificationPrefs(mapOf(
                "enabled" to s.notificationsEnabled, "warnings" to s.notifyWarnings, "danger" to s.notifyDanger,
                "connectivity" to s.notifyConnectivity, "recovery" to s.notifyRecovery, "sensorErrors" to s.notifySensorErrors,
            ))
        }
    }
}
