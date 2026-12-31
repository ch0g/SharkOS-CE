package com.sharkhome.launcher.ui

import androidx.compose.ui.graphics.Color

/**
 * How weather icons and weather-status colours are drawn.
 * Stored values are [COLOUR] (amber sun / blue rain), [CYBERPUNK] (neon triad) and [MONO] (greyscale).
 */
internal object WeatherLook {
    const val COLOUR = "colour"
    const val CYBERPUNK = "cyberpunk"
    const val MONO = "mono"

    /** Same neon yellow as climate airflow / cabin modes in Seat colours Cyberpunk. */
    val NeonSun = ClimateLook.NeonMode
    /** Same neon pink as seat heat in Seat colours Cyberpunk. */
    val NeonPink = SeatLook.NeonHeat
    /** Same neon cyan as seat vent in Seat colours Cyberpunk. */
    val NeonCyan = SeatLook.NeonVent

    /** Unknown or missing values keep the original multi-colour weather icons. */
    fun mode(stored: String?): String = when (stored?.lowercase()) {
        CYBERPUNK -> CYBERPUNK
        MONO -> MONO
        else -> COLOUR
    }

    fun isMono(stored: String?): Boolean = mode(stored) == MONO
    fun isCyberpunk(stored: String?): Boolean = mode(stored) == CYBERPUNK

    fun isWater(code: Int): Boolean = code in WATER
    fun isSun(code: Int, day: Boolean): Boolean = day && (code == 0 || code == 1 || code == 2)

    /**
     * Tint for a [weatherIcon].
     * Colour keeps amber sun, blue rain and snow, amber storm.
     * Cyberpunk uses yellow sun / partly cloudy, cyan water, pink for everything else.
     * Mono uses [ink] (theme primary ink) for every code.
     */
    fun iconTint(
        stored: String?,
        code: Int,
        day: Boolean,
        ink: Color,
        warn: Color = C.Warn,
        link: Color = C.Link,
        inkSecondary: Color = C.InkSecondary,
    ): Color = when (mode(stored)) {
        MONO -> ink
        CYBERPUNK -> when {
            isSun(code, day) -> NeonSun
            isWater(code) -> NeonCyan
            else -> NeonPink
        }
        else -> when (code) {
            0, 1 -> if (day) warn else inkSecondary
            in WATER -> link
            95, 96, 99 -> warn
            else -> inkSecondary
        }
    }

    /**
     * Rain-chance text. Colour uses [high] from 20% up.
     * Cyberpunk uses cyan. Mono uses [muted].
     */
    fun rainText(
        stored: String?,
        rainPct: Int?,
        high: Color,
        low: Color,
        muted: Color,
    ): Color = when (mode(stored)) {
        MONO -> muted
        CYBERPUNK -> NeonCyan
        else -> if ((rainPct ?: 0) >= 20) high else low
    }

    /**
     * Rain-drop icons next to a chance. Colour uses link blue from 20% up.
     * Cyberpunk uses cyan. Mono uses [muted], faded with [idleAlpha] when the chance is low.
     */
    fun rainIcon(
        stored: String?,
        rainPct: Int,
        high: Color,
        idle: Color,
        muted: Color,
        idleAlpha: Float,
    ): Color = when (mode(stored)) {
        MONO -> if (rainPct >= 20) muted else muted.copy(alpha = idleAlpha)
        CYBERPUNK -> if (rainPct >= 20) NeonCyan else NeonCyan.copy(alpha = idleAlpha)
        else -> if (rainPct >= 20) high else idle
    }

    /** UV figure on the widget and detail metrics. Colour warns in amber then red. Cyberpunk is pink. Mono stays [muted]. */
    fun uvValue(
        stored: String?,
        uv: Double?,
        ink: Color,
        warn: Color,
        alert: Color,
        muted: Color,
    ): Color = when (mode(stored)) {
        MONO -> muted
        CYBERPUNK -> NeonPink
        else -> when {
            uv == null -> ink
            uv >= 8.0 -> alert
            uv >= 6.0 -> warn
            else -> ink
        }
    }

    /** UV on a daily forecast row. Colour warns from 6 up. Cyberpunk is pink. Mono stays [muted]. */
    fun uvRow(
        stored: String?,
        uv: Double?,
        muted: Color,
        warn: Color,
        alert: Color,
    ): Color = when (mode(stored)) {
        MONO -> muted
        CYBERPUNK -> NeonPink
        else -> if ((uv ?: 0.0) < 6.0) muted else if ((uv ?: 0.0) >= 8.0) alert else warn
    }

    /** High temperature. Colour keeps [colour]. Cyberpunk is pink. Mono is [ink]. */
    fun highTemp(stored: String?, colour: Color, ink: Color): Color = when (mode(stored)) {
        MONO -> ink
        CYBERPUNK -> NeonPink
        else -> colour
    }

    /** Low temperature. Colour keeps [colour]. Cyberpunk is cyan. Mono is [muted]. */
    fun lowTemp(stored: String?, colour: Color, muted: Color): Color = when (mode(stored)) {
        MONO -> muted
        CYBERPUNK -> NeonCyan
        else -> colour
    }

    /** Wind figures. Colour keeps [colour]. Cyberpunk is pink. Mono keeps [colour] (already theme ink). */
    fun wind(stored: String?, colour: Color): Color =
        if (isCyberpunk(stored)) NeonPink else colour

    /**
     * Accent chrome on the forecast modal (range bar, current-hour chip, location pin).
     * Colour keeps [accent]. Cyberpunk uses pink. Mono uses [ink].
     */
    fun chrome(stored: String?, accent: Color, ink: Color): Color = when (mode(stored)) {
        MONO -> ink
        CYBERPUNK -> NeonPink
        else -> accent
    }

    private val WATER = setOf(
        51, 53, 55, 56, 57,
        61, 63, 65, 66, 67,
        71, 73, 75, 77,
        80, 81, 82,
        85, 86,
    )
}
