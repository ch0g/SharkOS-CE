package com.sharkhome.launcher.car

/**
 * Lane-assist tile writes, matching BYD's drop-down lane button.
 *
 * Owner-verified on Shark 6 firmware SOC_260811_S (2 Jan 2027): BYD off/on moves
 * getLaneAssistType 3->0 / 0->3 and getEmergencyLaneAssistance32FState 1->0 / 0->1.
 * SharkOS v0.7.13 wrote setLaneAssistType 1/4 (confirmed) and left ELKA 32F at 1.
 *
 * Setter: BYDAutoDiPilotDevice.setEmergencyLaneAssistanceState(int), present on the
 * Shark 6 DiPilot method list (SharkHub probe 2026-09-28). Write encoding from DiLink 5
 * docs and SharkHub: 1 = off, 2 = on. 32F read on this car: 1 = on, 0 = off.
 */
object LaneLogic {
    const val KEY = "advanced.laneAssist"

    const val TYPE_WRITE_OFF = 1
    const val TYPE_WRITE_ON = 4
    const val ELKA_WRITE_OFF = 1
    const val ELKA_WRITE_ON = 2

    const val TYPE_SETTER = "setLaneAssistType"
    const val TYPE_GETTER = "getLaneAssistType"
    const val ELKA_SETTER = "setEmergencyLaneAssistanceState"
    const val ELKA_GETTER_32F = "getEmergencyLaneAssistance32FState"
    const val ELKA_GETTER_2F0 = "getEmergencyLaneAssistance2F0State"

    enum class Step { LANE_TYPE, ELKA }

    fun writeOrder(): List<Step> = listOf(Step.LANE_TYPE, Step.ELKA)

    fun typeWriteValue(wantOn: Boolean): Int = if (wantOn) TYPE_WRITE_ON else TYPE_WRITE_OFF

    fun typeFallbackWrites(wantOn: Boolean): List<Int> =
        if (wantOn) listOf(TYPE_WRITE_ON, 5, 2) else listOf(TYPE_WRITE_OFF, 0)

    fun elkaWriteValue(wantOn: Boolean): Int = if (wantOn) ELKA_WRITE_ON else ELKA_WRITE_OFF

    fun typeIsOn(raw: Int?): Boolean? {
        if (raw == null) return null
        return raw != 0
    }

    fun typeMatches(raw: Int?, wantOn: Boolean): Boolean {
        if (raw == null) return false
        return if (wantOn) raw != 0 else raw == 0
    }

    /** 32F on this car: 1 = on, 0 = off. 2 is treated as on (DiLink 5 ELKA docs). */
    fun elkaIsOn(raw: Int?): Boolean? = when (raw) {
        1, 2 -> true
        0 -> false
        else -> null
    }

    fun elkaMatches(raw: Int?, wantOn: Boolean): Boolean = elkaIsOn(raw) == wantOn
}
