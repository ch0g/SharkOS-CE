package com.sharkhome.launcher.ui

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Seat colour resolution and the fill / outline / dashes drawing. */
class SeatLookTest {
    private val dark = Color(0xFF111111)
    private val pink = Color(0xFFFF00E1)
    private val cyan = Color(0xFF00E1FF)
    private val surface = Color(0xFF232427)
    private val lightSurface = Color(0xFFF0F0F0)
    private val line = Color(0xFFD0D1D2)
    private val ink = Color(0xFF171717)
    private val inkMuted = Color(0xFF636363)
    private val inkSecondary = Color(0xFF414141)
    private val whiteInk = Color(0xFFFFFFFF)

    @Test
    fun paletteAndStyleFallBackToDefaults() {
        assertEquals(SeatLook.CLASSIC, SeatLook.palette(null))
        assertEquals(SeatLook.CLASSIC, SeatLook.palette("nope"))
        assertEquals(SeatLook.CYBERPUNK, SeatLook.palette("cyberpunk"))
        assertEquals(SeatLook.CYBERPUNK, SeatLook.palette("Cyberpunk"))
        assertEquals(SeatLook.FILL, SeatLook.style(null))
        assertEquals(SeatLook.FILL, SeatLook.style("solid"))
        assertEquals(SeatLook.OUTLINE, SeatLook.style("outline"))
        assertEquals(SeatLook.DASHES, SeatLook.style("Dashes"))
    }

    @Test
    fun classicUsesWarnAndLink() {
        assertEquals(C.Warn, SeatLook.tone(SeatLook.CLASSIC, heat = true))
        assertEquals(C.Link, SeatLook.tone(SeatLook.CLASSIC, heat = false))
        assertEquals(Color.Red, SeatLook.tone(SeatLook.CLASSIC, heat = true, classicHeat = Color.Red, classicVent = Color.Blue))
        assertEquals(Color.Blue, SeatLook.tone(SeatLook.CLASSIC, heat = false, classicHeat = Color.Red, classicVent = Color.Blue))
    }

    @Test
    fun cyberpunkUsesNeonPinkAndCyan() {
        assertEquals(pink, SeatLook.tone(SeatLook.CYBERPUNK, heat = true))
        assertEquals(cyan, SeatLook.tone(SeatLook.CYBERPUNK, heat = false))
        assertEquals(pink, SeatLook.NeonHeat)
        assertEquals(cyan, SeatLook.NeonVent)
    }

    @Test
    fun regenFollowsSeatPalette() {
        assertEquals(C.Ok, SeatLook.regen(SeatLook.CLASSIC))
        assertEquals(pink, SeatLook.regen(SeatLook.CYBERPUNK))
        assertEquals(pink, SeatLook.regen("Cyberpunk"))
        assertEquals(C.Ok, SeatLook.regen(null))
        assertEquals(C.Ok, SeatLook.regen("nope"))
        assertEquals(C.Ok, SeatLook.regen(""))
    }

    @Test
    fun neonHeatAndVentTakeDarkOnFill() {
        assertEquals(dark, C.onFill(pink))
        assertEquals(dark, C.onFill(cyan))
        assertEquals(dark, C.onFill(SeatLook.tone(SeatLook.CYBERPUNK, heat = true)))
        assertEquals(dark, C.onFill(SeatLook.tone(SeatLook.CYBERPUNK, heat = false)))
    }

    @Test
    fun fillUsesSolidToneAndOnFillLabels() {
        val onPink = face(SeatLook.FILL, on = true, tone = pink, surface = surface)
        assertEquals(pink, onPink.fill)
        assertEquals(Color.Transparent, onPink.overlay)
        assertEquals(pink, onPink.border)
        assertEquals(1, onPink.borderDp)
        assertEquals(dark, onPink.icon)
        assertEquals(dark, onPink.activeDash)
        assertEquals(dark.copy(alpha = 0.25f), onPink.idleDash)
        assertEquals(dark, onPink.text)

        val onCyan = face(SeatLook.FILL, on = true, tone = cyan, surface = surface)
        assertEquals(dark, onCyan.icon)
        assertEquals(dark, onCyan.text)

        val off = face(SeatLook.FILL, on = false, tone = pink, surface = surface)
        assertEquals(surface, off.fill)
        assertEquals(line, off.border)
        assertEquals(1, off.borderDp)
        assertEquals(pink, off.icon)
        assertEquals(inkSecondary, off.text)
    }

    @Test
    fun outlineTintsTheSurfaceAndKeepsInkText() {
        val onDark = face(SeatLook.OUTLINE, on = true, tone = pink, surface = surface, ink = whiteInk)
        assertEquals(surface, onDark.fill)
        assertEquals(pink.copy(alpha = 0.12f), onDark.overlay)
        assertEquals(pink, onDark.border)
        assertEquals(2, onDark.borderDp)
        assertEquals(pink, onDark.icon)
        assertEquals(pink, onDark.activeDash)
        assertEquals(whiteInk, onDark.text)

        val onLight = face(SeatLook.OUTLINE, on = true, tone = cyan, surface = lightSurface, ink = ink)
        assertEquals(lightSurface, onLight.fill)
        assertEquals(cyan.copy(alpha = 0.12f), onLight.overlay)
        assertEquals(ink, onLight.text)
        assertEquals(cyan, onLight.icon)

        val off = face(SeatLook.OUTLINE, on = false, tone = cyan, surface = lightSurface)
        assertEquals(lightSurface, off.fill)
        assertEquals(Color.Transparent, off.overlay)
        assertEquals(line, off.border)
        assertEquals(1, off.borderDp)
        assertEquals(cyan.copy(alpha = 0.55f), off.icon)
        assertEquals(inkSecondary, off.text)
    }

    @Test
    fun dashesLightsOnlyTheIconAndActiveMarks() {
        val on = face(SeatLook.DASHES, on = true, tone = cyan, surface = surface, ink = whiteInk)
        assertEquals(surface, on.fill)
        assertEquals(Color.Transparent, on.overlay)
        assertEquals(line, on.border)
        assertEquals(1, on.borderDp)
        assertEquals(cyan, on.icon)
        assertEquals(cyan, on.activeDash)
        assertEquals(inkMuted.copy(alpha = 0.45f), on.idleDash)
        assertEquals(whiteInk, on.text)

        val off = face(SeatLook.DASHES, on = false, tone = pink, surface = lightSurface)
        assertEquals(lightSurface, off.fill)
        assertEquals(line, off.border)
        assertEquals(inkMuted, off.icon)
        assertEquals(inkMuted.copy(alpha = 0.45f), off.idleDash)
        assertEquals(inkSecondary, off.text)
    }

    private fun face(
        style: String,
        on: Boolean,
        tone: Color,
        surface: Color,
        ink: Color = this.ink,
    ) = SeatLook.face(
        style = style,
        on = on,
        tone = tone,
        btnLightest = surface,
        line = line,
        ink = ink,
        inkMuted = inkMuted,
        inkSecondary = inkSecondary,
    )
}
