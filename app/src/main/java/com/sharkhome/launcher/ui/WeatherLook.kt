package com.sharkhome.launcher.ui

import androidx.compose.ui.graphics.Color

/**
 * How weather icons and weather-status colours are drawn.
 * Stored values are [COLOUR] (the original amber sun / blue rain) and [MONO] (one accent tint).
 */
internal object WeatherLook {
    const val COLOUR = "colour"
    const val MONO = "mono"

    /** Unknown or missing values keep the original multi-colour weather icons. */
    fun mode(stored: String?): String =
        if (stored.equals(MONO, ignoreCase = true)) MONO else COLOUR

    fun isMono(stored: String?): Boolean = mode(stored) == MONO

    /**
     * Tint for a [weatherIcon]. Colour keeps amber sun, blue rain and snow, amber storm.
     * Mono uses [accent] for every code so the widget matches the rest of the cyberpunk UI.
     */
    fun iconTint(
        stored: String?,
        code: Int,
        day: Boolean,
        accent: Color,
        warn: Color = C.Warn,
        link: Color = C.Link,
        inkSecondary: Color = C.InkSecondary,
    ): Color {
        if (isMono(stored)) return accent
        return when (code) {
            0, 1 -> if (day) warn else inkSecondary
            51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> link
            71, 73, 75, 77, 85, 86 -> link
            95, 96, 99 -> warn
            else -> inkSecondary
        }
    }

    /**
     * Rain-chance text. Colour uses [high] (normally the theme link blue) from 20% up.
     * Mono keeps [mono] (theme ink) so rain never paints a second weather colour.
     */
    fun rainText(
        stored: String?,
        rainPct: Int?,
        high: Color,
        low: Color,
        mono: Color,
    ): Color {
        if (isMono(stored)) return mono
        return if ((rainPct ?: 0) >= 20) high else low
    }

    /**
     * Rain-drop icons next to a chance. Colour uses link blue from 20% up.
     * Mono uses [accent], faded with [idleAlpha] when the chance is low.
     */
    fun rainIcon(
        stored: String?,
        rainPct: Int,
        high: Color,
        idle: Color,
        accent: Color,
        idleAlpha: Float,
    ): Color {
        if (isMono(stored)) return if (rainPct >= 20) accent else accent.copy(alpha = idleAlpha)
        return if (rainPct >= 20) high else idle
    }

    /** UV figure on the widget and detail metrics. Colour warns in amber then red. Mono stays [ink]. */
    fun uvValue(
        stored: String?,
        uv: Double?,
        ink: Color,
        warn: Color,
        alert: Color,
    ): Color {
        if (isMono(stored) || uv == null) return ink
        return when {
            uv >= 8.0 -> alert
            uv >= 6.0 -> warn
            else -> ink
        }
    }

    /** UV on a daily forecast row. Colour warns from 6 up. Mono stays [muted]. */
    fun uvRow(
        stored: String?,
        uv: Double?,
        muted: Color,
        warn: Color,
        alert: Color,
    ): Color {
        if (isMono(stored) || (uv ?: 0.0) < 6.0) return muted
        return if ((uv ?: 0.0) >= 8.0) alert else warn
    }
}
