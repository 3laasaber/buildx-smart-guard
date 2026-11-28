package com.buildxhue.smartguard.core

import com.buildxhue.smartguard.core.alarm.AlertEngine
import com.buildxhue.smartguard.core.alarm.AlertType
import com.buildxhue.smartguard.core.alarm.DeviceStatusEvaluator
import com.buildxhue.smartguard.core.alarm.LinkPhase
import com.buildxhue.smartguard.core.alarm.MuteCommandState
import com.buildxhue.smartguard.core.alarm.MuteCommandTracker
import com.buildxhue.smartguard.core.alarm.MuteEligibility
import com.buildxhue.smartguard.core.alarm.MuteRequest
import com.buildxhue.smartguard.core.protocol.DataSource
import com.buildxhue.smartguard.core.protocol.Severity
import com.buildxhue.smartguard.core.protocol.StatusFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertAndMuteTest {

    private val smokeWarn = StatusFlags.of(dhtValid = true, smokeWarning = true)
    private val smokeAlarm = StatusFlags.of(dhtValid = true, smokeWarning = true, smokeAlarm = true)

    @Test fun risingEdgeOnlyNoDuplicates() {
        val e = AlertEngine()
        val first = e.onTelemetry(TestPackets.packet(flags = smokeWarn, severity = 1, smoke = 900), 0)
        assertEquals(listOf(AlertType.SMOKE_WARNING), first.map { it.event.type })
        assertTrue(first.single().notify)
        for (t in 1..20) assertTrue(e.onTelemetry(TestPackets.packet(flags = smokeWarn, severity = 1), t * 1000L).isEmpty())
    }

    @Test fun escalationAlwaysNotifiesAndCarriesFromSeverity() {
        val e = AlertEngine()
        e.onTelemetry(TestPackets.packet(flags = smokeWarn, severity = 1), 0)
        val d = e.onTelemetry(TestPackets.packet(flags = smokeAlarm, severity = 2, smoke = 1200), 1000)
        val types = d.map { it.event.type }
        assertTrue(AlertType.SMOKE_ALARM in types)
        val esc = d.first { it.event.type == AlertType.SEVERITY_ESCALATION }
        assertTrue(esc.notify)
        assertEquals(Severity.WARNING, esc.event.fromSeverity)
        assertEquals(Severity.DANGER, esc.event.severity)
        val c = e.onTelemetry(TestPackets.packet(flags = smokeAlarm, severity = 3, smoke = 2100), 2000)
        assertEquals(Severity.CRITICAL, c.first { it.event.type == AlertType.SEVERITY_ESCALATION }.event.severity)
    }

    @Test fun chatteringFlagDoesNotSpam() {
        val e = AlertEngine(rearmMs = 15_000)
        var events = 0
        // toggles every second for 10 s: only one event
        for (t in 0 until 10) {
            val f = if (t % 2 == 0) smokeWarn else StatusFlags.of(dhtValid = true)
            events += e.onTelemetry(TestPackets.packet(flags = f, severity = if (t % 2 == 0) 1 else 0), t * 1000L)
                .count { it.event.type == AlertType.SMOKE_WARNING }
        }
        assertEquals(1, events)
    }

    @Test fun rearmsAfterClearPeriod() {
        val e = AlertEngine(rearmMs = 15_000, notifyCooldownMs = 60_000)
        e.onTelemetry(TestPackets.packet(flags = smokeWarn, severity = 1), 0)
        e.onTelemetry(TestPackets.packet(), 1_000)
        e.onTelemetry(TestPackets.packet(), 16_500)  // clear long enough -> re-armed
        val again = e.onTelemetry(TestPackets.packet(flags = smokeWarn, severity = 1), 17_000)
        assertEquals(AlertType.SMOKE_WARNING, again.first { it.event.type == AlertType.SMOKE_WARNING }.event.type)
        // within notify cooldown -> recorded but not notified
        assertFalse(again.first { it.event.type == AlertType.SMOKE_WARNING }.notify)
    }

    @Test fun clearedEventRecordedWithoutNotification() {
        val e = AlertEngine()
        e.onTelemetry(TestPackets.packet(flags = smokeWarn, severity = 1), 0)
        val d = e.onTelemetry(TestPackets.packet(), 1000)
        val cleared = d.single { it.event.type == AlertType.ALARM_CLEARED }
        assertFalse(cleared.notify)
    }

    @Test fun waterAndHumidityAlarms() {
        val e = AlertEngine()
        val d = e.onTelemetry(
            TestPackets.packet(flags = StatusFlags.of(dhtValid = true, waterAlarm = true, humidityAlarm = true), severity = 2, waterPct = 72, humRaw = 7800),
            0,
        )
        assertEquals(setOf(AlertType.WATER_ALARM, AlertType.HUMIDITY_ALARM), d.map { it.event.type }.toSet())
        assertEquals(72, d.first { it.event.type == AlertType.WATER_ALARM }.event.waterPercent)
    }

    @Test fun sensorFailureIsDebounced() {
        val e = AlertEngine(sensorFailurePackets = 3)
        val bad = StatusFlags.of(dhtValid = false)
        assertTrue(e.onTelemetry(TestPackets.packet(flags = bad), 0).isEmpty())
        assertTrue(e.onTelemetry(TestPackets.packet(flags = bad), 1000).isEmpty())
        assertEquals(AlertType.SENSOR_FAILURE, e.onTelemetry(TestPackets.packet(flags = bad), 2000).single().event.type)
    }

    @Test fun connectionLostOncePerOutageAndRestored() {
        val e = AlertEngine()
        assertTrue("no data yet -> no lost event", e.onLinkLost(0, DataSource.BLE).isEmpty())
        e.onTelemetry(TestPackets.packet(), 0)
        assertEquals(AlertType.CONNECTION_LOST, e.onLinkLost(12_000, DataSource.BLE).single().event.type)
        assertTrue(e.onLinkLost(13_000, DataSource.BLE).isEmpty())
        val back = e.onTelemetry(TestPackets.packet(seq = 2), 20_000)
        assertTrue(back.any { it.event.type == AlertType.CONNECTION_RESTORED })
    }

    @Test fun userDisconnectSuppressesLostEvent() {
        val e = AlertEngine()
        e.onTelemetry(TestPackets.packet(), 0)
        e.onUserDisconnect()
        assertTrue(e.onLinkLost(20_000, DataSource.BLE).isEmpty())
    }

    @Test fun demoSourcePropagates() {
        val e = AlertEngine()
        val d = e.onTelemetry(TestPackets.packet(flags = smokeWarn, severity = 1, source = DataSource.DEMO), 0)
        assertEquals(DataSource.DEMO, d.single().event.source)
    }

    // ---- mute command confirmation ----

    private fun status(p: com.buildxhue.smartguard.core.protocol.TelemetryPacket, age: Long = 100) =
        DeviceStatusEvaluator.evaluate(LinkPhase.CONNECTED, p, 10_000 - age, 10_000)

    @Test fun muteOnlyAllowedAtWarningLevel() {
        val m = MuteCommandTracker()
        val warn = TestPackets.packet(flags = smokeWarn, severity = 1)
        assertEquals(MuteEligibility.ALLOWED, m.eligibility(MuteRequest.MUTE, status(warn), warn))
        val danger = TestPackets.packet(flags = smokeAlarm, severity = 2)
        assertEquals(MuteEligibility.NOT_WARNING_LEVEL, m.eligibility(MuteRequest.MUTE, status(danger), danger))
        val crit = TestPackets.packet(flags = smokeAlarm, severity = 3)
        assertEquals(MuteEligibility.NOT_WARNING_LEVEL, m.eligibility(MuteRequest.MUTE, status(crit), crit))
        val normal = TestPackets.packet()
        assertEquals(MuteEligibility.NOT_WARNING_LEVEL, m.eligibility(MuteRequest.MUTE, status(normal), normal))
        assertEquals(MuteEligibility.DATA_STALE, m.eligibility(MuteRequest.MUTE, status(warn, age = 5_000), warn))
        assertEquals(MuteEligibility.NOT_MUTED, m.eligibility(MuteRequest.UNMUTE, status(warn), warn))
    }

    @Test fun writeSuccessIsNotConfirmation() {
        val m = MuteCommandTracker(confirmTimeoutMs = 4_000)
        m.onSendStarted(MuteRequest.MUTE, 0)
        m.onWriteResult(true, 100)
        assertTrue(m.state is MuteCommandState.AwaitingConfirmation)
        m.onTelemetry(TestPackets.packet(flags = smokeWarn, severity = 1), 1_000)
        assertTrue(m.state is MuteCommandState.AwaitingConfirmation)
        m.onTelemetry(TestPackets.packet(flags = StatusFlags(smokeWarn.raw or StatusFlags.BUZZER_MUTED), severity = 1), 2_000)
        assertTrue(m.state is MuteCommandState.Confirmed)
        assertEquals(2_000L, m.mutedSinceMs)
    }

    @Test fun muteNotAppliedTimesOut() {
        val m = MuteCommandTracker(confirmTimeoutMs = 4_000)
        m.onSendStarted(MuteRequest.MUTE, 0)
        m.onWriteResult(true, 0)
        m.onTelemetry(TestPackets.packet(flags = smokeAlarm, severity = 2), 3_000)
        assertTrue(m.state is MuteCommandState.AwaitingConfirmation)
        m.onTick(4_500)
        assertTrue(m.state is MuteCommandState.NotApplied)
    }

    @Test fun writeFailureReported() {
        val m = MuteCommandTracker()
        m.onSendStarted(MuteRequest.UNMUTE, 0)
        m.onWriteResult(false, 10, "GATT 133")
        assertEquals("GATT 133", (m.state as MuteCommandState.Failed).message)
    }

    @Test fun busyWhileAwaiting() {
        val m = MuteCommandTracker()
        val warn = TestPackets.packet(flags = smokeWarn, severity = 1)
        m.onSendStarted(MuteRequest.MUTE, 0)
        assertEquals(MuteEligibility.BUSY, m.eligibility(MuteRequest.MUTE, status(warn), warn))
    }
}
