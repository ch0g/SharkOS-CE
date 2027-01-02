package com.sharkhome.launcher.car

/**
 * Start-up restore decisions for BYD-reset driver aids.
 *
 * At start-up the first ADAS read can be stale (last drive, or lane type still 0) while BYD
 * later applies its own reset back to on. For those keys a matching first read is not trusted.
 */
object StartupMemoryLogic {
    val STARTUP_REASONS = setOf("boot", "wake", "start")
    const val RECHECK_DELAY_MS = 20_000L

    /** BYD_DEFAULTS keys that are ADAS driver aids. Seats stay on the old restore path. */
    val BYD_RESET_ADAS = setOf(
        "advanced.laneAssist",
        "advanced.trafficSign",
        "advanced.speedLimitWarning",
        "advanced.driverMonitoring",
        "advanced.childPresence",
        "advanced.fctb",
    )

    fun isStartupRestore(reason: String): Boolean = reason in STARTUP_REASONS

    /** Boot/wake/start restore always writes these remembered aids, even if the first read matches. */
    fun alwaysWrite(reason: String, key: String): Boolean =
        isStartupRestore(reason) && key in BYD_RESET_ADAS

    fun shouldRecheck(reason: String, firstPassRan: Boolean): Boolean =
        firstPassRan && isStartupRestore(reason)

    fun recheckNeedsWrite(current: String?, remembered: String): Boolean =
        current != remembered

    fun firstPassStatus(label: String): String = "Set to $label"

    fun recheckStatus(label: String): String = "Re-applied $label after BYD reset"

    fun skipForGear(reason: String, gear: String?): Boolean =
        reason == "start" && gear != null && gear != "P"
}
