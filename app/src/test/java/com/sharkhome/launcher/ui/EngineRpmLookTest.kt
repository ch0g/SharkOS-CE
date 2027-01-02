package com.sharkhome.launcher.ui

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EngineRpmLookTest {
    @Test
    fun sentinel8191ShowsEvWithNeedleAtRest() {
        assertTrue(EngineRpmLook.wantsEv(8191.0))
        assertTrue(EngineRpmLook.wantsEv(EngineRpmLook.INVALID_RPM))
        assertNull(EngineRpmLook.runningRpm(8191.0))
        assertEquals(0.0, EngineRpmLook.needleRpm(8191.0))
    }

    @Test
    fun rawZeroIsHevEngineOffAndShowsZero() {
        assertFalse(EngineRpmLook.wantsEv(0.0))
        assertNull(EngineRpmLook.runningRpm(0.0))
        assertEquals(0.0, EngineRpmLook.needleRpm(0.0))
    }

    @Test
    fun runningRpmShowsTheNumber() {
        assertEquals(1800.0, EngineRpmLook.runningRpm(1800.0))
        assertEquals(1800.0, EngineRpmLook.needleRpm(1800.0))
        assertEquals(8000.0, EngineRpmLook.runningRpm(8000.0))
        assertFalse(EngineRpmLook.wantsEv(1800.0))
        assertFalse(EngineRpmLook.wantsEv(1.0))
        assertFalse(EngineRpmLook.wantsEv(8000.0))
    }

    @Test
    fun missingOrOtherOutOfRangeDoesNotShowEv() {
        assertFalse(EngineRpmLook.wantsEv(null))
        assertFalse(EngineRpmLook.wantsEv(8001.0))
        assertFalse(EngineRpmLook.wantsEv(8190.0))
        assertFalse(EngineRpmLook.wantsEv(-1.0))
        assertNull(EngineRpmLook.needleRpm(null))
        assertNull(EngineRpmLook.runningRpm(null))
        assertNull(EngineRpmLook.runningRpm(8001.0))
        // Current gauge read maps a present out-of-range value to 0 for the needle.
        assertEquals(0.0, EngineRpmLook.needleRpm(8001.0))
    }

    @Test
    fun evLabelUsesAccentAndRpmNumbersKeepInk() {
        val ink = Color(0xFFFFFFFF)
        val neonYellow = Color(0xFFE1FF00)
        val neonPink = Color(0xFFFF00E1)
        val neonCyan = Color(0xFF00E1FF)
        val blue = Color(0xFF005AFF)
        assertEquals(neonYellow, EngineRpmLook.labelColor(true, neonYellow, ink))
        assertEquals(neonPink, EngineRpmLook.labelColor(true, neonPink, ink))
        assertEquals(neonCyan, EngineRpmLook.labelColor(true, neonCyan, ink))
        assertEquals(blue, EngineRpmLook.labelColor(true, blue, ink))
        assertEquals(ink, EngineRpmLook.labelColor(false, neonYellow, ink))
    }

    @Test
    fun evAndRpmShareTheSameReadingSlotAndPickerUnit() {
        assertEquals("EV", EngineRpmLook.readingText(true, "0"))
        assertEquals("0", EngineRpmLook.readingText(false, "0"))
        assertEquals("1800", EngineRpmLook.readingText(false, "1800"))
        assertEquals("EV rpm", EngineRpmLook.pickerText(true, "0", "rpm"))
        assertEquals("0 rpm", EngineRpmLook.pickerText(false, "0", "rpm"))
        assertEquals("— rpm", EngineRpmLook.pickerText(false, null, "rpm"))
        assertEquals(120, EngineRpmLook.HERO_SIZE)
        assertEquals(52, EngineRpmLook.BAR_SIZE)
        assertEquals(13, EngineRpmLook.PICKER_SIZE)
    }

    @Test
    fun debounceHoldsTheLabelAcrossAShortFlicker() {
        val d = EvLabelDebounce(holdMs = 450L)
        assertFalse(d.update(false, 0L))
        assertFalse(d.update(true, 10L))
        assertFalse(d.update(true, 200L))
        assertTrue(d.update(true, 460L))
        assertTrue(d.update(false, 470L))
        assertTrue(d.update(true, 500L))
        assertTrue(d.update(false, 510L))
        assertFalse(d.update(false, 970L))
        val first = EvLabelDebounce(holdMs = 450L)
        assertTrue(first.update(true, 0L))
    }
}
