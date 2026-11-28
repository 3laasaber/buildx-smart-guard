package com.buildxhue.smartguard.core.alarm

import com.buildxhue.smartguard.core.protocol.Severity
import com.buildxhue.smartguard.core.protocol.TelemetryPacket

enum class MuteRequest { MUTE, UNMUTE }

/** Why the mute button is (not) available. Mirrors the firmware rule: warning level only. */
enum class MuteEligibility { ALLOWED, NOT_CONNECTED, DATA_STALE, NOT_WARNING_LEVEL, ALREADY_MUTED, NOT_MUTED, BUSY }

sealed interface MuteCommandState {
    data object Idle : MuteCommandState
    data class Sending(val request: MuteRequest, val atMs: Long) : MuteCommandState
    /** GATT/HTTP write succeeded; waiting for telemetry to show the new state. */
    data class AwaitingConfirmation(val request: MuteRequest, val sentAtMs: Long) : MuteCommandState
    data class Confirmed(val request: MuteRequest, val atMs: Long) : MuteCommandState
    /** Write succeeded but telemetry never reflected it (e.g. firmware refused because severity rose). */
    data class NotApplied(val request: MuteRequest, val atMs: Long) : MuteCommandState
    data class Failed(val request: MuteRequest, val message: String) : MuteCommandState
}

/**
 * Tracks a mute/unmute command until the **telemetry** confirms it. A successful write alone
 * is never treated as confirmation.
 */
class MuteCommandTracker(private val confirmTimeoutMs: Long = 4_000) {

    var state: MuteCommandState = MuteCommandState.Idle
        private set

    /** Time the firmware reported muted=true after a confirmed MUTE (for an approximate countdown). */
    var mutedSinceMs: Long? = null
        private set

    fun eligibility(request: MuteRequest, status: DeviceStatus, last: TelemetryPacket?): MuteEligibility {
        if (state is MuteCommandState.Sending || state is MuteCommandState.AwaitingConfirmation) return MuteEligibility.BUSY
        if (last == null || status.state == DisplayState.DISCONNECTED || status.state == DisplayState.CONNECTING) {
            return MuteEligibility.NOT_CONNECTED
        }
        if (!status.isFresh) return MuteEligibility.DATA_STALE
        return when (request) {
            MuteRequest.MUTE -> when {
                last.flags.buzzerMuted -> MuteEligibility.ALREADY_MUTED
                last.severity != Severity.WARNING -> MuteEligibility.NOT_WARNING_LEVEL
                else -> MuteEligibility.ALLOWED
            }
            MuteRequest.UNMUTE -> if (last.flags.buzzerMuted) MuteEligibility.ALLOWED else MuteEligibility.NOT_MUTED
        }
    }

    fun onSendStarted(request: MuteRequest, nowMs: Long) {
        state = MuteCommandState.Sending(request, nowMs)
    }

    fun onWriteResult(success: Boolean, nowMs: Long, error: String? = null) {
        val s = state as? MuteCommandState.Sending ?: return
        state = if (success) MuteCommandState.AwaitingConfirmation(s.request, nowMs)
        else MuteCommandState.Failed(s.request, error ?: "Write failed")
    }

    fun onTelemetry(p: TelemetryPacket, nowMs: Long) {
        val muted = p.flags.buzzerMuted
        if (muted && mutedSinceMs == null) mutedSinceMs = nowMs
        if (!muted) mutedSinceMs = null

        val s = state as? MuteCommandState.AwaitingConfirmation ?: return
        val applied = when (s.request) {
            MuteRequest.MUTE -> muted
            MuteRequest.UNMUTE -> !muted
        }
        if (applied) state = MuteCommandState.Confirmed(s.request, nowMs)
        else if (nowMs - s.sentAtMs > confirmTimeoutMs) state = MuteCommandState.NotApplied(s.request, nowMs)
    }

    /** Called periodically so a timeout is detected even if telemetry stops. */
    fun onTick(nowMs: Long) {
        val s = state as? MuteCommandState.AwaitingConfirmation ?: return
        if (nowMs - s.sentAtMs > confirmTimeoutMs) state = MuteCommandState.NotApplied(s.request, nowMs)
    }

    fun clear() { state = MuteCommandState.Idle }

    fun reset() { state = MuteCommandState.Idle; mutedSinceMs = null }
}
