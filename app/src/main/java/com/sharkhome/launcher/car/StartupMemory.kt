package com.sharkhome.launcher.car

import com.sharkhome.launcher.settings.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Advanced Settings Startup Memory: remembers BYD convenience settings the car resets on every start
 * (lane assist, speed-limit warning, driver monitoring, …) and puts them back after start-up.
 *
 * Nothing is changed unless the user ticks Remember on it. There is no blocklist (owner's decision, GitHub #7,
 * 20 Nov 2026): the user decides what is restored.
 */
class StartupMemory(
    private val scope: CoroutineScope,
    private val vehicle: VehicleRepository,
    private val prefs: Prefs,
) {
    data class Item(val key: String, val title: String, val options: List<String>, val note: String? = null)

    data class Result(val key: String, val ok: Boolean, val message: String, val at: Long)

    private val _results = MutableStateFlow<Map<String, Result>>(emptyMap())
    val results: StateFlow<Map<String, Result>> = _results

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running

    private val _lastRun = MutableStateFlow<String?>(null)
    val lastRun: StateFlow<String?> = _lastRun

    private val lock = Mutex()
    /** One manual change at a time, so two quick taps can't interleave their writes. */
    private val setLock = Mutex()

    fun remembered(): Map<String, String> = prefs.advancedMemory

    fun isRemembered(key: String) = prefs.advancedMemory.containsKey(key)

    /** Notes the car's current value of [key] as its "before SharkOS-CE" value, the first time only. */
    private fun noteOriginal(key: String) {
        if (key in prefs.bydOriginals) return
        val rawLabel = if (SeatMemory.isSeatKey(key)) currentSeatLabel(key) else vehicle.labelFor(key, vehicle.readings.value[key]?.raw) ?: return
        val label = if (key == DmsLogic.KEY && rawLabel == "partial") "on" else rawLabel
        prefs.bydOriginals = prefs.bydOriginals + (key to label)
    }

    /**
     * Tick/untick "Remember". Ticking stores the car's current setting; false (and nothing stored) when the car isn't
     * reporting it, because a guess would be written to the car at the next start.
     */
    fun setRemember(key: String, on: Boolean): Boolean {
        val now = vehicle.labelFor(key, vehicle.readings.value[key]?.raw)
        if (on && now == null) return false
        if (on) noteOriginal(key)
        val m = prefs.advancedMemory.toMutableMap()
        if (!on) {
            m.remove(key)
        } else if (SeatMemory.isSeatKey(key)) {
            m[key] = currentSeatLabel(key)
        } else {
            // Partial DMS (some sub-switches still on) is remembered as on, so a later restore does not store "partial".
            m[key] = if (key == DmsLogic.KEY && now == "partial") "on" else now!!
        }
        prefs.advancedMemory = m
        return true
    }

    fun isSeatRemembered(who: String) = SeatMemory.seatForWho(who)?.memoryKey?.let { isRemembered(it) } == true

    fun setSeatRemember(who: String, on: Boolean) {
        val key = SeatMemory.seatForWho(who)?.memoryKey ?: return
        setRemember(key, on)
    }

    /**
     * When Remember is on for this seat, the new exclusive heat/vent state becomes the value
     * restored at start-up. Unticked seats are left alone.
     */
    fun rememberSeatLevels(who: String, heat: String, vent: String) {
        val next = SeatMemory.updateIfRemembered(prefs.advancedMemory, who, heat, vent)
        if (next != prefs.advancedMemory) {
            SeatMemory.seatForWho(who)?.memoryKey?.let { noteOriginal(it) }
            prefs.advancedMemory = next
        }
    }

    private fun currentSeatLabel(key: String): String {
        val seat = SeatMemory.seatForKey(key) ?: return "off"
        val heat = vehicle.labelFor(seat.heatKey, vehicle.readings.value[seat.heatKey]?.raw)
        val vent = vehicle.labelFor(seat.ventKey, vehicle.readings.value[seat.ventKey]?.raw)
        return SeatMemory.encode(heat, vent)
    }

    /**
     * Traffic Sign Recognition panel rule: the three speed-limit options are always remembered (stored with whatever the car
     * shows now; one it isn't reporting is left out until it does); the master switch is remembered only if its own Remember tick is set.
     */
    fun ensureTrafficSignMemory() {
        val m = prefs.advancedMemory.toMutableMap()
        var changed = false
        for (key in TRAFFIC_SIGN_KEYS.drop(1)) if (key !in m) {
            val now = vehicle.labelFor(key, vehicle.readings.value[key]?.raw) ?: continue
            noteOriginal(key)
            m[key] = now
            changed = true
        }
        if (changed) prefs.advancedMemory = m
    }

    /** Remember [label] for [key] as the value restored at start-up. */
    fun rememberAs(key: String, label: String) { noteOriginal(key); prefs.advancedMemory = prefs.advancedMemory + (key to label) }

    /** Sets a value now; if it's remembered, the new choice becomes the one restored at start-up. */
    suspend fun set(key: String, label: String): WriteResult {
        noteOriginal(key)
        val res = setLock.withLock {
            if (SeatMemory.isSeatKey(key)) writeSeat(key, label) else vehicle.writeLabel(key, label)
        }
        _results.value = _results.value + (key to Result(key, res.confirmed, res.message, System.currentTimeMillis()))
        if (res.sent && isRemembered(key)) prefs.advancedMemory = prefs.advancedMemory + (key to label)
        return res
    }

    /** Restores every remembered setting. Waits for the car service, retries, and checks the car's reply. */
    fun restoreAll(reason: String) {
        // Remembered settings belong to the Controls tab. They stay saved while it's off, but nothing is written to the car.
        if (!prefs.tabOn(com.sharkhome.launcher.settings.AppTab.CONTROLS)) return
        scope.launch(Dispatchers.IO) {
            lock.withLock {
              try {
                // Older versions could remember the Android equaliser or ESC here. Equaliser never reached the car's
                // speakers, and ESC was moved to Quick Controls (not restored automatically at startup).
                val cleaned = prefs.advancedMemory - SOUND_EQ - "chassis.stability"
                if (cleaned.size != prefs.advancedMemory.size) {
                    android.util.Log.e("SharkCar", "startup memory: removed retired entries ${(prefs.advancedMemory.keys - cleaned.keys)}")
                    prefs.advancedMemory = cleaned
                }
                val wanted = cleaned
                if (wanted.isEmpty()) return@withLock
                _running.value = true
                // The car service can take a while after a cold start.
                var waited = 0
                while (vehicle.carAdapter.connected().isEmpty() && waited < 90_000) {
                    delay(2000)
                    waited += 2000
                }
                delay(3000) // let the car finish applying its own defaults first
                vehicle.pollOnce()
                // The app restarting by itself in the middle of a drive is not a start-up: leave the driver's settings alone.
                val gear = vehicle.labelFor("vehicle.gear", vehicle.readings.value["vehicle.gear"]?.raw)
                if (reason == "start" && gear != null && gear != "P") {
                    android.util.Log.e("SharkCar", "startup memory: app restarted in $gear, nothing restored")
                    return@withLock
                }
                for (key in wanted.keys) {
                    // Read again: the driver may have changed or unticked it while the ones before it were being restored.
                    val label = prefs.advancedMemory[key] ?: continue
                    val stillWanted = { prefs.advancedMemory[key] == label }
                    val result = if (SeatMemory.isSeatKey(key)) restoreSeat(key, label, stillWanted)
                    else restoreOne(key, label, stillWanted)
                    _results.value = _results.value + (key to result)
                }
                _lastRun.value = "Last restore: $reason, ${SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date()).lowercase(Locale.getDefault())}"
              } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
              } catch (t: Throwable) {
                android.util.Log.e("SharkCar", "restore failed", t)
              } finally {
                _running.value = false
              }
            }
        }
    }

    /**
     * GitHub #12: Android gives an app no way to act when it's uninstalled, so this is the "before you uninstall" button.
     * Clears every Remember tick (nothing is restored at start-up any more) and puts each setting SharkOS-CE has
     * remembered or changed back: BYD's own start-up default for the driver aids, otherwise the value the car had
     * before SharkOS-CE first touched it. Settings with neither are left as they are.
     */
    fun restoreBydDefaults(onDone: (ok: Int, failed: List<String>) -> Unit) {
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                _running.value = true
                try {
                    val originals = prefs.bydOriginals
                    val keys = (prefs.advancedMemory.keys + originals.keys + BYD_DEFAULTS.keys).filter { k -> ALL_ITEMS.any { it.key == k } }.toSet()
                    prefs.advancedMemory = emptyMap()
                    vehicle.pollOnce()
                    var ok = 0
                    val failed = mutableListOf<String>()
                    val failedKeys = mutableSetOf<String>()
                    for (key in keys) {
                        val want = BYD_DEFAULTS[key] ?: originals[key] ?: continue
                        val title = ALL_ITEMS.first { it.key == key }.title
                        if (SeatMemory.isSeatKey(key)) {
                            val seat = SeatMemory.seatForKey(key) ?: continue
                            val heatRead = vehicle.readings.value[seat.heatKey]?.raw
                            val ventRead = vehicle.readings.value[seat.ventKey]?.raw
                            // A seat this car doesn't have (never read) is skipped rather than reported as failed.
                            if (heatRead == null && ventRead == null && key !in originals) continue
                            val r = restoreSeat(key, want)
                            _results.value = _results.value + (key to r)
                            if (r.ok) ok++ else failed += title
                            continue
                        }
                        // A setting this car doesn't have (never read) is skipped rather than reported as failed.
                        if (vehicle.readings.value[key]?.raw == null && key !in originals) continue
                        val r = restoreOne(key, want)
                        _results.value = _results.value + (key to r)
                        if (r.ok) ok++ else { failed += title; failedKeys += key }
                    }
                    android.util.Log.e("SharkCar", "restore BYD defaults: ok=$ok failed=$failed")
                    // Kept for the ones that didn't go back, so a second try still knows their values.
                    prefs.bydOriginals = originals.filterKeys { it in failedKeys }
                    kotlinx.coroutines.withContext(Dispatchers.Main) { onDone(ok, failed) }
                } finally {
                    _running.value = false
                }
            }
        }
    }

    private suspend fun restoreOne(key: String, label: String, stillWanted: () -> Boolean = { true }): Result {
        val now = System.currentTimeMillis()
        repeat(5) { attempt ->
            if (!stillWanted()) return Result(key, true, "Changed by you during start-up", now)
            val current = vehicle.readings.value[key]
            if (current?.raw != null && vehicle.labelFor(key, current.raw) == label) {
                return Result(key, true, if (attempt == 0) "Already $label" else "Restored to $label", now)
            }
            val res = vehicle.writeLabel(key, label)
            if (res.confirmed) return Result(key, true, "Restored to $label", now)
            delay(3000)
            vehicle.pollOnce()
        }
        val err = vehicle.readings.value[key]?.error
        return Result(key, false, err ?: "The car didn't accept $label", now)
    }

    private fun seatHeat(seat: SeatMemory.Seat) =
        vehicle.labelFor(seat.heatKey, vehicle.readings.value[seat.heatKey]?.raw)

    private fun seatVent(seat: SeatMemory.Seat) =
        vehicle.labelFor(seat.ventKey, vehicle.readings.value[seat.ventKey]?.raw)

    /** Writes the exclusive heat/vent pair for one seat, turning the opposite function off first. */
    private suspend fun writeSeat(key: String, label: String): WriteResult {
        val seat = SeatMemory.seatForKey(key) ?: return WriteResult(key, false, false, "Unknown seat $key")
        var sent = false
        var last = WriteResult(key, false, false, "The car didn't accept $label")
        for ((signal, want) in SeatMemory.restoreWrites(seat, label)) {
            last = vehicle.writeLabel(signal, want)
            if (last.sent) sent = true
        }
        vehicle.pollOnce()
        val confirmed = seatReports(seat) && SeatMemory.matches(seatHeat(seat), seatVent(seat), label)
        return WriteResult(key, sent, confirmed, if (confirmed) "Confirmed by vehicle" else last.message)
    }

    /** True once the car has reported both heat and vent for this seat. Missing reads must not look like Off. */
    private fun seatReports(seat: SeatMemory.Seat) =
        vehicle.readings.value[seat.heatKey]?.raw != null && vehicle.readings.value[seat.ventKey]?.raw != null

    private suspend fun restoreSeat(key: String, label: String, stillWanted: () -> Boolean = { true }): Result {
        val now = System.currentTimeMillis()
        val seat = SeatMemory.seatForKey(key) ?: return Result(key, false, "Unknown seat $key", now)
        val shown = SeatMemory.display(label)
        repeat(5) { attempt ->
            if (!stillWanted()) return Result(key, true, "Changed by you during start-up", now)
            if (seatReports(seat) && SeatMemory.matches(seatHeat(seat), seatVent(seat), label)) {
                return Result(key, true, if (attempt == 0) "Already $shown" else "Restored to $shown", now)
            }
            writeSeat(key, label)
            if (seatReports(seat) && SeatMemory.matches(seatHeat(seat), seatVent(seat), label)) {
                return Result(key, true, "Restored to $shown", now)
            }
            delay(3000)
            vehicle.pollOnce()
        }
        val err = vehicle.readings.value[seat.heatKey]?.error ?: vehicle.readings.value[seat.ventKey]?.error
        return Result(key, false, err ?: "The car didn't accept $shown", now)
    }

    companion object {
        /** Removed in v0.6.771 (the old Android-equaliser memory); kept only to clean up the stored entry. */
        const val SOUND_EQ = "advanced.soundEq"

        /** Original Advanced Settings items ONLY. */
        val ITEMS = listOf(
            Item("advanced.laneAssist", "Lane Assist", listOf("off", "on")),
            Item("advanced.trafficSign", "Traffic Sign Recognition", listOf("off", "on")),
            Item("advanced.speedLimitWarning", "Intelligent Speed Limit Warning", listOf("off", "on")),
            Item("advanced.speedLimitControl", "Intelligent Speed Limit Control", listOf("off", "on")),
            Item("advanced.speedLimitTone", "Speed Limit Change Prompt Tone", listOf("off", "on")),
            Item("advanced.driverMonitoring", "Driver Monitoring", listOf("off", "on")),
            Item("advanced.childPresence", "Child Presence Detection", listOf("off", "on"), "Leave this on if children ever travel in the car."),
            Item("advanced.dashMap", "Full-screen Dash Map", listOf("Simple", "Full screen")),
        )

        /** Items shown together in one Traffic Sign Recognition panel (master switch first). */
        val TRAFFIC_SIGN_KEYS = listOf("advanced.trafficSign", "advanced.speedLimitWarning", "advanced.speedLimitControl", "advanced.speedLimitTone")

        /** Items moved to the dedicated Quick Settings screen & tab. */
        val QUICK_ITEMS = listOf(
            Item("drive.regenLevel", "Regenerative Braking", listOf("Standard", "High")),
            Item("chassis.brakeFeel", "Brake Pedal Feel", listOf("Comfort", "Sport")),
            Item("chassis.steerFeel", "Steering Assist Feel", listOf("Comfort", "Sport")),
            Item("body.cargoLight", "Cargo Bed Light", listOf("off", "on")),
            Item("advanced.hud", "Head-Up Display (HUD)", listOf("off", "on")),
            Item("advanced.hudSnow", "HUD Snow Mode", listOf("off", "on"), "High-contrast projection for snow or glare."),
            Item("advanced.blindSpot", "Blind Spot Detection", listOf("off", "on")),
            Item("advanced.wirelessCharge", "Wireless Phone Charger", listOf("off", "on")),
            Item("advanced.mirrorFold", "Auto-Fold Mirrors", listOf("off", "on")),
            Item("energy.socSave", "HEV SOC Hold (AI-Save)", listOf("off", "on")),
        )

        /** Front-seat heat and ventilation. Off unless the user ticks Remember. */
        val SEAT_ITEMS = SeatMemory.SEATS.map { seat ->
            Item(seat.memoryKey, seat.title, SeatMemory.OPTIONS, "Heat and vent can't run together.")
        }

        val ALL_ITEMS = ITEMS + QUICK_ITEMS + SEAT_ITEMS

        /** BYD's own value after every start for the driver aids it resets (the reason Startup memory exists). */
        val BYD_DEFAULTS = mapOf(
            "advanced.laneAssist" to "on",
            "advanced.trafficSign" to "on",
            "advanced.speedLimitWarning" to "on",
            "advanced.driverMonitoring" to "on",
            "advanced.childPresence" to "on",
            SeatMemory.DRIVER to "off",
            SeatMemory.PASSENGER to "off",
        )
    }
}
