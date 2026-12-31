package com.sharkhome.launcher.car

/**
 * Driver-monitoring (DMS) switch order and combined on/off/partial state.
 *
 * BYD's Cabin Perception page treats DMS as a master plus fatigue and attention/distraction
 * sub-switches. Other DiLink 5 apps write fatigue, then attention, then master when turning
 * everything off, and master first when turning monitoring back on so the sub-switches are
 * accepted. Driver-status warning is written with the sub-switches when the firmware has it.
 *
 * DiPilot / caradapter use 1 = on, 2 = off (0 = not ready). IDmsSettingsService uses 0 = off, 1 = on.
 */
object DmsLogic {
    const val KEY = "advanced.driverMonitoring"

    enum class Switch { FATIGUE, ATTENTION, DRIVER_STATUS, MASTER }

    enum class Combined { ON, OFF, PARTIAL, UNKNOWN }

    enum class Encoding { DIPILOT, SETTINGS }

    /** Off: sub-switches then master. On: master then sub-switches. */
    fun writeOrder(wantOn: Boolean): List<Switch> =
        if (wantOn) listOf(Switch.MASTER, Switch.FATIGUE, Switch.ATTENTION, Switch.DRIVER_STATUS)
        else listOf(Switch.FATIGUE, Switch.ATTENTION, Switch.DRIVER_STATUS, Switch.MASTER)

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

    /**
     * Combined tile state. Off only when every readable switch is off. Partial when some
     * readable switches disagree. Unknown when nothing readable answered.
     */
    fun combined(states: Map<Switch, Boolean?>): Combined {
        val known = Switch.entries.mapNotNull { states[it] }
        if (known.isEmpty()) return Combined.UNKNOWN
        val anyOn = known.any { it }
        val anyOff = known.any { !it }
        return when {
            anyOn && anyOff -> Combined.PARTIAL
            anyOn -> Combined.ON
            else -> Combined.OFF
        }
    }

    fun label(state: Combined): String? = when (state) {
        Combined.ON -> "on"
        Combined.OFF -> "off"
        Combined.PARTIAL -> "partial"
        Combined.UNKNOWN -> null
    }

    /** Synthetic raw stored on the DMS reading so existing poll/hold code still has a number. */
    fun rawFor(state: Combined): Double? = when (state) {
        Combined.ON -> 1.0
        Combined.OFF -> 2.0
        Combined.PARTIAL -> 3.0
        Combined.UNKNOWN -> null
    }

    fun combinedFromRaw(raw: Double?): Combined = when (raw?.toInt()) {
        1 -> Combined.ON
        2, 0 -> Combined.OFF
        3 -> Combined.PARTIAL
        else -> Combined.UNKNOWN
    }

    /** Next tile tap: fully on turns off; off or partial tries off again so a leftover warning is cleared. */
    fun nextLabel(current: Combined): String = if (current == Combined.OFF) "on" else "off"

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
