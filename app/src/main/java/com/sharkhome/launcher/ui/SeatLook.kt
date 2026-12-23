package com.sharkhome.launcher.ui

import androidx.compose.ui.graphics.Color

/**
 * How seat heat and vent buttons are coloured and drawn.
 * Stored values are [CLASSIC] / [CYBERPUNK] and [FILL] / [OUTLINE] / [DASHES].
 */
internal object SeatLook {
    const val CLASSIC = "classic"
    const val CYBERPUNK = "cyberpunk"
    const val FILL = "fill"
    const val OUTLINE = "outline"
    const val DASHES = "dashes"

    /** Neon Pink. Heat in the cyberpunk palette. */
    val NeonHeat = Color(0xFFFF00E1)
    /** Neon Cyan. Vent in the cyberpunk palette. */
    val NeonVent = Color(0xFF00E1FF)

    /** Unknown or missing values stay on the classic amber/blue palette. */
    fun palette(stored: String?): String =
        if (stored.equals(CYBERPUNK, ignoreCase = true)) CYBERPUNK else CLASSIC

    /** Unknown or missing values stay on the solid fill style. */
    fun style(stored: String?): String = when (stored?.lowercase()) {
        OUTLINE -> OUTLINE
        DASHES -> DASHES
        else -> FILL
    }

    /**
     * Heat and vent tones. Classic uses the theme's amber ([classicHeat], normally [C.Warn]) and
     * blue ([classicVent], normally [C.Link]). Cyberpunk uses neon pink and neon cyan.
     */
    fun tone(palette: String, heat: Boolean, classicHeat: Color = C.Warn, classicVent: Color = C.Link): Color {
        if (this.palette(palette) == CYBERPUNK) return if (heat) NeonHeat else NeonVent
        return if (heat) classicHeat else classicVent
    }

    /**
     * Regen colour on the car power bar. Classic stays the theme green ([C.Ok]). Cyberpunk uses
     * neon pink, matching seat heat. Unknown or missing stored values stay classic.
     */
    fun regen(stored: String?): Color =
        if (palette(stored) == CYBERPUNK) NeonHeat else C.Ok

    /**
     * Colours and border width for one seat button.
     * [fill] is the solid base. [overlay] is drawn on top of it (transparent when unused), so an
     * outline button can tint [btnLightest] with a little of [tone] in either theme.
     */
    fun face(
        style: String,
        on: Boolean,
        tone: Color,
        btnLightest: Color,
        line: Color,
        ink: Color,
        inkMuted: Color,
        inkSecondary: Color,
    ): SeatFace {
        val mode = this.style(style)
        val onInk = C.onFill(tone)
        return when (mode) {
            OUTLINE -> if (on) {
                SeatFace(
                    fill = btnLightest,
                    overlay = tone.copy(alpha = 0.12f),
                    border = tone,
                    borderDp = 2,
                    icon = tone,
                    activeDash = tone,
                    idleDash = tone.copy(alpha = 0.30f),
                    text = ink,
                )
            } else {
                SeatFace(
                    fill = btnLightest,
                    overlay = Color.Transparent,
                    border = line,
                    borderDp = 1,
                    icon = tone.copy(alpha = 0.55f),
                    activeDash = tone.copy(alpha = 0.28f),
                    idleDash = tone.copy(alpha = 0.28f),
                    text = inkSecondary,
                )
            }
            DASHES -> SeatFace(
                fill = btnLightest,
                overlay = Color.Transparent,
                border = line,
                borderDp = 1,
                icon = if (on) tone else inkMuted,
                activeDash = if (on) tone else inkMuted.copy(alpha = 0.45f),
                idleDash = inkMuted.copy(alpha = 0.45f),
                text = if (on) ink else inkSecondary,
            )
            else -> if (on) {
                SeatFace(
                    fill = tone,
                    overlay = Color.Transparent,
                    border = tone,
                    borderDp = 1,
                    icon = onInk,
                    activeDash = onInk,
                    idleDash = onInk.copy(alpha = 0.25f),
                    text = onInk,
                )
            } else {
                SeatFace(
                    fill = btnLightest,
                    overlay = Color.Transparent,
                    border = line,
                    borderDp = 1,
                    icon = tone,
                    activeDash = inkSecondary,
                    idleDash = inkSecondary.copy(alpha = 0.25f),
                    text = inkSecondary,
                )
            }
        }
    }
}

/** Resolved drawing of one seat heat or vent button. */
internal data class SeatFace(
    val fill: Color,
    val overlay: Color,
    val border: Color,
    val borderDp: Int,
    val icon: Color,
    val activeDash: Color,
    val idleDash: Color,
    val text: Color,
)
