package com.buildxhue.smartguard.data.repo

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.buildxhue.smartguard.core.alarm.AlertEvent
import com.buildxhue.smartguard.core.analytics.CsvExporter
import com.buildxhue.smartguard.core.analytics.ReadingRow
import com.buildxhue.smartguard.core.protocol.TelemetryPacket
import com.buildxhue.smartguard.data.db.EventDao
import com.buildxhue.smartguard.data.db.EventEntity
import com.buildxhue.smartguard.data.db.ReadingDao
import com.buildxhue.smartguard.data.db.ReadingEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryRepository(private val readings: ReadingDao, private val events: EventDao) {
    private val lastStored = HashMap<String, Pair<Long, Int>>()

    /** Stores at most one reading per device every [minIntervalMs], plus every severity/flag change. */
    suspend fun record(deviceId: String, p: TelemetryPacket, atMs: Long, minIntervalMs: Long = 5_000) {
        val key = "$deviceId/${p.source}"
        val last = lastStored[key]
        val sig = p.severity.code * 1000 + p.flags.raw
        if (last != null && atMs - last.first < minIntervalMs && last.second == sig) return
        lastStored[key] = atMs to sig
        readings.insert(
            ReadingEntity(
                deviceId = deviceId, timestampMs = atMs, source = p.source.name, severity = p.severity.code,
                flags = p.flags.raw, smokeRaw = p.smokeRaw, waterPercent = p.waterPercent, waterRaw = p.waterRaw,
                temperatureC = p.temperatureC, humidityPct = p.humidityPct, uptimeSeconds = p.uptimeSeconds, sequence = p.sequence,
            ),
        )
    }

    suspend fun recordEvent(deviceId: String, e: AlertEvent): Long = events.insert(
        EventEntity(
            deviceId = deviceId, timestampMs = e.timestampMs, type = e.type.name, severity = e.severity.code,
            source = e.source.name, smokeRaw = e.smokeRaw, waterPercent = e.waterPercent,
            humidityPct = e.humidityPct, temperatureC = e.temperatureC,
        ),
    )

    fun buckets(deviceId: String, from: Long, to: Long, bucketMs: Long) = readings.buckets(deviceId, from, to, bucketMs)
    fun stats(deviceId: String, from: Long, to: Long) = readings.stats(deviceId, from, to)
    fun events(deviceId: String?) = events.recent(deviceId)

    suspend fun purge(retentionDays: Int) {
        val cutoff = System.currentTimeMillis() - retentionDays * 86_400_000L
        readings.deleteOlderThan(cutoff)
        events.deleteOlderThan(cutoff)
    }

    suspend fun clearAll() { readings.clear(); events.clear() }

    suspend fun localRows(deviceId: String, from: Long, to: Long): List<ReadingRow> = readings.range(deviceId, from, to).map { it.toRow() }

    /** Writes a CSV into the app cache and returns a shareable content:// URI. */
    suspend fun exportCsv(context: Context, name: String, rows: List<ReadingRow>): Uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val safe = name.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)
        val f = File(dir, "smartguard-$safe-$stamp.csv")
        f.bufferedWriter().use { w -> CsvExporter.write(rows, sink = w) }
        FileProvider.getUriForFile(context, context.packageName + ".files", f)
    }

    suspend fun exportAll(context: Context): Uri = exportCsv(context, "all-local-data", readings.all().map { it.toRow() })
}
