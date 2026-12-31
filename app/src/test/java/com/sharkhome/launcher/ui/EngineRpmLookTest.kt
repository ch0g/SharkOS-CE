package com.sharkhome.launcher.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EngineRpmLookTest {
    @Test
    fun modeReadsKnownEvAndHybridAndTreatsOthersAsUnknown() {
        assertEquals(EngineRpmLook.Mode.EV, EngineRpmLook.mode(1.0, "EV priority"))
        assertEquals(EngineRpmLook.Mode.EV, EngineRpmLook.mode(1.0, null))
        assertEquals(EngineRpmLook.Mode.HEV, EngineRpmLook.mode(2.0, "Hybrid"))
        assertEquals(EngineRpmLook.Mode.HEV, EngineRpmLook.mode(2.0, null))
        assertEquals(EngineRpmLook.Mode.UNKNOWN, EngineRpmLook.mode(null, null))
        assertEquals(EngineRpmLook.Mode.UNKNOWN, EngineRpmLook.mode(3.0, null))
        assertEquals(EngineRpmLook.Mode.UNKNOWN, EngineRpmLook.mode(3.0, "Mode 3"))
    }

    @Test
    fun rpmAboveZeroAlwaysShowsTheNumber() {
        assertEquals(1800.0, EngineRpmLook.runningRpm(1800.0))
        assertEquals(1800.0, EngineRpmLook.needleRpm(1800.0))
        assertFalse(EngineRpmLook.wantsEv(1800.0, 1.0, "EV priority", 2.0))
        assertFalse(EngineRpmLook.wantsEv(900.0, 2.0, "Hybrid", 2.0))
        assertNull(EngineRpmLook.runningRpm(0.0))
        assertNull(EngineRpmLook.runningRpm(8191.0))
        assertEquals(0.0, EngineRpmLook.needleRpm(0.0))
        assertEquals(0.0, EngineRpmLook.needleRpm(8191.0))
        assertNull(EngineRpmLook.needleRpm(null))
    }

    @Test
    fun evWhenModeIsEvAndRpmIsZero() {
        assertTrue(EngineRpmLook.wantsEv(0.0, 1.0, "EV priority", 2.0))
        assertTrue(EngineRpmLook.wantsEv(8191.0, 1.0, "EV", 2.0))
        assertTrue(EngineRpmLook.wantsEv(0.0, 1.0, null, null))
    }

    @Test
    fun hybridEngineOffShowsEvOnlyWhenCarIsReady() {
        assertTrue(EngineRpmLook.wantsEv(0.0, 2.0, "Hybrid", 2.0))
        assertFalse(EngineRpmLook.wantsEv(0.0, 2.0, "Hybrid", 1.0))
        assertFalse(EngineRpmLook.wantsEv(0.0, 2.0, "Hybrid", 0.0))
    }

    @Test
    fun unknownModeKeepsZero() {
        assertFalse(EngineRpmLook.wantsEv(0.0, null, null, 2.0))
        assertFalse(EngineRpmLook.wantsEv(0.0, 3.0, "Mode 3", 2.0))
        assertFalse(EngineRpmLook.wantsEv(null, 1.0, "EV priority", 2.0))
        assertFalse(EngineRpmLook.wantsEv(0.0, 1.0, "EV priority", 1.0))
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
