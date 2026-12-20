package com.sharkhome.launcher.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AccentHexTest {
    @Test
    fun parseHexRgbAcceptsHashAndBareSixDigitColours() {
        assertEquals(0xFF10F0, parseHexRgb("#FF10F0"))
        assertEquals(0xEFFF00, parseHexRgb("EFFF00"))
        assertEquals(0x005AFF, parseHexRgb("#005aff"))
        assertEquals(0xFF10F0, parseHexRgb("  #ff10f0  "))
    }

    @Test
    fun parseHexRgbRejectsInvalidText() {
        assertNull(parseHexRgb(""))
        assertNull(parseHexRgb("#FFF"))
        assertNull(parseHexRgb("#FF10F0FF"))
        assertNull(parseHexRgb("#GG10F0"))
        assertNull(parseHexRgb("FF10F"))
        assertNull(parseHexRgb("#FF10F0 extra"))
        assertNull(parseHexRgb("rgb(255,16,240)"))
    }

    @Test
    fun formatAccentHexAlwaysUsesUppercaseHashRgb() {
        assertEquals("#FF10F0", formatAccentHex(0xFFFF10F0L))
        assertEquals("#EFFF00", formatAccentHex(0xFFEFFF00L))
        assertEquals("#005AFF", formatAccentHex(DEFAULT_ACCENT))
        assertEquals("#000000", formatAccentHex(0xFF000000L))
        assertEquals("#FFFFFF", formatAccentHex(0xFFFFFFFFL))
    }

    @Test
    fun accentArgbFromRgbSetsOpaqueAlpha() {
        assertEquals(0xFFFF10F0L, accentArgbFromRgb(0xFF10F0))
        assertEquals(0xFFEFFF00L, accentArgbFromRgb(0xEFFF00))
        assertEquals(DEFAULT_ACCENT, accentArgbFromRgb(0x005AFF))
    }

    @Test
    fun parseAndFormatRoundTripNeonPresets() {
        val neonPink = parseHexRgb("#FF10F0")!!
        val neonYellow = parseHexRgb("#EFFF00")!!
        assertEquals("#FF10F0", formatAccentHex(accentArgbFromRgb(neonPink)))
        assertEquals("#EFFF00", formatAccentHex(accentArgbFromRgb(neonYellow)))
        assertTrue(AccentChoices.any { it.first == 0xFFFF10F0L && it.second == "Neon Pink" })
        assertTrue(AccentChoices.any { it.first == 0xFFEFFF00L && it.second == "Neon Yellow" })
    }
}
