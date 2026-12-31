package com.sharkhome.launcher.ui

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Weather icon colours: Colour is the default; Cyberpunk uses the neon triad; Mono is greyscale. */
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
    private val codes = 0..99

    @Test
    fun modeFallsBackToColour() {
        assertEquals(WeatherLook.COLOUR, WeatherLook.mode(null))
        assertEquals(WeatherLook.COLOUR, WeatherLook.mode(""))
        assertEquals(WeatherLook.COLOUR, WeatherLook.mode("nope"))
        assertEquals(WeatherLook.COLOUR, WeatherLook.mode("colour"))
        assertEquals(WeatherLook.COLOUR, WeatherLook.mode("Colour"))
        assertEquals(WeatherLook.COLOUR, WeatherLook.mode("color"))
        assertEquals(WeatherLook.CYBERPUNK, WeatherLook.mode("cyberpunk"))
        assertEquals(WeatherLook.CYBERPUNK, WeatherLook.mode("Cyberpunk"))
        assertEquals(WeatherLook.MONO, WeatherLook.mode("mono"))
        assertEquals(WeatherLook.MONO, WeatherLook.mode("Mono"))
        assertFalse(WeatherLook.isMono(null))
        assertFalse(WeatherLook.isMono("colour"))
        assertFalse(WeatherLook.isCyberpunk("mono"))
        assertTrue(WeatherLook.isMono("mono"))
        assertTrue(WeatherLook.isMono("MONO"))
        assertTrue(WeatherLook.isCyberpunk("cyberpunk"))
    }

    @Test
    fun colourKeepsAmberSunAndBlueRain() {
        assertEquals(warn, tint(null, 0, day = true))
        assertEquals(warn, tint("colour", 1, day = true))
        assertEquals(inkSecondary, tint("colour", 0, day = false))
        assertEquals(inkSecondary, tint("colour", 2, day = true))
        assertEquals(inkSecondary, tint("colour", 3, day = true))
        assertEquals(link, tint("colour", 61, day = true))
        assertEquals(link, tint("colour", 71, day = true))
        assertEquals(warn, tint("colour", 95, day = true))
        assertEquals(C.Warn, WeatherLook.iconTint("colour", 0, true, ink))
        assertEquals(C.Link, WeatherLook.iconTint("colour", 80, true, ink))
        for (code in codes) {
            assertEquals(colourIcon(code, true), tint("colour", code, day = true), "colour day $code")
            assertEquals(colourIcon(code, false), tint("colour", code, day = false), "colour night $code")
        }
    }

    @Test
    fun cyberpunkMapsEveryCodeOntoTheNeonTriad() {
        assertEquals(SeatLook.NeonHeat, WeatherLook.NeonPink)
        assertEquals(SeatLook.NeonVent, WeatherLook.NeonCyan)
        assertEquals(ClimateLook.NeonMode, WeatherLook.NeonSun)
        assertEquals(neonYellow, WeatherLook.NeonSun)
        assertEquals(neonPink, WeatherLook.NeonPink)
        assertEquals(neonCyan, WeatherLook.NeonCyan)
        for (code in codes) {
            val day = tint("cyberpunk", code, day = true)
            val night = tint("cyberpunk", code, day = false)
            assertEquals(cyberpunkIcon(code, true), day, "cyberpunk day $code")
            assertEquals(cyberpunkIcon(code, false), night, "cyberpunk night $code")
            assertTrue(day == neonYellow || day == neonPink || day == neonCyan, "cyberpunk day $code is $day")
            assertTrue(night == neonYellow || night == neonPink || night == neonCyan, "cyberpunk night $code is $night")
        }
        assertEquals(neonYellow, tint("Cyberpunk", 0, day = true))
        assertEquals(neonYellow, tint("cyberpunk", 1, day = true))
        assertEquals(neonYellow, tint("cyberpunk", 2, day = true))
        assertEquals(neonPink, tint("cyberpunk", 0, day = false))
        assertEquals(neonPink, tint("cyberpunk", 3, day = true))
        assertEquals(neonPink, tint("cyberpunk", 45, day = true))
        assertEquals(neonCyan, tint("cyberpunk", 61, day = true))
        assertEquals(neonCyan, tint("cyberpunk", 71, day = true))
        assertEquals(neonCyan, tint("cyberpunk", 66, day = true))
        assertEquals(neonPink, tint("cyberpunk", 95, day = true))
        assertEquals(neonPink, tint("cyberpunk", 99, day = false))
    }

    @Test
    fun monoIsGreyscaleForEveryWeatherCode() {
        for (code in codes) {
            val day = tint("mono", code, day = true)
            val night = tint("mono", code, day = false)
            assertEquals(ink, day, "mono day $code")
            assertEquals(ink, night, "mono night $code")
            assertTrue(isGrey(day), "mono day $code is not grey")
            assertTrue(isGrey(night), "mono night $code is not grey")
        }
        assertEquals(ink, WeatherLook.iconTint("Mono", 0, true, ink, warn, link, inkSecondary))
        assertEquals(ink, WeatherLook.iconTint("MONO", 61, false, ink, warn, link, inkSecondary))
    }

    @Test
    fun rainUvTempsAndChromeFollowEachMode() {
        assertEquals(link, WeatherLook.rainText("colour", 40, link, inkMuted, inkMuted))
        assertEquals(inkMuted, WeatherLook.rainText("colour", 10, link, inkMuted, inkMuted))
        assertEquals(neonCyan, WeatherLook.rainText("cyberpunk", 40, link, inkMuted, inkMuted))
        assertEquals(neonCyan, WeatherLook.rainText("cyberpunk", 10, link, inkMuted, inkMuted))
        assertEquals(inkMuted, WeatherLook.rainText("mono", 40, link, inkMuted, inkMuted))
        assertTrue(isGrey(WeatherLook.rainText("mono", 40, link, inkMuted, inkMuted)))

        assertEquals(link, WeatherLook.rainIcon("colour", 40, link, inkMuted.copy(alpha = 0.5f), inkMuted, 0.5f))
        assertEquals(inkMuted.copy(alpha = 0.5f), WeatherLook.rainIcon("colour", 5, link, inkMuted.copy(alpha = 0.5f), inkMuted, 0.5f))
        assertEquals(neonCyan, WeatherLook.rainIcon("cyberpunk", 40, link, inkMuted.copy(alpha = 0.5f), inkMuted, 0.5f))
        assertEquals(neonCyan.copy(alpha = 0.5f), WeatherLook.rainIcon("cyberpunk", 5, link, inkMuted.copy(alpha = 0.5f), inkMuted, 0.5f))
        assertEquals(inkMuted, WeatherLook.rainIcon("mono", 40, link, inkMuted.copy(alpha = 0.5f), inkMuted, 0.5f))
        assertEquals(inkMuted.copy(alpha = 0.5f), WeatherLook.rainIcon("mono", 5, link, inkMuted.copy(alpha = 0.5f), inkMuted, 0.5f))
        assertTrue(isGrey(WeatherLook.rainIcon("mono", 40, accent, accent, inkMuted, 0.5f)))

        assertEquals(warn, WeatherLook.uvValue("colour", 6.5, ink, warn, alert, inkMuted))
        assertEquals(alert, WeatherLook.uvValue("colour", 9.0, ink, warn, alert, inkMuted))
        assertEquals(ink, WeatherLook.uvValue("colour", 3.0, ink, warn, alert, inkMuted))
        assertEquals(neonPink, WeatherLook.uvValue("cyberpunk", 9.0, ink, warn, alert, inkMuted))
        assertEquals(neonPink, WeatherLook.uvValue("cyberpunk", 1.0, ink, warn, alert, inkMuted))
        assertEquals(inkMuted, WeatherLook.uvValue("mono", 9.0, ink, warn, alert, inkMuted))
        assertEquals(inkMuted, WeatherLook.uvValue("mono", null, ink, warn, alert, inkMuted))
        assertTrue(isGrey(WeatherLook.uvValue("mono", 9.0, ink, warn, alert, inkMuted)))

        assertEquals(warn, WeatherLook.uvRow("colour", 6.5, inkMuted, warn, alert))
        assertEquals(alert, WeatherLook.uvRow("colour", 8.0, inkMuted, warn, alert))
        assertEquals(inkMuted, WeatherLook.uvRow("colour", 3.0, inkMuted, warn, alert))
        assertEquals(neonPink, WeatherLook.uvRow("cyberpunk", 9.0, inkMuted, warn, alert))
        assertEquals(inkMuted, WeatherLook.uvRow("mono", 9.0, inkMuted, warn, alert))

        assertEquals(inkMuted, WeatherLook.highTemp("colour", inkMuted, ink))
        assertEquals(ink, WeatherLook.highTemp("colour", ink, ink))
        assertEquals(neonPink, WeatherLook.highTemp("cyberpunk", inkMuted, ink))
        assertEquals(ink, WeatherLook.highTemp("mono", inkMuted, ink))
        assertEquals(inkMuted, WeatherLook.lowTemp("colour", inkMuted, inkMuted))
        assertEquals(neonCyan, WeatherLook.lowTemp("cyberpunk", inkMuted, inkMuted))
        assertEquals(inkMuted, WeatherLook.lowTemp("mono", ink, inkMuted))
        assertTrue(isGrey(WeatherLook.highTemp("mono", accent, ink)))
        assertTrue(isGrey(WeatherLook.lowTemp("mono", accent, inkMuted)))

        assertEquals(inkMuted, WeatherLook.wind("colour", inkMuted))
        assertEquals(neonPink, WeatherLook.wind("cyberpunk", inkMuted))
        assertEquals(inkMuted, WeatherLook.wind("mono", inkMuted))
        assertTrue(isGrey(WeatherLook.wind("mono", inkMuted)))

        assertEquals(accent, WeatherLook.chrome("colour", accent, ink))
        assertEquals(neonPink, WeatherLook.chrome("cyberpunk", accent, ink))
        assertEquals(ink, WeatherLook.chrome("mono", accent, ink))
        assertTrue(isGrey(WeatherLook.chrome("mono", accent, ink)))
        assertTrue(isGrey(WeatherLook.chrome("mono", neonYellow, ink)))
    }

    private fun tint(stored: String?, code: Int, day: Boolean) =
        WeatherLook.iconTint(stored, code, day, ink, warn, link, inkSecondary)

    private fun colourIcon(code: Int, day: Boolean): Color = when (code) {
        0, 1 -> if (day) warn else inkSecondary
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> link
        71, 73, 75, 77, 85, 86 -> link
        95, 96, 99 -> warn
        else -> inkSecondary
    }

    private fun cyberpunkIcon(code: Int, day: Boolean): Color = when {
        day && (code == 0 || code == 1 || code == 2) -> neonYellow
        WeatherLook.isWater(code) -> neonCyan
        else -> neonPink
    }

    /** Theme inks used by Mono, including muted grey that is not a pure R=G=B swatch. */
    private fun isGrey(color: Color): Boolean {
        val rgb = color.copy(alpha = 1f)
        return rgb == ink || rgb == inkMuted || rgb == inkSecondary ||
            (rgb.red == rgb.green && rgb.green == rgb.blue)
    }
}
