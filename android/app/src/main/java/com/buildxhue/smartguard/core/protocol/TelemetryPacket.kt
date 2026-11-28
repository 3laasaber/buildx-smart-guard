package com.buildxhue.smartguard.core.protocol

/** Firmware alarm severity (byte 2 of the telemetry packet). */
enum class Severity(val code: Int) {
    NORMAL(0), WARNING(1), DANGER(2), CRITICAL(3);

    companion object {
        fun fromCode(code: Int): Severity? = entries.firstOrNull { it.code == code }
    }
}

/** Status flag byte (byte 1 of the telemetry packet). */
@JvmInline
value class StatusFlags(val raw: Int) {
    private fun bit(n: Int) = (raw shr n) and 1 == 1

    val mq2WarmingUp: Boolean get() = bit(0)
    val dhtValid: Boolean get() = bit(1)
    val smokeWarning: Boolean get() = bit(2)
    val smokeAlarm: Boolean get() = bit(3)
    val waterAlarm: Boolean get() = bit(4)
    val humidityAlarm: Boolean get() = bit(5)
    val buzzerMuted: Boolean get() = bit(6)
    /** Bit 7: v1 = Wi-Fi AP ready, v2 = temperature alarm. Use [TelemetryPacket.temperatureAlarm]. */
    val bit7: Boolean get() = bit(7)
    val wifiApReady: Boolean get() = bit(7)

    companion object {
        const val MQ2_WARMUP = 1 shl 0
        const val DHT_VALID = 1 shl 1
        const val SMOKE_WARNING = 1 shl 2
        const val SMOKE_ALARM = 1 shl 3
        const val WATER_ALARM = 1 shl 4
        const val HUMIDITY_ALARM = 1 shl 5
        const val BUZZER_MUTED = 1 shl 6
        const val WIFI_AP_READY = 1 shl 7

        fun of(
            mq2WarmingUp: Boolean = false,
            dhtValid: Boolean = false,
            smokeWarning: Boolean = false,
            smokeAlarm: Boolean = false,
            waterAlarm: Boolean = false,
            humidityAlarm: Boolean = false,
            buzzerMuted: Boolean = false,
            wifiApReady: Boolean = false,
            /** Raw bit 7 (v2: temperature alarm). */
            temperatureAlarm: Boolean = false,
        ): StatusFlags {
            var v = 0
            if (mq2WarmingUp) v = v or MQ2_WARMUP
            if (dhtValid) v = v or DHT_VALID
            if (smokeWarning) v = v or SMOKE_WARNING
            if (smokeAlarm) v = v or SMOKE_ALARM
            if (waterAlarm) v = v or WATER_ALARM
            if (humidityAlarm) v = v or HUMIDITY_ALARM
            if (buzzerMuted) v = v or BUZZER_MUTED
            if (wifiApReady || temperatureAlarm) v = v or WIFI_AP_READY
            return StatusFlags(v)
        }
    }
}

/** A field-level validation problem. The packet is still used, but the field is shown as unavailable. */
enum class FieldIssue {
    TEMPERATURE_SENTINEL,
    TEMPERATURE_OUT_OF_RANGE,
    HUMIDITY_SENTINEL,
    HUMIDITY_OUT_OF_RANGE,
    DHT_FLAG_INVALID,
    WATER_PERCENT_OUT_OF_RANGE,
    SMOKE_ADC_OUT_OF_RANGE,
    WATER_ADC_OUT_OF_RANGE,
    WARMUP_OUT_OF_RANGE,
}

/** Where a telemetry sample came from. DEMO data must never be presented as device data. */
enum class DataSource { BLE, WIFI, CLOUD, DEMO }

/**
 * A decoded, validated telemetry sample.
 *
 * Nullable sensor fields mean "unavailable / invalid" — they are never substituted with zero.
 */
data class TelemetryPacket(
    val version: Int,
    val flags: StatusFlags,
    val severity: Severity,
    /** 0..100, or null when out of range. */
    val waterPercent: Int?,
    /** Raw MQ-2 ADC value (NOT ppm), or null when out of range. */
    val smokeRaw: Int?,
    /** Raw water sensor ADC value, or null when out of range. */
    val waterRaw: Int?,
    /** °C, or null when invalid. */
    val temperatureC: Double?,
    /** %RH, or null when invalid. */
    val humidityPct: Double?,
    val uptimeSeconds: Long,
    /** uint16 sequence number; null when the source does not provide one (Wi-Fi JSON may not). */
    val sequence: Int?,
    val warmupRemainingSeconds: Int,
    val issues: Set<FieldIssue> = emptySet(),
    val source: DataSource = DataSource.BLE,
    /** Hex dump of the raw bytes (BLE) for packet logs; null for JSON sources. */
    val rawHex: String? = null,
) {
    val isWarmingUp: Boolean get() = flags.mq2WarmingUp
    /** Temperature warning (protocol v2 only). */
    val temperatureAlarm: Boolean get() = version >= 2 && flags.bit7
    val hasSensorError: Boolean
        get() = !flags.dhtValid || issues.any { it != FieldIssue.WARMUP_OUT_OF_RANGE }
}
