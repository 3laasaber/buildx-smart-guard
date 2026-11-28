package com.buildxhue.smartguard.core

import com.buildxhue.smartguard.core.protocol.FieldIssue
import com.buildxhue.smartguard.core.protocol.ParseError
import com.buildxhue.smartguard.core.protocol.ParseResult
import com.buildxhue.smartguard.core.protocol.Severity
import com.buildxhue.smartguard.core.protocol.StatusFlags
import com.buildxhue.smartguard.core.protocol.TelemetryParser
import com.buildxhue.smartguard.core.protocol.toHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryParserTest {

    private fun ok(bytes: ByteArray) = (TelemetryParser.parse(bytes) as ParseResult.Success).packet
    private fun fail(bytes: ByteArray?) = TelemetryParser.parse(bytes) as ParseResult.Failure

    @Test fun decodesHandCraftedLittleEndianPacket() {
        // Hand-written bytes, independent of PacketEncoder.
        val b = byteArrayOf(
            0x01,                   // version
            0x82.toByte(),          // flags: DHT valid + Wi-Fi AP ready
            0x00,                   // severity normal
            0x0C,                   // water 12 %
            0x52, 0x03,             // smoke 0x0352 = 850
            0xE8.toByte(), 0x03,    // water raw 0x03E8 = 1000
            0x29, 0x09,             // temp 0x0929 = 2345 -> 23.45 °C
            0xB8.toByte(), 0x11,    // hum 0x11B8 = 4536 -> 45.36 %
            0x78, 0x56, 0x34, 0x12, // uptime 0x12345678
            0x34, 0x12,             // seq 0x1234
            0x00, 0x00,             // warmup 0
        )
        val p = ok(b)
        assertEquals(1, p.version)
        assertTrue(p.flags.dhtValid); assertTrue(p.flags.wifiApReady); assertFalse(p.flags.mq2WarmingUp)
        assertEquals(Severity.NORMAL, p.severity)
        assertEquals(12, p.waterPercent)
        assertEquals(850, p.smokeRaw)
        assertEquals(1000, p.waterRaw)
        assertEquals(23.45, p.temperatureC!!, 1e-9)
        assertEquals(45.36, p.humidityPct!!, 1e-9)
        assertEquals(0x12345678L, p.uptimeSeconds)
        assertEquals(0x1234, p.sequence)
        assertEquals(0, p.warmupRemainingSeconds)
        assertTrue(p.issues.isEmpty())
        assertEquals("01 82 00 0C 52 03 E8 03 29 09 B8 11 78 56 34 12 34 12 00 00", p.rawHex)
    }

    @Test fun uint32UptimeAboveIntMaxStaysPositive() {
        val p = ok(TestPackets.bytes(uptime = 0xFFFF_FFF0L))
        assertEquals(0xFFFF_FFF0L, p.uptimeSeconds)
    }

    @Test fun uint16FieldsAboveShortMaxStayPositive() {
        val p = ok(TestPackets.bytes(seq = 0xFFFE, warmup = 0))
        assertEquals(0xFFFE, p.sequence)
    }

    @Test fun negativeTemperatureDecodes() {
        assertEquals(-5.25, ok(TestPackets.bytes(tempRaw = -525)).temperatureC!!, 1e-9)
        assertEquals(-0.01, ok(TestPackets.bytes(tempRaw = -1)).temperatureC!!, 1e-9)
        assertEquals(-40.0, ok(TestPackets.bytes(tempRaw = -4000)).temperatureC!!, 1e-9)
    }

    @Test fun negativeTemperatureRawBytesAreTwosComplement() {
        val b = TestPackets.bytes(tempRaw = -525)
        // -525 = 0xFDF3 little-endian -> F3 FD
        assertEquals(0xF3.toByte(), b[8]); assertEquals(0xFD.toByte(), b[9])
    }

    @Test fun temperatureSentinelIsNullNotZero() {
        val p = ok(TestPackets.bytes(tempRaw = 0x8000.toShort().toInt()))
        assertNull(p.temperatureC)
        assertTrue(FieldIssue.TEMPERATURE_SENTINEL in p.issues)
        assertTrue(p.hasSensorError)
    }

    @Test fun humiditySentinelIsNullNotZero() {
        val p = ok(TestPackets.bytes(humRaw = 0xFFFF))
        assertNull(p.humidityPct)
        assertTrue(FieldIssue.HUMIDITY_SENTINEL in p.issues)
    }

    @Test fun dhtInvalidFlagHidesClimateValues() {
        val p = ok(TestPackets.bytes(flags = StatusFlags.of(dhtValid = false), tempRaw = 2200, humRaw = 5000))
        assertNull(p.temperatureC); assertNull(p.humidityPct)
        assertTrue(FieldIssue.DHT_FLAG_INVALID in p.issues)
        assertTrue(p.hasSensorError)
    }

    @Test fun zeroReadingsAreValidZeros() {
        val p = ok(TestPackets.bytes(waterPct = 0, smoke = 0, tempRaw = 0, humRaw = 0))
        assertEquals(0, p.waterPercent); assertEquals(0, p.smokeRaw)
        assertEquals(0.0, p.temperatureC!!, 0.0); assertEquals(0.0, p.humidityPct!!, 0.0)
    }

    @Test fun outOfRangeFieldsBecomeNull() {
        val p = ok(TestPackets.bytes(waterPct = 150, smoke = 5000, tempRaw = 9000, humRaw = 10_500))
        assertNull(p.waterPercent); assertNull(p.smokeRaw); assertNull(p.temperatureC); assertNull(p.humidityPct)
        assertTrue(p.issues.containsAll(listOf(
            FieldIssue.WATER_PERCENT_OUT_OF_RANGE, FieldIssue.SMOKE_ADC_OUT_OF_RANGE,
            FieldIssue.TEMPERATURE_OUT_OF_RANGE, FieldIssue.HUMIDITY_OUT_OF_RANGE,
        )))
    }

    @Test fun allFlagBitsDecode() {
        val f = StatusFlags(0xFF)
        assertTrue(f.mq2WarmingUp && f.dhtValid && f.smokeWarning && f.smokeAlarm &&
            f.waterAlarm && f.humidityAlarm && f.buzzerMuted && f.wifiApReady)
        val g = StatusFlags(0x00)
        assertFalse(g.mq2WarmingUp || g.dhtValid || g.smokeWarning || g.smokeAlarm ||
            g.waterAlarm || g.humidityAlarm || g.buzzerMuted || g.wifiApReady)
        assertEquals(1 shl 6, StatusFlags.of(buzzerMuted = true).raw)
    }

    @Test fun warmupCountdownDecodes() {
        val p = ok(TestPackets.bytes(flags = StatusFlags.of(mq2WarmingUp = true, dhtValid = true), warmup = 0x012C))
        assertTrue(p.isWarmingUp)
        assertEquals(300, p.warmupRemainingSeconds)
    }

    // ---- invalid packets ----

    @Test fun rejectsNullAndEmpty() {
        assertEquals(ParseError.EMPTY, fail(null).error)
        assertEquals(ParseError.EMPTY, fail(ByteArray(0)).error)
    }

    @Test fun rejectsWrongLength() {
        assertEquals(ParseError.WRONG_LENGTH, fail(ByteArray(19) { 1 }).error)
        assertEquals(ParseError.WRONG_LENGTH, fail(ByteArray(21) { 1 }).error)
        assertEquals(ParseError.WRONG_LENGTH, fail(TestPackets.bytes().copyOf(12)).error)
    }

    @Test fun rejectsUnsupportedVersion() {
        val b = TestPackets.bytes(); b[0] = 3
        assertEquals(ParseError.UNSUPPORTED_VERSION, fail(b).error)
        b[0] = 0
        assertEquals(ParseError.UNSUPPORTED_VERSION, fail(b).error)
    }

    @Test fun rejectsInvalidSeverity() {
        assertEquals(ParseError.INVALID_SEVERITY, fail(TestPackets.bytes(severity = 4)).error)
        assertEquals(ParseError.INVALID_SEVERITY, fail(TestPackets.bytes(severity = 255)).error)
    }

    @Test fun bit7MeansTemperatureAlarmOnlyInV2() {
        val v2 = ok(TestPackets.bytes(flags = StatusFlags(StatusFlags.DHT_VALID or 0x80)))
        assertEquals(2, v2.version); assertTrue(v2.temperatureAlarm)
        val b = TestPackets.bytes(flags = StatusFlags(StatusFlags.DHT_VALID or 0x80)); b[0] = 1
        val v1 = ok(b)
        assertFalse(v1.temperatureAlarm); assertTrue(v1.flags.wifiApReady)
    }

    @Test fun hexIsLocaleIndependent() {
        assertEquals("00 7F 80 FF", byteArrayOf(0, 0x7F, 0x80.toByte(), 0xFF.toByte()).toHex())
    }
}
