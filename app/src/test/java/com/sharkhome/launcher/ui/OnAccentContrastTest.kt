package com.sharkhome.launcher.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OnAccentContrastTest {
    @Test
    fun everyAccentPresetKeepsReadableLabelContrast() {
        AccentChoices.forEach { (argb, name) ->
            val fill = Color(argb)
            val label = contrastOn(fill)
            val ratio = contrastRatio(fill.luminance(), label.luminance())
            assertTrue(ratio >= 4.5f, "$name $ratio:1 is below WCAG AA")
            val other = if (label == Color.White) Color(0xFF111111) else Color.White
            assertTrue(
                ratio + 0.01f >= contrastRatio(fill.luminance(), other.luminance()),
                "$name picked the weaker label colour",
            )
        }
    }

    @Test
    fun brightAndDarkCustomHexPickTheReadableLabel() {
        assertEquals(Color.White, contrastOn(Color(0xFF005AFF)))
        assertEquals(Color(0xFF111111), contrastOn(Color(0xFFE5484D)))
        assertEquals(Color(0xFF111111), contrastOn(Color(0xFFFF10F0)))
        assertEquals(Color(0xFF111111), contrastOn(Color(0xFFEFFF00)))
        assertEquals(Color(0xFF111111), contrastOn(Color(0xFFFFFF66)))
        assertEquals(Color.White, contrastOn(Color(0xFF1A237E)))
        assertEquals(Color(0xFF111111), contrastOn(Color(0xFF00FFFF)))
    }

    private fun contrastRatio(a: Float, b: Float): Float {
        val lighter = maxOf(a, b)
        val darker = minOf(a, b)
        return (lighter + 0.05f) / (darker + 0.05f)
    }
}
