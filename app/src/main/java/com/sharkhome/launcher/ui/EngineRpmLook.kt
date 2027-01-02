package com.sharkhome.launcher.ui

import androidx.compose.ui.graphics.Color

/**
 * Engine-speed gauge label for the Shark 6 PHEV.
 *
 * Owner-verified on the car: [engine.rpm] raw **8191** is EV mode (the car's invalid/sentinel
 * value while in EV). Raw **0** is HEV mode with the engine stopped, so the gauge shows 0.
 * Running rpm is a whole number above 0 and up to 8000.
 */
internal object EngineRpmLook {
    const val EV_LABEL = "EV"
    const val DEBOUNCE_MS = 450L
    /** Owner-verified: the car reports 8191 while in EV mode. */
    const val INVALID_RPM = 8191.0
    const val MAX_RUNNING_RPM = 8000.0

    /** Running rpm, or null when the engine is off, in EV (8191), or otherwise not a live reading. */
    fun runningRpm(raw: Double?): Double? =
        raw?.takeIf { it > 0.0 && it <= MAX_RUNNING_RPM }

    /**
     * Gauge needle value: running rpm, else 0 when a reading exists (HEV idle or EV sentinel),
     * else null so the gauge can stay blank.
     */
    fun needleRpm(raw: Double?): Double? = when {
        raw == null -> null
        else -> runningRpm(raw) ?: 0.0
    }

    /** Show EV only for the owner-verified 8191 sentinel. Raw 0 stays 0. */
    fun wantsEv(rawRpm: Double?): Boolean =
        rawRpm != null && rawRpm == INVALID_RPM

    /** EV uses the current accent so it stands out. Normal rpm numbers keep [ink]. */
    fun labelColor(showEv: Boolean, accent: Color, ink: Color): Color =
        if (showEv) accent else ink

    /** Same reading slot for EV and the rpm number; only the glyphs change. */
    fun readingText(showEv: Boolean, numeric: String): String =
        if (showEv) EV_LABEL else numeric

    /** Picker line always keeps the unit so EV and 0 rpm share the same layout. */
    fun pickerText(showEv: Boolean, numeric: String?, unit: String): String {
        val value = if (showEv) EV_LABEL else (numeric ?: "—")
        return "$value $unit"
    }

    const val HERO_SIZE = 120
    const val BAR_SIZE = 52
    const val PICKER_SIZE = 13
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
