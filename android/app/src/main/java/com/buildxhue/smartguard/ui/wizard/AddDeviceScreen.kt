package com.buildxhue.smartguard.ui.wizard

import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.SmartGuardApp
import com.buildxhue.smartguard.data.ble.BlePermissions
import com.buildxhue.smartguard.data.ble.BlePhase
import com.buildxhue.smartguard.data.ble.ClaimInfo
import com.buildxhue.smartguard.ui.components.InlineNotice
import com.buildxhue.smartguard.ui.components.KeyValue
import com.buildxhue.smartguard.ui.components.PrimaryButton
import com.buildxhue.smartguard.ui.components.SecondaryButton
import com.buildxhue.smartguard.ui.components.SgCard
import com.buildxhue.smartguard.ui.components.TopBar
import com.buildxhue.smartguard.ui.icons.SgIcons
import com.buildxhue.smartguard.ui.local.scanErrorText
import com.buildxhue.smartguard.ui.local.signalLabel
import com.buildxhue.smartguard.ui.theme.Sg
import com.google.firebase.database.DatabaseException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class WizardStep { INTRO, SCAN, PAIR, IDENTITY, WIFI, NAME, CLAIM, VERIFY, DONE }

class WizardViewModel(app: Application) : AndroidViewModel(app) {
    val c = (app as SmartGuardApp).container
    var step by mutableStateOf(WizardStep.INTRO); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var errorRes by mutableStateOf<Int?>(null); private set
    var claim by mutableStateOf<ClaimInfo?>(null); private set
    var networks by mutableStateOf<List<Triple<String, Int, Boolean>>?>(null); private set
    var wifiResult by mutableStateOf<String?>(null); private set
    var claimWaitSeconds by mutableStateOf(0); private set
    var name by mutableStateOf("")
    var location by mutableStateOf("")

    private fun fail(res: Int, detail: String? = null) { errorRes = res; error = detail; busy = false }
    private fun clear() { errorRes = null; error = null }

    fun begin() { clear(); step = WizardStep.SCAN; c.bleScanner.start() }

    fun pick(address: String, deviceName: String?) {
        clear(); c.bleScanner.stop(); step = WizardStep.PAIR; busy = true
        c.live.connectBle(address, deviceName)
        viewModelScope.launch {
            val st = withTimeoutOrNull(25_000) { c.ble.state.first { it.phase == BlePhase.CONNECTED || it.phase == BlePhase.FAILED } }
            if (st?.phase != BlePhase.CONNECTED) return@launch fail(R.string.wiz_err_connect, c.ble.state.value.error)
            if (!c.ble.ensurePaired()) return@launch fail(R.string.wiz_err_pair)
            busy = false
            identify()
        }
    }

    fun identify() {
        clear(); step = WizardStep.IDENTITY; busy = true
        viewModelScope.launch {
            val info = c.ble.requestClaimInfo() ?: return@launch fail(R.string.wiz_err_identity)
            claim = info
            busy = false
            if (!info.cloudProvisioned) fail(R.string.wiz_err_not_provisioned)
        }
    }

    fun toWifi() {
        clear(); step = WizardStep.WIFI; busy = true; networks = null
        viewModelScope.launch {
            networks = c.ble.scanWifi() ?: emptyList()
            busy = false
        }
    }

    fun rescanWifi() = toWifi()

    fun sendWifi(ssid: String, password: String) {
        clear(); busy = true; wifiResult = null
        viewModelScope.launch {
            val r = c.ble.provisionWifi(ssid, password)
            wifiResult = r
            busy = false
            if (r == "connected") step = WizardStep.NAME else fail(if (r == "invalid") R.string.wiz_err_wifi_invalid else R.string.wiz_err_wifi_failed)
        }
    }

    fun skipWifi() { clear(); step = WizardStep.NAME }

    fun claimNow() {
        val info = claim ?: return
        clear(); step = WizardStep.CLAIM; busy = true
        viewModelScope.launch {
            val u = runCatching { c.cloud.refreshUser() }.getOrNull()
            if (u == null) return@launch fail(R.string.wiz_err_signin)
            if (!u.emailVerified) return@launch fail(R.string.wiz_err_verify_email)
            // The device registers its claim code right after it reaches the cloud; retry for up to 90 s.
            var lastErr: String? = null
            for (i in 0 until 18) {
                claimWaitSeconds = i * 5
                val r = runCatching { c.cloud.claimDevice(info.deviceId, info.claimCode, name.ifBlank { "Smart Guard" }, location) }
                if (r.isSuccess) { busy = false; verify(info.deviceId); return@launch }
                lastErr = r.exceptionOrNull()?.message
                if (r.exceptionOrNull() !is DatabaseException && r.exceptionOrNull()?.message?.contains("ermission") != true) break
                delay(5_000)
            }
            fail(R.string.wiz_err_claim, lastErr)
        }
    }

    private fun verify(deviceId: String) {
        step = WizardStep.VERIFY; busy = true
        viewModelScope.launch {
            val started = c.cloud.serverNow()
            val ok = withTimeoutOrNull(90_000) {
                c.cloud.device(deviceId).filterNotNull().first { (it.latestServerTs ?: 0) >= started - 15_000 && it.latest != null }
            }
            busy = false
            if (ok != null) { step = WizardStep.DONE; c.live.watchCloud(deviceId) } else fail(R.string.wiz_err_no_telemetry)
        }
    }

    fun retryVerify() { claim?.let { verify(it.deviceId) } }
}

@Composable
fun AddDeviceScreen(onBack: () -> Unit, onDone: (String) -> Unit) {
    val vm: WizardViewModel = viewModel()
    val context = LocalContext.current
    val user by vm.c.cloud.user.collectAsStateWithLifecycle()
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.begin() }
    DisposableEffect(Unit) { onDispose { vm.c.bleScanner.stop() } }
    val steps = WizardStep.entries.size - 1

    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.add_device), onBack = onBack)
        LinearProgressIndicator(progress = { vm.step.ordinal / steps.toFloat() }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.wiz_step_of, vm.step.ordinal + 1, steps + 1), style = MaterialTheme.typography.labelMedium, color = Sg.colors.textMuted)
            when (vm.step) {
                WizardStep.INTRO -> {
                    StepTitle(stringResource(R.string.wiz_intro_title), stringResource(R.string.wiz_intro_body))
                    if (!vm.c.cloud.available) InlineNotice(stringResource(R.string.cloud_not_configured), Sg.colors.danger)
                    else if (user == null) InlineNotice(stringResource(R.string.wiz_err_signin), Sg.colors.danger)
                    listOf(R.string.wiz_req_1, R.string.wiz_req_2, R.string.wiz_req_3, R.string.wiz_req_4).forEach { Text("• " + stringResource(it), style = MaterialTheme.typography.bodyMedium) }
                    PrimaryButton(stringResource(R.string.start), {
                        if (BlePermissions.hasAll(context)) vm.begin() else perms.launch(BlePermissions.required())
                    }, enabled = vm.c.cloud.available && user != null)
                }
                WizardStep.SCAN -> {
                    val devices by vm.c.bleScanner.devices.collectAsStateWithLifecycle()
                    val scanning by vm.c.bleScanner.scanning.collectAsStateWithLifecycle()
                    val err by vm.c.bleScanner.error.collectAsStateWithLifecycle()
                    StepTitle(stringResource(R.string.wiz_scan_title), stringResource(R.string.wiz_scan_body))
                    if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
                    err?.let { InlineNotice(stringResource(scanErrorText(it)), Sg.colors.danger) }
                    devices.filter { it.isSmartGuard }.forEach { d ->
                        SgCard(onClick = { vm.pick(d.address, d.name) }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(SgIcons.Bluetooth, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) { Text(d.name ?: "BuildX-SmartGuard", style = MaterialTheme.typography.titleMedium); Text(d.address, style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted) }
                                Text("${d.rssi} dBm · " + stringResource(signalLabel(d.rssi)), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (devices.none { it.isSmartGuard } && !scanning) Text(stringResource(R.string.no_ble_found), color = Sg.colors.textMuted)
                    SecondaryButton(stringResource(R.string.scan_again), { vm.c.bleScanner.start() }, enabled = !scanning)
                }
                WizardStep.PAIR -> {
                    StepTitle(stringResource(R.string.wiz_pair_title), stringResource(R.string.wiz_pair_body))
                    SgCard { Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(SgIcons.Device, null, tint = Sg.colors.warning, modifier = Modifier.size(36.dp)); Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.wiz_pair_hint), style = MaterialTheme.typography.bodyMedium)
                    } }
                    if (vm.busy) CircularProgressIndicator()
                }
                WizardStep.IDENTITY -> {
                    StepTitle(stringResource(R.string.wiz_identity_title), stringResource(R.string.wiz_identity_body))
                    vm.claim?.let { info ->
                        SgCard { Column {
                            KeyValue(stringResource(R.string.device_id), info.deviceId)
                            KeyValue(stringResource(R.string.firmware), info.firmware ?: "—")
                            KeyValue(stringResource(R.string.cloud_credentials), stringResource(if (info.cloudProvisioned) R.string.present else R.string.missing))
                        } }
                        if (info.cloudProvisioned) PrimaryButton(stringResource(R.string.next), { vm.toWifi() })
                    }
                    if (vm.busy) CircularProgressIndicator()
                }
                WizardStep.WIFI -> WifiStep(vm)
                WizardStep.NAME -> {
                    StepTitle(stringResource(R.string.wiz_name_title), stringResource(R.string.wiz_name_body))
                    OutlinedTextField(vm.name, { vm.name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.device_name)) }, singleLine = true)
                    OutlinedTextField(vm.location, { vm.location = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.location_room)) }, singleLine = true)
                    PrimaryButton(stringResource(R.string.wiz_claim), { vm.claimNow() }, enabled = vm.name.isNotBlank())
                }
                WizardStep.CLAIM -> {
                    StepTitle(stringResource(R.string.wiz_claim_title), stringResource(R.string.wiz_claim_body))
                    if (vm.busy) { CircularProgressIndicator(); if (vm.claimWaitSeconds > 0) Text(stringResource(R.string.wiz_waiting_device, vm.claimWaitSeconds), color = Sg.colors.textMuted) }
                    if (!vm.busy && vm.errorRes != null) PrimaryButton(stringResource(R.string.retry), { vm.claimNow() })
                }
                WizardStep.VERIFY -> {
                    StepTitle(stringResource(R.string.wiz_verify_title), stringResource(R.string.wiz_verify_body))
                    if (vm.busy) CircularProgressIndicator() else PrimaryButton(stringResource(R.string.retry), { vm.retryVerify() })
                }
                WizardStep.DONE -> {
                    Icon(SgIcons.Check, null, tint = Sg.colors.normal, modifier = Modifier.size(56.dp))
                    StepTitle(stringResource(R.string.wiz_done_title), stringResource(R.string.wiz_done_body))
                    PrimaryButton(stringResource(R.string.open_dashboard), { vm.claim?.let { onDone(it.deviceId) } })
                }
            }
            vm.errorRes?.let { InlineNotice(stringResource(it) + (vm.error?.let { d -> "\n($d)" } ?: ""), Sg.colors.danger) }
            if (vm.errorRes != null && vm.step in listOf(WizardStep.PAIR, WizardStep.IDENTITY)) SecondaryButton(stringResource(R.string.start_over), { vm.begin() })
        }
    }
}

@Composable
private fun WifiStep(vm: WizardViewModel) {
    var selected by remember { mutableStateOf<String?>(null) }
    var manualSsid by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val linkStatus by vm.c.ble.linkStatus.collectAsStateWithLifecycle()
    StepTitle(stringResource(R.string.wiz_wifi_title), stringResource(R.string.wiz_wifi_body))
    if (linkStatus?.wifiConnected == true) {
        InlineNotice(stringResource(R.string.wiz_wifi_already), Sg.colors.normal)
        SecondaryButton(stringResource(R.string.wiz_keep_wifi), { vm.skipWifi() })
    }
    val nets = vm.networks
    if (nets == null || vm.busy && vm.wifiResult == null && selected == null) CircularProgressIndicator()
    nets?.forEach { (ssid, rssi, secure) ->
        SgCard(onClick = { selected = ssid; manualSsid = "" }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(SgIcons.Wifi, null, tint = if (selected == ssid) MaterialTheme.colorScheme.primary else Sg.colors.textMuted)
                Spacer(Modifier.width(12.dp))
                Text(ssid, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("$rssi dBm${if (secure) " · 🔒" else ""}", style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
            }
        }
    }
    TextButton({ vm.rescanWifi() }) { Text(stringResource(R.string.scan_again)) }
    OutlinedTextField(manualSsid, { manualSsid = it.take(32); if (it.isNotEmpty()) selected = null }, Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.wifi_ssid_manual)) }, singleLine = true)
    OutlinedTextField(password, { password = it.take(64) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.wifi_password)) },
        singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        supportingText = { Text(stringResource(R.string.wifi_password_note)) })
    val ssid = selected ?: manualSsid.takeIf { it.isNotBlank() }
    PrimaryButton(stringResource(R.string.wiz_send_wifi), { ssid?.let { vm.sendWifi(it, password) } },
        enabled = ssid != null && (password.isEmpty() || password.length >= 8), loading = vm.busy && selected != null)
    Text(stringResource(R.string.wifi_24ghz_note), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
}

@Composable
private fun StepTitle(title: String, body: String) {
    Text(title, style = MaterialTheme.typography.headlineSmall)
    Text(body, style = MaterialTheme.typography.bodyMedium, color = Sg.colors.textMuted)
    Spacer(Modifier.height(4.dp))
}
