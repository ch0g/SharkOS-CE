package com.sharkhome.launcher.car

/**
 * Front Cross Traffic Braking (FCTB) read/write encoding.
 *
 * Owner-verified on Shark 6 firmware SOC_260811_S (2 Jan 2027, 14:22): toggling BYD's
 * Front Cross Traffic Braking switch changed only getFrontTrafficBrakeAlertState on
 * DiPilot and caradapter.assist: 1 = on, 0 = off. FCTA stayed 1.
 *
 * Setter: BYDAutoDiPilotDevice.setFrontTrafficBrakeAlertState(int), present on the
 * Shark 6 DiPilot method list (SharkHub probe 2026-09-28). Write encoding from DiLink 5
 * BydCarSettings / Sealion 7 assist (switch_front_lateral_approach_braking) and SharkHub:
 * 1 = off, 2 = on. Read and write encodings differ, same pattern as ELKA. Write is not
 * yet confirmed on this Shark 6; the car is asked to confirm by read-back.
 */
object FctbLogic {
    const val KEY = "advanced.fctb"
    const val TITLE = "Front Cross Traffic Braking (FCTB)"
    const val GETTER = "getFrontTrafficBrakeAlertState"
    const val SETTER = "setFrontTrafficBrakeAlertState"

    const val READ_OFF = 0
    const val READ_ON = 1
    /** DiLink 5 car menu also treats 2 as on. */
    const val READ_ON_ALT = 2

    const val WRITE_OFF = 1
    const val WRITE_ON = 2

    fun labelOf(raw: Int?): String? = when (raw) {
        READ_ON, READ_ON_ALT -> "on"
        READ_OFF -> "off"
        else -> null
    }

    fun writeValue(wantOn: Boolean): Int = if (wantOn) WRITE_ON else WRITE_OFF
}
