package com.buildxhue.smartguard.core.wifi

import com.buildxhue.smartguard.core.protocol.BleProtocol
import com.buildxhue.smartguard.core.protocol.DataSource
import com.buildxhue.smartguard.core.protocol.FieldIssue
import com.buildxhue.smartguard.core.protocol.ParseError
import com.buildxhue.smartguard.core.protocol.ParseResult
import com.buildxhue.smartguard.core.protocol.Severity
import com.buildxhue.smartguard.core.protocol.StatusFlags
import com.buildxhue.smartguard.core.protocol.TelemetryPacket
import com.buildxhue.smartguard.core.protocol.TelemetryParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Parses the JSON returned by `GET http://192.168.4.1/api`.
 *
 * IMPORTANT: the firmware source was not available while this app was written, so the exact JSON
 * schema could not be verified. This parser is therefore deliberately tolerant: it accepts common
 * key spellings (camelCase, snake_case, nested objects) and **fails closed** — if the severity
 * cannot be determined, the payload is rejected rather than shown as "normal".
 * Update [Keys] once the firmware's schema is confirmed (see BLE_PROTOCOL.md §Wi-Fi).
 */
object WifiJsonParser {

    object Keys {
        val version = listOf("v", "version", "protocol", "protocolversion", "proto")
        val flags = listOf("flags", "status", "statusflags")
        val severity = listOf("severity", "sev", "buzzerlevel", "level", "alarmlevel", "state", "alarm")  // buzzerLevel = firmware V4.x
        val waterPct = listOf("waterpct", "waterpercent", "waterpercentage", "water", "waterlevel")
        val smokeRaw = listOf("smokeraw", "smoke", "mq2", "mq2raw", "smokeadc", "gas", "gasraw")
        val waterRaw = listOf("waterraw", "wateradc")
        val temperature = listOf("temperature", "temp", "tempc", "temperaturec", "t")
        val humidity = listOf("humidity", "hum", "rh", "humiditypct", "h")
        val uptime = listOf("uptime", "uptimes", "uptimeseconds", "uptimesec")
        val sequence = listOf("seq", "sequence", "packetseq", "counter")
        val warmupRemaining = listOf("warmupremaining", "warmupleft", "warmupseconds", "warmups", "warmupremainings", "warmuptime")
        val warmingUp = listOf("warmup", "warmingup", "mq2warmup", "warming", "iswarmingup")
        val dhtValid = listOf("dhtvalid", "dhtok", "climatevalid", "dht")
        val smokeWarning = listOf("smokewarning", "smokewarn")
        val smokeAlarm = listOf("smokealarm")
        val waterAlarm = listOf("wateralarm", "leak", "leakalarm")
        val humidityAlarm = listOf("humidityalarm", "humalarm")
        val muted = listOf("muted", "buzzermuted", "mute")
        val apReady = listOf("apready", "wifiready", "wifiapready")
        val tempAlarm = listOf("tempalarm", "temperaturealarm", "temperaturewarning", "climatetemplevel")
    }

    private val json = Json { isLenient = true; ignoreUnknownKeys = true }

    fun parse(body: String?, source: DataSource = DataSource.WIFI): ParseResult {
        if (body.isNullOrBlank()) return ParseResult.Failure(ParseError.EMPTY, "Empty response")
        val root = try {
            json.parseToJsonElement(body)
        } catch (e: Exception) {
            return ParseResult.Failure(ParseError.MALFORMED_JSON, e.message ?: "Malformed JSON")
        }
        if (root !is JsonObject) return ParseResult.Failure(ParseError.MALFORMED_JSON, "Top-level JSON is not an object")
        return parseObject(root, source)
    }

    /** Parses an already-decoded object (e.g. converted from a Firebase snapshot with [JsonMapper]). */
    fun parseObject(root: JsonObject, source: DataSource = DataSource.CLOUD): ParseResult {
        val map = HashMap<String, JsonPrimitive>()
        flatten(root, "", map)
        fun prim(keys: List<String>): JsonPrimitive? = keys.firstNotNullOfOrNull { map[it] }
        fun num(keys: List<String>): Double? = prim(keys)?.let { p ->
            if (p is JsonNull) null else p.content.trim().toDoubleOrNull()
        }
        fun bool(keys: List<String>): Boolean? = prim(keys)?.let { p ->
            when (p.content.trim().lowercase()) {
                "true", "1", "yes", "on" -> true
                "false", "0", "no", "off" -> false
                else -> null
            }
        }

        val version = num(Keys.version)?.toInt() ?: BleProtocol.SUPPORTED_VERSION
        if (version !in BleProtocol.SUPPORTED_VERSIONS) {
            return ParseResult.Failure(ParseError.UNSUPPORTED_VERSION, "Protocol version $version is not supported")
        }

        val severity = parseSeverity(prim(Keys.severity))
            ?: return ParseResult.Failure(ParseError.MISSING_FIELD, "Severity missing or invalid — cannot determine alarm state")

        // "warmup" may be a boolean or a remaining-seconds number depending on firmware.
        val warmupSeconds = num(Keys.warmupRemaining) ?: num(listOf("warmup"))?.takeIf { bool(listOf("warmup")) == null || it > 1 }
        val flagsNumeric = prim(Keys.flags)?.content?.trim()?.toIntOrNull()?.takeIf { it in 0..255 }
        val flags = flagsNumeric?.let(::StatusFlags) ?: StatusFlags.of(
            mq2WarmingUp = (warmupSeconds ?: 0.0) > 0 || bool(Keys.warmingUp) == true,
            dhtValid = bool(Keys.dhtValid) ?: (num(Keys.temperature) != null && num(Keys.humidity) != null),
            smokeWarning = bool(Keys.smokeWarning) ?: false,
            smokeAlarm = bool(Keys.smokeAlarm) ?: false,
            waterAlarm = bool(Keys.waterAlarm) ?: false,
            humidityAlarm = bool(Keys.humidityAlarm) ?: false,
            buzzerMuted = bool(Keys.muted) ?: false,
            wifiApReady = version == 1 && (bool(Keys.apReady) ?: true),
            temperatureAlarm = version >= 2 && ((bool(Keys.tempAlarm) ?: false) || (num(listOf("templevel", "climatetemplevel")) ?: 0.0) >= 1),
        )

        val issues = mutableSetOf<FieldIssue>()
        val waterPct = num(Keys.waterPct)?.let { v ->
            if (v in 0.0..100.0) v.toInt() else null.also { issues += FieldIssue.WATER_PERCENT_OUT_OF_RANGE }
        }
        val smoke = num(Keys.smokeRaw)?.let { v ->
            if (v >= 0 && v <= BleProtocol.ADC_MAX) v.toInt() else null.also { issues += FieldIssue.SMOKE_ADC_OUT_OF_RANGE }
        }
        val waterRaw = num(Keys.waterRaw)?.let { v ->
            if (v >= 0 && v <= BleProtocol.ADC_MAX) v.toInt() else null.also { issues += FieldIssue.WATER_ADC_OUT_OF_RANGE }
        }

        // JSON may carry °C directly, the ×100 integer form, or sentinels.
        val tRaw = num(Keys.temperature)?.let { v ->
            when {
                v == BleProtocol.TEMPERATURE_INVALID_RAW.toDouble() || v == 32768.0 -> BleProtocol.TEMPERATURE_INVALID_RAW
                v > 200 || v < -100 -> v.toInt() // already ×100
                else -> Math.round(v * 100).toInt()
            }
        } ?: BleProtocol.TEMPERATURE_INVALID_RAW
        val hRaw = num(Keys.humidity)?.let { v ->
            when {
                v == 65535.0 || v < 0 -> BleProtocol.HUMIDITY_INVALID_RAW
                v > 100.0 && v <= 10_000.0 -> v.toInt() // already ×100
                v > 10_000.0 -> 10_001
                else -> Math.round(v * 100).toInt()
            }
        } ?: BleProtocol.HUMIDITY_INVALID_RAW
        val (temp, hum) = TelemetryParser.decodeClimate(tRaw, hRaw, flags.dhtValid, issues)

        val warmup = warmupSeconds?.toInt()?.coerceIn(0, BleProtocol.WARMUP_MAX_SECONDS) ?: 0

        return ParseResult.Success(
            TelemetryPacket(
                version = version,
                flags = flags,
                severity = severity,
                waterPercent = waterPct,
                smokeRaw = smoke,
                waterRaw = waterRaw,
                temperatureC = temp,
                humidityPct = hum,
                uptimeSeconds = num(Keys.uptime)?.toLong() ?: 0L,
                sequence = num(Keys.sequence)?.toInt()?.and(0xFFFF),
                warmupRemainingSeconds = warmup,
                issues = issues,
                source = source,
                rawHex = null,
            ),
        )
    }

    internal fun parseSeverity(p: JsonPrimitive?): Severity? {
        if (p == null || p is JsonNull) return null
        val c = p.content.trim()
        c.toIntOrNull()?.let { return Severity.fromCode(it) }
        return when (c.lowercase()) {
            "normal", "ok", "safe" -> Severity.NORMAL
            "warning", "warn" -> Severity.WARNING
            "danger", "alarm" -> Severity.DANGER
            "critical", "crit" -> Severity.CRITICAL
            else -> null
        }
    }

    private fun normalize(key: String) = key.lowercase().filter { it.isLetterOrDigit() }

    /** Flattens nested objects. Each leaf is stored under its own key and under "parent+key". */
    private fun flatten(el: JsonElement, prefix: String, out: MutableMap<String, JsonPrimitive>) {
        when (el) {
            is JsonObject -> el.forEach { (k, v) ->
                val nk = normalize(k)
                if (v is JsonPrimitive) {
                    out.putIfAbsent(nk, v)
                    if (prefix.isNotEmpty()) out.putIfAbsent(prefix + nk, v)
                } else {
                    flatten(v, nk, out)
                }
            }
            is JsonArray -> Unit
            is JsonPrimitive -> Unit
        }
    }
}
