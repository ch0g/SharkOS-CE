package com.sharkhome.launcher.ui

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DriveModeLookTest {
    private val accent = Color(0xFF005AFF)

    @Test
    fun sportEcoNormalUseTheFixedNeonColours() {
        assertEquals(DriveModeLook.SPORT, DriveModeLook.color("Sport", accent))
        assertEquals(DriveModeLook.SPORT, DriveModeLook.color("SPORT", accent))
        assertEquals(DriveModeLook.ECO, DriveModeLook.color("Eco", accent))
        assertEquals(DriveModeLook.NORMAL, DriveModeLook.color("Normal", accent))
        assertEquals(Color(0xFFFF00E1), DriveModeLook.SPORT)
        assertEquals(Color(0xFF00E1FF), DriveModeLook.ECO)
        assertEquals(Color(0xFFE1FF00), DriveModeLook.NORMAL)
    }

    @Test
    fun otherModesUseAccentAndUnknownIsHidden() {
        assertEquals(accent, DriveModeLook.color("Snow", accent))
        assertEquals(accent, DriveModeLook.color("Mud", accent))
        assertEquals(accent, DriveModeLook.color("Sand", accent))
        assertEquals(accent, DriveModeLook.color("Mountain", accent))
        assertNull(DriveModeLook.color(null, accent))
        assertNull(DriveModeLook.color("", accent))
        assertNull(DriveModeLook.pillText(null))
        assertEquals("SPORT", DriveModeLook.pillText("Sport"))
        assertEquals("NORMAL", DriveModeLook.pillText("Normal"))
    }

    @Test
    fun pillSitsOppositeTheSpeed() {
        assertTrue(DriveModeLook.pillOnRight(speedOnRight = false))
        assertFalse(DriveModeLook.pillOnRight(speedOnRight = true))
    }
}
