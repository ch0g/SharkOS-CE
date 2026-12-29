package com.sharkhome.launcher.car

import kotlin.math.roundToInt

/**
 * Opt-in mapping from the driver climate **setpoint** onto exclusive driver-seat heat / vent levels.
 *
 * SharkOS-CE writes integer HVAC targets (`climate.tempDriver`) in 17–32 °C steps of 1 °C.
 * Those setpoints are how warm or cool the driver wants to be, so 30 °C means heat the driver
 * seat and 17 °C means ventilate it. Cabin `climate.insideTemp` is a guessed getter and is not
 * used; `climate.outsideTemp` is ambient outside air.
 *
 * Only the driver seat is written. There is no verified passenger-occupancy signal, so the
 * passenger seat stays entirely under manual control, including while dual-zone Sync is on.
 *
 * Heat and vent stay mutually exclusive: writes reuse [SeatMemory.restoreWrites], which turns
 * the opposite function off first.
 */
object SeatClimateSync {
    const val MIN_C = 17
    const val MAX_C = 32

    fun clamp(tempC: Double): Int = tempC.roundToInt().coerceIn(MIN_C, MAX_C)

    /**
     * Exclusive seat label for one climate setpoint.
     *
     * 17–18 vent high · 19–20 vent low · 21–23 off · 24–26 heat low · 27–32 heat high.
     */
    fun labelFor(tempC: Double): String = when (clamp(tempC)) {
        in 17..18 -> "vent high"
        in 19..20 -> "vent low"
        in 21..23 -> "off"
        in 24..26 -> "heat low"
        else -> "heat high"
    }

    fun writesFor(seat: SeatMemory.Seat, tempC: Double): List<Pair<String, String>> =
        SeatMemory.restoreWrites(seat, labelFor(tempC))

    data class Snapshot(
        val enabled: Boolean,
        val climateOn: Boolean,
        val driverTemp: Double?,
        val driverPresent: Boolean,
        val driverHeat: String?,
        val driverVent: String?,
    )

    data class SeatApply(
        val seat: SeatMemory.Seat,
        val label: String,
        val writes: List<Pair<String, String>>,
    )

    /**
     * Tracks the last applied driver setpoint so live sync can stay quiet after a manual
     * driver-seat tap until the climate temperature (or the toggle / climate power) changes.
     * Passenger seat heat and vent are never planned.
     */
    class Tracker {
        private var wasEnabled = false
        private var wasClimateOn = false
        private var lastDriver: Int? = null

        fun reset() {
            wasEnabled = false
            wasClimateOn = false
            lastDriver = null
        }

        fun next(snapshot: Snapshot): List<SeatApply> {
            if (!snapshot.enabled) {
                reset()
                return emptyList()
            }
            val justEnabled = !wasEnabled
            wasEnabled = true
            if (!snapshot.climateOn) {
                wasClimateOn = false
                return emptyList()
            }
            val climateJustOn = !wasClimateOn
            wasClimateOn = true
            val force = justEnabled || climateJustOn

            val out = ArrayList<SeatApply>(1)
            consider(
                out,
                SeatMemory.seatForWho("Driver")!!,
                snapshot.driverPresent,
                snapshot.driverTemp,
                lastDriver,
                snapshot.driverHeat,
                snapshot.driverVent,
                force,
            ) { lastDriver = it }
            return out
        }

        private fun consider(
            out: MutableList<SeatApply>,
            seat: SeatMemory.Seat,
            present: Boolean,
            temp: Double?,
            last: Int?,
            heat: String?,
            vent: String?,
            force: Boolean,
            remember: (Int) -> Unit,
        ) {
            if (!present || temp == null) return
            val t = clamp(temp)
            val changed = last != t
            remember(t)
            if (!force && !changed) return
            val label = labelFor(t.toDouble())
            if (SeatMemory.matches(heat, vent, label)) return
            out += SeatApply(seat, label, SeatMemory.restoreWrites(seat, label))
        }
    }
}
