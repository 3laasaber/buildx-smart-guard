package com.buildxhue.smartguard.core

import com.buildxhue.smartguard.core.analytics.CsvExporter
import com.buildxhue.smartguard.core.analytics.Formatters
import com.buildxhue.smartguard.core.analytics.ReadingRow
import com.buildxhue.smartguard.core.analytics.Stats
import com.buildxhue.smartguard.core.protocol.DataSource
import com.buildxhue.smartguard.core.protocol.ParseError
import com.buildxhue.smartguard.core.protocol.ParseResult
import com.buildxhue.smartguard.core.protocol.Severity
import com.buildxhue.smartguard.core.wifi.WifiJsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.util.Locale

class WifiAndAnalyticsTest {

    private fun ok(json: String) = (WifiJsonParser.parse(json) as ParseResult.Success).packet

    @Test fun parsesCamelCaseWithNumericFlags() {
        val p = ok("""{"version":1,"flags":130,"severity":0,"waterPct":12,"smokeRaw":640,"waterRaw":300,"temperature":23.4,"humidity":51.2,"uptime":3600,"seq":77,"warmupRemaining":0}""")
        assertEquals(Severity.NORMAL, p.severity)
        assertTrue(p.flags.dhtValid)
        assertEquals(640, p.smokeRaw); assertEquals(12, p.waterPercent)
        assertEquals(23.4, p.temperatureC!!, 1e-9); assertEquals(51.2, p.humidityPct!!, 1e-9)
        assertEquals(77, p.sequence); assertEquals(DataSource.WIFI, p.source)
    }

    @Test fun parsesSnakeCaseBooleansAndStringSeverity() {
        val p = ok("""{"severity":"warning","smoke_raw":900,"water_percent":5,"temp":-3.5,"hum":40,"smoke_warning":true,"muted":true,"dht_valid":true,"warmup":false}""")
        assertEquals(Severity.WARNING, p.severity)
        assertTrue(p.flags.smokeWarning); assertTrue(p.flags.buzzerMuted); assertFalse(p.flags.mq2WarmingUp)
        assertEquals(-3.5, p.temperatureC!!, 1e-9)
        assertNull(p.sequence)
    }

    @Test fun parsesNestedObjects() {
        val p = ok("""{"severity":2,"sensors":{"smoke":1200,"water":80,"temperature":null,"humidity":null},"alarms":{"waterAlarm":true}}""")
        assertEquals(Severity.DANGER, p.severity)
        assertEquals(1200, p.smokeRaw); assertEquals(80, p.waterPercent)
        assertNull(p.temperatureC); assertNull(p.humidityPct)
        assertTrue(p.flags.waterAlarm)
        assertFalse(p.flags.dhtValid) // inferred: climate missing
    }

    @Test fun hundredthsAndSentinelsInJson() {
        val p = ok("""{"severity":0,"temperature":2345,"humidity":4500,"dhtValid":true}""")
        assertEquals(23.45, p.temperatureC!!, 1e-9); assertEquals(45.0, p.humidityPct!!, 1e-9)
        val q = ok("""{"severity":0,"temperature":-32768,"humidity":65535,"dhtValid":true}""")
        assertNull(q.temperatureC); assertNull(q.humidityPct)
    }

    @Test fun warmupNumberMeansWarmingUp() {
        val p = ok("""{"severity":0,"warmup":42}""")
        assertTrue(p.flags.mq2WarmingUp); assertEquals(42, p.warmupRemainingSeconds)
    }

    @Test fun failsClosedWithoutSeverity() {
        val r = WifiJsonParser.parse("""{"smoke":100,"water":0}""") as ParseResult.Failure
        assertEquals(ParseError.MISSING_FIELD, r.error)
        assertEquals(ParseError.MISSING_FIELD, (WifiJsonParser.parse("""{"severity":"bogus"}""") as ParseResult.Failure).error)
        assertEquals(ParseError.MISSING_FIELD, (WifiJsonParser.parse("""{"severity":9}""") as ParseResult.Failure).error)
    }

    @Test fun rejectsMalformedAndWrongVersion() {
        assertEquals(ParseError.MALFORMED_JSON, (WifiJsonParser.parse("<html>") as ParseResult.Failure).error)
        assertEquals(ParseError.MALFORMED_JSON, (WifiJsonParser.parse("[1,2]") as ParseResult.Failure).error)
        assertEquals(ParseError.EMPTY, (WifiJsonParser.parse("") as ParseResult.Failure).error)
        assertEquals(ParseError.UNSUPPORTED_VERSION, (WifiJsonParser.parse("""{"version":3,"severity":0}""") as ParseResult.Failure).error)
    }

    @Test fun parsesFirmwareV41ApiJson() {
        // Exact shape produced by apiJson() in BuildX_Smart_Guard_V4_1.ino
        val body = """{"gasRaw":912,"gasLimit":1100,"gasWarning":850,"buzzerLevel":1,"smokeWarning":true,"waterRaw":120,"water":4,
            "temperature":26.4,"humidity":48.0,"dhtOK":true,"smokeAlarm":false,"waterAlarm":false,"humidityAlarm":false,"alarm":false,
            "muted":false,"warming":false,"bleConnected":false,"clients":1,"waterWarning":30,"waterDanger":70,"waterCritical":90,
            "smokeCritical":2000,"temperatureWarning":false,"temperatureWarningLimit":40,"humidityLimit":75,"configRevision":0,
            "wifiConnected":true,"cloudConnected":false,"rssi":-61,"uptime":300,"warmupSeconds":0}"""
        val p = ok(body)
        assertEquals(Severity.WARNING, p.severity)
        assertEquals(912, p.smokeRaw); assertEquals(4, p.waterPercent)
        assertEquals(26.4, p.temperatureC!!, 1e-9)
        assertTrue(p.flags.smokeWarning); assertTrue(p.flags.dhtValid); assertFalse(p.flags.mq2WarmingUp)
        assertFalse(p.temperatureAlarm)
        val warm = ok(body.replace("\"warming\":false", "\"warming\":true").replace("\"warmupSeconds\":0", "\"warmupSeconds\":87")
            .replace("\"buzzerLevel\":1", "\"buzzerLevel\":0").replace("\"dhtOK\":true", "\"dhtOK\":false")
            .replace("\"temperature\":26.4", "\"temperature\":null").replace("\"humidity\":48.0", "\"humidity\":null"))
        assertTrue(warm.flags.mq2WarmingUp); assertEquals(87, warm.warmupRemainingSeconds)
        assertNull(warm.temperatureC); assertFalse(warm.flags.dhtValid)
        val crit = ok(body.replace("\"buzzerLevel\":1", "\"buzzerLevel\":3").replace("\"smokeAlarm\":false", "\"smokeAlarm\":true"))
        assertEquals(Severity.CRITICAL, crit.severity); assertTrue(crit.flags.smokeAlarm)
    }

    @Test fun statsIgnoreNulls() {
        val s = Stats.of(listOf(1.0, null, 3.0, 5.0, Double.NaN))!!
        assertEquals(1.0, s.min, 0.0); assertEquals(5.0, s.max, 0.0); assertEquals(3.0, s.avg, 1e-9); assertEquals(3, s.count)
        assertNull(Stats.of(listOf(null, null)))
        assertNull(Stats.of(emptyList()))
    }

    @Test fun csvKeepsInvalidAsEmptyNotZero() {
        val row = ReadingRow(0, "BLE", 1, 0x86, 900, 12, 300, null, null, 60, 5)
        val csv = CsvExporter.toCsv(listOf(row), ZoneOffset.UTC)
        val lines = csv.trimEnd().split("\r\n")
        assertEquals(CsvExporter.HEADER.joinToString(","), lines[0])
        assertEquals("1970-01-01T00:00:00Z,0,BLE,1,0x86,900,12,300,,,60,5", lines[1])
    }

    @Test fun csvNumbersUseDotEvenInArabicLocale() {
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            val csv = CsvExporter.toCsv(listOf(ReadingRow(0, "DEMO", 0, 2, 1, 1, 1, -1.5, 45.25, 1, null)), ZoneOffset.UTC)
            assertTrue(csv, csv.contains(",-1.50,45.25,"))
        } finally { Locale.setDefault(prev) }
    }

    @Test fun csvEscaping() {
        assertEquals("\"a,b\"", CsvExporter.escape("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", CsvExporter.escape("say \"hi\""))
        assertEquals("plain", CsvExporter.escape("plain"))
    }

    @Test fun uptimeFormatting() {
        assertEquals("00:00:59", Formatters.uptime(59))
        assertEquals("01:01:01", Formatters.uptime(3661))
        assertEquals("2d 00:00:05", Formatters.uptime(2 * 86_400 + 5))
    }
}
