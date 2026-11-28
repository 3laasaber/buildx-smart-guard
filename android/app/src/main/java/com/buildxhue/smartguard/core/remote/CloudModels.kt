package com.buildxhue.smartguard.core.remote

import com.buildxhue.smartguard.core.analytics.ReadingRow

/** Cloud online/offline decision from the device heartbeat (matches backend isHeartbeatExpired). */
object Heartbeat {
    fun limitMs(intervalS: Int?): Long {
        val i = (intervalS ?: 10).coerceIn(5, 60)
        return maxOf(3L * i * 1000 + 30_000, 90_000)
    }

    /** Online only when the server-marked flag is not false AND the heartbeat is recent. */
    fun isOnline(statusOnline: Boolean?, lastHeartbeat: Long?, intervalS: Int?, nowMs: Long): Boolean {
        if (lastHeartbeat == null || statusOnline == false) return false
        return nowMs - lastHeartbeat <= limitMs(intervalS)
    }
}

/** One cloud history sample {t, sev, f, s, w, tc?, h?}. */
object HistoryMapper {
    fun toRow(map: Map<*, *>): ReadingRow? {
        val t = (map["t"] as? Number)?.toLong() ?: return null
        val sev = (map["sev"] as? Number)?.toInt() ?: return null
        if (sev !in 0..3) return null
        return ReadingRow(
            timestampMs = t, source = "CLOUD", severity = sev, flags = (map["f"] as? Number)?.toInt() ?: 0,
            smokeRaw = (map["s"] as? Number)?.toInt(), waterPercent = (map["w"] as? Number)?.toInt(), waterRaw = null,
            temperatureC = (map["tc"] as? Number)?.toDouble(), humidityPct = (map["h"] as? Number)?.toDouble(),
            uptimeSeconds = 0, sequence = null,
        )
    }
}

/** Notification history entry as written by the backend to /notifications/{uid}/{id}. */
data class NotificationItem(
    val id: String, val deviceId: String, val deviceName: String, val type: String, val severity: Int,
    val title: String, val body: String, val ts: Long, val read: Boolean, val smokeRaw: Int?, val waterPct: Int?,
) {
    val isRecovery: Boolean get() = type == "recovered" || type == "device_reconnected"
    val sensor: String get() = when {
        type.startsWith("smoke") -> "smoke"
        type == "water_leak" -> "water"
        type == "high_humidity" || type == "high_temperature" -> "climate"
        type.startsWith("device_") -> "connectivity"
        else -> "system"
    }

    companion object {
        fun from(id: String, m: Map<*, *>): NotificationItem? = runCatching {
            NotificationItem(
                id = id, deviceId = m["deviceId"] as String, deviceName = (m["deviceName"] as? String) ?: (m["deviceId"] as String),
                type = m["type"] as String, severity = (m["severity"] as Number).toInt(),
                title = (m["title"] as? String) ?: "", body = (m["body"] as? String) ?: "",
                ts = (m["ts"] as Number).toLong(), read = (m["read"] as? Boolean) ?: false,
                smokeRaw = (m["smokeRaw"] as? Number)?.toInt(), waterPct = (m["waterPct"] as? Number)?.toInt(),
            )
        }.getOrNull()
    }
}
