package com.buildxhue.smartguard.ui.controls

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.SmartGuardApp
import com.buildxhue.smartguard.core.remote.AckParser
import com.buildxhue.smartguard.core.remote.CommandStatus
import com.buildxhue.smartguard.core.remote.CommandTracker
import com.buildxhue.smartguard.core.remote.CommandType
import com.buildxhue.smartguard.core.remote.ConfigGroup
import com.buildxhue.smartguard.core.remote.ConfigProblem
import com.buildxhue.smartguard.core.remote.ConfigValidator
import com.buildxhue.smartguard.core.remote.DeviceConfigSpec
import com.buildxhue.smartguard.core.remote.RemoteCommand
import com.buildxhue.smartguard.data.repo.LiveMode
import com.buildxhue.smartguard.ui.components.InlineNotice
import com.buildxhue.smartguard.ui.components.PrimaryButton
import com.buildxhue.smartguard.ui.components.SecondaryButton
import com.buildxhue.smartguard.ui.components.SectionHeader
import com.buildxhue.smartguard.ui.components.SgCard
import com.buildxhue.smartguard.ui.components.TopBar
import com.buildxhue.smartguard.ui.theme.Sg
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ControlsViewModel(app: Application) : AndroidViewModel(app) {
    val c = (app as SmartGuardApp).container
    var tracker by mutableStateOf<CommandTracker?>(null); private set
    var trackerVersion by mutableStateOf(0); private set
    var bleConfig by mutableStateOf<Map<String, Long>?>(null); private set
    var bleAuthNeeded by mutableStateOf(false); private set
    var loading by mutableStateOf(false); private set
    private var deviceId = ""

    val isBle get() = c.live.state.value.mode == LiveMode.BLE

    fun init(id: String) {
        deviceId = id
        if (isBle) loadBle()
        else viewModelScope.launch {
            c.cloud.acks(id).collect { acks -> tracker?.let { t -> acks[t.command.id]?.let { t.onAck(it); trackerVersion++ } } }
        }
        viewModelScope.launch {  // BLE acks
            c.ble.messages.collect { (uuid, obj) ->
                if (uuid != c.ble.ACK) return@collect
                val t = tracker ?: return@collect
                AckParser.parse(t.command.id, obj)?.let { t.onAck(it); trackerVersion++ }
                if (t.status == CommandStatus.APPLIED) loadBle()
            }
        }
        viewModelScope.launch { while (isActive) { delay(1000); tracker?.let { it.onTick(now()); trackerVersion++ } } }
    }

    private fun now() = if (isBle) System.currentTimeMillis() else c.cloud.serverNow()

    fun loadBle() {
        loading = true
        viewModelScope.launch {
            val paired = c.ble.ensurePaired()
            bleAuthNeeded = !paired
            if (paired) bleConfig = c.ble.readConfig()
            loading = false
        }
    }

    fun send(type: CommandType, payload: Map<String, Int> = emptyMap(), baseRevision: Long? = null) {
        val id = c.live.state.value.deviceId ?: deviceId
        val cmd = RemoteCommand.create(id, type, now(), payload, baseRevision)
        val t = CommandTracker(cmd); tracker = t; trackerVersion++
        viewModelScope.launch {
            if (isBle) {
                val ok = c.ble.sendCommand(cmd)
                t.onWriteResult(ok, deviceOnline = true, if (ok) null else "ble_write_failed")
            } else {
                val online = c.live.state.value.cloud?.isOnline(c.cloud.serverNow()) == true
                val r = runCatching { c.cloud.sendCommand(cmd) }
                t.onWriteResult(r.isSuccess, online, r.exceptionOrNull()?.message)
            }
            trackerVersion++
        }
    }
}

@Composable
fun ControlsScreen(id: String, nav: NavController) {
    val vm: ControlsViewModel = viewModel()
    val live by vm.c.live.state.collectAsStateWithLifecycle()
    LaunchedEffect(id) { vm.init(id) }
    val current: Map<String, Long> = (if (vm.isBle) vm.bleConfig else live.cloud?.config) ?: emptyMap()
    val revision = if (vm.isBle) vm.bleConfig?.get("revision") else live.cloud?.configRevision
    val edits = remember { mutableStateMapOf<String, String>() }
    var confirmDefaults by remember { mutableStateOf(false) }
    val local = vm.isBle
    @Suppress("UNUSED_VARIABLE") val v = vm.trackerVersion  // recompose on tracker changes

    val changes: Map<String, Int> = edits.mapNotNull { (k, s) -> s.toIntOrNull()?.let { k to it } }.filter { (k, v) -> current[k]?.toInt() != v }.toMap()
    val invalidText = edits.any { (_, s) -> s.isNotEmpty() && s.toIntOrNull() == null }
    val problem = ConfigValidator.validate(current.mapValues { it.value.toInt() }, changes, localAuthenticated = local)

    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.controls), onBack = { nav.popBackStack() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            InlineNotice(stringResource(R.string.controls_note))
            if (vm.loading) { Spacer(Modifier.height(12.dp)); CircularProgressIndicator() }
            if (vm.bleAuthNeeded) { Spacer(Modifier.height(8.dp)); InlineNotice(stringResource(R.string.ble_pair_required), Sg.colors.danger); SecondaryButton(stringResource(R.string.pair_now), { vm.loadBle() }) }
            if (current.isEmpty() && !vm.loading) { Spacer(Modifier.height(8.dp)); InlineNotice(stringResource(R.string.config_unknown)) }
            revision?.let { Text(stringResource(R.string.config_revision, it), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted, modifier = Modifier.padding(top = 8.dp)) }

            StatusCard(vm)

            ConfigGroup.entries.filter { it != ConfigGroup.CALIBRATION }.forEach { g ->
                SectionHeader(stringResource(groupLabel(g)))
                SgCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DeviceConfigSpec.FIELDS.filter { it.group == g }.forEach { f ->
                            val cur = current[f.key]
                            val text = edits[f.key] ?: cur?.toString() ?: ""
                            OutlinedTextField(text, { edits[f.key] = it.filter { ch -> ch.isDigit() }.take(5) }, Modifier.fillMaxWidth(), singleLine = true,
                                label = { Text(stringResource(fieldLabel(f.key))) },
                                suffix = { Text(f.unit) },
                                supportingText = { Text(stringResource(R.string.range_hint, f.min, f.max)) },
                                isError = (problem?.field == f.key) || (text.toIntOrNull()?.let { it < f.min || it > f.max } ?: false),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            problem?.takeIf { changes.isNotEmpty() }?.let { InlineNotice(stringResource(problemText(it.problem)), Sg.colors.danger) }
            Spacer(Modifier.height(8.dp))
            PrimaryButton(stringResource(R.string.apply_changes, changes.size), { vm.send(CommandType.CONFIG_SET, changes, revision) },
                enabled = changes.isNotEmpty() && problem == null && !invalidText && vm.tracker?.isFinal() != false)
            TextButton({ edits.clear() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.discard_changes)) }

            SectionHeader(stringResource(R.string.tests_and_reset))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(stringResource(R.string.led_test), { vm.send(CommandType.LED_TEST) }, Modifier.weight(1f))
                SecondaryButton(stringResource(R.string.buzzer_test), { vm.send(CommandType.BUZZER_TEST) }, Modifier.weight(1f))
            }
            Text(stringResource(R.string.tests_note), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(10.dp))
            SecondaryButton(stringResource(R.string.restore_defaults), { confirmDefaults = true })
            Text(stringResource(R.string.brightness_unsupported), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted, modifier = Modifier.padding(vertical = 12.dp))
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmDefaults) AlertDialog(
        onDismissRequest = { confirmDefaults = false },
        title = { Text(stringResource(R.string.restore_defaults)) },
        text = { Text(stringResource(R.string.restore_defaults_body)) },
        confirmButton = { TextButton({ confirmDefaults = false; edits.clear(); vm.send(CommandType.CONFIG_DEFAULTS) }) { Text(stringResource(R.string.restore)) } },
        dismissButton = { TextButton({ confirmDefaults = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun StatusCard(vm: ControlsViewModel) {
    val t = vm.tracker ?: return
    @Suppress("UNUSED_VARIABLE") val v = vm.trackerVersion
    val (res, color) = when (t.status) {
        CommandStatus.SENDING -> R.string.cmd_sending to Sg.colors.neutral
        CommandStatus.PENDING -> R.string.cmd_pending to Sg.colors.warning
        CommandStatus.APPLIED -> R.string.cmd_applied to Sg.colors.normal
        CommandStatus.REJECTED -> R.string.cmd_rejected to Sg.colors.danger
        CommandStatus.OFFLINE -> R.string.cmd_offline to Sg.colors.warning
        CommandStatus.TIMEOUT -> R.string.cmd_timeout to Sg.colors.danger
        CommandStatus.FAILED -> R.string.cmd_failed to Sg.colors.danger
    }
    Spacer(Modifier.height(10.dp))
    SgCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (t.status == CommandStatus.SENDING || t.status == CommandStatus.PENDING) CircularProgressIndicator(Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(stringResource(res), style = MaterialTheme.typography.titleSmall, color = color)
                Text(t.command.type.wire + (t.reason.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
            }
        }
    }
}

fun groupLabel(g: ConfigGroup): Int = when (g) {
    ConfigGroup.SMOKE -> R.string.group_smoke; ConfigGroup.WATER -> R.string.group_water; ConfigGroup.CLIMATE -> R.string.group_climate
    ConfigGroup.BUZZER -> R.string.group_buzzer; ConfigGroup.SAMPLING -> R.string.group_sampling; ConfigGroup.CLOUD -> R.string.group_cloud
    ConfigGroup.CALIBRATION -> R.string.calibration
}

fun fieldLabel(key: String): Int = when (key) {
    "smokeWarn" -> R.string.f_smoke_warn; "smokeDanger" -> R.string.f_smoke_danger; "smokeCritical" -> R.string.f_smoke_critical
    "smokeRecover" -> R.string.f_smoke_recover; "recoveryMs" -> R.string.f_recovery_ms
    "waterWarn" -> R.string.f_water_warn; "waterDanger" -> R.string.f_water_danger; "waterCritical" -> R.string.f_water_critical; "waterHyst" -> R.string.f_water_hyst
    "humidityAlarm" -> R.string.f_humidity_alarm; "humidityHyst" -> R.string.f_humidity_hyst; "tempWarn" -> R.string.f_temp_warn; "tempHyst" -> R.string.f_temp_hyst
    "warnBeepPeriodMs" -> R.string.f_beep_period; "muteSeconds" -> R.string.f_mute_seconds
    "smokeSampleMs" -> R.string.f_smoke_sample; "waterSampleMs" -> R.string.f_water_sample; "dhtSampleMs" -> R.string.f_dht_sample
    "cloudIntervalS" -> R.string.f_cloud_interval; "historyIntervalS" -> R.string.f_history_interval; "commandPollS" -> R.string.f_command_poll
    "waterDryRaw" -> R.string.f_water_dry; "waterWetRaw" -> R.string.f_water_wet; "smokeBaselineRaw" -> R.string.f_smoke_baseline
    else -> R.string.f_ap_always
}

fun problemText(p: ConfigProblem): Int = when (p) {
    ConfigProblem.UNKNOWN_FIELD -> R.string.cfg_err_unknown; ConfigProblem.OUT_OF_RANGE -> R.string.cfg_err_range
    ConfigProblem.SMOKE_ORDER -> R.string.cfg_err_smoke_order; ConfigProblem.WATER_ORDER -> R.string.cfg_err_water_order
    ConfigProblem.RECOVER_NOT_BELOW_WARN -> R.string.cfg_err_recover; ConfigProblem.CALIBRATION_SPAN -> R.string.cfg_err_span
    ConfigProblem.LOCAL_ONLY -> R.string.cfg_err_local
}
