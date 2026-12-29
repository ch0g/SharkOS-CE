package com.sharkhome.launcher.ui

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Weather icon colours: Colour is the default; Mono paints every weather graphic with the accent. */
class WeatherLookTest {
    private val accent = Color(0xFF005AFF)
    private val neonYellow = Color(0xFFE1FF00)
    private val neonPink = Color(0xFFFF00E1)
    private val neonCyan = Color(0xFF00E1FF)
    private val warn = Color(0xFFFEC322)
    private val link = Color(0xFF6EA0FF)
    private val ink = Color(0xFFFFFFFF)
    private val inkMuted = Color(0xFF8E9096)
    private val inkSecondary = Color(0xFFD9DADC)
    private val alert = Color(0xFFE82127)

    @Test
    fun modeFallsBackToColour() {
        assertEquals(WeatherLook.COLOUR, WeatherLook.mode(null))
        assertEquals(WeatherLook.COLOUR, WeatherLook.mode(""))
        assertEquals(WeatherLook.COLOUR, WeatherLook.mode("nope"))
        assertEquals(WeatherLook.COLOUR, WeatherLook.mode("colour"))
        assertEquals(WeatherLook.COLOUR, WeatherLook.mode("Colour"))
        assertEquals(WeatherLook.COLOUR, WeatherLook.mode("color"))
        assertEquals(WeatherLook.MONO, WeatherLook.mode("mono"))
        assertEquals(WeatherLook.MONO, WeatherLook.mode("Mono"))
        assertFalse(WeatherLook.isMono(null))
        assertFalse(WeatherLook.isMono("colour"))
        assertTrue(WeatherLook.isMono("mono"))
        assertTrue(WeatherLook.isMono("MONO"))
    }

    @Test
    fun colourKeepsAmberSunAndBlueRain() {
        assertEquals(warn, tint(null, 0, day = true))
        assertEquals(warn, tint("colour", 1, day = true))
        assertEquals(inkSecondary, tint("colour", 0, day = false))
        assertEquals(inkSecondary, tint("colour", 3, day = true))
        assertEquals(link, tint("colour", 61, day = true))
        assertEquals(link, tint("colour", 71, day = true))
        assertEquals(warn, tint("colour", 95, day = true))
        assertEquals(C.Warn, WeatherLook.iconTint("colour", 0, true, accent))
        assertEquals(C.Link, WeatherLook.iconTint("colour", 80, true, accent))
    }

    @Test
    fun monoUsesTheAccentForEveryWeatherCode() {
        val codes = intArrayOf(0, 1, 2, 3, 45, 48, 51, 61, 71, 80, 95, 99, 100)
        for (code in codes) {
            assertEquals(accent, tint("mono", code, day = true), "day code $code")
            assertEquals(accent, tint("mono", code, day = false), "night code $code")
        }
        assertEquals(neonYellow, WeatherLook.iconTint("mono", 0, true, neonYellow, warn, link, inkSecondary))
        assertEquals(neonPink, WeatherLook.iconTint("Mono", 61, true, neonPink, warn, link, inkSecondary))
        assertEquals(neonCyan, WeatherLook.iconTint("MONO", 95, false, neonCyan, warn, link, inkSecondary))
    }

    @Test
    fun rainAndUvStayOnThemeInkInMono() {
        assertEquals(link, WeatherLook.rainText("colour", 40, link, inkMuted, inkMuted))
        assertEquals(inkMuted, WeatherLook.rainText("colour", 10, link, inkMuted, inkMuted))
        assertEquals(inkMuted, WeatherLook.rainText("mono", 40, link, inkMuted, inkMuted))
        assertEquals(ink, WeatherLook.rainText("mono", 40, link, ink, ink))

        assertEquals(link, WeatherLook.rainIcon("colour", 40, link, inkMuted.copy(alpha = 0.5f), neonYellow, 0.5f))
        assertEquals(inkMuted.copy(alpha = 0.5f), WeatherLook.rainIcon("colour", 5, link, inkMuted.copy(alpha = 0.5f), neonYellow, 0.5f))
        assertEquals(neonYellow, WeatherLook.rainIcon("mono", 40, link, inkMuted.copy(alpha = 0.5f), neonYellow, 0.5f))
        assertEquals(neonYellow.copy(alpha = 0.5f), WeatherLook.rainIcon("mono", 5, link, inkMuted.copy(alpha = 0.5f), neonYellow, 0.5f))

        assertEquals(warn, WeatherLook.uvValue("colour", 6.5, ink, warn, alert))
        assertEquals(alert, WeatherLook.uvValue("colour", 9.0, ink, warn, alert))
        assertEquals(ink, WeatherLook.uvValue("colour", 3.0, ink, warn, alert))
        assertEquals(ink, WeatherLook.uvValue("mono", 9.0, ink, warn, alert))
        assertEquals(ink, WeatherLook.uvValue("mono", null, ink, warn, alert))

        assertEquals(warn, WeatherLook.uvRow("colour", 6.5, inkMuted, warn, alert))
        assertEquals(alert, WeatherLook.uvRow("colour", 8.0, inkMuted, warn, alert))
        assertEquals(inkMuted, WeatherLook.uvRow("colour", 3.0, inkMuted, warn, alert))
        assertEquals(inkMuted, WeatherLook.uvRow("mono", 9.0, inkMuted, warn, alert))
    }

    private fun tint(stored: String?, code: Int, day: Boolean) =
        WeatherLook.iconTint(stored, code, day, accent, warn, link, inkSecondary)
}
