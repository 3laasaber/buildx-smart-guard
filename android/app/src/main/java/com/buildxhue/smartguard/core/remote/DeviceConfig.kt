package com.buildxhue.smartguard.core.remote

/**
 * Remote-configurable fields. Ranges mirror the firmware's conservative device-enforced limits
 * (sg_logic.h FIELDS). The app validates first for good UX; the DEVICE remains authoritative.
 */
enum class ConfigGroup { SMOKE, WATER, CLIMATE, BUZZER, SAMPLING, CLOUD, CALIBRATION }

data class ConfigField(
    val key: String,
    val min: Int,
    val max: Int,
    val default: Int,
    val group: ConfigGroup,
    val unit: String,
    /** Only changeable over an authenticated nearby BLE link (calibration, AP mode). */
    val localOnly: Boolean = false,
)

object DeviceConfigSpec {
    val FIELDS: List<ConfigField> = listOf(
        ConfigField("smokeWarn", 400, 1500, 850, ConfigGroup.SMOKE, "RAW"),
        ConfigField("smokeDanger", 500, 2500, 1100, ConfigGroup.SMOKE, "RAW"),
        ConfigField("smokeCritical", 600, 3200, 2000, ConfigGroup.SMOKE, "RAW"),
        ConfigField("smokeRecover", 300, 1450, 800, ConfigGroup.SMOKE, "RAW"),
        ConfigField("recoveryMs", 2000, 30000, 5000, ConfigGroup.SMOKE, "ms"),
        ConfigField("waterWarn", 10, 60, 30, ConfigGroup.WATER, "%"),
        ConfigField("waterDanger", 30, 85, 70, ConfigGroup.WATER, "%"),
        ConfigField("waterCritical", 50, 98, 90, ConfigGroup.WATER, "%"),
        ConfigField("waterHyst", 2, 15, 5, ConfigGroup.WATER, "%"),
        ConfigField("humidityAlarm", 50, 90, 75, ConfigGroup.CLIMATE, "%"),
        ConfigField("humidityHyst", 2, 10, 5, ConfigGroup.CLIMATE, "%"),
        ConfigField("tempWarn", 25, 50, 40, ConfigGroup.CLIMATE, "°C"),
        ConfigField("tempHyst", 1, 5, 2, ConfigGroup.CLIMATE, "°C"),
        ConfigField("warnBeepPeriodMs", 1000, 10000, 3000, ConfigGroup.BUZZER, "ms"),
        ConfigField("muteSeconds", 10, 300, 30, ConfigGroup.BUZZER, "s"),
        ConfigField("smokeSampleMs", 100, 1000, 200, ConfigGroup.SAMPLING, "ms"),
        ConfigField("waterSampleMs", 100, 1000, 250, ConfigGroup.SAMPLING, "ms"),
        ConfigField("dhtSampleMs", 1000, 10000, 2000, ConfigGroup.SAMPLING, "ms"),
        ConfigField("cloudIntervalS", 5, 60, 10, ConfigGroup.CLOUD, "s"),
        ConfigField("historyIntervalS", 30, 3600, 60, ConfigGroup.CLOUD, "s"),
        ConfigField("commandPollS", 3, 30, 5, ConfigGroup.CLOUD, "s"),
        ConfigField("waterDryRaw", 0, 3500, 150, ConfigGroup.CALIBRATION, "RAW", localOnly = true),
        ConfigField("waterWetRaw", 300, 4095, 2600, ConfigGroup.CALIBRATION, "RAW", localOnly = true),
        ConfigField("smokeBaselineRaw", 0, 1500, 665, ConfigGroup.CALIBRATION, "RAW", localOnly = true),
        ConfigField("apAlwaysOn", 0, 1, 0, ConfigGroup.CALIBRATION, "", localOnly = true),
    )
    val byKey: Map<String, ConfigField> = FIELDS.associateBy { it.key }
    fun defaults(): Map<String, Int> = FIELDS.associate { it.key to it.default }
}

enum class ConfigProblem { UNKNOWN_FIELD, OUT_OF_RANGE, SMOKE_ORDER, WATER_ORDER, RECOVER_NOT_BELOW_WARN, CALIBRATION_SPAN, LOCAL_ONLY }

data class ConfigValidation(val problem: ConfigProblem, val field: String?)

object ConfigValidator {
    /** Validates `changes` applied on top of `current`. Returns null when acceptable. */
    fun validate(current: Map<String, Int>, changes: Map<String, Int>, localAuthenticated: Boolean): ConfigValidation? {
        for ((k, v) in changes) {
            val f = DeviceConfigSpec.byKey[k] ?: return ConfigValidation(ConfigProblem.UNKNOWN_FIELD, k)
            if (f.localOnly && !localAuthenticated) return ConfigValidation(ConfigProblem.LOCAL_ONLY, k)
            if (v < f.min || v > f.max) return ConfigValidation(ConfigProblem.OUT_OF_RANGE, k)
        }
        val c = DeviceConfigSpec.defaults() + current + changes
        fun g(k: String) = c.getValue(k)
        if (!(g("smokeWarn") + 50 <= g("smokeDanger") && g("smokeDanger") + 50 <= g("smokeCritical"))) return ConfigValidation(ConfigProblem.SMOKE_ORDER, null)
        if (!(g("waterWarn") + 5 <= g("waterDanger") && g("waterDanger") + 5 <= g("waterCritical"))) return ConfigValidation(ConfigProblem.WATER_ORDER, null)
        if (!(g("smokeRecover") < g("smokeWarn") && g("smokeRecover") + 400 >= g("smokeWarn"))) return ConfigValidation(ConfigProblem.RECOVER_NOT_BELOW_WARN, "smokeRecover")
        if (g("waterWetRaw") < g("waterDryRaw") + 300) return ConfigValidation(ConfigProblem.CALIBRATION_SPAN, null)
        return null
    }
}
