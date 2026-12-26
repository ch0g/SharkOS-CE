package com.sharkhome.launcher.car

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Seat heat/vent startup memory: exclusive labels, default-off opt-in, updates, and restore writes. */
class SeatMemoryTest {
    private val driver = SeatMemory.seatForWho("Driver")!!
    private val passenger = SeatMemory.seatForWho("Passenger")!!

    @Test
    fun encodeKeepsHeatAndVentExclusive() {
        assertEquals("off", SeatMemory.encode("off", "off"))
        assertEquals("heat low", SeatMemory.encode("low", "off"))
        assertEquals("heat high", SeatMemory.encode("high", "off"))
        assertEquals("vent low", SeatMemory.encode("off", "low"))
        assertEquals("vent high", SeatMemory.encode("off", "high"))
        // Both on is not a stored state: heat wins so restore never writes heat+vent together.
        assertEquals("heat high", SeatMemory.encode("high", "low"))
        assertEquals("off", SeatMemory.encode(null, null))
        assertEquals("off", SeatMemory.encode("nope", "also-nope"))
    }

    @Test
    fun decodeNeverAsksForHeatAndVentTogether() {
        assertEquals("off" to "off", SeatMemory.decode("off"))
        assertEquals("low" to "off", SeatMemory.decode("heat low"))
        assertEquals("high" to "off", SeatMemory.decode("heat high"))
        assertEquals("off" to "low", SeatMemory.decode("vent low"))
        assertEquals("off" to "high", SeatMemory.decode("vent high"))
        assertEquals("off" to "off", SeatMemory.decode("heat+vent"))
    }

    @Test
    fun afterHeatOrVentForcesTheOtherOff() {
        assertEquals("low" to "off", SeatMemory.afterHeat("low", "high"))
        assertEquals("off" to "low", SeatMemory.afterHeat("off", "low"))
        assertEquals("off" to "high", SeatMemory.afterVent("high", "high"))
        assertEquals("low" to "off", SeatMemory.afterVent("low", "off"))
    }

    @Test
    fun restoreWritesTurnTheOppositeFunctionOffFirst() {
        assertEquals(
            listOf(driver.ventKey to "off", driver.heatKey to "high"),
            SeatMemory.restoreWrites(driver, "heat high"),
        )
        assertEquals(
            listOf(passenger.heatKey to "off", passenger.ventKey to "low"),
            SeatMemory.restoreWrites(passenger, "vent low"),
        )
        assertEquals(
            listOf(driver.heatKey to "off", driver.ventKey to "off"),
            SeatMemory.restoreWrites(driver, "off"),
        )
        SeatMemory.OPTIONS.forEach { label ->
            val writes = SeatMemory.restoreWrites(driver, label)
            val heatOn = writes.any { it.first == driver.heatKey && it.second != "off" }
            val ventOn = writes.any { it.first == driver.ventKey && it.second != "off" }
            assertFalse(heatOn && ventOn, "restore of $label must not turn heat and vent on together")
        }
    }

    @Test
    fun matchesRequiresTheExclusivePair() {
        assertTrue(SeatMemory.matches("high", "off", "heat high"))
        assertTrue(SeatMemory.matches("off", "low", "vent low"))
        assertTrue(SeatMemory.matches("off", "off", "off"))
        assertFalse(SeatMemory.matches("high", "low", "heat high"))
        assertFalse(SeatMemory.matches("off", "off", "vent high"))
        assertFalse(SeatMemory.matches("low", "off", "heat high"))
    }

    @Test
    fun seatsAreNotRememberedUntilOptedIn() {
        val empty = emptyMap<String, String>()
        assertTrue(SeatMemory.restorePlan(empty).isEmpty())
        assertEquals(empty, SeatMemory.updateIfRemembered(empty, "Driver", "high", "off"))
        assertEquals(empty, SeatMemory.updateIfRemembered(empty, "Passenger", "off", "low"))
        assertFalse(SeatMemory.DRIVER in empty)
        assertFalse(SeatMemory.PASSENGER in empty)
    }

    @Test
    fun changingARememberedSeatUpdatesTheStartupValue() {
        val memory = mapOf(SeatMemory.DRIVER to "off", "advanced.laneAssist" to "off")
        val afterHeat = SeatMemory.updateIfRemembered(memory, "Driver", "low", "off")
        assertEquals("heat low", afterHeat[SeatMemory.DRIVER])
        assertEquals("off", afterHeat["advanced.laneAssist"])
        assertFalse(SeatMemory.PASSENGER in afterHeat)

        val afterVent = SeatMemory.updateIfRemembered(afterHeat, "Driver", "off", "high")
        assertEquals("vent high", afterVent[SeatMemory.DRIVER])

        val passengerOn = afterVent + (SeatMemory.PASSENGER to "off")
        val afterPassenger = SeatMemory.updateIfRemembered(passengerOn, "Passenger", "high", "off")
        assertEquals("heat high", afterPassenger[SeatMemory.PASSENGER])
        assertEquals("vent high", afterPassenger[SeatMemory.DRIVER])
    }

    @Test
    fun restorePlanOnlyIncludesOptedInSeats() {
        val memory = mapOf(SeatMemory.PASSENGER to "vent high", "advanced.hud" to "on")
        val plan = SeatMemory.restorePlan(memory)
        assertEquals(1, plan.size)
        assertEquals(passenger, plan.single().first)
        assertEquals("vent high", plan.single().second)
        assertEquals(
            listOf(passenger.heatKey to "off", passenger.ventKey to "high"),
            SeatMemory.restoreWrites(plan.single().first, plan.single().second),
        )
    }

    @Test
    fun restoreAllWalksRememberedSeatsWithExclusiveWrites() {
        val memory = mapOf(
            SeatMemory.DRIVER to "heat low",
            SeatMemory.PASSENGER to "off",
        )
        val writes = SeatMemory.restorePlan(memory).flatMap { (seat, label) ->
            SeatMemory.restoreWrites(seat, label)
        }
        assertEquals(
            listOf(
                driver.ventKey to "off",
                driver.heatKey to "low",
                passenger.heatKey to "off",
                passenger.ventKey to "off",
            ),
            writes,
        )
        assertTrue(SeatMemory.matches("low", "off", "heat low"))
        assertTrue(SeatMemory.matches("off", "off", "off"))
    }
}
