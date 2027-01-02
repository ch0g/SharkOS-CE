package com.sharkhome.launcher.car

/**
 * Driver-monitoring (DMS) tile state.
 *
 * Owner-verified on Shark 6 firmware SOC_260811_S (2 Jan 2027): BYD's drop-down DMS button
 * writes only IDmsSettingsService MASTER (1 = on, 0 = off). Fatigue and attention stay 1.
 * DiPilot / caradapter getDmsSwitchStatus stays 1 and does not track the real setting.
 *
 * SharkOS therefore writes and reads MASTER only. The DiPilot path is a fallback when the
 * settings service cannot bind. Combined "partial" is unused: the tile follows MASTER.
 */
object DmsLogic {
    const val KEY = "advanced.driverMonitoring"

    enum class Switch { FATIGUE, ATTENTION, DRIVER_STATUS, MASTER }

    enum class Combined { ON, OFF, UNKNOWN }

    enum class Encoding { DIPILOT, SETTINGS }

    /** BYD's drop-down button writes MASTER only, on and off. */
    fun writeOrder(wantOn: Boolean): List<Switch> = listOf(Switch.MASTER)

    fun writeValue(wantOn: Boolean, encoding: Encoding): Int = when (encoding) {
        Encoding.DIPILOT -> if (wantOn) 1 else 2
        Encoding.SETTINGS -> if (wantOn) 1 else 0
    }

    fun isOn(raw: Int?, encoding: Encoding = Encoding.DIPILOT): Boolean? {
        if (raw == null) return null
        return when (encoding) {
            Encoding.DIPILOT -> when (raw) {
                1 -> true
                2, 0 -> false
                else -> null
            }
            Encoding.SETTINGS -> when (raw) {
                1 -> true
                0 -> false
                else -> null
            }
        }
    }

    /** Tile state follows MASTER only. Unknown when MASTER did not answer. */
    fun combined(states: Map<Switch, Boolean?>): Combined {
        val master = states[Switch.MASTER] ?: return Combined.UNKNOWN
        return if (master) Combined.ON else Combined.OFF
    }

    fun combinedFromMaster(on: Boolean?): Combined = when (on) {
        true -> Combined.ON
        false -> Combined.OFF
        null -> Combined.UNKNOWN
    }

    fun label(state: Combined): String? = when (state) {
        Combined.ON -> "on"
        Combined.OFF -> "off"
        Combined.UNKNOWN -> null
    }

    /** Synthetic raw stored on the DMS reading so existing poll/hold code still has a number. */
    fun rawFor(state: Combined): Double? = when (state) {
        Combined.ON -> 1.0
        Combined.OFF -> 2.0
        Combined.UNKNOWN -> null
    }

    fun combinedFromRaw(raw: Double?): Combined = when (raw?.toInt()) {
        1 -> Combined.ON
        2, 0 -> Combined.OFF
        else -> Combined.UNKNOWN
    }

    fun nextLabel(current: Combined): String = if (current == Combined.OFF) "on" else "off"

    /**
     * v0.7.13 wrote fatigue and attention to 0. BYD's own button leaves them at 1.
     * Repair once on the first SharkOS DMS ON after this change.
     */
    fun needsSubSwitchRepair(fatigue: Int?, attention: Int?): Boolean =
        fatigue == 0 || attention == 0

    fun getters(sw: Switch): List<String> = when (sw) {
        Switch.MASTER -> listOf("getDmsSwitchStatus")
        Switch.FATIGUE -> listOf("getFatigueMonitoringStatus", "getFatigueDetectionAidState")
        Switch.ATTENTION -> listOf(
            "getDistractionMonitoringAttention",
            "getAttentionDetectionState",
            "getDistractionDetectionAidState",
        )
        Switch.DRIVER_STATUS -> listOf("getDriverStatusWarningState", "getDriverStatusWarningSwitch")
    }

    fun setters(sw: Switch): List<String> = when (sw) {
        Switch.MASTER -> listOf("setDmsSwitchStatus")
        Switch.FATIGUE -> listOf("setFatigueMonitoringStatus", "setFatigueDetectionAidState")
        Switch.ATTENTION -> listOf(
            "setDistractionMonitoringAttention",
            "setAttentionDetectionState",
            "setDistractionDetectionAidState",
        )
        Switch.DRIVER_STATUS -> listOf("setDriverStatusWarningSwitch")
    }
}
