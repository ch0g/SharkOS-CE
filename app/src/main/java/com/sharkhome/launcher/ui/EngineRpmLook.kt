package com.sharkhome.launcher.ui

/**
 * Engine-speed gauge label. The Shark 6 is a PHEV: rpm 0 while the car is on means the petrol
 * engine is stopped, so the gauge should read EV rather than 0.
 *
 * [vehicle.powerMode] is not required. Brett's car reports raw 3, which is not a known EV/HEV
 * label. Known EV or HEV values still show EV when rpm is 0. [engine.rpm] is unverified.
 */
internal object EngineRpmLook {
    const val EV_LABEL = "EV"
    const val DEBOUNCE_MS = 450L
    /** Car reports this invalid code while the engine is off in EV. CHECK on a drive. */
    const val INVALID_RPM = 8191.0
    const val MAX_RUNNING_RPM = 8000.0

    enum class Mode { EV, HEV, UNKNOWN }

    fun mode(raw: Double?, label: String?): Mode {
        when (label) {
            "EV priority", "EV" -> return Mode.EV
            "Hybrid", "HEV" -> return Mode.HEV
        }
        return when (raw?.toInt()) {
            1 -> Mode.EV
            2 -> Mode.HEV
            else -> Mode.UNKNOWN
        }
    }

    /** Running rpm, or null when the engine is off / the car sent 0 or 8191. */
    fun runningRpm(raw: Double?): Double? =
        raw?.takeIf { it > 0.0 && it <= MAX_RUNNING_RPM }

    /** Gauge needle value: running rpm, else 0 when a reading exists, else null. */
    fun needleRpm(raw: Double?): Double? = when {
        raw == null -> null
        else -> runningRpm(raw) ?: 0.0
    }

    /**
     * Show EV instead of 0 when rpm is at rest and the car is not clearly off.
     * Known EV or HEV mode does not change that: a stopped engine is EV on this PHEV.
     * Unknown mode, including raw 3, still shows EV. Missing rpm keeps the blank/-- reading.
     */
    fun wantsEv(
        rawRpm: Double?,
        powerLevel: Double? = null,
    ): Boolean {
        if (rawRpm == null) return false
        if (runningRpm(rawRpm) != null) return false
        if (carOff(powerLevel)) return false
        return true
    }

    /**
     * Power level encoding is not verified. DashCam treats a drop to <= 1 as car-off.
     * A missing reading is not "clearly off".
     */
    fun carOff(powerLevel: Double?): Boolean =
        powerLevel != null && powerLevel <= 1.0

    fun carReady(powerLevel: Double?): Boolean = !carOff(powerLevel)
}

/** Holds the EV/0 label steady across brief mode or rpm flicker. */
internal class EvLabelDebounce(private val holdMs: Long = EngineRpmLook.DEBOUNCE_MS) {
    private var shown: Boolean? = null
    private var pending: Boolean? = null
    private var pendingSince = 0L

    fun shown(): Boolean = shown == true

    fun update(wantEv: Boolean, nowMs: Long): Boolean {
        val current = shown
        if (current == null) {
            shown = wantEv
            return wantEv
        }
        if (wantEv == current) {
            pending = null
            return current
        }
        if (pending != wantEv) {
            pending = wantEv
            pendingSince = nowMs
            return current
        }
        if (nowMs - pendingSince >= holdMs) {
            shown = wantEv
            pending = null
        }
        return shown == true
    }
}
