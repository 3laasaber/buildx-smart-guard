package com.buildxhue.smartguard.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.core.alarm.Condition
import com.buildxhue.smartguard.core.alarm.DisplayState
import com.buildxhue.smartguard.core.alarm.LinkPhase
import com.buildxhue.smartguard.core.alarm.MuteCommandState
import com.buildxhue.smartguard.core.alarm.MuteEligibility
import com.buildxhue.smartguard.core.alarm.MuteRequest
import com.buildxhue.smartguard.core.analytics.Formatters
import com.buildxhue.smartguard.core.protocol.BleProtocol
import com.buildxhue.smartguard.data.repo.LiveMode
import com.buildxhue.smartguard.ui.MainViewModel
import com.buildxhue.smartguard.ui.common.ago
import com.buildxhue.smartguard.ui.common.oneDecimal
import com.buildxhue.smartguard.ui.common.stateTitle
import com.buildxhue.smartguard.ui.components.InlineNotice
import com.buildxhue.smartguard.ui.components.KeyValue
import com.buildxhue.smartguard.ui.components.MetricTile
import com.buildxhue.smartguard.ui.components.Pill
import com.buildxhue.smartguard.ui.components.PrimaryButton
import com.buildxhue.smartguard.ui.components.SecondaryButton
import com.buildxhue.smartguard.ui.components.SectionHeader
import com.buildxhue.smartguard.ui.components.SgCard
import com.buildxhue.smartguard.ui.components.StatusBanner
import com.buildxhue.smartguard.ui.components.TopBar
import com.buildxhue.smartguard.ui.components.stateColor
import com.buildxhue.smartguard.ui.icons.SgIcons
import com.buildxhue.smartguard.ui.navigation.Routes
import com.buildxhue.smartguard.ui.theme.Sg
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceScreen(vm: MainViewModel, nav: NavController, id: String) {
    val live by vm.live.collectAsStateWithLifecycle()
    val ble by vm.c.ble.state.collectAsStateWithLifecycle()
    val linkStatus by vm.c.ble.linkStatus.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }

    LaunchedEffect(id) {
        when {
            id == "demo" -> if (live.mode != LiveMode.DEMO) vm.c.live.startDemo()
            id.startsWith("ble:") || id == "local" -> Unit  // started from the Nearby screen
            // Prefer an active local session for the same device; otherwise watch the cloud.
            !(live.mode == LiveMode.BLE || live.mode == LiveMode.LOCAL) || live.deviceId != id -> vm.c.live.watchCloud(id)
        }
        vm.update { it.copy(lastDeviceId = id) }
    }

    val s = live.status
    val p = live.packet
    val fresh = s.isFresh
    val age = live.receivedAtMs?.let { now - it }

    val title = when (s.state) {
        DisplayState.NORMAL -> stringResource(R.string.system_normal)
        else -> stateTitle(s.state)
    }
    val subtitle = when (s.state) {
        DisplayState.WARMUP -> stringResource(R.string.warmup_remaining, p?.warmupRemainingSeconds ?: 0)
        DisplayState.STALE -> stringResource(R.string.stale_subtitle, ago(age))
        DisplayState.DISCONNECTED -> if (live.mode == LiveMode.CLOUD) stringResource(R.string.offline_subtitle_cloud, ago(age)) else stringResource(R.string.disconnected_subtitle)
        DisplayState.CONNECTING -> stringResource(R.string.connecting_subtitle)
        DisplayState.SENSOR_ERROR -> stringResource(R.string.sensor_error_subtitle)
        else -> if (p?.flags?.buzzerMuted == true) stringResource(R.string.muted_subtitle) else stringResource(R.string.updated_ago, ago(age))
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(live.deviceName ?: id, onBack = { nav.popBackStack() }) {
            if (live.mode == LiveMode.CLOUD) IconButton({ nav.navigate(Routes.manage(id)) }) { Icon(SgIcons.Settings, stringResource(R.string.manage_device)) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            StatusBanner(s.state, title, subtitle)
            if (live.error == "no_access") { Spacer(Modifier.height(8.dp)); InlineNotice(stringResource(R.string.no_access), Sg.colors.danger) }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val smokeAccent = when { p == null || !fresh -> Sg.colors.neutral; p.flags.smokeAlarm -> Sg.colors.danger; p.flags.smokeWarning -> Sg.colors.warning; p.isWarmingUp -> Sg.colors.warning; else -> MaterialTheme.colorScheme.onSurface }
                MetricTile(stringResource(R.string.smoke), p?.smokeRaw?.toString() ?: "—", stringResource(R.string.raw), SgIcons.Smoke, Modifier.weight(1f),
                    smokeAccent, caption = if (p?.isWarmingUp == true) stringResource(R.string.warming_up) else stringResource(R.string.not_ppm), dimmed = !fresh)
                val wAccent = if (p?.flags?.waterAlarm == true && fresh) severityAccent(p.severity.code) else MaterialTheme.colorScheme.onSurface
                MetricTile(stringResource(R.string.water), p?.waterPercent?.toString() ?: "—", "%", SgIcons.Drop, Modifier.weight(1f), wAccent, dimmed = !fresh)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricTile(stringResource(R.string.temperature), p?.temperatureC?.let { oneDecimal(it) } ?: "—", "°C", SgIcons.Thermometer, Modifier.weight(1f),
                    if (p?.temperatureAlarm == true && fresh) Sg.colors.warning else MaterialTheme.colorScheme.onSurface,
                    caption = if (p != null && p.temperatureC == null) stringResource(R.string.sensor_unavailable) else null, dimmed = !fresh)
                MetricTile(stringResource(R.string.humidity), p?.humidityPct?.let { it.toInt().toString() } ?: "—", "%", SgIcons.Humidity, Modifier.weight(1f),
                    if (p?.flags?.humidityAlarm == true && fresh) Sg.colors.warning else MaterialTheme.colorScheme.onSurface,
                    caption = if (p != null && p.humidityPct == null) stringResource(R.string.sensor_unavailable) else null, dimmed = !fresh)
            }
            if (!fresh && p != null) { Spacer(Modifier.height(8.dp)); InlineNotice(stringResource(R.string.values_last_known)) }

            // Active alarms / conditions
            SectionHeader(stringResource(R.string.active_conditions))
            val conds = s.conditions
            if (conds.isEmpty() || !fresh) Text(if (fresh) stringResource(R.string.no_active_alarms) else stringResource(R.string.unknown_while_stale),
                color = Sg.colors.textMuted, style = MaterialTheme.typography.bodyMedium)
            else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                conds.forEach { c -> Pill(stringResource(conditionLabel(c)), conditionColor(c)) }
            }

            // Mute
            SectionHeader(stringResource(R.string.buzzer))
            MuteCard(vm, live.mode)

            // Connection
            SectionHeader(stringResource(R.string.connection))
            SgCard {
                Column {
                    KeyValue(stringResource(R.string.method), stringResource(when (live.mode) {
                        LiveMode.CLOUD -> R.string.mode_cloud; LiveMode.BLE -> R.string.mode_ble; LiveMode.LOCAL -> R.string.mode_local
                        LiveMode.DEMO -> R.string.demo_mode; LiveMode.NONE -> R.string.none }))
                    KeyValue(stringResource(R.string.status), stateTitle(s.state), stateColor(s.state))
                    KeyValue(stringResource(R.string.last_update_label), ago(age))
                    p?.let { KeyValue(stringResource(R.string.uptime), Formatters.uptime(it.uptimeSeconds)) }
                    when (live.mode) {
                        LiveMode.CLOUD -> {
                            live.cloud?.rssi?.let { KeyValue(stringResource(R.string.wifi_signal), "$it dBm") }
                            live.cloud?.firmware?.let { KeyValue(stringResource(R.string.firmware), it) }
                        }
                        LiveMode.BLE -> {
                            ble.rssi?.let { KeyValue(stringResource(R.string.ble_signal), "$it dBm") }
                            linkStatus?.let { ls ->
                                KeyValue(stringResource(R.string.wifi), stringResource(if (ls.wifiConnected) R.string.connected else R.string.not_connected))
                                if (ls.wifiConnected) KeyValue(stringResource(R.string.wifi_signal), "${ls.rssi} dBm")
                                KeyValue(stringResource(R.string.cloud), stringResource(if (ls.cloudOnline) R.string.online else R.string.offline))
                            }
                            KeyValue(stringResource(R.string.packets), "${live.stats.received} / −${live.stats.missed} (${oneDecimal(live.stats.lossPercent)}%)")
                            if (live.link == LinkPhase.RECONNECTING) ble.nextRetryAtMs?.let { KeyValue(stringResource(R.string.reconnecting_in), "${((it - now) / 1000).coerceAtLeast(0)} s") }
                        }
                        else -> Unit
                    }
                }
            }

            SectionHeader(stringResource(R.string.tools))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolButton(SgIcons.Chart, stringResource(R.string.analytics), Modifier.weight(1f)) { nav.navigate(Routes.analytics(id)) }
                val canControl = (live.mode == LiveMode.CLOUD && live.cloud?.isOwner == true) || live.mode == LiveMode.BLE
                if (canControl) ToolButton(SgIcons.Sliders, stringResource(R.string.controls), Modifier.weight(1f)) { nav.navigate(Routes.controls(id)) }
                if (live.mode == LiveMode.BLE) ToolButton(SgIcons.Wrench, stringResource(R.string.calibration), Modifier.weight(1f)) { nav.navigate(Routes.calibration(id)) }
            }
            if (live.mode == LiveMode.CLOUD) {
                Spacer(Modifier.height(10.dp))
                SecondaryButton(stringResource(R.string.monitor_via_bluetooth), { nav.navigate(Routes.NEARBY) })
            }
            if (live.mode == LiveMode.BLE || live.mode == LiveMode.LOCAL || live.mode == LiveMode.DEMO) {
                Spacer(Modifier.height(10.dp))
                SecondaryButton(stringResource(R.string.disconnect), { vm.c.live.stop(); nav.popBackStack() })
            }
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.disclaimer_short), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun MuteCard(vm: MainViewModel, mode: LiveMode) {
    val live by vm.live.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val p = live.packet
    val muted = p?.flags?.buzzerMuted == true && live.status.isFresh
    val muteElig = vm.c.live.muteEligibility(MuteRequest.MUTE)
    val unmuteElig = vm.c.live.muteEligibility(MuteRequest.UNMUTE)
    SgCard {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (muted) SgIcons.Mute else SgIcons.Speaker, null, tint = if (muted) Sg.colors.warning else Sg.colors.textMuted)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(if (muted) R.string.buzzer_muted else R.string.buzzer_active), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.mute_rule, BleProtocol.FIRMWARE_MUTE_SECONDS), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
            Spacer(Modifier.height(10.dp))
            val st = live.mute
            val busy = st is MuteCommandState.Sending || st is MuteCommandState.AwaitingConfirmation
            if (muted) SecondaryButton(stringResource(R.string.unmute), { scope.launch { vm.c.live.requestMute(MuteRequest.UNMUTE) } }, enabled = unmuteElig == MuteEligibility.ALLOWED && !busy)
            else PrimaryButton(stringResource(R.string.mute_warning), { scope.launch { vm.c.live.requestMute(MuteRequest.MUTE) } }, enabled = muteElig == MuteEligibility.ALLOWED, loading = busy)
            val msg = when (st) {
                is MuteCommandState.AwaitingConfirmation -> R.string.mute_waiting
                is MuteCommandState.Confirmed -> R.string.mute_confirmed
                is MuteCommandState.NotApplied -> R.string.mute_not_applied
                is MuteCommandState.Failed -> R.string.mute_failed
                else -> when (muteElig) {
                    MuteEligibility.NOT_WARNING_LEVEL -> if ((p?.severity?.code ?: 0) >= 2) R.string.mute_danger_blocked else null
                    MuteEligibility.DATA_STALE -> R.string.mute_stale
                    MuteEligibility.NOT_CONNECTED -> R.string.mute_not_connected
                    else -> null
                }
            }
            msg?.let { Spacer(Modifier.height(8.dp)); Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted) }
        }
    }
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    SgCard(modifier, onClick = onClick, padding = 14.dp) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 4.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun severityAccent(sev: Int): Color = when (sev) { 3 -> Sg.colors.critical; 2 -> Sg.colors.danger; else -> Sg.colors.warning }

fun conditionLabel(c: Condition): Int = when (c) {
    Condition.SMOKE_WARNING -> R.string.cond_smoke_warning
    Condition.SMOKE_ALARM -> R.string.cond_smoke_alarm
    Condition.WATER_ALARM -> R.string.cond_water
    Condition.HUMIDITY_ALARM -> R.string.cond_humidity
    Condition.TEMPERATURE_ALARM -> R.string.cond_temperature
    Condition.MQ2_WARMUP -> R.string.cond_warmup
    Condition.CLIMATE_SENSOR_INVALID -> R.string.cond_climate_invalid
    Condition.SENSOR_FIELD_INVALID -> R.string.cond_field_invalid
    Condition.BUZZER_MUTED -> R.string.cond_muted
}

@Composable
private fun conditionColor(c: Condition): Color = when (c) {
    Condition.SMOKE_ALARM, Condition.WATER_ALARM -> Sg.colors.danger
    Condition.BUZZER_MUTED -> Sg.colors.neutral
    else -> Sg.colors.warning
}
