package com.buildxhue.smartguard.ui.onboarding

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.data.ble.BlePermissions
import com.buildxhue.smartguard.ui.MainViewModel
import com.buildxhue.smartguard.ui.components.Dot
import com.buildxhue.smartguard.ui.components.InlineNotice
import com.buildxhue.smartguard.ui.components.PrimaryButton
import com.buildxhue.smartguard.ui.components.SecondaryButton
import com.buildxhue.smartguard.ui.components.SgCard
import com.buildxhue.smartguard.ui.icons.SgIcons
import com.buildxhue.smartguard.ui.navigation.Routes
import com.buildxhue.smartguard.ui.theme.Sg

@Composable
fun OnboardingScreen(vm: MainViewModel, onNext: (String) -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { page = 3 }
    fun finish(localOnly: Boolean) {
        vm.update { it.copy(onboardingDone = true, localOnly = localOnly) }
        onNext(if (!localOnly && vm.cloudAvailable) Routes.AUTH else Routes.HOME)
    }
    Column(Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center) {
            repeat(4) { i -> Dot(if (i == page) MaterialTheme.colorScheme.primary else Sg.colors.divider, 8.dp); Spacer(Modifier.width(8.dp)) }
        }
        Spacer(Modifier.height(24.dp))
        when (page) {
            0 -> {
                Page(SgIcons.Shield, stringResource(R.string.onb_title_1), stringResource(R.string.onb_body_1))
                Spacer(Modifier.height(12.dp))
                InlineNotice(stringResource(R.string.disclaimer_short))
            }
            1 -> {
                Page(SgIcons.Cloud, stringResource(R.string.onb_title_2), stringResource(R.string.onb_body_2))
                Mode(SgIcons.Cloud, stringResource(R.string.mode_cloud), stringResource(R.string.mode_cloud_desc))
                Mode(SgIcons.Wifi, stringResource(R.string.mode_local), stringResource(R.string.mode_local_desc))
                Mode(SgIcons.Bluetooth, stringResource(R.string.mode_ble), stringResource(R.string.mode_ble_desc))
            }
            2 -> {
                Page(SgIcons.Bluetooth, stringResource(R.string.onb_title_3), stringResource(R.string.onb_body_3))
                Text("• " + stringResource(R.string.perm_bluetooth), style = MaterialTheme.typography.bodyMedium)
                Text("• " + stringResource(R.string.perm_notifications), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                InlineNotice(stringResource(R.string.notifications_not_guaranteed))
            }
            else -> Page(SgIcons.Check, stringResource(R.string.onb_title_4), stringResource(R.string.onb_body_4))
        }
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.height(24.dp))
        when (page) {
            0, 1 -> PrimaryButton(stringResource(R.string.next), { page++ })
            2 -> {
                PrimaryButton(stringResource(R.string.grant_permissions), {
                    permLauncher.launch(BlePermissions.required() + listOfNotNull(BlePermissions.notificationPermission()))
                })
                TextButton({ page = 3 }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.later)) }
            }
            else -> {
                if (vm.cloudAvailable) PrimaryButton(stringResource(R.string.sign_in_or_create), { finish(false) })
                Spacer(Modifier.height(8.dp))
                SecondaryButton(stringResource(R.string.continue_local_only), { finish(true) })
                if (!vm.cloudAvailable) { Spacer(Modifier.height(8.dp)); InlineNotice(stringResource(R.string.cloud_not_configured)) }
                if (!BlePermissions.hasAll(context)) { Spacer(Modifier.height(8.dp)); InlineNotice(stringResource(R.string.perm_missing_hint)) }
            }
        }
    }
}

@Composable
private fun Page(icon: ImageVector, title: String, body: String) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
    Spacer(Modifier.height(20.dp))
    Text(title, style = MaterialTheme.typography.displaySmall)
    Spacer(Modifier.height(12.dp))
    Text(body, style = MaterialTheme.typography.bodyLarge, color = Sg.colors.textMuted)
    Spacer(Modifier.height(20.dp))
}

@Composable
private fun Mode(icon: ImageVector, title: String, body: String) {
    SgCard(Modifier.padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(14.dp))
            Column { Text(title, style = MaterialTheme.typography.titleMedium); Text(body, style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted) }
        }
    }
}
