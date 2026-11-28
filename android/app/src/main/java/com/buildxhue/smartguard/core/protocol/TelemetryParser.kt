package com.buildxhue.smartguard.core.protocol

/** Structural reasons a packet is rejected entirely. */
enum class ParseError { EMPTY, WRONG_LENGTH, UNSUPPORTED_VERSION, INVALID_SEVERITY, MALFORMED_JSON, MISSING_FIELD }

sealed interface ParseResult {
    data class Success(val packet: TelemetryPacket) : ParseResult
    data class Failure(val error: ParseError, val detail: String) : ParseResult
}

/** Little-endian helpers over a byte array. */
internal object LittleEndian {
    fun u8(b: ByteArray, i: Int): Int = b[i].toInt() and 0xFF
    fun u16(b: ByteArray, i: Int): Int = u8(b, i) or (u8(b, i + 1) shl 8)
    fun s16(b: ByteArray, i: Int): Int = u16(b, i).toShort().toInt()
    fun u32(b: ByteArray, i: Int): Long =
        (u8(b, i).toLong()) or (u8(b, i + 1).toLong() shl 8) or
            (u8(b, i + 2).toLong() shl 16) or (u8(b, i + 3).toLong() shl 24)
}

private const val HEX = "0123456789ABCDEF"

/** Locale-independent hex dump ("01 06 00 …"). */
fun ByteArray.toHex(): String = joinToString(" ") {
    val v = it.toInt() and 0xFF
    "${HEX[v shr 4]}${HEX[v and 0x0F]}"
}

/**
 * Decodes the fixed 20-byte, little-endian telemetry packet sent by the firmware.
 *
 * | off | type   | meaning                       |
 * |-----|--------|-------------------------------|
 * | 0   | uint8  | protocol version (1)          |
 * | 1   | uint8  | status flags                  |
 * | 2   | uint8  | severity 0..3                 |
 * | 3   | uint8  | water %                       |
 * | 4   | uint16 | smoke ADC raw                 |
 * | 6   | uint16 | water ADC raw                 |
 * | 8   | int16  | temperature ×100 (0x8000 bad) |
 * | 10  | uint16 | humidity ×100 (0xFFFF bad)    |
 * | 12  | uint32 | uptime seconds                |
 * | 16  | uint16 | sequence                      |
 * | 18  | uint16 | warmup seconds remaining      |
 */
object TelemetryParser {

    fun parse(bytes: ByteArray?, source: DataSource = DataSource.BLE): ParseResult {
        if (bytes == null || bytes.isEmpty()) return ParseResult.Failure(ParseError.EMPTY, "No data")
        if (bytes.size != BleProtocol.PACKET_LENGTH) {
            return ParseResult.Failure(
                ParseError.WRONG_LENGTH,
                "Expected ${BleProtocol.PACKET_LENGTH} bytes, got ${bytes.size}",
            )
        }
        val version = LittleEndian.u8(bytes, 0)
        if (version !in BleProtocol.SUPPORTED_VERSIONS) {
            return ParseResult.Failure(ParseError.UNSUPPORTED_VERSION, "Protocol version $version is not supported")
        }
        val flags = StatusFlags(LittleEndian.u8(bytes, 1))
        val severityCode = LittleEndian.u8(bytes, 2)
        val severity = Severity.fromCode(severityCode)
            ?: return ParseResult.Failure(ParseError.INVALID_SEVERITY, "Severity $severityCode is out of range 0..3")

        val issues = mutableSetOf<FieldIssue>()

        val waterPctRaw = LittleEndian.u8(bytes, 3)
        val waterPercent = if (waterPctRaw in 0..100) waterPctRaw else null.also { issues += FieldIssue.WATER_PERCENT_OUT_OF_RANGE }

        val smokeAdc = LittleEndian.u16(bytes, 4)
        val smokeRaw = if (smokeAdc <= BleProtocol.ADC_MAX) smokeAdc else null.also { issues += FieldIssue.SMOKE_ADC_OUT_OF_RANGE }

        val waterAdc = LittleEndian.u16(bytes, 6)
        val waterRaw = if (waterAdc <= BleProtocol.ADC_MAX) waterAdc else null.also { issues += FieldIssue.WATER_ADC_OUT_OF_RANGE }

        val tempRaw = LittleEndian.s16(bytes, 8)
        val humRaw = LittleEndian.u16(bytes, 10)
        val (temperature, humidity) = decodeClimate(tempRaw, humRaw, flags.dhtValid, issues)

        val uptime = LittleEndian.u32(bytes, 12)
        val sequence = LittleEndian.u16(bytes, 16)
        var warmup = LittleEndian.u16(bytes, 18)
        if (warmup > BleProtocol.WARMUP_MAX_SECONDS) {
            issues += FieldIssue.WARMUP_OUT_OF_RANGE
            warmup = 0
        }

        return ParseResult.Success(
            TelemetryPacket(
                version = version,
                flags = flags,
                severity = severity,
                waterPercent = waterPercent,
                smokeRaw = smokeRaw,
                waterRaw = waterRaw,
                temperatureC = temperature,
                humidityPct = humidity,
                uptimeSeconds = uptime,
                sequence = sequence,
                warmupRemainingSeconds = warmup,
                issues = issues,
                source = source,
                rawHex = bytes.toHex(),
            ),
        )
    }

    internal fun decodeClimate(
        tempRaw: Int,
        humRaw: Int,
        dhtValid: Boolean,
        issues: MutableSet<FieldIssue>,
    ): Pair<Double?, Double?> {
        val temperature: Double? = when {
            tempRaw == BleProtocol.TEMPERATURE_INVALID_RAW -> null.also { issues += FieldIssue.TEMPERATURE_SENTINEL }
            !dhtValid -> null
            else -> {
                val c = tempRaw / 100.0
                if (c < BleProtocol.TEMP_MIN_C || c > BleProtocol.TEMP_MAX_C) {
                    issues += FieldIssue.TEMPERATURE_OUT_OF_RANGE
                    null
                } else c
            }
        }
        val humidity: Double? = when {
            humRaw == BleProtocol.HUMIDITY_INVALID_RAW -> null.also { issues += FieldIssue.HUMIDITY_SENTINEL }
            !dhtValid -> null
            humRaw > 10_000 -> null.also { issues += FieldIssue.HUMIDITY_OUT_OF_RANGE }
            else -> humRaw / 100.0
        }
        if (!dhtValid) issues += FieldIssue.DHT_FLAG_INVALID
        return temperature to humidity
    }
}

/** Builds firmware-format packets. Used by Demo Mode and tests only. */
object PacketEncoder {
    fun encode(
        flags: StatusFlags,
        severity: Int,
        waterPercent: Int,
        smokeRaw: Int,
        waterRaw: Int,
        temperatureRaw: Int,
        humidityRaw: Int,
        uptimeSeconds: Long,
        sequence: Int,
        warmupRemaining: Int,
        version: Int = BleProtocol.SUPPORTED_VERSION,
    ): ByteArray {
        val b = ByteArray(BleProtocol.PACKET_LENGTH)
        b[0] = version.toByte()
        b[1] = flags.raw.toByte()
        b[2] = severity.toByte()
        b[3] = waterPercent.toByte()
        putU16(b, 4, smokeRaw)
        putU16(b, 6, waterRaw)
        putU16(b, 8, temperatureRaw and 0xFFFF)
        putU16(b, 10, humidityRaw)
        b[12] = (uptimeSeconds and 0xFF).toByte()
        b[13] = ((uptimeSeconds shr 8) and 0xFF).toByte()
        b[14] = ((uptimeSeconds shr 16) and 0xFF).toByte()
        b[15] = ((uptimeSeconds shr 24) and 0xFF).toByte()
        putU16(b, 16, sequence and 0xFFFF)
        putU16(b, 18, warmupRemaining)
        return b
    }

    private fun putU16(b: ByteArray, i: Int, v: Int) {
        b[i] = (v and 0xFF).toByte()
        b[i + 1] = ((v shr 8) and 0xFF).toByte()
    }
}
