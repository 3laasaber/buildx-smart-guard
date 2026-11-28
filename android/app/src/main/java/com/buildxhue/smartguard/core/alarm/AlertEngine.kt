package com.buildxhue.smartguard.core.alarm

import com.buildxhue.smartguard.core.protocol.DataSource
import com.buildxhue.smartguard.core.protocol.Severity
import com.buildxhue.smartguard.core.protocol.TelemetryPacket

enum class AlertType {
    SMOKE_WARNING,
    SMOKE_ALARM,
    WATER_ALARM,
    HUMIDITY_ALARM,
    TEMPERATURE_ALARM,
    SENSOR_FAILURE,
    SEVERITY_ESCALATION,
    ALARM_CLEARED,
    CONNECTION_LOST,
    CONNECTION_RESTORED,
    DEVICE_RESTARTED,
}

data class AlertEvent(
    val type: AlertType,
    val severity: Severity,
    val timestampMs: Long,
    val source: DataSource,
    val smokeRaw: Int? = null,
    val waterPercent: Int? = null,
    val humidityPct: Double? = null,
    val temperatureC: Double? = null,
    /** Previous severity for escalation events. */
    val fromSeverity: Severity? = null,
)

/** An event plus whether it should raise an Android notification (subject to user preferences). */
data class AlertDecision(val event: AlertEvent, val notify: Boolean)

/**
 * Turns the telemetry stream into de-duplicated, timestamped events.
 *
 * - Flag events fire on a rising edge only, and re-arm after the flag has been clear for [rearmMs]
 *   (prevents chatter around a threshold even though the firmware already applies hysteresis).
 * - Severity escalation (e.g. WARNING → DANGER) always notifies; the initial rise from NORMAL is
 *   covered by the flag event to avoid duplicates.
 * - Notifications of the same type are rate-limited by [notifyCooldownMs] unless severity increased.
 * - Connection lost is raised once per outage.
 *
 * Firmware severity/flags are authoritative; this class never re-computes thresholds.
 */
class AlertEngine(
    private val rearmMs: Long = 15_000,
    private val notifyCooldownMs: Long = 60_000,
    private val sensorFailurePackets: Int = 3,
) {
    private val latched = mutableSetOf<AlertType>()
    private val clearedSince = mutableMapOf<AlertType, Long>()
    private val lastNotified = mutableMapOf<AlertType, Pair<Long, Severity>>()
    private var lastSeverity: Severity? = null
    private var consecutiveSensorInvalid = 0
    private var linkLostRaised = false
    private var everReceived = false

    fun onTelemetry(p: TelemetryPacket, nowMs: Long): List<AlertDecision> {
        val out = mutableListOf<AlertDecision>()
        everReceived = true

        fun base(type: AlertType, sev: Severity, from: Severity? = null) = AlertEvent(
            type = type, severity = sev, timestampMs = nowMs, source = p.source,
            smokeRaw = p.smokeRaw, waterPercent = p.waterPercent,
            humidityPct = p.humidityPct, temperatureC = p.temperatureC, fromSeverity = from,
        )

        fun edge(type: AlertType, active: Boolean, sev: Severity) {
            if (active) {
                clearedSince.remove(type)
                if (type !in latched) {
                    latched += type
                    val ev = base(type, sev)
                    out += AlertDecision(ev, shouldNotify(type, sev, nowMs))
                }
            } else if (type in latched) {
                val since = clearedSince.getOrPut(type) { nowMs }
                if (nowMs - since >= rearmMs) {
                    latched -= type
                    clearedSince.remove(type)
                }
            }
        }

        val alarmSev = maxOf(p.severity, Severity.WARNING)
        edge(AlertType.SMOKE_WARNING, p.flags.smokeWarning && !p.flags.smokeAlarm, Severity.WARNING.coerceAtLeastSev(p.severity))
        edge(AlertType.SMOKE_ALARM, p.flags.smokeAlarm, alarmSev)
        edge(AlertType.WATER_ALARM, p.flags.waterAlarm, alarmSev)
        edge(AlertType.HUMIDITY_ALARM, p.flags.humidityAlarm, alarmSev)
        edge(AlertType.TEMPERATURE_ALARM, p.temperatureAlarm, alarmSev)

        // Sensor failure: debounce a few packets so a single glitch does not create an event.
        consecutiveSensorInvalid = if (p.hasSensorError) consecutiveSensorInvalid + 1 else 0
        edge(AlertType.SENSOR_FAILURE, consecutiveSensorInvalid >= sensorFailurePackets, Severity.WARNING)

        val prev = lastSeverity
        if (prev != null && p.severity > prev && prev > Severity.NORMAL) {
            val ev = base(AlertType.SEVERITY_ESCALATION, p.severity, prev)
            out += AlertDecision(ev, true)
            lastNotified[AlertType.SEVERITY_ESCALATION] = nowMs to p.severity
        }
        if (prev != null && prev > Severity.NORMAL && p.severity == Severity.NORMAL) {
            out += AlertDecision(base(AlertType.ALARM_CLEARED, Severity.NORMAL, prev), false)
        }
        lastSeverity = p.severity

        if (linkLostRaised) {
            linkLostRaised = false
            out += AlertDecision(base(AlertType.CONNECTION_RESTORED, Severity.NORMAL), false)
        }
        return out
    }

    /** Call when the link is down or data has been missing for the "lost" threshold. Idempotent per outage. */
    fun onLinkLost(nowMs: Long, source: DataSource): List<AlertDecision> {
        if (linkLostRaised || !everReceived) return emptyList()
        linkLostRaised = true
        val ev = AlertEvent(AlertType.CONNECTION_LOST, Severity.WARNING, nowMs, source)
        return listOf(AlertDecision(ev, shouldNotify(AlertType.CONNECTION_LOST, Severity.WARNING, nowMs)))
    }

    fun onDeviceRestart(nowMs: Long, source: DataSource): List<AlertDecision> =
        listOf(AlertDecision(AlertEvent(AlertType.DEVICE_RESTARTED, Severity.NORMAL, nowMs, source), false))

    /** User explicitly disconnected: forget outage state so no "lost" event is raised. */
    fun onUserDisconnect() {
        linkLostRaised = false
        everReceived = false
        lastSeverity = null
        latched.clear()
        clearedSince.clear()
        consecutiveSensorInvalid = 0
    }

    private fun shouldNotify(type: AlertType, sev: Severity, nowMs: Long): Boolean {
        val last = lastNotified[type]
        val ok = last == null || nowMs - last.first >= notifyCooldownMs || sev > last.second
        if (ok) lastNotified[type] = nowMs to sev
        return ok
    }

    private fun Severity.coerceAtLeastSev(other: Severity): Severity = if (other > this) other else this
}
