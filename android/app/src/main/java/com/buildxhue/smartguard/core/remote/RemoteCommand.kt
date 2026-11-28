package com.buildxhue.smartguard.core.remote

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.random.Random

/** Command types supported by firmware 2.x. Calibration and Wi-Fi forget are BLE-only. */
enum class CommandType(val wire: String, val bleOnly: Boolean = false) {
    CONFIG_SET("config_set"), CONFIG_DEFAULTS("config_defaults"), MUTE("mute"), UNMUTE("unmute"),
    LED_TEST("led_test"), BUZZER_TEST("buzzer_test"),
    CALIBRATE("calibrate", bleOnly = true), WIFI_FORGET("wifi_forget", bleOnly = true);
}

data class RemoteCommand(
    val id: String,
    val deviceId: String,
    val type: CommandType,
    val createdAt: Long,
    val expiresAt: Long,
    val baseRevision: Long? = null,
    val payload: Map<String, Int> = emptyMap(),
    val calibrationStep: String? = null,
    val confirm: Boolean = false,
    val by: String? = null,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("id", id); put("deviceId", deviceId); put("type", type.wire)
        put("createdAt", createdAt); put("expiresAt", expiresAt)
        baseRevision?.let { put("baseRevision", it) }
        by?.let { put("by", it) }
        if (type == CommandType.CALIBRATE) putJsonObject("payload") { put("step", calibrationStep ?: ""); put("confirm", confirm) }
        else if (payload.isNotEmpty()) putJsonObject("payload") { payload.forEach { (k, v) -> put(k, v) } }
    }

    /** Map for Firebase setValue (numbers as Long so RTDB rules see numbers). */
    @Suppress("UNCHECKED_CAST")
    fun toFirebaseMap(): Map<String, Any?> = JsonMapper.toAny(toJson()) as Map<String, Any?>

    companion object {
        const val DEFAULT_LIFETIME_MS = 2 * 60_000L
        const val MAX_LIFETIME_MS = 10 * 60_000L
        private const val ID_CHARS = "abcdefghijkmnpqrstuvwxyz23456789"

        fun newId(random: Random = Random.Default): String =
            "c" + (1..15).map { ID_CHARS[random.nextInt(ID_CHARS.length)] }.joinToString("")

        fun create(
            deviceId: String, type: CommandType, nowMs: Long, payload: Map<String, Int> = emptyMap(),
            baseRevision: Long? = null, by: String? = null, lifetimeMs: Long = DEFAULT_LIFETIME_MS,
            calibrationStep: String? = null, confirm: Boolean = false, random: Random = Random.Default,
        ) = RemoteCommand(
            id = newId(random), deviceId = deviceId, type = type, createdAt = nowMs,
            expiresAt = nowMs + lifetimeMs.coerceIn(10_000L, MAX_LIFETIME_MS), baseRevision = baseRevision,
            payload = payload, calibrationStep = calibrationStep, confirm = confirm, by = by,
        )
    }
}

/** Visible lifecycle of a command: never "applied" until the DEVICE acknowledges it. */
enum class CommandStatus { SENDING, PENDING, APPLIED, REJECTED, OFFLINE, TIMEOUT, FAILED }

data class CommandAck(val id: String, val status: String, val reason: String, val revision: Long?)

object AckParser {
    fun parse(id: String, obj: JsonObject): CommandAck? {
        val status = (obj["status"] as? JsonPrimitive)?.content ?: return null
        val reason = (obj["reason"] as? JsonPrimitive)?.content ?: ""
        val rev = (obj["revision"] as? JsonPrimitive)?.content?.toLongOrNull()
        val ackId = (obj["id"] as? JsonPrimitive)?.content ?: id
        return CommandAck(ackId, status, reason, rev)
    }
}

/**
 * Tracks one sent command. Inputs: write result, ack, device online state, clock.
 * - write failed -> FAILED
 * - device offline when sent -> OFFLINE (it may still run later if it reconnects before expiry)
 * - ack "applied"/"rejected" -> APPLIED/REJECTED ("pending" keeps PENDING, e.g. calibration sampling)
 * - expiry passed without ack -> TIMEOUT (device will reject it as expired)
 */
class CommandTracker(val command: RemoteCommand) {
    var status: CommandStatus = CommandStatus.SENDING; private set
    var reason: String = ""; private set
    var appliedRevision: Long? = null; private set

    fun onWriteResult(success: Boolean, deviceOnline: Boolean, error: String? = null) {
        if (status != CommandStatus.SENDING) return
        status = when {
            !success -> CommandStatus.FAILED.also { reason = error ?: "write_failed" }
            !deviceOnline -> CommandStatus.OFFLINE
            else -> CommandStatus.PENDING
        }
    }

    fun onAck(ack: CommandAck) {
        if (ack.id != command.id || isFinal()) return
        when (ack.status) {
            "applied" -> { status = CommandStatus.APPLIED; appliedRevision = ack.revision }
            "rejected" -> status = CommandStatus.REJECTED
            "pending" -> status = CommandStatus.PENDING
        }
        reason = ack.reason
    }

    fun onDeviceOnline() { if (status == CommandStatus.OFFLINE) status = CommandStatus.PENDING }

    fun onTick(nowMs: Long) {
        if ((status == CommandStatus.PENDING || status == CommandStatus.OFFLINE || status == CommandStatus.SENDING) && nowMs >= command.expiresAt) {
            status = CommandStatus.TIMEOUT
        }
    }

    fun isFinal() = status == CommandStatus.APPLIED || status == CommandStatus.REJECTED ||
        status == CommandStatus.TIMEOUT || status == CommandStatus.FAILED
}
