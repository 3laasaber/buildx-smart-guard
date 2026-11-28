package com.buildxhue.smartguard.ui.common

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.core.alarm.DisplayState
import java.text.DateFormat
import java.util.Date

@Composable
fun ago(ageMs: Long?): String = when {
    ageMs == null -> stringResource(R.string.never)
    ageMs < 2_000 -> stringResource(R.string.just_now)
    ageMs < 60_000 -> stringResource(R.string.seconds_ago, (ageMs / 1000).toInt())
    ageMs < 3_600_000 -> stringResource(R.string.minutes_ago, (ageMs / 60_000).toInt())
    else -> stringResource(R.string.hours_ago, (ageMs / 3_600_000).toInt())
}

fun dateTime(context: Context, ms: Long): String =
    DateUtils.formatDateTime(context, ms, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)

fun timeOnly(ms: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))

@Composable
fun stateTitle(s: DisplayState): String = stringResource(com.buildxhue.smartguard.service.stateLabel(s))

@Composable
fun severityName(sev: Int): String = stringResource(when (sev) { 3 -> R.string.state_critical; 2 -> R.string.state_danger; 1 -> R.string.state_warning; else -> R.string.state_normal })

fun oneDecimal(v: Double): String = String.format(java.util.Locale.getDefault(), "%.1f", v)

/** Status of a cloud device for list cards (same rules as the dashboard). */
fun cloudStatus(d: com.buildxhue.smartguard.data.cloud.DeviceSummary, serverNow: Long, offsetMs: Long): com.buildxhue.smartguard.core.alarm.DeviceStatus {
    val link = if (d.isOnline(serverNow)) com.buildxhue.smartguard.core.alarm.LinkPhase.CONNECTED else com.buildxhue.smartguard.core.alarm.LinkPhase.IDLE
    val received = d.latestServerTs?.let { it - offsetMs }
    val limit = com.buildxhue.smartguard.core.remote.Heartbeat.limitMs(d.intervalS)
    return com.buildxhue.smartguard.core.alarm.DeviceStatusEvaluator.evaluate(link, d.latest, received, System.currentTimeMillis(),
        com.buildxhue.smartguard.core.link.StalenessPolicy(staleAfterMs = limit, lostAfterMs = limit + 30_000))
}
