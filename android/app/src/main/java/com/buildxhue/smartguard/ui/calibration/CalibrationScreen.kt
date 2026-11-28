package com.buildxhue.smartguard.ui.calibration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.core.remote.AckParser
import com.buildxhue.smartguard.core.remote.CommandType
import com.buildxhue.smartguard.core.remote.RemoteCommand
import com.buildxhue.smartguard.data.repo.LiveMode
import com.buildxhue.smartguard.ui.MainViewModel
import com.buildxhue.smartguard.ui.components.InlineNotice
import com.buildxhue.smartguard.ui.components.KeyValue
import com.buildxhue.smartguard.ui.components.PrimaryButton
import com.buildxhue.smartguard.ui.components.SecondaryButton
import com.buildxhue.smartguard.ui.components.SectionHeader
import com.buildxhue.smartguard.ui.components.SgCard
import com.buildxhue.smartguard.ui.components.TopBar
import com.buildxhue.smartguard.ui.theme.Sg
import kotlinx.coroutines.launch

/** Guided calibration over an authenticated nearby BLE link only. Never silently adopts a reading. */
@Composable
fun CalibrationScreen(id: String, onBack: () -> Unit) {
    val vm: MainViewModel = viewModel()
    val live by vm.live.collectAsStateWithLifecycle()
    val ble by vm.c.ble.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var confirmStep by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    var pendingId by remember { mutableStateOf<String?>(null) }
    var paired by remember { mutableStateOf(ble.authenticated) }

    LaunchedEffect(Unit) {
        vm.c.ble.messages.collect { (uuid, obj) ->
            val pid = pendingId ?: return@collect
            if (uuid != vm.c.ble.ACK) return@collect
            val a = AckParser.parse(pid, obj) ?: return@collect
            if (a.id != pid) return@collect
            result = "${a.status}: ${a.reason}"
            if (a.status != "pending") pendingId = null
        }
    }

    val p = live.packet
    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.calibration), onBack = onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (live.mode != LiveMode.BLE) { InlineNotice(stringResource(R.string.calibration_ble_only), Sg.colors.danger); return@Column }
            InlineNotice(stringResource(R.string.calibration_safety))
            if (!paired) PrimaryButton(stringResource(R.string.pair_now), { scope.launch { paired = vm.c.ble.ensurePaired() } })

            SectionHeader(stringResource(R.string.raw_inspection))
            SgCard { Column {
                KeyValue(stringResource(R.string.smoke_raw_filtered), p?.smokeRaw?.toString() ?: "—")
                KeyValue(stringResource(R.string.water_raw), p?.waterRaw?.toString() ?: "—")
                KeyValue(stringResource(R.string.water), p?.waterPercent?.let { "$it%" } ?: "—")
                KeyValue(stringResource(R.string.climate_sensor), stringResource(if (p?.flags?.dhtValid == true) R.string.valid else R.string.invalid))
                KeyValue(stringResource(R.string.warmup), if (p?.isWarmingUp == true) "${p.warmupRemainingSeconds} s" else stringResource(R.string.done))
                KeyValue(stringResource(R.string.protocol_version), p?.version?.toString() ?: "—")
                p?.rawHex?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted) }
            } }

            SectionHeader(stringResource(R.string.procedures))
            Procedure(stringResource(R.string.cal_smoke_title), stringResource(R.string.cal_smoke_body), enabled = paired && pendingId == null) { confirmStep = "smoke_baseline" }
            Procedure(stringResource(R.string.cal_dry_title), stringResource(R.string.cal_dry_body), enabled = paired && pendingId == null) { confirmStep = "water_dry" }
            Procedure(stringResource(R.string.cal_wet_title), stringResource(R.string.cal_wet_body), enabled = paired && pendingId == null) { confirmStep = "water_wet" }
            result?.let { InlineNotice(it, if (it.startsWith("applied")) Sg.colors.normal else if (it.startsWith("pending")) Sg.colors.warning else Sg.colors.danger) }
            Spacer(Modifier.height(24.dp))
        }
    }

    confirmStep?.let { step ->
        AlertDialog(
            onDismissRequest = { confirmStep = null },
            title = { Text(stringResource(R.string.cal_confirm_title)) },
            text = { Text(stringResource(R.string.cal_confirm_body)) },
            confirmButton = {
                TextButton({
                    confirmStep = null
                    val cmd = RemoteCommand.create(live.deviceId ?: id, CommandType.CALIBRATE, System.currentTimeMillis(), calibrationStep = step, confirm = true)
                    pendingId = cmd.id; result = null
                    scope.launch { if (!vm.c.ble.sendCommand(cmd)) { result = "failed: ble_write"; pendingId = null } }
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = { TextButton({ confirmStep = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Procedure(title: String, body: String, enabled: Boolean, onRun: () -> Unit) {
    SgCard { Column {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
        Spacer(Modifier.height(8.dp))
        SecondaryButton(stringResource(R.string.run), onRun, enabled = enabled)
    } }
}
