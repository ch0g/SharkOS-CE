package com.sharkhome.launcher.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Preset ARGB values for the cyberpunk triad: #E1FF00, #FF00E1, #00E1FF. */
class AccentHexTest {
    @Test
    fun neonTriadHexValues() {
        val byName = AccentChoices.associate { it.second to it.first }
        assertEquals(0xFFFF00E1L, byName["Neon Pink"])
        assertEquals(0xFFE1FF00L, byName["Neon Yellow"])
        assertEquals(0xFF00E1FFL, byName["Neon Cyan"])
        assertEquals("#FF00E1", hex(byName.getValue("Neon Pink")))
        assertEquals("#E1FF00", hex(byName.getValue("Neon Yellow")))
        assertEquals("#00E1FF", hex(byName.getValue("Neon Cyan")))
    }

    @Test
    fun neonTriadSitsTogether() {
        val names = AccentChoices.map { it.second }
        val pink = names.indexOf("Neon Pink")
        assertEquals(listOf("Neon Pink", "Neon Yellow", "Neon Cyan"), names.subList(pink, pink + 3))
    }

    @Test
    fun retiredNeonHexesAreGone() {
        val values = AccentChoices.map { it.first }
        assertFalse(0xFFFF10F0L in values)
        assertFalse(0xFFEFFF00L in values)
    }

    /**
     * Nine 48dp swatches with 12dp gaps are 528dp. The old 520dp column wrapped Neon Cyan onto its own line.
     * The picker is sized for the presets plus the optional custom swatch, and stays within the 620dp controls
     * already on the Display screen.
     */
    @Test
    fun ninePresetsFitOneRowOnTheHeadUnit() {
        assertEquals(9, AccentChoices.size)
        val presets = AccentChoices.size
        val oneRow = presets * ACCENT_SWATCH_DP + (presets - 1) * ACCENT_SWATCH_GAP_DP
        val withCustom = (presets + 1) * ACCENT_SWATCH_DP + presets * ACCENT_SWATCH_GAP_DP
        val width = accentPickerWidthDp()
        assertEquals(528, oneRow)
        assertEquals(588, withCustom)
        assertTrue(oneRow > 520)
        assertTrue(width >= withCustom)
        assertTrue(width <= 620)
    }

    private fun hex(argb: Long): String = "#%06X".format(argb and 0xFFFFFFL)
}
