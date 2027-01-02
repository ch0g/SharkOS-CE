package com.sharkhome.launcher.car

import android.util.Log
import kotlinx.coroutines.delay

/**
 * Lane-assist tile: keep setLaneAssistType 1 (off) / 4 (on), then switch ELKA with
 * setEmergencyLaneAssistanceState so the 32F state follows BYD's drop-down button.
 */
class LaneController(
    private val carAdapter: CarAdapterBackend,
    private val bydAuto: BydAutoBackend,
    private val log: (String) -> Unit,
) {
    fun pathNote(): String =
        "lane path: setLaneAssistType 1/4 then ${LaneLogic.ELKA_SETTER} ${LaneLogic.ELKA_WRITE_OFF}/${LaneLogic.ELKA_WRITE_ON}"

    suspend fun write(wantOn: Boolean): WriteResult {
        log("write lane ${if (wantOn) "on" else "off"} order=${LaneLogic.writeOrder().joinToString(">") { it.name.lowercase() }}")
        log(pathNote())
        val type = writeLaneType(wantOn)
        val elka = writeElka(wantOn)
        delay(200)
        val typeBack = readType()
        val elkaBack = readElka32F()
        val typeOk = LaneLogic.typeMatches(typeBack.raw, wantOn)
        log("write lane done type=${typeBack.raw} via ${typeBack.source} elka32F=${elkaBack.raw} via ${elkaBack.source} want=${if (wantOn) "on" else "off"} typeConfirmed=$typeOk elkaSent=${elka.sent}")
        val msg = when {
            typeOk && elka.confirmed -> "Confirmed by vehicle"
            typeOk && !elka.sent -> "Lane type confirmed; no ELKA setter on this head unit"
            typeOk -> "Lane type confirmed; ELKA 32F read back ${elkaBack.raw ?: "—"}"
            type.sent -> "Sent — the car hasn't reported the new lane-assist value yet"
            else -> type.error ?: "This head unit has no write method for lane assist"
        }
        return WriteResult(LaneLogic.KEY, type.sent || elka.sent, typeOk, msg)
    }

    private data class Step(val sent: Boolean, val confirmed: Boolean, val error: String?)
    private data class Read(val raw: Int?, val source: String?)

    private suspend fun writeLaneType(wantOn: Boolean): Step {
        var sent = false
        var err: String? = null
        for (value in LaneLogic.typeFallbackWrites(wantOn)) {
            for ((label, target) in dipilotAndAssist()) {
                if (Reflect.method(target, LaneLogic.TYPE_SETTER, 1) == null) continue
                try {
                    val ret = Reflect.invoke(target, LaneLogic.TYPE_SETTER, listOf(value))
                    sent = true
                    delay(180)
                    val back = readType()
                    val confirmed = LaneLogic.typeMatches(back.raw, wantOn)
                    log("write lane: $label.${LaneLogic.TYPE_SETTER}($value) -> $ret, read back ${back.raw} via ${back.source} confirmed=$confirmed")
                    if (confirmed) return Step(true, true, null)
                } catch (t: Throwable) {
                    err = "$label.${LaneLogic.TYPE_SETTER}: ${t.message ?: t.javaClass.simpleName}"
                    log("write lane: $label.${LaneLogic.TYPE_SETTER}($value) failed $err")
                }
            }
        }
        if (!sent) log("write lane: no ${LaneLogic.TYPE_SETTER} on this head unit")
        return Step(sent, false, err)
    }

    private suspend fun writeElka(wantOn: Boolean): Step {
        val value = LaneLogic.elkaWriteValue(wantOn)
        var sent = false
        var err: String? = null
        var found = false
        for ((label, target) in dipilotAndAssist()) {
            if (Reflect.method(target, LaneLogic.ELKA_SETTER, 1) == null) continue
            found = true
            try {
                val ret = Reflect.invoke(target, LaneLogic.ELKA_SETTER, listOf(value))
                sent = true
                delay(180)
                val back = readElka32F()
                val confirmed = LaneLogic.elkaMatches(back.raw, wantOn)
                log("write lane elka: $label.${LaneLogic.ELKA_SETTER}($value) -> $ret, read back 32F ${back.raw} via ${back.source} confirmed=$confirmed")
                if (confirmed) return Step(true, true, null)
            } catch (t: Throwable) {
                err = "$label.${LaneLogic.ELKA_SETTER}: ${t.message ?: t.javaClass.simpleName}"
                log("write lane elka: $label.${LaneLogic.ELKA_SETTER}($value) failed $err")
            }
        }
        if (!found) {
            log("write lane elka: no ${LaneLogic.ELKA_SETTER} on DiPilot or caradapter.assist; lane type write only")
        } else if (!sent) {
            log("write lane elka: setter present but every call failed")
        }
        val back = readElka32F()
        log("read lane elka 32F: ${back.raw ?: "—"} via ${back.source ?: "none"}")
        return Step(sent, LaneLogic.elkaMatches(back.raw, wantOn), err)
    }

    private fun readType(): Read {
        for ((label, target) in dipilotAndAssist()) {
            val raw = invokeInt(target, LaneLogic.TYPE_GETTER) ?: continue
            return Read(raw, "$label.${LaneLogic.TYPE_GETTER}")
        }
        return Read(null, null)
    }

    private fun readElka32F(): Read {
        val dipilot = bydAuto.target("dipilot.BYDAutoDiPilotDevice")
        if (dipilot != null) {
            invokeInt(dipilot, LaneLogic.ELKA_GETTER_32F)?.let {
                return Read(it, "bydauto.dipilot.BYDAutoDiPilotDevice.${LaneLogic.ELKA_GETTER_32F}")
            }
            invokeInt(dipilot, LaneLogic.ELKA_GETTER_2F0)?.let {
                return Read(it, "bydauto.dipilot.BYDAutoDiPilotDevice.${LaneLogic.ELKA_GETTER_2F0}")
            }
        }
        carAdapter.target("assist")?.let { assist ->
            invokeInt(assist, LaneLogic.ELKA_GETTER_32F)?.let {
                return Read(it, "caradapter.assist.${LaneLogic.ELKA_GETTER_32F}")
            }
        }
        return Read(null, null)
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
