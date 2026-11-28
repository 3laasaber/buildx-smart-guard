package com.buildxhue.smartguard.core.link

import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/** Outcome of feeding one packet to [SequenceTracker]. */
enum class SequenceOutcome { FIRST, IN_ORDER, GAP, DUPLICATE, DEVICE_RESTART, RESYNC }

/**
 * Tracks the uint16 packet sequence number to detect missing, duplicated and out-of-order
 * packets, and device restarts (uptime going backwards).
 */
class SequenceTracker(private val maxForwardGap: Int = 600) {
    var received: Long = 0; private set
    var missed: Long = 0; private set
    var duplicates: Long = 0; private set
    var restarts: Int = 0; private set
    var lastGap: Int = 0; private set

    private var lastSeq: Int? = null
    private var lastUptime: Long? = null

    /** Packet loss in percent over this session (0 when nothing was received). */
    val lossPercent: Double
        get() = if (received + missed == 0L) 0.0 else missed * 100.0 / (received + missed)

    fun onPacket(sequence: Int, uptimeSeconds: Long): SequenceOutcome {
        val prevSeq = lastSeq
        val prevUptime = lastUptime
        val seq = sequence and 0xFFFF

        if (prevSeq == null || prevUptime == null) {
            accept(seq, uptimeSeconds)
            return SequenceOutcome.FIRST
        }
        // Uptime moving backwards by more than a couple of seconds => the device rebooted.
        if (uptimeSeconds + 2 < prevUptime) {
            restarts++
            accept(seq, uptimeSeconds)
            return SequenceOutcome.DEVICE_RESTART
        }
        val diff = (seq - prevSeq) and 0xFFFF
        return when {
            diff == 0 -> { duplicates++; SequenceOutcome.DUPLICATE }
            diff == 1 -> { accept(seq, uptimeSeconds); SequenceOutcome.IN_ORDER }
            diff <= maxForwardGap -> {
                missed += (diff - 1)
                lastGap = diff - 1
                accept(seq, uptimeSeconds)
                SequenceOutcome.GAP
            }
            else -> { accept(seq, uptimeSeconds); SequenceOutcome.RESYNC }
        }
    }

    private fun accept(seq: Int, uptime: Long) {
        received++
        lastSeq = seq
        lastUptime = uptime
    }

    fun reset() {
        received = 0; missed = 0; duplicates = 0; restarts = 0; lastGap = 0
        lastSeq = null; lastUptime = null
    }
}

/** Freshness thresholds. The firmware sends ~1 packet/s. */
data class StalenessPolicy(
    /** No new packet for this long => readings are STALE and never shown as normal. */
    val staleAfterMs: Long = 3_500,
    /** No new packet for this long => a "connection lost" event is raised. */
    val lostAfterMs: Long = 10_000,
) {
    fun isStale(lastPacketAtMs: Long?, nowMs: Long): Boolean =
        lastPacketAtMs == null || nowMs - lastPacketAtMs > staleAfterMs

    fun isLost(lastPacketAtMs: Long?, nowMs: Long): Boolean =
        lastPacketAtMs != null && nowMs - lastPacketAtMs > lostAfterMs
}

/** Exponential backoff with jitter for BLE/Wi-Fi reconnection. */
class ReconnectBackoff(
    private val baseMs: Long = 1_000,
    private val maxMs: Long = 30_000,
    private val factor: Double = 2.0,
    private val jitterRatio: Double = 0.2,
    private val random: Random = Random.Default,
) {
    var attempt: Int = 0; private set

    /** Delay before the next attempt; increments the attempt counter. */
    fun nextDelayMs(): Long {
        val exp = baseMs * factor.pow(attempt.coerceAtMost(30).toDouble())
        val capped = min(exp, maxMs.toDouble())
        val jitter = capped * jitterRatio * (random.nextDouble() * 2 - 1)
        attempt++
        return (capped + jitter).toLong().coerceIn(baseMs / 2, maxMs + (maxMs * jitterRatio).toLong())
    }

    fun reset() { attempt = 0 }
}

/** Why a link went down — decides whether we should automatically reconnect. */
enum class DisconnectCause { USER_REQUESTED, LINK_LOST, CONNECT_FAILED, BLUETOOTH_OFF, PERMISSION_MISSING, SERVICE_NOT_FOUND }

object ReconnectPolicy {
    fun shouldReconnect(cause: DisconnectCause, autoReconnectEnabled: Boolean): Boolean = when (cause) {
        DisconnectCause.USER_REQUESTED,
        DisconnectCause.BLUETOOTH_OFF,
        DisconnectCause.PERMISSION_MISSING,
        DisconnectCause.SERVICE_NOT_FOUND -> false
        DisconnectCause.LINK_LOST, DisconnectCause.CONNECT_FAILED -> autoReconnectEnabled
    }
}
