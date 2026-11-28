package com.buildxhue.smartguard.core.protocol

/**
 * Constants of the BuildX Smart Guard firmware protocol (protocol version 1).
 *
 * This file is pure Kotlin (no Android dependencies) so it can be unit tested on the JVM.
 * See BLE_PROTOCOL.md at the repository root for the full description.
 */
object BleProtocol {
    const val DEVICE_NAME = "BuildX-SmartGuard"

    const val SERVICE_UUID = "b7a10001-6e3a-4df2-a891-2d7701b00001"
    /** READ + NOTIFY, 20-byte binary telemetry packet. */
    const val TELEMETRY_CHAR_UUID = "b7a10002-6e3a-4df2-a891-2d7701b00001"
    /** WRITE (with response), exactly one command byte. */
    const val COMMAND_CHAR_UUID = "b7a10003-6e3a-4df2-a891-2d7701b00001"
    /** Standard Client Characteristic Configuration Descriptor. */
    const val CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb"

    /** Device information (READ, open) — JSON. */
    const val DEVICE_INFO_CHAR_UUID = "b7a10004-6e3a-4df2-a891-2d7701b00001"
    /** Configuration read (READ, encrypted + MITM authenticated) — JSON. */
    const val CONFIG_READ_CHAR_UUID = "b7a10005-6e3a-4df2-a891-2d7701b00001"
    /** Configuration write / JSON commands (WRITE, authenticated) — framed. */
    const val CONFIG_WRITE_CHAR_UUID = "b7a10006-6e3a-4df2-a891-2d7701b00001"
    /** Command acknowledgments (NOTIFY, authenticated) — framed JSON. */
    const val ACK_CHAR_UUID = "b7a10007-6e3a-4df2-a891-2d7701b00001"
    /** Wi-Fi provisioning (WRITE + NOTIFY, authenticated) — framed JSON. */
    const val WIFI_PROV_CHAR_UUID = "b7a10008-6e3a-4df2-a891-2d7701b00001"
    /** Connection status (READ + NOTIFY, open) — 8 bytes. */
    const val CONN_STATUS_CHAR_UUID = "b7a10009-6e3a-4df2-a891-2d7701b00001"

    const val PACKET_LENGTH = 20
    /** Newest protocol version produced by firmware 2.x. */
    const val SUPPORTED_VERSION = 2
    /** All versions this app can decode. v1: bit 7 = Wi-Fi AP ready; v2: bit 7 = temperature alarm. */
    val SUPPORTED_VERSIONS = setOf(1, 2)

    /** Command byte: unmute buzzer. */
    const val CMD_UNMUTE: Byte = 0x00
    /** Command byte: request warning-level mute (firmware allows 30 s, warning level only). */
    const val CMD_MUTE_WARNING: Byte = 0x01

    /** int16 sentinel for "temperature invalid" (0x8000). */
    const val TEMPERATURE_INVALID_RAW: Int = -32768
    /** uint16 sentinel for "humidity invalid" (0xFFFF). */
    const val HUMIDITY_INVALID_RAW: Int = 0xFFFF

    /** Firmware sends roughly one packet per second. */
    const val NOMINAL_INTERVAL_MS = 1_000L

    /** Firmware-defined maximum duration of a warning-level mute. */
    const val FIRMWARE_MUTE_SECONDS = 30

    /** ESP32-C3 ADC is 12-bit. */
    const val ADC_MAX = 4095

    /** Plausibility window for a temperature reading, in °C (generic; firmware applies DHT11 limits). */
    const val TEMP_MIN_C = -40.0
    const val TEMP_MAX_C = 85.0

    /** Upper bound we accept for the warmup countdown (sanity check only). */
    const val WARMUP_MAX_SECONDS = 3_600

    /** Current firmware demonstration thresholds (informational only — the firmware decides). */
    object DemoThresholds {
        const val SMOKE_WARNING_RAW = 850
        const val SMOKE_DANGER_RAW = 1100
        const val SMOKE_CRITICAL_RAW = 2000
        const val WATER_WARNING_PCT = 30
        const val WATER_DANGER_PCT = 70
        const val WATER_CRITICAL_PCT = 90
        const val HUMIDITY_ALARM_PCT = 75
        const val TEMPERATURE_WARNING_C = 40
    }
}

/** Local Wi-Fi access point mode exposed by the firmware. */
object WifiProtocol {
    const val SSID = "BuildX-SmartGuard"
    const val DEFAULT_PASSWORD = "BuildX2026!"
    const val DEVICE_IP = "192.168.4.1"
    const val BASE_URL = "http://$DEVICE_IP"
    const val PATH_API = "/api"
    const val PATH_MUTE = "/mute"
    const val PATH_DASHBOARD = "/"
}
