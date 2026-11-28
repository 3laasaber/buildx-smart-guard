package com.buildxhue.smartguard.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.buildxhue.smartguard.BuildConfig
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.data.prefs.AppSettings
import com.buildxhue.smartguard.data.prefs.ThemeMode
import com.buildxhue.smartguard.service.MonitoringService
import com.buildxhue.smartguard.ui.MainViewModel
import com.buildxhue.smartguard.ui.components.DangerButton
import com.buildxhue.smartguard.ui.components.InlineNotice
import com.buildxhue.smartguard.ui.components.KeyValue
import com.buildxhue.smartguard.ui.components.SecondaryButton
import com.buildxhue.smartguard.ui.components.SectionHeader
import com.buildxhue.smartguard.ui.components.SgCard
import com.buildxhue.smartguard.ui.components.TopBar
import com.buildxhue.smartguard.ui.theme.Sg
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(vm: MainViewModel, onSignedOut: () -> Unit) {
    val context = LocalContext.current
    val s = vm.settings.collectAsStateWithLifecycle().value ?: AppSettings()
    val user by vm.user.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var joinOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var displayName by remember(user?.displayName) { mutableStateOf(user?.displayName ?: "") }
    fun set(t: (AppSettings) -> AppSettings) { vm.update(t); vm.syncNotificationPrefs(t(s)) }

    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.nav_settings))
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            message?.let { InlineNotice(it, Sg.colors.normal) }

            SectionHeader(stringResource(R.string.language))
            val lang = vm.currentLanguage()
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(lang.isEmpty(), { vm.setLanguage("") }, label = { Text(stringResource(R.string.system_default)) })
                FilterChip(lang == "en", { vm.setLanguage("en") }, label = { Text("English") })
                FilterChip(lang == "ar", { vm.setLanguage("ar") }, label = { Text("العربية") })
            }

            SectionHeader(stringResource(R.string.theme))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { m ->
                    FilterChip(s.theme == m, { vm.update { it.copy(theme = m) } }, label = { Text(stringResource(when (m) { ThemeMode.SYSTEM -> R.string.system_default; ThemeMode.DARK -> R.string.theme_dark; ThemeMode.LIGHT -> R.string.theme_light })) })
                }
            }

            SectionHeader(stringResource(R.string.notifications_title))
            SgCard { Column {
                Toggle(stringResource(R.string.pref_notifications), s.notificationsEnabled) { v -> set { it.copy(notificationsEnabled = v) } }
                Toggle(stringResource(R.string.pref_warnings), s.notifyWarnings, s.notificationsEnabled) { v -> set { it.copy(notifyWarnings = v) } }
                Toggle(stringResource(R.string.pref_danger), s.notifyDanger, s.notificationsEnabled) { v -> set { it.copy(notifyDanger = v) } }
                Toggle(stringResource(R.string.pref_connectivity), s.notifyConnectivity, s.notificationsEnabled) { v -> set { it.copy(notifyConnectivity = v) } }
                Toggle(stringResource(R.string.pref_recovery), s.notifyRecovery, s.notificationsEnabled) { v -> set { it.copy(notifyRecovery = v) } }
                Toggle(stringResource(R.string.pref_sensor_errors), s.notifySensorErrors, s.notificationsEnabled) { v -> set { it.copy(notifySensorErrors = v) } }
                Text(stringResource(R.string.critical_always_note), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
            } }
            Spacer(Modifier.height(8.dp))
            InlineNotice(stringResource(R.string.notifications_not_guaranteed))

            SectionHeader(stringResource(R.string.monitoring))
            SgCard { Column {
                Toggle(stringResource(R.string.pref_auto_reconnect), s.autoReconnect) { v -> vm.update { it.copy(autoReconnect = v) }; vm.c.ble.autoReconnect = v }
                Toggle(stringResource(R.string.pref_background_ble), s.backgroundBleMonitoring) { v -> vm.update { it.copy(backgroundBleMonitoring = v) } }
                if (vm.cloudAvailable) {
                    Toggle(stringResource(R.string.pref_in_app_cloud), s.inAppCloudMonitoring) { v ->
                        vm.update { it.copy(inAppCloudMonitoring = v) }
                        if (v) MonitoringService.start(context) else MonitoringService.stop(context)
                    }
                    Toggle(stringResource(R.string.pref_push_backend), s.pushBackendDeployed) { v -> vm.update { it.copy(pushBackendDeployed = v) } }
                    Text(stringResource(R.string.push_backend_explain), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
                }
            } }

            SectionHeader(stringResource(R.string.data_retention))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(7, 30, 90).forEach { d -> FilterChip(s.retentionDays == d, { vm.update { it.copy(retentionDays = d) }; scope.launch { vm.c.history.purge(d) } }, label = { Text(stringResource(R.string.days, d)) }) }
            }
            Text(stringResource(R.string.retention_note), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted, modifier = Modifier.padding(top = 6.dp))

            SectionHeader(stringResource(R.string.privacy_and_data))
            SgCard { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.privacy_text), style = MaterialTheme.typography.bodySmall)
                SecondaryButton(stringResource(R.string.export_data), {
                    scope.launch {
                        val uri = vm.c.history.exportAll(context)
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }, null))
                    }
                })
                SecondaryButton(stringResource(R.string.clear_local_data), { confirmClear = true })
            } }

            if (vm.cloudAvailable) {
                SectionHeader(stringResource(R.string.account))
                if (user == null) SecondaryButton(stringResource(R.string.sign_in_or_create), { vm.update { it.copy(localOnly = false) }; onSignedOut() })
                else SgCard { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    KeyValue(stringResource(R.string.auth_email), user?.email ?: "—")
                    KeyValue(stringResource(R.string.email_verified), stringResource(if (user?.emailVerified == true) R.string.yes else R.string.no))
                    OutlinedTextField(displayName, { displayName = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.auth_name)) }, singleLine = true)
                    TextButton({ scope.launch { runCatching { vm.c.cloud.updateDisplayName(displayName) }; message = context.getString(R.string.saved) } }) { Text(stringResource(R.string.save)) }
                    SecondaryButton(stringResource(R.string.join_shared_device), { joinOpen = true })
                    SecondaryButton(stringResource(R.string.auth_send_reset), { scope.launch { runCatching { vm.c.cloud.sendPasswordReset(user?.email ?: "") }; message = context.getString(R.string.auth_reset_sent) } })
                    SecondaryButton(stringResource(R.string.sign_out), { vm.signOut(); onSignedOut() })
                    DangerButton(stringResource(R.string.delete_account), { confirmDelete = true })
                } }
            }

            SectionHeader(stringResource(R.string.about))
            SgCard { Column {
                Text(stringResource(R.string.about_text), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                KeyValue(stringResource(R.string.app_version), BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")")
                KeyValue(stringResource(R.string.cloud), stringResource(if (vm.cloudAvailable) R.string.configured else R.string.not_configured))
                Text("https://buildxhue.com", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.heightIn(min = 48.dp).padding(vertical = 12.dp).clickable {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://buildxhue.com")))
                    })
                Text(stringResource(R.string.logo_note), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.disclaimer_full), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
            } }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (joinOpen) JoinDialog(onDismiss = { joinOpen = false }) { deviceId, code ->
        joinOpen = false
        scope.launch {
            message = runCatching { vm.c.cloud.acceptInvite(deviceId.trim(), code) }.fold({ context.getString(R.string.joined) }, { context.getString(R.string.join_failed) })
        }
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text(stringResource(R.string.delete_account)) },
        text = { Text(stringResource(R.string.delete_account_body)) },
        confirmButton = { TextButton({ confirmDelete = false; scope.launch {
            val r = runCatching { vm.c.cloud.deleteAccount() }
            if (r.isSuccess) onSignedOut() else message = context.getString(R.string.delete_account_relogin)
        } }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.cancel)) } })
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false }, title = { Text(stringResource(R.string.clear_local_data)) },
        text = { Text(stringResource(R.string.clear_local_body)) },
        confirmButton = { TextButton({ confirmClear = false; scope.launch { vm.c.history.clearAll(); message = context.getString(R.string.cleared) } }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton({ confirmClear = false }) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun Toggle(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), color = if (enabled) MaterialTheme.colorScheme.onSurface else Sg.colors.textMuted)
        Switch(checked, onChange, enabled = enabled)
    }
}

@Composable
private fun JoinDialog(onDismiss: () -> Unit, onJoin: (String, String) -> Unit) {
    var id by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.join_shared_device)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.join_desc), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(id, { id = it.trim().lowercase() }, label = { Text(stringResource(R.string.device_id)) }, singleLine = true)
            OutlinedTextField(code, { code = it.trim().uppercase().take(32) }, label = { Text(stringResource(R.string.invite_code)) }, singleLine = true)
        } },
        confirmButton = { TextButton({ onJoin(id, code) }, enabled = id.startsWith("sg-") && code.length >= 10) { Text(stringResource(R.string.join)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } })
}
