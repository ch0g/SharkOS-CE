package com.sharkhome.launcher.car

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StartupMemoryLogicTest {
    @Test
    fun startupRestoreAlwaysWritesBydResetAdasKeys() {
        for (reason in listOf("boot", "wake", "start")) {
            for (key in StartupMemoryLogic.BYD_RESET_ADAS) {
                assertTrue(StartupMemoryLogic.alwaysWrite(reason, key), "$reason $key")
            }
        }
    }

    @Test
    fun manualRestoreAndSeatsDoNotAlwaysWrite() {
        assertFalse(StartupMemoryLogic.alwaysWrite("manual", "advanced.driverMonitoring"))
        assertFalse(StartupMemoryLogic.alwaysWrite("manual", "advanced.laneAssist"))
        assertFalse(StartupMemoryLogic.alwaysWrite("boot", SeatMemory.DRIVER))
        assertFalse(StartupMemoryLogic.alwaysWrite("start", "advanced.hud"))
        assertFalse(StartupMemoryLogic.alwaysWrite("update", "advanced.childPresence"))
        assertFalse(StartupMemoryLogic.alwaysWrite("manual", "advanced.fctb"))
        assertFalse(StartupMemoryLogic.alwaysWrite("update", "advanced.fctb"))
    }

    @Test
    fun recheckRunsOnceAfterASuccessfulStartupPass() {
        assertTrue(StartupMemoryLogic.shouldRecheck("boot", firstPassRan = true))
        assertTrue(StartupMemoryLogic.shouldRecheck("wake", firstPassRan = true))
        assertTrue(StartupMemoryLogic.shouldRecheck("start", firstPassRan = true))
        assertFalse(StartupMemoryLogic.shouldRecheck("manual", firstPassRan = true))
        assertFalse(StartupMemoryLogic.shouldRecheck("boot", firstPassRan = false))
        assertEquals(20_000L, StartupMemoryLogic.RECHECK_DELAY_MS)
    }

    @Test
    fun recheckRewritesOnlyMismatches() {
        assertFalse(StartupMemoryLogic.recheckNeedsWrite("off", "off"))
        assertTrue(StartupMemoryLogic.recheckNeedsWrite("on", "off"))
        assertTrue(StartupMemoryLogic.recheckNeedsWrite(null, "off"))
        assertTrue(StartupMemoryLogic.recheckNeedsWrite("off", "on"))
    }

    @Test
    fun statusTextDoesNotSayAlreadyForStartupAids() {
        assertEquals("Set to off", StartupMemoryLogic.firstPassStatus("off"))
        assertEquals("Re-applied off after BYD reset", StartupMemoryLogic.recheckStatus("off"))
        assertEquals("Set to on", StartupMemoryLogic.firstPassStatus("on"))
    }

    @Test
    fun startReasonStillSkipsWhenGearIsNotPark() {
        assertTrue(StartupMemoryLogic.skipForGear("start", "D"))
        assertFalse(StartupMemoryLogic.skipForGear("start", "P"))
        assertFalse(StartupMemoryLogic.skipForGear("boot", "D"))
        assertFalse(StartupMemoryLogic.skipForGear("manual", "D"))
    }
}
