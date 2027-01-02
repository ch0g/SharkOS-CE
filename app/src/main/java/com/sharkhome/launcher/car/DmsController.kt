package com.sharkhome.launcher.car

import android.util.Log
import com.sharkhome.launcher.settings.Prefs
import kotlinx.coroutines.delay

/**
 * Driver-monitoring tile: write and read IDmsSettingsService MASTER only, matching BYD's
 * drop-down button. Fatigue, attention and driver-status warning are left alone, except a
 * one-time repair that puts fatigue and attention back to 1 if v0.7.13 left them at 0.
 *
 * If the settings service cannot bind, fall back to DiPilot / caradapter setDmsSwitchStatus
 * and log that path. DiPilot getDmsSwitchStatus does not track the real setting on this car.
 */
class DmsController(
    private val carAdapter: CarAdapterBackend,
    private val bydAuto: BydAutoBackend,
    private val settings: DmsSettingsClient,
    private val prefs: Prefs,
    private val log: (String) -> Unit,
) {
    data class Sample(val sw: DmsLogic.Switch, val raw: Int?, val on: Boolean?, val source: String?)

    @Volatile private var lastPath: String? = null

    fun pathNote(): String {
        ensureSettings()
        return if (settings.connected) {
            "dms path: settings.IDmsSettingsService MASTER"
        } else {
            "dms path: fallback DiPilot (settings service unbound: ${settings.lastError ?: "not bound"})"
        }
    }

    fun samples(): List<Sample> {
        ensureSettings()
        if (settings.connected) {
            settings.query()
            try { Thread.sleep(80) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }
        return DmsLogic.Switch.entries.map { readSwitch(it) }
    }

    fun combined(): DmsLogic.Combined = DmsLogic.combinedFromMaster(readMaster().on)

    fun reading(): Reading {
        val sample = readMaster()
        val state = DmsLogic.combinedFromMaster(sample.on)
        val raw = DmsLogic.rawFor(state)
        val src = sample.source?.let { "master=$it:${sample.raw}" }
        notePath()
        return if (raw != null) Reading(DmsLogic.KEY, raw, raw, src ?: "dms", null)
        else Reading(DmsLogic.KEY, null, null, null, "No DMS master switch answered")
    }

    fun readSwitch(sw: DmsLogic.Switch): Sample {
        if (sw != DmsLogic.Switch.DRIVER_STATUS) {
            settingsSample(sw)?.let { return it }
        }
        if (sw != DmsLogic.Switch.MASTER) return Sample(sw, null, null, null)
        for ((label, target) in dipilotAndAssist()) {
            for (m in DmsLogic.getters(sw)) {
                val raw = invokeInt(target, m) ?: continue
                val on = DmsLogic.isOn(raw, DmsLogic.Encoding.DIPILOT)
                return Sample(sw, raw, on, "$label.$m")
            }
        }
        return Sample(sw, null, null, null)
    }

    suspend fun write(wantOn: Boolean): WriteResult {
        log("write dms ${if (wantOn) "on" else "off"} order=master")
        settings.connect()
        notePath()
        val step = if (settings.connected) writeMasterSettings(wantOn) else writeMasterFallback(wantOn)
        if (wantOn) repairSubSwitchesIfNeeded()
        delay(200)
        val sample = readMaster()
        val confirmed = sample.on == wantOn
        log("write dms done master=${sample.raw} via ${sample.source} want=${if (wantOn) "on" else "off"} confirmed=$confirmed")
        val msg = when {
            confirmed -> "Confirmed by vehicle"
            step.sent -> "Sent — the car hasn't reported the driver-monitor master switch yet"
            else -> step.error ?: "This head unit has no write method for driver monitoring"
        }
        return WriteResult(DmsLogic.KEY, step.sent, confirmed, msg)
    }

    private data class Step(val sent: Boolean, val confirmed: Boolean, val error: String?)

    private suspend fun writeMasterSettings(wantOn: Boolean): Step {
        val value = DmsLogic.writeValue(wantOn, DmsLogic.Encoding.SETTINGS)
        val ok = settings.setMaster(wantOn)
        log("write dms master: settings.IDmsSettingsService($value) -> $ok")
        if (!ok) return Step(false, false, settings.lastError ?: "IDmsSettingsService master write failed")
        settings.query()
        delay(250)
        val back = readMaster()
        val confirmed = back.on == wantOn
        log("read dms master: ${back.raw} via ${back.source} confirmed=$confirmed")
        return Step(true, confirmed, null)
    }

    private suspend fun writeMasterFallback(wantOn: Boolean): Step {
        log("write dms: settings service unbound (${settings.lastError ?: "not bound"}); falling back to DiPilot setDmsSwitchStatus")
        val value = DmsLogic.writeValue(wantOn, DmsLogic.Encoding.DIPILOT)
        var sent = false
        var err: String? = null
        for ((label, target) in dipilotAndAssist()) {
            for (m in DmsLogic.setters(DmsLogic.Switch.MASTER)) {
                if (Reflect.method(target, m, 1) == null) continue
                try {
                    val ret = Reflect.invoke(target, m, listOf(value))
                    sent = true
                    delay(180)
                    val back = readMaster()
                    val confirmed = back.on == wantOn
                    log("write dms master: $label.$m($value) -> $ret, read back ${back.raw} via ${back.source} confirmed=$confirmed")
                    if (confirmed) return Step(true, true, null)
                } catch (t: Throwable) {
                    err = "$label.$m: ${t.message ?: t.javaClass.simpleName}"
                    log("write dms master: $label.$m($value) failed $err")
                }
            }
        }
        if (!sent) log("write dms master: no setter on this head unit")
        return Step(sent, false, err)
    }

    /**
     * First SharkOS DMS ON: if v0.7.13 left fatigue or attention at 0, put them back to 1.
     * BYD's own button never writes those sub-switches.
     */
    private suspend fun repairSubSwitchesIfNeeded() {
        if (prefs.dmsSubSwitchRepairDone) return
        if (!settings.connected) {
            log("dms repair: skipped (settings service unbound); will retry on the next DMS ON")
            return
        }
        settings.query()
        delay(250)
        var fatigue = settings.snapshot()[DmsLogic.Switch.FATIGUE]
        var attention = settings.snapshot()[DmsLogic.Switch.ATTENTION]
        if (fatigue == null || attention == null) {
            settings.query()
            delay(250)
            fatigue = settings.snapshot()[DmsLogic.Switch.FATIGUE]
            attention = settings.snapshot()[DmsLogic.Switch.ATTENTION]
        }
        if (fatigue == null || attention == null) {
            if (fatigue == 0) {
                val ok = settings.setFatigue(true)
                log("dms repair: fatigue was 0 after v0.7.13, wrote IDmsSettingsService fatigue(1) -> $ok")
            }
            if (attention == 0) {
                val ok = settings.setAttention(true)
                log("dms repair: attention was 0 after v0.7.13, wrote IDmsSettingsService attention(1) -> $ok")
            }
            log("dms repair: fatigue=$fatigue attention=$attention incomplete read; will retry on the next DMS ON")
            return
        }
        if (DmsLogic.needsSubSwitchRepair(fatigue, attention)) {
            if (fatigue == 0) {
                val ok = settings.setFatigue(true)
                log("dms repair: fatigue was 0 after v0.7.13, wrote IDmsSettingsService fatigue(1) -> $ok")
            }
            if (attention == 0) {
                val ok = settings.setAttention(true)
                log("dms repair: attention was 0 after v0.7.13, wrote IDmsSettingsService attention(1) -> $ok")
            }
            settings.query()
            delay(250)
            val afterF = settings.snapshot()[DmsLogic.Switch.FATIGUE]
            val afterA = settings.snapshot()[DmsLogic.Switch.ATTENTION]
            log("dms repair: read back fatigue=$afterF attention=$afterA")
            if (afterF == 1 && afterA == 1) prefs.dmsSubSwitchRepairDone = true
            else log("dms repair: not marked done; will retry on the next DMS ON")
        } else {
            log("dms repair: fatigue=$fatigue attention=$attention already on; nothing to restore")
            prefs.dmsSubSwitchRepairDone = true
        }
    }

    private fun readMaster(): Sample {
        ensureSettings()
        if (settings.connected) {
            settings.query()
            try { Thread.sleep(80) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
            settingsSample(DmsLogic.Switch.MASTER)?.let { return it }
            return Sample(DmsLogic.Switch.MASTER, null, null, "settings.IDmsSettingsService.MASTER")
        }
        return readSwitch(DmsLogic.Switch.MASTER)
    }

    private fun settingsSample(sw: DmsLogic.Switch): Sample? {
        if (!settings.connected) return null
        val raw = settings.snapshot()[sw] ?: return null
        val on = DmsLogic.isOn(raw, DmsLogic.Encoding.SETTINGS)
        return Sample(sw, raw, on, "settings.IDmsSettingsService.$sw")
    }

    private fun ensureSettings() {
        if (!settings.connected) settings.connect(800)
    }

    private fun notePath() {
        val path = pathNote()
        if (path != lastPath) {
            lastPath = path
            log(path)
        }
    }

    private fun dipilotAndAssist(): List<Pair<String, Any>> = listOfNotNull(
        bydAuto.target("dipilot.BYDAutoDiPilotDevice")?.let { "bydauto.dipilot.BYDAutoDiPilotDevice" to it },
        carAdapter.target("assist")?.let { "caradapter.assist" to it },
    )

    private fun invokeInt(target: Any, method: String): Int? {
        if (Reflect.method(target, method, 0) == null) return null
        return try {
            Reflect.toNumber(Reflect.invoke(target, method, emptyList()))?.toInt()
        } catch (t: Throwable) {
            Log.e(TAG, "read $method failed: $t")
            null
        }
    }

    companion object {
        const val TAG = "SharkAdas"
    }
}
