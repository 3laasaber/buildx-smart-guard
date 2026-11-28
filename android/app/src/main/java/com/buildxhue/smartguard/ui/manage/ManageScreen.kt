package com.buildxhue.smartguard.ui.manage

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.ui.MainViewModel
import com.buildxhue.smartguard.ui.common.timeOnly
import com.buildxhue.smartguard.ui.components.DangerButton
import com.buildxhue.smartguard.ui.components.InlineNotice
import com.buildxhue.smartguard.ui.components.KeyValue
import com.buildxhue.smartguard.ui.components.PrimaryButton
import com.buildxhue.smartguard.ui.components.SecondaryButton
import com.buildxhue.smartguard.ui.components.SectionHeader
import com.buildxhue.smartguard.ui.components.SgCard
import com.buildxhue.smartguard.ui.components.TopBar
import com.buildxhue.smartguard.ui.theme.Sg
import kotlinx.coroutines.launch

@Composable
fun ManageScreen(vm: MainViewModel, id: String, onBack: () -> Unit, onRemoved: () -> Unit) {
    val context = LocalContext.current
    val device by remember(id) { vm.c.cloud.device(id) }.collectAsStateWithLifecycle(initialValue = null)
    val user by vm.user.collectAsStateWithLifecycle()
    val bleLog by vm.c.ble.log.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }  // "remove" | "leave" | "transfer:<uid>" | "kick:<uid>"
    LaunchedEffect(device?.id) { device?.let { name = it.name; location = it.location } }
    val d = device
    fun act(block: suspend () -> Unit, ok: Int) = scope.launch {
        message = runCatching { block() }.fold({ context.getString(ok) }, { context.getString(R.string.err_generic) + " (" + it.message + ")" })
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.manage_device), onBack = onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (d == null) { InlineNotice(stringResource(R.string.no_access)); return@Column }
            message?.let { InlineNotice(it, Sg.colors.normal) }

            SectionHeader(stringResource(R.string.device_info))
            SgCard { Column {
                KeyValue(stringResource(R.string.device_id), d.id)
                KeyValue(stringResource(R.string.firmware), d.firmware ?: "—")
                KeyValue(stringResource(R.string.your_role), stringResource(if (d.isOwner) R.string.role_owner else R.string.role_viewer))
                KeyValue(stringResource(R.string.config_revision_label), d.configRevision?.toString() ?: "—")
                KeyValue(stringResource(R.string.status), stringResource(if (d.isOnline(vm.c.cloud.serverNow())) R.string.online else R.string.offline))
                d.lastHeartbeat?.let { KeyValue(stringResource(R.string.last_heartbeat), timeOnly(it - vm.c.cloud.serverOffsetMs.value)) }
            } }

            if (d.isOwner) {
                SectionHeader(stringResource(R.string.name_and_room))
                OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.device_name)) }, singleLine = true)
                OutlinedTextField(location, { location = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.location_room)) }, singleLine = true)
                PrimaryButton(stringResource(R.string.save), { act({ vm.c.cloud.rename(id, name, location) }, R.string.saved) }, enabled = name.isNotBlank())

                SectionHeader(stringResource(R.string.sharing))
                Text(stringResource(R.string.sharing_desc), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
                SecondaryButton(stringResource(R.string.create_invite), { scope.launch { invite = runCatching { vm.c.cloud.createInvite(id) }.getOrNull() } })
                invite?.let { code ->
                    SgCard { Column {
                        KeyValue(stringResource(R.string.device_id), id)
                        KeyValue(stringResource(R.string.invite_code), code)
                        Text(stringResource(R.string.invite_expiry), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
                        TextButton({
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"; putExtra(Intent.EXTRA_TEXT, context.getString(R.string.invite_share_text, d.name, id, code))
                            }, null))
                        }) { Text(stringResource(R.string.share)) }
                    } }
                }
            }

            SectionHeader(stringResource(R.string.members))
            SgCard { Column {
                d.members.forEach { (uid, role) ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(if (uid == user?.uid) stringResource(R.string.you) else uid.take(10) + "…", style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(if (role == "owner") R.string.role_owner else R.string.role_viewer), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
                        }
                        if (d.isOwner && uid != user?.uid) {
                            TextButton({ confirm = "transfer:$uid" }) { Text(stringResource(R.string.make_owner)) }
                            TextButton({ confirm = "kick:$uid" }) { Text(stringResource(R.string.remove)) }
                        }
                    }
                }
            } }

            if (bleLog.isNotEmpty() && live.mode == com.buildxhue.smartguard.data.repo.LiveMode.BLE) {
                SectionHeader(stringResource(R.string.local_diagnostics))
                SgCard { Column {
                    KeyValue(stringResource(R.string.packets), "${live.stats.received} / −${live.stats.missed} · dup ${live.stats.duplicates} · err ${live.stats.parseErrors}")
                    bleLog.take(30).forEach { l -> Text("${timeOnly(l.atMs)} ${l.direction} ${l.text}", style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted) }
                } }
            }

            SectionHeader(stringResource(R.string.danger_zone))
            if (d.isOwner) DangerButton(stringResource(R.string.remove_device), { confirm = "remove" })
            else DangerButton(stringResource(R.string.leave_device), { confirm = "leave" })
            Spacer(Modifier.height(24.dp))
        }
    }

    confirm?.let { c ->
        val (title, body) = when {
            c == "remove" -> R.string.remove_device to R.string.remove_device_body
            c == "leave" -> R.string.leave_device to R.string.leave_device_body
            c.startsWith("transfer:") -> R.string.make_owner to R.string.transfer_body
            else -> R.string.remove to R.string.remove_member_body
        }
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text(stringResource(title)) }, text = { Text(stringResource(body)) },
            confirmButton = {
                TextButton({
                    confirm = null
                    scope.launch {
                        val r = runCatching {
                            when {
                                c == "remove" -> vm.c.cloud.removeDevice(id)
                                c == "leave" -> vm.c.cloud.leaveDevice(id)
                                c.startsWith("transfer:") -> vm.c.cloud.transferOwnership(id, c.removePrefix("transfer:"))
                                else -> vm.c.cloud.removeMember(id, c.removePrefix("kick:"))
                            }
                        }
                        if (r.isSuccess && (c == "remove" || c == "leave")) { vm.c.live.stop(); onRemoved() }
                        else message = if (r.isSuccess) context.getString(R.string.saved) else context.getString(R.string.err_generic)
                    }
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = { TextButton({ confirm = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
