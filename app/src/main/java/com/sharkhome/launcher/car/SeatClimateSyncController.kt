package com.sharkhome.launcher.car

import com.sharkhome.launcher.settings.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Live seat ↔ climate-setpoint sync. Off until [Prefs.seatClimateSync] is on. While enabled,
 * turning the toggle on, turning climate power on, or changing a zone setpoint writes the
 * mapped exclusive heat/vent pair. Manual seat taps stay until the next of those events.
 */
class SeatClimateSyncController(
    private val scope: CoroutineScope,
    private val vehicle: VehicleRepository,
    private val prefs: Prefs,
    private val startupMemory: StartupMemory,
) {
    private val tracker = SeatClimateSync.Tracker()
    private val lock = Mutex()
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            combine(vehicle.readings, prefs.changes) { readings, _ -> trigger(readings) }
                .distinctUntilChanged()
                .collect {
                    lock.withLock { apply(vehicle.readings.value) }
                }
        }
    }

    private suspend fun apply(readings: Map<String, Reading>) {
        val snapshot = snapshot(readings)
        val plan = tracker.next(snapshot)
        for (step in plan) {
            for ((key, label) in step.writes) {
                vehicle.previewLabel(key, label)
            }
            for ((key, label) in step.writes) {
                vehicle.writeLabel(key, label)
            }
            val (heat, vent) = SeatMemory.decode(step.label)
            startupMemory.rememberSeatLevels(step.seat.who, heat, vent)
        }
    }

    /** Inputs that should cause a new apply. Seat levels themselves are left out so a write or a manual tap does not loop. */
    private fun trigger(readings: Map<String, Reading>): Trigger {
        fun present(seat: SeatMemory.Seat) =
            readings[seat.heatKey]?.raw != null || readings[seat.ventKey]?.raw != null
        val driver = SeatMemory.seatForWho("Driver")!!
        val passenger = SeatMemory.seatForWho("Passenger")!!
        return Trigger(
            enabled = prefs.seatClimateSync,
            climateOn = vehicle.labelFor("climate.power", readings["climate.power"]?.raw) == "on",
            dualSync = vehicle.isClimateSynced(),
            driverTemp = readings["climate.tempDriver"]?.value,
            passengerTemp = readings["climate.tempPassenger"]?.value,
            driverPresent = present(driver),
            passengerPresent = present(passenger),
        )
    }

    private data class Trigger(
        val enabled: Boolean,
        val climateOn: Boolean,
        val dualSync: Boolean,
        val driverTemp: Double?,
        val passengerTemp: Double?,
        val driverPresent: Boolean,
        val passengerPresent: Boolean,
    )

    private fun snapshot(readings: Map<String, Reading>): SeatClimateSync.Snapshot {
        fun label(key: String) = vehicle.labelFor(key, readings[key]?.raw)
        fun present(seat: SeatMemory.Seat) =
            readings[seat.heatKey]?.raw != null || readings[seat.ventKey]?.raw != null
        val driver = SeatMemory.seatForWho("Driver")!!
        val passenger = SeatMemory.seatForWho("Passenger")!!
        return SeatClimateSync.Snapshot(
            enabled = prefs.seatClimateSync,
            climateOn = label("climate.power") == "on",
            dualSync = vehicle.isClimateSynced(),
            driverTemp = readings["climate.tempDriver"]?.value,
            passengerTemp = readings["climate.tempPassenger"]?.value,
            driverPresent = present(driver),
            passengerPresent = present(passenger),
            driverHeat = label(driver.heatKey),
            driverVent = label(driver.ventKey),
            passengerHeat = label(passenger.heatKey),
            passengerVent = label(passenger.ventKey),
        )
    }
}
