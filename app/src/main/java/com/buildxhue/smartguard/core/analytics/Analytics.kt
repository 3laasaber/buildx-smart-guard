package com.buildxhue.smartguard.core.analytics

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class SeriesStats(val min: Double, val max: Double, val avg: Double, val count: Int)

object Stats {
    /** Min/max/avg over the valid (non-null, finite) values. Returns null when there are none. */
    fun of(values: Iterable<Double?>): SeriesStats? {
        var min = Double.POSITIVE_INFINITY
        var max = Double.NEGATIVE_INFINITY
        var sum = 0.0
        var n = 0
        for (v in values) {
            if (v == null || v.isNaN() || v.isInfinite()) continue
            if (v < min) min = v
            if (v > max) max = v
            sum += v
            n++
        }
        return if (n == 0) null else SeriesStats(min, max, sum / n, n)
    }
}

/** A stored reading, independent of Room so it can be exported/tested on the JVM. */
data class ReadingRow(
    val timestampMs: Long,
    val source: String,
    val severity: Int,
    val flags: Int,
    val smokeRaw: Int?,
    val waterPercent: Int?,
    val waterRaw: Int?,
    val temperatureC: Double?,
    val humidityPct: Double?,
    val uptimeSeconds: Long,
    val sequence: Int?,
)

object CsvExporter {
    val HEADER = listOf(
        "timestamp_iso", "timestamp_ms", "source", "severity", "flags_hex",
        "smoke_raw_adc", "water_percent", "water_raw_adc", "temperature_c", "humidity_pct",
        "uptime_s", "sequence",
    )

    private val iso: DateTimeFormatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME

    fun write(rows: Iterable<ReadingRow>, zone: ZoneId = ZoneId.systemDefault(), sink: Appendable) {
        sink.append(HEADER.joinToString(",")).append("\r\n")
        for (r in rows) {
            val cells = listOf(
                iso.format(Instant.ofEpochMilli(r.timestampMs).atZone(zone)),
                r.timestampMs.toString(),
                r.source,
                r.severity.toString(),
                "0x" + r.flags.toString(16).uppercase(Locale.US).padStart(2, '0'),
                r.smokeRaw?.toString().orEmpty(),
                r.waterPercent?.toString().orEmpty(),
                r.waterRaw?.toString().orEmpty(),
                r.temperatureC?.let { String.format(Locale.US, "%.2f", it) }.orEmpty(),
                r.humidityPct?.let { String.format(Locale.US, "%.2f", it) }.orEmpty(),
                r.uptimeSeconds.toString(),
                r.sequence?.toString().orEmpty(),
            )
            sink.append(cells.joinToString(",") { escape(it) }).append("\r\n")
        }
    }

    fun toCsv(rows: Iterable<ReadingRow>, zone: ZoneId = ZoneId.systemDefault()): String =
        StringBuilder().also { write(rows, zone, it) }.toString()

    fun escape(cell: String): String =
        if (cell.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + cell.replace("\"", "\"\"") + "\"" else cell
}

object Formatters {
    /** "3d 04:05:06" / "04:05:06" — locale independent digits. */
    fun uptime(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        val d = s / 86_400
        val h = (s % 86_400) / 3_600
        val m = (s % 3_600) / 60
        val sec = s % 60
        val hms = String.format(Locale.US, "%02d:%02d:%02d", h, m, sec)
        return if (d > 0) "${d}d $hms" else hms
    }
}
