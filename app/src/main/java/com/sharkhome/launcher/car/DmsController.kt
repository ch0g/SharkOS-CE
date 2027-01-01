package com.sharkhome.launcher.car

import android.util.Log
import kotlinx.coroutines.delay

/**
 * Reads and writes every DMS sub-switch. Prefers IDmsSettingsService (BYD Cabin Perception) when
 * that service binds; otherwise DiPilot then caradapter, per switch. Never stops at the first
 * confirmed write.
 */
class DmsController(
    private val carAdapter: CarAdapterBackend,
    private val bydAuto: BydAutoBackend,
    private val settings: DmsSettingsClient,
    private val log: (String) -> Unit,
) {
    data class Sample(val sw: DmsLogic.Switch, val raw: Int?, val on: Boolean?, val source: String?)

    fun samples(): List<Sample> {
        if (settings.connected) {
            settings.query()
            try { Thread.sleep(80) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }
        return DmsLogic.Switch.entries.map { readSwitch(it) }
    }

    fun combined(): DmsLogic.Combined {
        val map = samples().associate { it.sw to it.on }
        return DmsLogic.combined(map)
    }

    fun reading(): Reading {
        val state = combined()
        val raw = DmsLogic.rawFor(state)
        val src = samples().mapNotNull { s -> s.source?.let { "${s.sw.name.lowercase()}=$it:${s.raw}" } }.joinToString(",")
        return if (raw != null) Reading(DmsLogic.KEY, raw, raw, src.ifEmpty { "dms" }, null)
        else Reading(DmsLogic.KEY, null, null, null, "No DMS switch answered")
    }

    fun readSwitch(sw: DmsLogic.Switch): Sample {
        if (sw != DmsLogic.Switch.DRIVER_STATUS) {
            settingsSample(sw)?.let { return it }
        }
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
        val order = DmsLogic.writeOrder(wantOn)
        log("write dms ${if (wantOn) "on" else "off"} order=${order.joinToString(">") { it.name.lowercase() }}")
        settings.connect()
        var anySent = false
        var allConfirmed = true
        var lastErr: String? = null
        for (sw in order) {
            val result = writeSwitch(sw, wantOn)
            if (result.sent) anySent = true
            if (!result.confirmed) allConfirmed = false
            if (result.error != null) lastErr = result.error
        }
        delay(200)
        val state = combined()
        val want = if (wantOn) DmsLogic.Combined.ON else DmsLogic.Combined.OFF
        val confirmed = state == want
        log("write dms done combined=${DmsLogic.label(state) ?: "unknown"} want=${if (wantOn) "on" else "off"} confirmed=$confirmed")
        val msg = when {
            confirmed -> "Confirmed by vehicle"
            anySent && state == DmsLogic.Combined.PARTIAL -> "Partial — some driver-monitor switches are still on"
            anySent -> "Sent — the car hasn't reported every driver-monitor switch yet"
            else -> lastErr ?: "This head unit has no write method for driver monitoring"
        }
        return WriteResult(DmsLogic.KEY, anySent, confirmed && allConfirmed || confirmed, msg)
    }

    private data class Step(val sent: Boolean, val confirmed: Boolean, val error: String?)

    private suspend fun writeSwitch(sw: DmsLogic.Switch, wantOn: Boolean): Step {
        var sent = false
        var err: String? = null
        if (sw != DmsLogic.Switch.DRIVER_STATUS && settings.connected) {
            val ok = when (sw) {
                DmsLogic.Switch.FATIGUE -> settings.setFatigue(wantOn)
                DmsLogic.Switch.ATTENTION -> settings.setAttention(wantOn)
                DmsLogic.Switch.MASTER -> settings.setMaster(wantOn)
                DmsLogic.Switch.DRIVER_STATUS -> false
            }
            log("write dms ${sw.name.lowercase()}: settings.IDmsSettingsService(${DmsLogic.writeValue(wantOn, DmsLogic.Encoding.SETTINGS)}) -> $ok")
            if (ok) {
                sent = true
                settings.query()
                delay(250)
                val back = readSwitch(sw)
                val confirmed = back.on == wantOn
                log("read dms ${sw.name.lowercase()}: ${back.raw} via ${back.source} confirmed=$confirmed")
                if (confirmed) return Step(true, true, null)
            }
        }
        val value = DmsLogic.writeValue(wantOn, DmsLogic.Encoding.DIPILOT)
        for ((label, target) in dipilotAndAssist()) {
            for (m in DmsLogic.setters(sw)) {
                if (Reflect.method(target, m, 1) == null) continue
                try {
                    val ret = Reflect.invoke(target, m, listOf(value))
                    sent = true
                    delay(180)
                    val back = readSwitch(sw)
                    val confirmed = back.on == wantOn
                    log("write dms ${sw.name.lowercase()}: $label.$m($value) -> $ret, read back ${back.raw} via ${back.source} confirmed=$confirmed")
                    if (confirmed) return Step(true, true, null)
                } catch (t: Throwable) {
                    err = "$label.$m: ${t.message ?: t.javaClass.simpleName}"
                    log("write dms ${sw.name.lowercase()}: $label.$m($value) failed $err")
                }
            }
        }
        if (!sent) log("write dms ${sw.name.lowercase()}: no setter on this head unit")
        return Step(sent, false, err)
    }

    private fun settingsSample(sw: DmsLogic.Switch): Sample? {
        if (!settings.connected) return null
        val raw = settings.snapshot()[sw] ?: return null
        val on = DmsLogic.isOn(raw, DmsLogic.Encoding.SETTINGS)
        return Sample(sw, raw, on, "settings.IDmsSettingsService.$sw")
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
