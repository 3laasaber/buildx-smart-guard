package com.buildxhue.smartguard.core

import com.buildxhue.smartguard.core.protocol.DataSource
import com.buildxhue.smartguard.core.protocol.PacketEncoder
import com.buildxhue.smartguard.core.protocol.ParseResult
import com.buildxhue.smartguard.core.protocol.StatusFlags
import com.buildxhue.smartguard.core.protocol.TelemetryPacket
import com.buildxhue.smartguard.core.protocol.TelemetryParser

/** Helpers to build firmware-format packets for tests. */
object TestPackets {
    val OK_FLAGS = StatusFlags.of(dhtValid = true, wifiApReady = true)

    fun bytes(
        flags: StatusFlags = OK_FLAGS,
        severity: Int = 0,
        waterPct: Int = 5,
        smoke: Int = 400,
        waterRaw: Int = 120,
        tempRaw: Int = 2350,
        humRaw: Int = 4520,
        uptime: Long = 100,
        seq: Int = 1,
        warmup: Int = 0,
    ) = PacketEncoder.encode(flags, severity, waterPct, smoke, waterRaw, tempRaw, humRaw, uptime, seq, warmup)

    fun packet(
        flags: StatusFlags = OK_FLAGS,
        severity: Int = 0,
        waterPct: Int = 5,
        smoke: Int = 400,
        tempRaw: Int = 2350,
        humRaw: Int = 4520,
        uptime: Long = 100,
        seq: Int = 1,
        warmup: Int = 0,
        source: DataSource = DataSource.BLE,
    ): TelemetryPacket {
        val r = TelemetryParser.parse(
            bytes(flags, severity, waterPct, smoke, 120, tempRaw, humRaw, uptime, seq, warmup),
            source,
        )
        return (r as ParseResult.Success).packet
    }
}
