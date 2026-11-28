package com.buildxhue.smartguard.core

import com.buildxhue.smartguard.core.alarm.Condition
import com.buildxhue.smartguard.core.alarm.DeviceStatusEvaluator
import com.buildxhue.smartguard.core.alarm.DisplayState
import com.buildxhue.smartguard.core.alarm.LinkPhase
import com.buildxhue.smartguard.core.link.StalenessPolicy
import com.buildxhue.smartguard.core.protocol.Severity
import com.buildxhue.smartguard.core.protocol.StatusFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceStatusTest {
    private val now = 1_000_000L
    private fun eval(link: LinkPhase, p: com.buildxhue.smartguard.core.protocol.TelemetryPacket?, ageMs: Long? = 200) =
        DeviceStatusEvaluator.evaluate(link, p, ageMs?.let { now - it }, now, StalenessPolicy())

    @Test fun normalOnlyWhenEverythingIsGood() {
        val s = eval(LinkPhase.CONNECTED, TestPackets.packet())
        assertEquals(DisplayState.NORMAL, s.state)
        assertTrue(s.isSystemNormal); assertTrue(s.isFresh)
    }

    @Test fun neverNormalDuringWarmup() {
        val p = TestPackets.packet(flags = StatusFlags.of(mq2WarmingUp = true, dhtValid = true), warmup = 120)
        val s = eval(LinkPhase.CONNECTED, p)
        assertEquals(DisplayState.WARMUP, s.state)
        assertFalse(s.isSystemNormal)
        assertTrue(Condition.MQ2_WARMUP in s.conditions)
    }

    @Test fun neverNormalWithSensorError() {
        val s = eval(LinkPhase.CONNECTED, TestPackets.packet(flags = StatusFlags.of(dhtValid = false)))
        assertEquals(DisplayState.SENSOR_ERROR, s.state)
        assertFalse(s.isSystemNormal)
    }

    @Test fun neverNormalWhenStale() {
        val s = eval(LinkPhase.CONNECTED, TestPackets.packet(), ageMs = 3_600)
        assertEquals(DisplayState.STALE, s.state)
        assertFalse(s.isSystemNormal); assertFalse(s.isFresh)
    }

    @Test fun freshAtBoundary() {
        assertEquals(DisplayState.NORMAL, eval(LinkPhase.CONNECTED, TestPackets.packet(), ageMs = 3_500).state)
        assertEquals(DisplayState.STALE, eval(LinkPhase.CONNECTED, TestPackets.packet(), ageMs = 3_501).state)
    }

    @Test fun disconnectedIsNeverSafe() {
        val s = eval(LinkPhase.IDLE, TestPackets.packet())
        assertEquals(DisplayState.DISCONNECTED, s.state)
        assertFalse(s.isSystemNormal)
        val r = eval(LinkPhase.RECONNECTING, TestPackets.packet())
        assertEquals(DisplayState.DISCONNECTED, r.state)
    }

    @Test fun connectedWithoutDataIsConnecting() {
        val s = eval(LinkPhase.CONNECTED, null, null)
        assertEquals(DisplayState.CONNECTING, s.state)
        assertFalse(s.isSystemNormal)
    }

    @Test fun firmwareSeverityIsAuthoritative() {
        assertEquals(DisplayState.WARNING, eval(LinkPhase.CONNECTED, TestPackets.packet(severity = 1)).state)
        assertEquals(DisplayState.DANGER, eval(LinkPhase.CONNECTED, TestPackets.packet(severity = 2)).state)
        assertEquals(DisplayState.CRITICAL, eval(LinkPhase.CONNECTED, TestPackets.packet(severity = 3)).state)
        // App does not override: smoke 2500 RAW but firmware says normal (e.g. hysteresis) -> NORMAL.
        assertEquals(DisplayState.NORMAL, eval(LinkPhase.CONNECTED, TestPackets.packet(severity = 0, smoke = 2500)).state)
    }

    @Test fun alarmDuringWarmupStillShowsAlarm() {
        val p = TestPackets.packet(
            flags = StatusFlags.of(mq2WarmingUp = true, dhtValid = true, waterAlarm = true),
            severity = 2, waterPct = 75, warmup = 60,
        )
        val s = eval(LinkPhase.CONNECTED, p)
        assertEquals(DisplayState.DANGER, s.state)
        assertTrue(Condition.WATER_ALARM in s.conditions && Condition.MQ2_WARMUP in s.conditions)
    }

    @Test fun mutedConditionReported() {
        val p = TestPackets.packet(flags = StatusFlags.of(dhtValid = true, smokeWarning = true, buzzerMuted = true), severity = 1)
        val s = eval(LinkPhase.CONNECTED, p)
        assertTrue(Condition.BUZZER_MUTED in s.conditions)
        assertEquals(Severity.WARNING, s.lastSeverity)
    }
}
