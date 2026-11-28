package com.buildxhue.smartguard.core.alarm

import com.buildxhue.smartguard.core.link.StalenessPolicy
import com.buildxhue.smartguard.core.protocol.FieldIssue
import com.buildxhue.smartguard.core.protocol.Severity
import com.buildxhue.smartguard.core.protocol.TelemetryPacket

/**
 * The single state shown to the user. Ordered roughly by how it is decided, not by priority.
 *
 * NORMAL is only ever produced when: the link is up, data is fresh, firmware severity is 0,
 * the MQ-2 has finished warming up and the climate sensor is valid.
 */
enum class DisplayState {
    DISCONNECTED,
    CONNECTING,
    STALE,
    CRITICAL,
    DANGER,
    WARNING,
    WARMUP,
    SENSOR_ERROR,
    NORMAL,
}

enum class LinkPhase { IDLE, CONNECTING, CONNECTED, RECONNECTING }

/** Individual active conditions shown as chips below the main state. */
enum class Condition {
    SMOKE_WARNING, SMOKE_ALARM, WATER_ALARM, HUMIDITY_ALARM, TEMPERATURE_ALARM, MQ2_WARMUP, CLIMATE_SENSOR_INVALID,
    SENSOR_FIELD_INVALID, BUZZER_MUTED,
}

data class DeviceStatus(
    val state: DisplayState,
    /** Firmware severity of the last packet, if any (shown even when stale, but labelled as old). */
    val lastSeverity: Severity?,
    val isFresh: Boolean,
    /** Age of the last accepted packet in ms, null if none received in this session. */
    val dataAgeMs: Long?,
    val conditions: Set<Condition>,
) {
    /** True only for the one state where the UI may say "SYSTEM NORMAL". */
    val isSystemNormal: Boolean get() = state == DisplayState.NORMAL
    val isAlarm: Boolean get() = state == DisplayState.WARNING || state == DisplayState.DANGER || state == DisplayState.CRITICAL
}

object DeviceStatusEvaluator {

    private val FIELD_ISSUES = setOf(
        FieldIssue.WATER_PERCENT_OUT_OF_RANGE,
        FieldIssue.SMOKE_ADC_OUT_OF_RANGE,
        FieldIssue.WATER_ADC_OUT_OF_RANGE,
        FieldIssue.TEMPERATURE_OUT_OF_RANGE,
        FieldIssue.HUMIDITY_OUT_OF_RANGE,
    )

    fun conditionsOf(p: TelemetryPacket): Set<Condition> = buildSet {
        if (p.flags.smokeWarning) add(Condition.SMOKE_WARNING)
        if (p.flags.smokeAlarm) add(Condition.SMOKE_ALARM)
        if (p.flags.waterAlarm) add(Condition.WATER_ALARM)
        if (p.flags.humidityAlarm) add(Condition.HUMIDITY_ALARM)
        if (p.temperatureAlarm) add(Condition.TEMPERATURE_ALARM)
        if (p.flags.mq2WarmingUp) add(Condition.MQ2_WARMUP)
        if (!p.flags.dhtValid) add(Condition.CLIMATE_SENSOR_INVALID)
        if (p.issues.any { it in FIELD_ISSUES }) {
            add(Condition.SENSOR_FIELD_INVALID)
        }
        if (p.flags.buzzerMuted) add(Condition.BUZZER_MUTED)
    }

    fun evaluate(
        link: LinkPhase,
        lastPacket: TelemetryPacket?,
        lastPacketAtMs: Long?,
        nowMs: Long,
        policy: StalenessPolicy = StalenessPolicy(),
    ): DeviceStatus {
        val age = lastPacketAtMs?.let { (nowMs - it).coerceAtLeast(0) }
        val conditions = lastPacket?.let(::conditionsOf) ?: emptySet()

        if (link == LinkPhase.IDLE) {
            return DeviceStatus(DisplayState.DISCONNECTED, lastPacket?.severity, false, age, conditions)
        }
        if (lastPacket == null || lastPacketAtMs == null) {
            // Linked (or linking) but no packet yet: never imply safety.
            return DeviceStatus(DisplayState.CONNECTING, null, false, null, emptySet())
        }
        if (link != LinkPhase.CONNECTED) {
            // Reconnecting: whatever we have is old by definition.
            return DeviceStatus(DisplayState.DISCONNECTED, lastPacket.severity, false, age, conditions)
        }
        if (policy.isStale(lastPacketAtMs, nowMs)) {
            return DeviceStatus(DisplayState.STALE, lastPacket.severity, false, age, conditions)
        }

        // Fresh data from a connected device: firmware severity is authoritative.
        val state = when (lastPacket.severity) {
            Severity.CRITICAL -> DisplayState.CRITICAL
            Severity.DANGER -> DisplayState.DANGER
            Severity.WARNING -> DisplayState.WARNING
            Severity.NORMAL -> when {
                lastPacket.flags.mq2WarmingUp -> DisplayState.WARMUP
                lastPacket.hasSensorError -> DisplayState.SENSOR_ERROR
                else -> DisplayState.NORMAL
            }
        }
        return DeviceStatus(state, lastPacket.severity, true, age, conditions)
    }
}
