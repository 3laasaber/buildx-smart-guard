package com.buildxhue.smartguard.ui.analytics

import android.app.Application
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.SmartGuardApp
import com.buildxhue.smartguard.core.analytics.ReadingRow
import com.buildxhue.smartguard.core.analytics.SeriesStats
import com.buildxhue.smartguard.core.analytics.Stats
import com.buildxhue.smartguard.core.protocol.BleProtocol
import com.buildxhue.smartguard.data.cloud.CloudAlert
import com.buildxhue.smartguard.data.repo.LiveMode
import com.buildxhue.smartguard.ui.common.dateTime
import com.buildxhue.smartguard.ui.common.oneDecimal
import com.buildxhue.smartguard.ui.common.severityName
import com.buildxhue.smartguard.ui.components.Dot
import com.buildxhue.smartguard.ui.components.EmptyState
import com.buildxhue.smartguard.ui.components.InlineNotice
import com.buildxhue.smartguard.ui.components.LineChart
import com.buildxhue.smartguard.ui.components.SectionHeader
import com.buildxhue.smartguard.ui.components.SgCard
import com.buildxhue.smartguard.ui.components.Threshold
import com.buildxhue.smartguard.ui.components.TopBar
import com.buildxhue.smartguard.ui.components.severityColor
import com.buildxhue.smartguard.ui.icons.SgIcons
import com.buildxhue.smartguard.ui.theme.Sg
import com.buildxhue.smartguard.notify.cloudTitle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class Range(val ms: Long, val bucketMs: Long, val label: Int) {
    HOUR(3_600_000, 60_000, R.string.range_hour),
    DAY(86_400_000, 3_600_000, R.string.range_day),
    WEEK(7 * 86_400_000L, 6 * 3_600_000L, R.string.range_week),
    MONTH(30 * 86_400_000L, 86_400_000, R.string.range_month),
    CUSTOM(0, 0, R.string.range_custom),
}

data class Series(val smoke: List<Float?>, val water: List<Float?>, val temp: List<Float?>, val hum: List<Float?>, val sevMax: List<Int>, val starts: List<Long>)

class AnalyticsViewModel(app: Application) : AndroidViewModel(app) {
    val c = (app as SmartGuardApp).container
    var range by mutableStateOf(Range.DAY); private set
    var from by mutableStateOf(0L); private set
    var to by mutableStateOf(0L); private set
    var loading by mutableStateOf(false); private set
    var rows by mutableStateOf<List<ReadingRow>>(emptyList()); private set
    var error by mutableStateOf<String?>(null); private set
    var isCloud by mutableStateOf(false); private set
    private var deviceId = ""

    fun load(id: String, r: Range = range, customFrom: Long? = null, customTo: Long? = null) {
        deviceId = id; range = r
        isCloud = !(id == "demo" || id == "local" || id.startsWith("ble:")) && c.cloud.available
        val now = if (isCloud) c.cloud.serverNow() else System.currentTimeMillis()
        if (r == Range.CUSTOM && customFrom != null && customTo != null) { from = customFrom; to = customTo } else if (r != Range.CUSTOM) { from = now - r.ms; to = now }
        loading = true; error = null
        viewModelScope.launch {
            rows = runCatching {
                val local = c.history.localRows(id, from, to)
                if (isCloud) (c.cloud.history(id, from, to) + local.filter { it.source != "CLOUD" && it.source != "DEMO" }).sortedBy { it.timestampMs } else local
            }.onFailure { error = it.message }.getOrDefault(emptyList())
            loading = false
        }
    }

    fun bucketMs(): Long = when (range) { Range.CUSTOM -> ((to - from) / 120).coerceAtLeast(60_000L); else -> range.bucketMs }

    fun series(): Series {
        val b = bucketMs()
        val n = ((to - from) / b).toInt().coerceIn(1, 500)
        val groups = rows.groupBy { ((it.timestampMs - from) / b).toInt().coerceIn(0, n - 1) }
        fun avg(sel: (ReadingRow) -> Double?): List<Float?> = (0 until n).map { i -> groups[i]?.mapNotNull(sel)?.takeIf { it.isNotEmpty() }?.average()?.toFloat() }
        return Series(
            avg { it.smokeRaw?.toDouble() }, avg { it.waterPercent?.toDouble() }, avg { it.temperatureC }, avg { it.humidityPct },
            (0 until n).map { i -> groups[i]?.maxOf { it.severity } ?: -1 }, (0 until n).map { from + it * b },
        )
    }

    fun alerts() = if (isCloud) c.cloud.alerts(deviceId) else flowOf(emptyList())
    fun localEvents() = c.history.events(deviceId)

    suspend fun exportUri(name: String) = c.history.exportCsv(getApplication(), name, rows)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsScreen(id: String, onBack: () -> Unit) {
    val vm: AnalyticsViewModel = viewModel()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val live by vm.c.live.state.collectAsState()
    var showPicker by remember { mutableStateOf(false) }
    LaunchedEffect(id) { vm.load(id) }
    val alerts by remember(id, vm.isCloud) { vm.alerts() }.collectAsState(initial = emptyList())
    val events by remember(id) { vm.localEvents() }.collectAsState(initial = emptyList())
    val name = live.deviceName ?: id

    Column(Modifier.fillMaxSize()) {
        TopBar(stringResource(R.string.analytics), onBack = onBack) {
            IconButton({
                scope.launch {
                    val uri = vm.exportUri(name)
                    val s = vm.series()
                    val st = Stats.of(vm.rows.map { it.smokeRaw?.toDouble() })
                    val text = context.getString(R.string.report_text, name, dateTime(context, vm.from), dateTime(context, vm.to), vm.rows.size,
                        st?.let { "${it.min.toInt()}–${it.max.toInt()} (avg ${it.avg.toInt()})" } ?: "—",
                        s.sevMax.count { it >= 1 }) + "\n" + context.getString(R.string.disclaimer_short)
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/csv"; putExtra(Intent.EXTRA_STREAM, uri); putExtra(Intent.EXTRA_TEXT, text)
                        putExtra(Intent.EXTRA_SUBJECT, "BuildX Smart Guard — $name"); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }, context.getString(R.string.share_report)))
                }
            }, enabled = vm.rows.isNotEmpty()) { Icon(SgIcons.Share, stringResource(R.string.share_report)) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (live.mode == LiveMode.DEMO && id == "demo") InlineNotice(stringResource(R.string.analytics_demo_note))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Range.entries.forEach { r ->
                    FilterChip(vm.range == r, { if (r == Range.CUSTOM) showPicker = true else vm.load(id, r) }, label = { Text(stringResource(r.label)) })
                }
            }
            Text(dateTime(context, vm.from) + " → " + dateTime(context, vm.to), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
            Text(stringResource(if (vm.isCloud) R.string.data_source_cloud else R.string.data_source_local), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
            vm.error?.let { InlineNotice(it, Sg.colors.danger) }
            if (vm.loading) Row(Modifier.fillMaxWidth().padding(32.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
            else if (vm.rows.isEmpty()) EmptyState(SgIcons.Chart, stringResource(R.string.no_history_title), stringResource(R.string.no_history_body))
            else {
                val s = vm.series()
                val fmt: (Int) -> String = { i -> if (i == 0) dateTime(context, s.starts.first()) else dateTime(context, s.starts.last()) }
                ChartCard(stringResource(R.string.smoke_raw_title), s.smoke, Sg.colors.warning, Stats.of(vm.rows.map { it.smokeRaw?.toDouble() }), "",
                    listOf(Threshold(BleProtocol.DemoThresholds.SMOKE_WARNING_RAW.toFloat(), Sg.colors.warning), Threshold(BleProtocol.DemoThresholds.SMOKE_DANGER_RAW.toFloat(), Sg.colors.danger),
                        Threshold(BleProtocol.DemoThresholds.SMOKE_CRITICAL_RAW.toFloat(), Sg.colors.critical)), fmt, minY = 0f)
                ChartCard(stringResource(R.string.water_pct_title), s.water, MaterialTheme.colorScheme.primary, Stats.of(vm.rows.map { it.waterPercent?.toDouble() }), "%",
                    listOf(Threshold(30f, Sg.colors.warning), Threshold(70f, Sg.colors.danger), Threshold(90f, Sg.colors.critical)), fmt, 0f, 100f)
                ChartCard(stringResource(R.string.temperature_title), s.temp, Color(0xFF6EA8FE), Stats.of(vm.rows.map { it.temperatureC }), "°C",
                    listOf(Threshold(40f, Sg.colors.warning)), fmt)
                ChartCard(stringResource(R.string.humidity_title), s.hum, Color(0xFF9B8CFF), Stats.of(vm.rows.map { it.humidityPct }), "%",
                    listOf(Threshold(75f, Sg.colors.warning)), fmt, 0f, 100f)
                Text(stringResource(R.string.thresholds_note), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
            }

            SectionHeader(stringResource(R.string.alarm_timeline))
            if (vm.isCloud) {
                if (alerts.isEmpty()) Text(stringResource(R.string.no_alarms_recorded), color = Sg.colors.textMuted)
                alerts.take(50).forEach { a -> TimelineRow(a) }
            } else {
                if (events.isEmpty()) Text(stringResource(R.string.no_alarms_recorded), color = Sg.colors.textMuted)
                events.take(50).forEach { e ->
                    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Dot(severityColor(e.severity)); Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.type.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() } + if (e.source == "DEMO") " · DEMO" else "", style = MaterialTheme.typography.bodyMedium)
                            Text(dateTime(context, e.timestampMs), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
                        }
                        Text(severityName(e.severity), style = MaterialTheme.typography.labelMedium, color = severityColor(e.severity))
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showPicker) {
        val state = rememberDateRangePickerState()
        DatePickerDialog(onDismissRequest = { showPicker = false }, confirmButton = {
            TextButton({
                val s = state.selectedStartDateMillis; val e = state.selectedEndDateMillis
                if (s != null && e != null) vm.load(id, Range.CUSTOM, s, e + 86_399_999)
                showPicker = false
            }) { Text(stringResource(R.string.apply)) }
        }, dismissButton = { TextButton({ showPicker = false }) { Text(stringResource(R.string.cancel)) } }) {
            DateRangePicker(state, Modifier.height(480.dp))
        }
    }
}

@Composable
private fun ChartCard(title: String, values: List<Float?>, color: Color, stats: SeriesStats?, unit: String, thresholds: List<Threshold>,
                      labelFor: (Int) -> String, minY: Float? = null, maxY: Float? = null) {
    Spacer(Modifier.height(12.dp))
    SgCard {
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            LineChart(values, color, thresholds = thresholds, minY = minY, maxY = maxY, labelFor = labelFor)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StatCell(stringResource(R.string.stat_min), stats?.min, unit)
                StatCell(stringResource(R.string.stat_avg), stats?.avg, unit)
                StatCell(stringResource(R.string.stat_max), stats?.max, unit)
                Text(stringResource(R.string.samples, stats?.count ?: 0), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted, modifier = Modifier.align(Alignment.Bottom))
            }
        }
    }
}

@Composable
private fun StatCell(label: String, v: Double?, unit: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Sg.colors.textMuted)
        Text(v?.let { oneDecimal(it) + unit } ?: "—", style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun TimelineRow(a: CloudAlert) {
    val context = LocalContext.current
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(severityColor(a.severity)); Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(cloudTitle(a.type)), style = MaterialTheme.typography.bodyMedium)
            Text(dateTime(context, a.ts) + (a.smokeRaw?.takeIf { a.type.startsWith("smoke") }?.let { " · RAW $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
        }
        Text(severityName(a.severity), style = MaterialTheme.typography.labelMedium, color = severityColor(a.severity))
    }
}
