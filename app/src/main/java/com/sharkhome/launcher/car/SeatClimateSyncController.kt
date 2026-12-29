package com.sharkhome.launcher.car

import com.sharkhome.launcher.settings.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Live driver-seat ↔ climate-setpoint sync. Off until [Prefs.seatClimateSync] is on. While
 * enabled, turning the toggle on, turning climate power on, or changing the driver setpoint
 * writes the mapped exclusive heat/vent pair for the driver seat only. The passenger seat is
 * never written. Manual driver-seat taps stay until the next of those events.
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
        val driver = SeatMemory.seatForWho("Driver")!!
        return Trigger(
            enabled = prefs.seatClimateSync,
            climateOn = vehicle.labelFor("climate.power", readings["climate.power"]?.raw) == "on",
            driverTemp = readings["climate.tempDriver"]?.value,
            driverPresent = readings[driver.heatKey]?.raw != null || readings[driver.ventKey]?.raw != null,
        )
    }

    private data class Trigger(
        val enabled: Boolean,
        val climateOn: Boolean,
        val driverTemp: Double?,
        val driverPresent: Boolean,
    )

    private fun snapshot(readings: Map<String, Reading>): SeatClimateSync.Snapshot {
        fun label(key: String) = vehicle.labelFor(key, readings[key]?.raw)
        val driver = SeatMemory.seatForWho("Driver")!!
        return SeatClimateSync.Snapshot(
            enabled = prefs.seatClimateSync,
            climateOn = label("climate.power") == "on",
            driverTemp = readings["climate.tempDriver"]?.value,
            driverPresent = readings[driver.heatKey]?.raw != null || readings[driver.ventKey]?.raw != null,
            driverHeat = label(driver.heatKey),
            driverVent = label(driver.ventKey),
        )
    }
}
