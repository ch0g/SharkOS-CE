package com.sharkhome.launcher.ui

/**
 * Engine-speed gauge label. The Shark 6 is a PHEV: in EV the petrol engine is stopped and the
 * RPM gauge would otherwise sit on 0.
 *
 * Mode comes from [vehicle.powerMode] (`getOperationMode`). Labels in the codes file are
 * 1 = EV priority and 2 = Hybrid; those encodings are not verified on a drive. A raw 3 has
 * been seen on the car and is treated as unknown. [engine.rpm] itself is unverified.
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
     * Show EV instead of 0 when rpm is at rest and the car is in EV, or the engine is off
     * while the car is on/ready in a known HEV mode. Unknown mode keeps the old 0.
     */
    fun wantsEv(
        rawRpm: Double?,
        powerModeRaw: Double?,
        powerModeLabel: String?,
        powerLevel: Double?,
    ): Boolean {
        if (rawRpm == null) return false
        if (runningRpm(rawRpm) != null) return false
        val mode = mode(powerModeRaw, powerModeLabel)
        if (mode == Mode.UNKNOWN) return false
        if (!carReady(powerLevel)) return false
        return true
    }

    /** Power level encoding is not verified. A drop to <= 1 is treated as car-off. */
    fun carReady(powerLevel: Double?): Boolean =
        powerLevel == null || powerLevel > 1.0

    fun label(showEv: Boolean, rawRpm: Double?, decimals: Int = 0): String? {
        if (rawRpm == null) return null
        if (showEv) return EV_LABEL
        return null
    }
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
