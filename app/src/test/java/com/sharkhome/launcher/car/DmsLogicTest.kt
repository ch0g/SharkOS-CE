package com.sharkhome.launcher.car

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DmsLogicTest {
    @Test
    fun offWritesSubSwitchesThenMaster() {
        assertEquals(
            listOf(DmsLogic.Switch.FATIGUE, DmsLogic.Switch.ATTENTION, DmsLogic.Switch.DRIVER_STATUS, DmsLogic.Switch.MASTER),
            DmsLogic.writeOrder(false),
        )
    }

    @Test
    fun onWritesMasterThenSubSwitches() {
        assertEquals(
            listOf(DmsLogic.Switch.MASTER, DmsLogic.Switch.FATIGUE, DmsLogic.Switch.ATTENTION, DmsLogic.Switch.DRIVER_STATUS),
            DmsLogic.writeOrder(true),
        )
    }

    @Test
    fun encodingsMatchDiPilotAndSettingsService() {
        assertEquals(1, DmsLogic.writeValue(true, DmsLogic.Encoding.DIPILOT))
        assertEquals(2, DmsLogic.writeValue(false, DmsLogic.Encoding.DIPILOT))
        assertEquals(1, DmsLogic.writeValue(true, DmsLogic.Encoding.SETTINGS))
        assertEquals(0, DmsLogic.writeValue(false, DmsLogic.Encoding.SETTINGS))
        assertEquals(true, DmsLogic.isOn(1, DmsLogic.Encoding.DIPILOT))
        assertEquals(false, DmsLogic.isOn(2, DmsLogic.Encoding.DIPILOT))
        assertEquals(false, DmsLogic.isOn(0, DmsLogic.Encoding.SETTINGS))
        assertEquals(true, DmsLogic.isOn(1, DmsLogic.Encoding.SETTINGS))
    }

    @Test
    fun tileIsOffOnlyWhenEveryReadableSwitchIsOff() {
        val allOff = mapOf(
            DmsLogic.Switch.MASTER to false,
            DmsLogic.Switch.FATIGUE to false,
            DmsLogic.Switch.ATTENTION to false,
        )
        assertEquals(DmsLogic.Combined.OFF, DmsLogic.combined(allOff))
        assertEquals("off", DmsLogic.label(DmsLogic.combined(allOff)))
    }

    @Test
    fun leftoverAttentionIsPartialNotOff() {
        val mixed = mapOf(
            DmsLogic.Switch.MASTER to false,
            DmsLogic.Switch.FATIGUE to false,
            DmsLogic.Switch.ATTENTION to true,
        )
        assertEquals(DmsLogic.Combined.PARTIAL, DmsLogic.combined(mixed))
        assertEquals("partial", DmsLogic.label(DmsLogic.Combined.PARTIAL))
        assertEquals(3.0, DmsLogic.rawFor(DmsLogic.Combined.PARTIAL))
        assertEquals(DmsLogic.Combined.PARTIAL, DmsLogic.combinedFromRaw(3.0))
    }

    @Test
    fun allOnIsOnAndMissingReadsAreUnknown() {
        val allOn = DmsLogic.Switch.entries.associateWith { true }
        assertEquals(DmsLogic.Combined.ON, DmsLogic.combined(allOn))
        assertEquals(DmsLogic.Combined.UNKNOWN, DmsLogic.combined(emptyMap()))
        assertNull(DmsLogic.label(DmsLogic.Combined.UNKNOWN))
    }

    @Test
    fun tappingPartialTriesOffAgain() {
        assertEquals("off", DmsLogic.nextLabel(DmsLogic.Combined.PARTIAL))
        assertEquals("off", DmsLogic.nextLabel(DmsLogic.Combined.ON))
        assertEquals("on", DmsLogic.nextLabel(DmsLogic.Combined.OFF))
    }
}
