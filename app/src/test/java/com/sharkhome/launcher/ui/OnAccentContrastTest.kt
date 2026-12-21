package com.sharkhome.launcher.ui

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * [C.OnAccent] is [C.onFill] of the current accent. These colours are bright enough that the
 * stronger label is near-black #111111, not white.
 */
class OnAccentContrastTest {
    private val dark = Color(0xFF111111)

    @Test
    fun neonTriadUsesDarkOnFill() {
        val neon = listOf(
            0xFFE1FF00L to "#E1FF00",
            0xFFFF00E1L to "#FF00E1",
            0xFF00E1FFL to "#00E1FF",
        )
        for ((argb, label) in neon) {
            assertEquals(dark, C.onFill(Color(argb)), label)
        }
    }

    @Test
    fun neonPresetChoicesUseDarkOnFill() {
        val wanted = setOf("Neon Pink", "Neon Yellow", "Neon Cyan")
        val found = AccentChoices.filter { it.second in wanted }
        assertEquals(wanted, found.map { it.second }.toSet())
        for ((argb, name) in found) {
            assertEquals(dark, C.onFill(Color(argb)), name)
        }
    }
}
