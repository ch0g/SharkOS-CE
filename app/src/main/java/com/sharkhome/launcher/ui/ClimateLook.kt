package com.sharkhome.launcher.ui

import androidx.compose.ui.graphics.Color

/**
 * How climate mode and toggle buttons are coloured.
 * They follow the same Display **Seat colours** palette and **Seat button style** as heat and vent.
 * Classic keeps each control's existing accent / link look. Cyberpunk uses the neon triad:
 * cyan for cool air, pink for heat and demist, yellow for airflow and cabin modes
 * (including Auto, Sync and Seats).
 */
internal object ClimateLook {
    /** Neon Yellow. Airflow and cabin-mode buttons in the cyberpunk palette. */
    val NeonMode = Color(0xFFE1FF00)

    const val COOL = "cool"
    const val HEAT = "heat"
    const val MODE = "mode"

    fun cyberpunk(stored: String?): Boolean = SeatLook.palette(stored) == SeatLook.CYBERPUNK

    /** Cool air, heat / demist, or airflow / cabin mode. Unknown labels stay on the mode colour. */
    fun kind(label: String): String = when (label) {
        "A/C", "Max Cool", "Recirculate" -> COOL
        "Front Demist", "Rear Demist", "Wheel", "Wheel Heat" -> HEAT
        else -> MODE
    }

    /**
     * Tone for one climate control. Classic returns [classic] unchanged so existing accent and
     * link colours stay put. Cyberpunk ignores [classic] and picks from the neon triad.
     */
    fun tone(palette: String?, label: String, classic: Color): Color {
        if (!cyberpunk(palette)) return classic
        return when (kind(label)) {
            COOL -> SeatLook.NeonVent
            HEAT -> SeatLook.NeonHeat
            else -> NeonMode
        }
    }

    /** Selected fill for a climate DButton or segmented control. */
    fun selectedFill(palette: String?, label: String, accent: Color): Color =
        tone(palette, label, accent)

    /** Label on [selectedFill]: [C.onFill], so neon fills get near-black text. */
    fun selectedInk(palette: String?, label: String, accent: Color): Color =
        C.onFill(selectedFill(palette, label, accent))

    /**
     * Joined TileRow drawing (A/C, Recirculate, Face, …).
     * Classic matches the current TileRow: dark theme fills "on" with the accent; light theme
     * lifts the cell, draws a 2 dp accent border and paints the icon and label in [link].
     * Cyberpunk uses [SeatLook.face] with this control's neon tone and the seat button style.
     */
    fun joinedFace(
        palette: String?,
        style: String?,
        on: Boolean,
        label: String,
        dark: Boolean,
        accent: Color,
        surfaceRaised: Color,
        btnLightest: Color,
        line: Color,
        link: Color,
        ink: Color,
        inkMuted: Color,
        inkSecondary: Color,
    ): ClimateFace {
        if (cyberpunk(palette)) {
            val tone = tone(palette, label, accent)
            val face = SeatLook.face(
                style = style ?: SeatLook.FILL,
                on = on,
                tone = tone,
                btnLightest = btnLightest,
                line = line,
                ink = ink,
                inkMuted = inkMuted,
                inkSecondary = inkSecondary,
            )
            // Off cells stay transparent so the joined row keeps its shared track.
            if (!on) {
                return ClimateFace(
                    fill = Color.Transparent,
                    overlay = Color.Transparent,
                    border = Color.Transparent,
                    borderDp = 0,
                    icon = if (SeatLook.style(style) == SeatLook.DASHES) inkMuted else tone.copy(alpha = 0.55f),
                    text = inkSecondary,
                )
            }
            return ClimateFace(
                fill = face.fill,
                overlay = face.overlay,
                border = face.border,
                borderDp = if (SeatLook.style(style) == SeatLook.FILL) 0 else face.borderDp,
                icon = face.icon,
                text = face.text,
            )
        }
        return if (on) {
            ClimateFace(
                fill = if (dark) accent else surfaceRaised,
                overlay = Color.Transparent,
                border = if (dark) Color.Transparent else accent,
                borderDp = if (dark) 0 else 2,
                icon = if (dark) C.onFill(accent) else link,
                text = if (dark) C.onFill(accent) else link,
            )
        } else {
            ClimateFace(
                fill = Color.Transparent,
                overlay = Color.Transparent,
                border = Color.Transparent,
                borderDp = 0,
                icon = inkSecondary,
                text = inkSecondary,
            )
        }
    }

    /**
     * Separate climate tile on the home card, drawn like the seat buttons beside it.
     * Classic keeps the accent fill. Cyberpunk uses [SeatLook.face] and the seat button style.
     */
    fun cardFace(
        palette: String?,
        style: String?,
        on: Boolean,
        label: String,
        accent: Color,
        btnLightest: Color,
        line: Color,
        ink: Color,
        inkMuted: Color,
        inkSecondary: Color,
    ): ClimateFace {
        if (cyberpunk(palette)) {
            val face = SeatLook.face(
                style = style ?: SeatLook.FILL,
                on = on,
                tone = tone(palette, label, accent),
                btnLightest = btnLightest,
                line = line,
                ink = ink,
                inkMuted = inkMuted,
                inkSecondary = inkSecondary,
            )
            return ClimateFace(face.fill, face.overlay, face.border, face.borderDp, face.icon, face.text)
        }
        return if (on) {
            ClimateFace(
                fill = accent,
                overlay = Color.Transparent,
                border = accent,
                borderDp = 1,
                icon = C.onFill(accent),
                text = C.onFill(accent),
            )
        } else {
            ClimateFace(
                fill = btnLightest,
                overlay = Color.Transparent,
                border = line,
                borderDp = 1,
                icon = inkSecondary,
                text = inkSecondary,
            )
        }
    }
}

/** Resolved drawing of one climate mode or toggle button. */
internal data class ClimateFace(
    val fill: Color,
    val overlay: Color,
    val border: Color,
    val borderDp: Int,
    val icon: Color,
    val text: Color,
)
