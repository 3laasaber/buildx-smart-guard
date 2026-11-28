package com.buildxhue.smartguard.ui.notifications

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.core.remote.NotificationItem
import com.buildxhue.smartguard.ui.MainViewModel
import com.buildxhue.smartguard.ui.common.dateTime
import com.buildxhue.smartguard.ui.common.severityName
import com.buildxhue.smartguard.ui.components.Dot
import com.buildxhue.smartguard.ui.components.EmptyState
import com.buildxhue.smartguard.ui.components.InlineNotice
import com.buildxhue.smartguard.ui.components.SgCard
import com.buildxhue.smartguard.ui.components.TopBar
import com.buildxhue.smartguard.ui.components.severityColor
import com.buildxhue.smartguard.ui.icons.SgIcons
import com.buildxhue.smartguard.ui.navigation.Routes
import com.buildxhue.smartguard.ui.theme.Sg

@Composable
fun NotificationsScreen(vm: MainViewModel, nav: NavController) {
    val context = LocalContext.current
    val user by vm.user.collectAsStateWithLifecycle()
    val items by vm.notifications.collectAsStateWithLifecycle()
    val localEvents by remember { vm.c.history.events(null) }.collectAsState(initial = emptyList())
    val settings by vm.settings.collectAsStateWithLifecycle()
    var sev by rememberSaveable { mutableStateOf(-1) }
    var sensor by rememberSaveable { mutableStateOf("all") }
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    val unread = items.count { !it.read }

    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.notifications_title)) {
            if (unread > 0) TextButton({ items.filter { !it.read }.forEach { vm.markRead(it.id) } }) { Text(stringResource(R.string.mark_all_read)) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(unreadOnly, { unreadOnly = !unreadOnly }, label = { Text(stringResource(R.string.unread_count, unread)) })
            listOf(-1 to R.string.all, 3 to R.string.state_critical, 2 to R.string.state_danger, 1 to R.string.state_warning, 0 to R.string.recovery)
                .forEach { (v, l) -> FilterChip(sev == v, { sev = v }, label = { Text(stringResource(l)) }) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("all" to R.string.all_sensors, "smoke" to R.string.smoke, "water" to R.string.water, "climate" to R.string.climate,
                "connectivity" to R.string.connectivity, "system" to R.string.system).forEach { (v, l) -> FilterChip(sensor == v, { sensor = v }, label = { Text(stringResource(l)) }) }
        }
        if (vm.cloudAvailable && user != null && settings?.pushBackendDeployed == false) {
            InlineNotice(stringResource(R.string.push_backend_note), modifier = Modifier.padding(horizontal = 16.dp))
        }
        val filtered = items.filter { n ->
            (!unreadOnly || !n.read) && (sev == -1 || (sev == 0 && n.isRecovery) || (sev > 0 && n.severity == sev && !n.isRecovery)) && (sensor == "all" || n.sensor == sensor)
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (user == null || !vm.cloudAvailable) {
                item { Text(stringResource(R.string.local_events_title), style = MaterialTheme.typography.titleMedium) }
                if (localEvents.isEmpty()) item { EmptyState(SgIcons.Bell, stringResource(R.string.no_notifications_title), stringResource(R.string.no_notifications_body)) }
                items(localEvents, key = { "l${it.id}" }) { e ->
                    SgCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Dot(severityColor(e.severity)); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.type.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() } + if (e.source == "DEMO") " · DEMO" else "", style = MaterialTheme.typography.titleSmall)
                                Text(e.deviceId + " · " + dateTime(context, e.timestampMs), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
                            }
                        }
                    }
                }
            } else {
                if (filtered.isEmpty()) item { EmptyState(SgIcons.Bell, stringResource(R.string.no_notifications_title), stringResource(R.string.no_notifications_body)) }
                items(filtered, key = { it.id }) { n -> NotificationRow(n) { vm.markRead(n.id); nav.navigate(Routes.device(n.deviceId)) } }
            }
        }
    }
}

@Composable
private fun NotificationRow(n: NotificationItem, onClick: () -> Unit) {
    val context = LocalContext.current
    SgCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.Top) {
            Dot(if (n.isRecovery) Sg.colors.normal else severityColor(n.severity), 10.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(n.title, style = MaterialTheme.typography.titleSmall, fontWeight = if (n.read) FontWeight.Normal else FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (!n.read) Dot(MaterialTheme.colorScheme.primary, 8.dp)
                }
                Text(n.deviceName + " · " + dateTime(context, n.ts), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
                Text(n.body, style = MaterialTheme.typography.bodySmall, maxLines = 3)
                if (!n.isRecovery) Text(severityName(n.severity), style = MaterialTheme.typography.labelSmall, color = severityColor(n.severity))
            }
        }
    }
}
