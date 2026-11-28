package com.buildxhue.smartguard.ui.local

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.data.ble.BlePermissions
import com.buildxhue.smartguard.data.ble.BlePhase
import com.buildxhue.smartguard.data.ble.ScanError
import com.buildxhue.smartguard.data.ble.ScannedDevice
import com.buildxhue.smartguard.ui.MainViewModel
import com.buildxhue.smartguard.ui.components.InlineNotice
import com.buildxhue.smartguard.ui.components.PrimaryButton
import com.buildxhue.smartguard.ui.components.SecondaryButton
import com.buildxhue.smartguard.ui.components.SectionHeader
import com.buildxhue.smartguard.ui.components.SgCard
import com.buildxhue.smartguard.ui.components.TopBar
import com.buildxhue.smartguard.ui.icons.SgIcons
import com.buildxhue.smartguard.ui.theme.Sg

/** Direct local connections: BLE scan & connect, or the device's own Wi-Fi access point. */
@Composable
fun NearbyScreen(vm: MainViewModel, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val scanner = vm.c.bleScanner
    val devices by scanner.devices.collectAsStateWithLifecycle()
    val scanning by scanner.scanning.collectAsStateWithLifecycle()
    val error by scanner.error.collectAsStateWithLifecycle()
    val ble by vm.c.ble.state.collectAsStateWithLifecycle()
    var showAll by remember { mutableStateOf(false) }
    var apPass by remember { mutableStateOf("") }
    var connectingTo by remember { mutableStateOf<String?>(null) }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { scanner.start() }

    LaunchedEffect(Unit) { if (BlePermissions.hasAll(context)) scanner.start() }
    DisposableEffect(Unit) { onDispose { scanner.stop() } }
    LaunchedEffect(ble.phase, connectingTo) {
        val target = connectingTo ?: return@LaunchedEffect
        if (ble.phase == BlePhase.CONNECTED && ble.address == target) { connectingTo = null; onOpen(ble.deviceId ?: "ble:$target") }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.connect_nearby), onBack = onBack)
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.bluetooth_devices), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text(stringResource(R.string.show_all), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
                    Spacer(Modifier.width(6.dp))
                    Switch(showAll, { showAll = it })
                }
                if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            }
            error?.let { e -> item { InlineNotice(stringResource(scanErrorText(e)), Sg.colors.danger) } }
            if (!BlePermissions.hasAll(context)) item {
                PrimaryButton(stringResource(R.string.grant_permissions), { perms.launch(BlePermissions.required()) })
            }
            val list = devices.filter { showAll || it.isSmartGuard }
            if (list.isEmpty() && !scanning) item { Text(stringResource(R.string.no_ble_found), color = Sg.colors.textMuted) }
            items(list, key = { it.address }) { d ->
                DeviceRow(d, connecting = connectingTo == d.address && ble.phase != BlePhase.FAILED) {
                    scanner.stop(); connectingTo = d.address
                    vm.c.live.connectBle(d.address, d.name)
                }
            }
            if (connectingTo != null) item {
                Text(stringResource(when (ble.phase) {
                    BlePhase.CONNECTING -> R.string.ble_phase_connecting; BlePhase.DISCOVERING -> R.string.ble_phase_discovering
                    BlePhase.SUBSCRIBING -> R.string.ble_phase_subscribing; BlePhase.RECONNECT_WAIT -> R.string.ble_phase_retry
                    BlePhase.FAILED -> R.string.ble_phase_failed; else -> R.string.ble_phase_connecting
                }), color = Sg.colors.textMuted)
                ble.error?.let { InlineNotice(it, Sg.colors.danger) }
            }
            item { SecondaryButton(stringResource(R.string.scan_again), { scanner.start() }, enabled = !scanning) }

            item { SectionHeader(stringResource(R.string.local_wifi_mode)) }
            item {
                SgCard {
                    Column {
                        Text(stringResource(R.string.local_wifi_desc), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(apPass, { apPass = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text(stringResource(R.string.ap_password)) }, visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            supportingText = { Text(stringResource(R.string.ap_password_hint)) })
                        Spacer(Modifier.height(8.dp))
                        PrimaryButton(stringResource(R.string.connect_local_wifi), {
                            vm.c.live.connectLocal(apPass.ifBlank { null }, null, null); onOpen("local")
                        })
                    }
                }
            }
            item { SectionHeader(stringResource(R.string.troubleshooting)) }
            item {
                SgCard {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(R.string.ts_1, R.string.ts_2, R.string.ts_3, R.string.ts_4, R.string.ts_5, R.string.ts_6).forEach {
                            Text("• " + stringResource(it), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceRow(d: ScannedDevice, connecting: Boolean, onConnect: () -> Unit) {
    SgCard(onClick = onConnect) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(SgIcons.Bluetooth, null, tint = if (d.isSmartGuard) MaterialTheme.colorScheme.primary else Sg.colors.textMuted)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(d.name ?: stringResource(R.string.unnamed_device), style = MaterialTheme.typography.titleMedium)
                Text(d.address, style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("${d.rssi} dBm", style = MaterialTheme.typography.titleSmall)
                Text(stringResource(signalLabel(d.rssi)), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
            }
        }
        if (connecting) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 52.dp))
    }
}

fun signalLabel(rssi: Int): Int = when {
    rssi >= -60 -> R.string.signal_excellent; rssi >= -70 -> R.string.signal_good; rssi >= -80 -> R.string.signal_fair; else -> R.string.signal_weak
}

fun scanErrorText(e: ScanError): Int = when (e) {
    ScanError.BLUETOOTH_OFF -> R.string.scan_err_bt_off
    ScanError.PERMISSION_MISSING -> R.string.scan_err_permission
    ScanError.LOCATION_OFF -> R.string.scan_err_location
    ScanError.SCAN_FAILED -> R.string.scan_err_failed
    ScanError.TOO_FREQUENT -> R.string.scan_err_frequent
    ScanError.UNSUPPORTED -> R.string.scan_err_unsupported
}
