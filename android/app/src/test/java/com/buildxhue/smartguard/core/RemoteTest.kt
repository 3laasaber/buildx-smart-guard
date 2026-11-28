package com.buildxhue.smartguard.core

import com.buildxhue.smartguard.core.remote.AckParser
import com.buildxhue.smartguard.core.remote.CommandAck
import com.buildxhue.smartguard.core.remote.CommandStatus
import com.buildxhue.smartguard.core.remote.CommandTracker
import com.buildxhue.smartguard.core.remote.CommandType
import com.buildxhue.smartguard.core.remote.ConfigProblem
import com.buildxhue.smartguard.core.remote.ConfigValidator
import com.buildxhue.smartguard.core.remote.DeviceConfigSpec
import com.buildxhue.smartguard.core.remote.Framing
import com.buildxhue.smartguard.core.remote.Heartbeat
import com.buildxhue.smartguard.core.remote.HistoryMapper
import com.buildxhue.smartguard.core.remote.JsonMapper
import com.buildxhue.smartguard.core.remote.NotificationItem
import com.buildxhue.smartguard.core.remote.RemoteCommand
import com.buildxhue.smartguard.core.protocol.DataSource
import com.buildxhue.smartguard.core.protocol.ParseResult
import com.buildxhue.smartguard.core.protocol.Severity
import com.buildxhue.smartguard.core.wifi.WifiJsonParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RemoteTest {

    @Test fun framingRoundTrip() {
        val msg = ("{\"op\":\"set\",\"ssid\":\"MyHome\",\"pass\":\"" + "x".repeat(300) + "\"}").toByteArray()
        for (payload in listOf(20, 23, 185, 244)) {
            val chunks = Framing.encode(msg, 9, payload)
            assertTrue(chunks.all { it.size <= maxOf(payload, 4) })
            val r = Framing.Reassembler()
            var out: ByteArray? = null
            chunks.forEach { out = r.feed(it) ?: out }
            assertArrayEquals(msg, out)
        }
    }

    @Test fun framingMatchesFirmwareLayout() {
        val chunks = Framing.encode("{\"a\":1}".toByteArray(), 7, 7) // 5 payload bytes per chunk
        assertEquals(2, chunks.size)
        assertEquals(7, chunks[0][0].toInt()); assertEquals(0x00, chunks[0][1].toInt())
        assertEquals(0x81, chunks[1][1].toInt() and 0xFF)
    }

    @Test fun reassemblerRejectsOutOfOrder() {
        val r = Framing.Reassembler()
        assertNull(r.feed(byteArrayOf(1, 0x00, 'x'.code.toByte())))
        assertNull(r.feed(byteArrayOf(1, 0x82.toByte(), 'y'.code.toByte())))
        assertNull(r.feed(byteArrayOf(2, 0x81.toByte(), 'z'.code.toByte())))
        assertEquals("q", String(r.feed(byteArrayOf(3, 0x80.toByte(), 'q'.code.toByte()))!!))
    }

    @Test fun commandJsonShape() {
        val c = RemoteCommand.create("sg-aabbccddeeff", CommandType.CONFIG_SET, 1_000_000L, mapOf("smokeWarn" to 900),
            baseRevision = 3, by = "uid1", random = Random(1))
        assertTrue(c.id.length in 8..23)
        assertEquals(1_000_000L + RemoteCommand.DEFAULT_LIFETIME_MS, c.expiresAt)
        val j = c.toJson()
        assertEquals("config_set", j["type"].toString().trim('"'))
        assertEquals("900", j["payload"]!!.jsonObject["smokeWarn"].toString())
        val m = c.toFirebaseMap()
        assertEquals(900L, (m["payload"] as Map<*, *>)["smokeWarn"])
        assertEquals(3L, m["baseRevision"])
    }

    @Test fun lifetimeIsCapped() {
        val c = RemoteCommand.create("sg-1", CommandType.MUTE, 0, lifetimeMs = 3_600_000)
        assertEquals(RemoteCommand.MAX_LIFETIME_MS, c.expiresAt)
    }

    @Test fun trackerNeverAppliedWithoutAck() {
        val t = CommandTracker(RemoteCommand.create("sg-1", CommandType.CONFIG_SET, 0, mapOf("smokeWarn" to 900)))
        t.onWriteResult(true, deviceOnline = true)
        assertEquals(CommandStatus.PENDING, t.status)
        t.onAck(CommandAck("someone-else", "applied", "", 2))
        assertEquals(CommandStatus.PENDING, t.status)
        t.onAck(CommandAck(t.command.id, "applied", "", 2))
        assertEquals(CommandStatus.APPLIED, t.status); assertEquals(2L, t.appliedRevision)
    }

    @Test fun trackerOfflineTimeoutRejectFailed() {
        val off = CommandTracker(RemoteCommand.create("sg-1", CommandType.MUTE, 0))
        off.onWriteResult(true, deviceOnline = false)
        assertEquals(CommandStatus.OFFLINE, off.status)
        off.onTick(RemoteCommand.DEFAULT_LIFETIME_MS)
        assertEquals(CommandStatus.TIMEOUT, off.status)

        val rej = CommandTracker(RemoteCommand.create("sg-1", CommandType.MUTE, 0))
        rej.onWriteResult(true, true)
        rej.onAck(CommandAck(rej.command.id, "rejected", "only_warning_level_can_be_muted", 1))
        assertEquals(CommandStatus.REJECTED, rej.status); assertEquals("only_warning_level_can_be_muted", rej.reason)
        rej.onAck(CommandAck(rej.command.id, "applied", "", 1))
        assertEquals(CommandStatus.REJECTED, rej.status) // final

        val f = CommandTracker(RemoteCommand.create("sg-1", CommandType.MUTE, 0))
        f.onWriteResult(false, true, "PERMISSION_DENIED")
        assertEquals(CommandStatus.FAILED, f.status)
    }

    @Test fun ackParsing() {
        val o = Json.parseToJsonElement("""{"status":"applied","reason":"","revision":4,"ts":1}""") as JsonObject
        val a = AckParser.parse("cmd1", o)!!
        assertEquals("applied", a.status); assertEquals(4L, a.revision); assertEquals("cmd1", a.id)
        assertNull(AckParser.parse("x", Json.parseToJsonElement("{}") as JsonObject))
    }

    @Test fun configValidationMirrorsFirmware() {
        val cur = DeviceConfigSpec.defaults()
        assertNull(ConfigValidator.validate(cur, mapOf("smokeWarn" to 900, "smokeRecover" to 850), false))
        assertEquals(ConfigProblem.SMOKE_ORDER, ConfigValidator.validate(cur, mapOf("smokeDanger" to 1300, "smokeCritical" to 1320), false)!!.problem)
        assertEquals(ConfigProblem.OUT_OF_RANGE, ConfigValidator.validate(cur, mapOf("tempWarn" to 60), false)!!.problem)
        assertEquals(ConfigProblem.LOCAL_ONLY, ConfigValidator.validate(cur, mapOf("waterDryRaw" to 100), false)!!.problem)
        assertNull(ConfigValidator.validate(cur, mapOf("waterDryRaw" to 100), true))
        assertEquals(ConfigProblem.RECOVER_NOT_BELOW_WARN, ConfigValidator.validate(cur, mapOf("smokeRecover" to 860), false)!!.problem)
        assertEquals(ConfigProblem.UNKNOWN_FIELD, ConfigValidator.validate(cur, mapOf("nope" to 1), false)!!.problem)
        assertEquals(25, DeviceConfigSpec.FIELDS.size)
    }

    @Test fun heartbeat() {
        assertFalse(Heartbeat.isOnline(true, null, 10, 0))
        assertTrue(Heartbeat.isOnline(true, 1_000_000, 10, 1_000_000 + 89_000))
        assertFalse(Heartbeat.isOnline(true, 1_000_000, 10, 1_000_000 + 91_000))
        assertFalse(Heartbeat.isOnline(false, 1_000_000, 10, 1_000_001))
        assertEquals(210_000L, Heartbeat.limitMs(60))
    }

    @Test fun cloudSnapshotToTelemetry() {
        // Shape the firmware writes to devices/{id}/telemetry/latest (Firebase gives Long/Double/Map).
        val snap = mapOf(
            "v" to 2L, "deviceId" to "sg-aabbccddeeff", "seq" to 12L, "uptime" to 300L, "severity" to 3L, "state" to "CRITICAL",
            "flags" to 0x0AL, "warmupRemaining" to 0L, "muted" to false,
            "smoke" to mapOf("raw" to 2571L, "level" to 3L), "water" to mapOf("pct" to 4L, "raw" to 210L, "level" to 0L),
            "climate" to mapOf("valid" to true, "temperature" to 26.4, "humidity" to 48.0),
            "serverTs" to 1_795_000_000_000L,
        )
        val r = WifiJsonParser.parseObject(JsonMapper.fromAny(snap) as JsonObject, DataSource.CLOUD) as ParseResult.Success
        assertEquals(Severity.CRITICAL, r.packet.severity)
        assertEquals(2571, r.packet.smokeRaw); assertEquals(4, r.packet.waterPercent)
        assertEquals(26.4, r.packet.temperatureC!!, 1e-9)
        assertTrue(r.packet.flags.smokeAlarm)
        assertEquals(DataSource.CLOUD, r.packet.source)
    }

    @Test fun historyAndNotificationMapping() {
        val row = HistoryMapper.toRow(mapOf("t" to 5L, "sev" to 1L, "f" to 6L, "s" to 900L, "w" to 3L))!!
        assertEquals(900, row.smokeRaw); assertNull(row.temperatureC)
        assertNull(HistoryMapper.toRow(mapOf("sev" to 1L)))
        assertNull(HistoryMapper.toRow(mapOf("t" to 1L, "sev" to 9L)))
        val n = NotificationItem.from("n1", mapOf("deviceId" to "sg-1", "deviceName" to "Kitchen", "type" to "smoke_critical",
            "severity" to 3L, "title" to "CRITICAL SMOKE ALERT", "body" to "b", "ts" to 10L, "read" to false))
        assertNotNull(n); assertEquals("smoke", n!!.sensor); assertFalse(n.isRecovery)
    }
}
