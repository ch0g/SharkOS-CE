package com.sharkhome.launcher.car

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Climate-setpoint → driver seat heat/vent scaling, deadband, exclusive writes, and toggle behaviour. */
class SeatClimateSyncTest {
    private val driver = SeatMemory.seatForWho("Driver")!!
    private val passenger = SeatMemory.seatForWho("Passenger")!!
    private val passengerKeys = setOf(passenger.heatKey, passenger.ventKey)

    @Test
    fun scalingCoversTheFullSetpointRange() {
        val expected = mapOf(
            17 to "vent high",
            18 to "vent high",
            19 to "vent low",
            20 to "vent low",
            21 to "off",
            22 to "off",
            23 to "off",
            24 to "heat low",
            25 to "heat low",
            26 to "heat low",
            27 to "heat high",
            28 to "heat high",
            29 to "heat high",
            30 to "heat high",
            31 to "heat high",
            32 to "heat high",
        )
        for (t in SeatClimateSync.MIN_C..SeatClimateSync.MAX_C) {
            assertEquals(expected.getValue(t), SeatClimateSync.labelFor(t.toDouble()), "setpoint $t")
        }
        assertEquals("vent high", SeatClimateSync.labelFor(17.0))
        assertEquals("heat high", SeatClimateSync.labelFor(30.0))
        assertEquals("vent high", SeatClimateSync.labelFor(16.2))
        assertEquals("heat high", SeatClimateSync.labelFor(33.8))
    }

    @Test
    fun comfortableDeadbandLeavesSeatsOff() {
        for (t in 21..23) {
            assertEquals("off", SeatClimateSync.labelFor(t.toDouble()))
        }
        assertEquals("vent low", SeatClimateSync.labelFor(20.0))
        assertEquals("heat low", SeatClimateSync.labelFor(24.0))
    }

    @Test
    fun steppingTheSetpointMovesAtMostOneBand() {
        val order = listOf("vent high", "vent low", "off", "heat low", "heat high")
        var previous = SeatClimateSync.labelFor(SeatClimateSync.MIN_C.toDouble())
        for (t in (SeatClimateSync.MIN_C + 1)..SeatClimateSync.MAX_C) {
            val next = SeatClimateSync.labelFor(t.toDouble())
            val delta = kotlin.math.abs(order.indexOf(next) - order.indexOf(previous))
            assertTrue(delta <= 1, "step $t moved from $previous to $next")
            previous = next
        }
    }

    @Test
    fun writesTurnTheOppositeFunctionOffFirst() {
        assertEquals(
            listOf(driver.ventKey to "off", driver.heatKey to "high"),
            SeatClimateSync.writesFor(driver, 30.0),
        )
        assertEquals(
            listOf(driver.heatKey to "off", driver.ventKey to "off"),
            SeatClimateSync.writesFor(driver, 22.0),
        )
        for (t in SeatClimateSync.MIN_C..SeatClimateSync.MAX_C) {
            val writes = SeatClimateSync.writesFor(driver, t.toDouble())
            val heatOn = writes.any { it.first == driver.heatKey && it.second != "off" }
            val ventOn = writes.any { it.first == driver.ventKey && it.second != "off" }
            assertFalse(heatOn && ventOn, "setpoint $t must not turn heat and vent on together")
            val (heat, vent) = SeatMemory.decode(SeatClimateSync.labelFor(t.toDouble()))
            assertFalse(heat != "off" && vent != "off")
            assertNoPassengerWrites(writes)
        }
    }

    @Test
    fun toggleOffWritesNothingAndToggleOnAppliesImmediately() {
        val tracker = SeatClimateSync.Tracker()
        val idle = snapshot(enabled = false, climateOn = true, driverTemp = 30.0)
        assertTrue(tracker.next(idle).isEmpty())

        val on = tracker.next(idle.copy(enabled = true))
        assertEquals(1, on.size)
        assertEquals("heat high", on[0].label)
        assertEquals(driver, on[0].seat)
        assertEquals(SeatMemory.restoreWrites(driver, "heat high"), on[0].writes)
        assertDriverOnly(on)

        val offAgain = tracker.next(idle.copy(enabled = false, driverHeat = "high"))
        assertTrue(offAgain.isEmpty())
        assertDriverOnly(offAgain)

        val onAgain = tracker.next(idle.copy(enabled = true, driverHeat = "off", driverVent = "off"))
        assertEquals(listOf("heat high"), onAgain.map { it.label })
        assertDriverOnly(onAgain)
    }

    @Test
    fun climateOffHoldsWritesUntilPowerComesOn() {
        val tracker = SeatClimateSync.Tracker()
        val waiting = snapshot(enabled = true, climateOn = false, driverTemp = 17.0)
        assertTrue(tracker.next(waiting).isEmpty())

        val running = tracker.next(waiting.copy(climateOn = true))
        assertEquals(listOf("vent high"), running.map { it.label })
        assertDriverOnly(running)
    }

    @Test
    fun tempChangeUpdatesDriverSeatAndManualTapIsLeftUntilThen() {
        val tracker = SeatClimateSync.Tracker()
        val start = snapshot(
            enabled = true,
            climateOn = true,
            driverTemp = 22.0,
            driverHeat = "off",
            driverVent = "off",
        )
        assertTrue(tracker.next(start).isEmpty(), "deadband already matches Off")

        val warmed = tracker.next(start.copy(driverTemp = 27.0))
        assertEquals(listOf("heat high"), warmed.map { it.label })
        assertDriverOnly(warmed)

        val manual = tracker.next(
            start.copy(
                driverTemp = 27.0,
                driverHeat = "low",
                driverVent = "off",
            ),
        )
        assertTrue(manual.isEmpty(), "manual driver seat tap stays until the setpoint changes")

        val cooler = tracker.next(
            start.copy(
                driverTemp = 19.0,
                driverHeat = "low",
            ),
        )
        assertEquals(listOf("vent low"), cooler.map { it.label })
        assertDriverOnly(cooler)
    }

    @Test
    fun passengerSeatIsNeverWritten() {
        val tracker = SeatClimateSync.Tracker()
        val events = listOf(
            snapshot(enabled = false, climateOn = true, driverTemp = 30.0),
            snapshot(enabled = true, climateOn = true, driverTemp = 30.0),
            snapshot(enabled = true, climateOn = false, driverTemp = 17.0),
            snapshot(enabled = true, climateOn = true, driverTemp = 17.0),
            snapshot(enabled = true, climateOn = true, driverTemp = 22.0, driverHeat = "off", driverVent = "high"),
            snapshot(enabled = false, climateOn = true, driverTemp = 22.0, driverVent = "low"),
            snapshot(enabled = true, climateOn = true, driverTemp = 26.0),
        )
        val planned = events.flatMap { tracker.next(it) }
        assertTrue(planned.isNotEmpty())
        assertDriverOnly(planned)
        assertTrue(planned.all { it.seat == driver })
        assertTrue(planned.none { apply -> apply.writes.any { it.first in passengerKeys } })
    }

    private fun assertDriverOnly(plan: List<SeatClimateSync.SeatApply>) {
        for (step in plan) {
            assertEquals(driver, step.seat)
            assertNoPassengerWrites(step.writes)
        }
    }

    private fun assertNoPassengerWrites(writes: List<Pair<String, String>>) {
        assertTrue(writes.none { it.first in passengerKeys }, "passenger seat must stay under manual control: $writes")
        assertTrue(writes.all { it.first == driver.heatKey || it.first == driver.ventKey })
    }

    private fun snapshot(
        enabled: Boolean,
        climateOn: Boolean,
        driverTemp: Double?,
        driverHeat: String? = "off",
        driverVent: String? = "off",
        driverPresent: Boolean = true,
    ) = SeatClimateSync.Snapshot(
        enabled = enabled,
        climateOn = climateOn,
        driverTemp = driverTemp,
        driverPresent = driverPresent,
        driverHeat = driverHeat,
        driverVent = driverVent,
    )
}
