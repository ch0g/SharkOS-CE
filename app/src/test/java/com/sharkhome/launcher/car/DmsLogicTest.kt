package com.sharkhome.launcher.car

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DmsLogicTest {
    @Test
    fun offWritesMasterOnly() {
        assertEquals(listOf(DmsLogic.Switch.MASTER), DmsLogic.writeOrder(false))
    }

    @Test
    fun onWritesMasterOnly() {
        assertEquals(listOf(DmsLogic.Switch.MASTER), DmsLogic.writeOrder(true))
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
    fun tileFollowsMasterEvenIfSubSwitchesDisagree() {
        val masterOffFatigueOn = mapOf(
            DmsLogic.Switch.MASTER to false,
            DmsLogic.Switch.FATIGUE to true,
            DmsLogic.Switch.ATTENTION to true,
            DmsLogic.Switch.DRIVER_STATUS to false,
        )
        assertEquals(DmsLogic.Combined.OFF, DmsLogic.combined(masterOffFatigueOn))
        assertEquals("off", DmsLogic.label(DmsLogic.combined(masterOffFatigueOn)))

        val masterOnDriverStatusOff = mapOf(
            DmsLogic.Switch.MASTER to true,
            DmsLogic.Switch.FATIGUE to true,
            DmsLogic.Switch.ATTENTION to true,
            DmsLogic.Switch.DRIVER_STATUS to false,
        )
        assertEquals(DmsLogic.Combined.ON, DmsLogic.combined(masterOnDriverStatusOff))
        assertEquals("on", DmsLogic.label(DmsLogic.Combined.ON))
    }

    @Test
    fun missingMasterIsUnknownAndOldPartialRawIsUnknown() {
        assertEquals(DmsLogic.Combined.UNKNOWN, DmsLogic.combined(emptyMap()))
        assertEquals(DmsLogic.Combined.UNKNOWN, DmsLogic.combined(mapOf(DmsLogic.Switch.FATIGUE to true)))
        assertNull(DmsLogic.label(DmsLogic.Combined.UNKNOWN))
        assertEquals(DmsLogic.Combined.UNKNOWN, DmsLogic.combinedFromRaw(3.0))
        assertEquals(1.0, DmsLogic.rawFor(DmsLogic.Combined.ON))
        assertEquals(2.0, DmsLogic.rawFor(DmsLogic.Combined.OFF))
        assertEquals(DmsLogic.Combined.ON, DmsLogic.combinedFromRaw(1.0))
        assertEquals(DmsLogic.Combined.OFF, DmsLogic.combinedFromRaw(2.0))
        assertEquals(DmsLogic.Combined.OFF, DmsLogic.combinedFromRaw(0.0))
    }

    @Test
    fun tappingOnTurnsOffAndOffTurnsOn() {
        assertEquals("off", DmsLogic.nextLabel(DmsLogic.Combined.ON))
        assertEquals("on", DmsLogic.nextLabel(DmsLogic.Combined.OFF))
        assertEquals("off", DmsLogic.nextLabel(DmsLogic.Combined.UNKNOWN))
    }

    @Test
    fun firstOnRepairsFatigueOrAttentionLeftAtZero() {
        assertTrue(DmsLogic.needsSubSwitchRepair(0, 1))
        assertTrue(DmsLogic.needsSubSwitchRepair(1, 0))
        assertTrue(DmsLogic.needsSubSwitchRepair(0, 0))
        assertFalse(DmsLogic.needsSubSwitchRepair(1, 1))
        assertFalse(DmsLogic.needsSubSwitchRepair(null, null))
    }
}
