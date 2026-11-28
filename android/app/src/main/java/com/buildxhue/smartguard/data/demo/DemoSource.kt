package com.buildxhue.smartguard.data.demo

import com.buildxhue.smartguard.core.protocol.DataSource
import com.buildxhue.smartguard.core.protocol.PacketEncoder
import com.buildxhue.smartguard.core.protocol.ParseResult
import com.buildxhue.smartguard.core.protocol.StatusFlags
import com.buildxhue.smartguard.core.protocol.TelemetryParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sin

/**
 * DEMO MODE — simulated packets in the firmware format, always tagged DataSource.DEMO.
 * Never presented as device telemetry: the UI shows a persistent "DEMO — simulated data" banner.
 * Scenario loop (~3 min): warmup → normal → smoke rising (warning, danger, critical) → recovery →
 * water leak → high humidity → sensor glitch → normal.
 */
class DemoSource(private val scope: CoroutineScope) {
    val running = MutableStateFlow(false)
    private val _telemetry = MutableSharedFlow<Pair<ParseResult, Long>>(extraBufferCapacity = 8)
    val telemetry: SharedFlow<Pair<ParseResult, Long>> = _telemetry
    private var job: Job? = null
    private var mutedUntil = 0L
    private var lastSeverity = 0

    fun start() {
        job?.cancel()
        running.value = true
        job = scope.launch {
            var t = 0
            var seq = 0
            while (isActive) {
                val s = scenario(t)
                val now = System.currentTimeMillis()
                if (s.severity != 1) mutedUntil = 0
                lastSeverity = s.severity
                val muted = now < mutedUntil
                val flags = StatusFlags.of(
                    mq2WarmingUp = s.warmup > 0, dhtValid = s.dhtValid, smokeWarning = s.smokeLevel == 1,
                    smokeAlarm = s.smokeLevel >= 2, waterAlarm = s.water >= 30, humidityAlarm = s.hum >= 75,
                    buzzerMuted = muted,
                )
                val bytes = PacketEncoder.encode(flags, s.severity, s.water, s.smoke, 150 + s.water * 24,
                    if (s.dhtValid) (s.temp * 100).toInt() else -32768, if (s.dhtValid) (s.hum * 100).toInt() else 0xFFFF,
                    t.toLong(), ++seq, s.warmup)
                _telemetry.tryEmit(TelemetryParser.parse(bytes, DataSource.DEMO) to now)
                t = (t + 1) % 200
                delay(1_000)
            }
        }
    }

    fun stop() { job?.cancel(); running.value = false }

    /** Same rule as the firmware: only warning level can be muted. */
    fun mute(): Boolean { if (lastSeverity != 1) return false; mutedUntil = System.currentTimeMillis() + 30_000; return true }
    fun unmute() { mutedUntil = 0 }

    private data class S(val warmup: Int, val smoke: Int, val smokeLevel: Int, val water: Int, val temp: Double, val hum: Double, val dhtValid: Boolean, val severity: Int)

    private fun scenario(t: Int): S {
        val wobble = (sin(t / 3.0) * 12).toInt()
        val warmup = if (t < 20) 20 - t else 0
        val smoke = when (t) {
            in 0..39 -> 660 + wobble
            in 40..59 -> 660 + (t - 40) * 25 + wobble        // rises through 850 (warning)
            in 60..69 -> 1180 + (t - 60) * 100                // danger -> critical (2000+)
            in 70..84 -> 2550 - (t - 70) * 100
            in 85..99 -> 760 + wobble                          // below 800 -> recovers after 5 s
            else -> 665 + wobble
        }
        val smokeLevel = if (warmup > 0) 0 else when {
            smoke >= 2000 -> 3; smoke >= 1100 -> 2; smoke >= 850 -> 1; else -> 0
        }
        val water = when (t) { in 110..119 -> (t - 110) * 9; in 120..129 -> 85; in 130..139 -> 40 - (t - 130) * 4; else -> 2 }
        val waterLevel = when { water >= 90 -> 3; water >= 70 -> 2; water >= 30 -> 1; else -> 0 }
        val hum = if (t in 145..165) 78.0 else 46.0 + sin(t / 10.0) * 2
        val dhtValid = t !in 175..180
        val humLevel = if (dhtValid && hum >= 75) 1 else 0
        val severity = maxOf(smokeLevel, waterLevel, humLevel)
        return S(warmup, smoke, smokeLevel, water, 24.5 + sin(t / 20.0), hum, dhtValid, severity)
    }
}
