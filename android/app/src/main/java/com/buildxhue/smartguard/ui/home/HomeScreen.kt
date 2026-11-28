package com.buildxhue.smartguard.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.data.cloud.DeviceSummary
import com.buildxhue.smartguard.ui.MainViewModel
import com.buildxhue.smartguard.ui.common.ago
import com.buildxhue.smartguard.ui.common.cloudStatus
import com.buildxhue.smartguard.ui.common.stateTitle
import com.buildxhue.smartguard.ui.components.Dot
import com.buildxhue.smartguard.ui.components.EmptyState
import com.buildxhue.smartguard.ui.components.InlineNotice
import com.buildxhue.smartguard.ui.components.Pill
import com.buildxhue.smartguard.ui.components.PrimaryButton
import com.buildxhue.smartguard.ui.components.SectionHeader
import com.buildxhue.smartguard.ui.components.SgCard
import com.buildxhue.smartguard.ui.components.stateColor
import com.buildxhue.smartguard.ui.icons.SgIcons
import com.buildxhue.smartguard.ui.navigation.Routes
import com.buildxhue.smartguard.ui.theme.Sg
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(vm: MainViewModel, nav: NavController) {
    val user by vm.user.collectAsStateWithLifecycle()
    val devices by vm.devices.collectAsStateWithLifecycle()
    val connected by vm.cloudConnected.collectAsStateWithLifecycle()
    val offset by vm.c.cloud.serverOffsetMs.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                    Text(user?.displayName?.let { stringResource(R.string.hello_name, it) } ?: stringResource(R.string.home_subtitle),
                        style = MaterialTheme.typography.bodyMedium, color = Sg.colors.textMuted)
                }
                FilledTonalIconButton({ nav.navigate(Routes.ADD) }, Modifier.size(48.dp)) { Icon(SgIcons.Plus, stringResource(R.string.add_device)) }
            }
        }
        if (vm.cloudAvailable && user != null && !connected) item { InlineNotice(stringResource(R.string.cloud_offline_notice)) }
        if (user != null && user?.emailVerified == false) item {
            SgCard {
                Column {
                    Text(stringResource(R.string.verify_email_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.verify_email_body, user?.email ?: ""), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
                    Row {
                        TextButton({ scope.launch { runCatching { vm.c.cloud.resendVerification() } } }) { Text(stringResource(R.string.resend)) }
                        TextButton({ scope.launch { runCatching { vm.c.cloud.refreshUser() } } }) { Text(stringResource(R.string.i_verified)) }
                    }
                }
            }
        }

        if (vm.cloudAvailable && user != null) {
            item { SectionHeader(stringResource(R.string.my_devices)) }
            val list = devices
            when {
                list == null -> item { Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() } }
                list.isEmpty() -> item {
                    EmptyState(SgIcons.Device, stringResource(R.string.no_devices_title), stringResource(R.string.no_devices_body)) {
                        PrimaryButton(stringResource(R.string.add_device), { nav.navigate(Routes.ADD) })
                    }
                }
                else -> items(list, key = { it.id }) { d -> DeviceCard(d, now, offset, vm) { nav.navigate(Routes.device(d.id)) } }
            }
        }

        item { SectionHeader(stringResource(R.string.nearby_offline)) }
        item {
            SgCard(onClick = { nav.navigate(Routes.NEARBY) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(SgIcons.Bluetooth, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.connect_nearby), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.connect_nearby_desc), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
                    }
                    Icon(SgIcons.Chevron, null, tint = Sg.colors.textMuted)
                }
            }
        }
        item {
            SgCard(onClick = { vm.c.live.startDemo(); nav.navigate(Routes.device("demo")) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(SgIcons.Gauge, null, tint = Sg.colors.warning)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.demo_mode), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.demo_mode_desc), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
                    }
                    Icon(SgIcons.Chevron, null, tint = Sg.colors.textMuted)
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)); Text(stringResource(R.string.disclaimer_short), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted) }
    }
}

@Composable
private fun DeviceCard(d: DeviceSummary, now: Long, offset: Long, vm: MainViewModel, onClick: () -> Unit) {
    val status = cloudStatus(d, now + offset, offset)
    val color = stateColor(status.state)
    SgCard(onClick = onClick) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(color, 10.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.name, style = MaterialTheme.typography.titleMedium)
                    Text(listOf(d.location, stringResource(if (d.isOwner) R.string.role_owner else R.string.role_viewer)).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
                }
                Pill(stateTitle(status.state), color)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                val p = if (status.isFresh) d.latest else null
                Mini(SgIcons.Smoke, p?.smokeRaw?.toString() ?: "—")
                Mini(SgIcons.Drop, p?.waterPercent?.let { "$it%" } ?: "—")
                Mini(SgIcons.Thermometer, p?.temperatureC?.let { com.buildxhue.smartguard.ui.common.oneDecimal(it) + "°" } ?: "—")
                Mini(SgIcons.Humidity, p?.humidityPct?.let { "${it.toInt()}%" } ?: "—")
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.last_update, ago(d.latestServerTs?.let { now + offset - it })), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
        }
    }
}

@Composable
private fun Mini(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Sg.colors.textMuted, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.titleSmall)
    }
}
