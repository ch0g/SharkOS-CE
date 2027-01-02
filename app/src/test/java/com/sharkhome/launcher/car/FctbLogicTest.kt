package com.sharkhome.launcher.car

import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class FctbLogicTest {
    @Test
    fun readMappingMatchesOwnerLog() {
        assertEquals("on", FctbLogic.labelOf(1))
        assertEquals("off", FctbLogic.labelOf(0))
        assertEquals("on", FctbLogic.labelOf(2))
        assertNull(FctbLogic.labelOf(3))
        assertNull(FctbLogic.labelOf(null))
    }

    @Test
    fun writeEncodingIsDiLinkOff1On2() {
        assertEquals(1, FctbLogic.writeValue(wantOn = false))
        assertEquals(2, FctbLogic.writeValue(wantOn = true))
        assertEquals("setFrontTrafficBrakeAlertState", FctbLogic.SETTER)
        assertEquals("getFrontTrafficBrakeAlertState", FctbLogic.GETTER)
    }

    @Test
    fun codesFileUsesVerifiedReadAndDiLinkWrite() {
        val sig = codes().getJSONObject("signals").getJSONObject(FctbLogic.KEY)
        val labels = sig.getJSONObject("labels")
        assertEquals(listOf(0), ints(labels.getJSONArray("off")))
        assertEquals(listOf(1, 2), ints(labels.getJSONArray("on")))

        val read = sig.getJSONArray("read")
        assertEquals("dipilot.BYDAutoDiPilotDevice", read.getJSONObject(0).getString("bydauto"))
        assertEquals(FctbLogic.GETTER, read.getJSONObject(0).getJSONArray("methods").getString(0))
        assertEquals("assist", read.getJSONObject(1).getString("caradapter"))
        assertEquals(FctbLogic.GETTER, read.getJSONObject(1).getJSONArray("methods").getString(0))

        val writes = sig.getJSONObject("writeLabels")
        val on = writes.getJSONArray("on")
        val off = writes.getJSONArray("off")
        assertEquals(FctbLogic.WRITE_ON, on.getJSONObject(0).getJSONArray("args").getInt(0))
        assertEquals(FctbLogic.WRITE_OFF, off.getJSONObject(0).getJSONArray("args").getInt(0))
        assertEquals("dipilot.BYDAutoDiPilotDevice", on.getJSONObject(0).getString("bydauto"))
        assertEquals(FctbLogic.SETTER, on.getJSONObject(0).getJSONArray("methods").getString(0))
        assertEquals("assist", on.getJSONObject(1).getString("caradapter"))
        assertEquals(FctbLogic.SETTER, on.getJSONObject(1).getJSONArray("methods").getString(0))
        assertEquals(7000, sig.getInt("confirmMs"))
        assertTrue(sig.getString("_note").contains("1 = on, 0 = off"))
        assertTrue(sig.getString("_note").contains("2 = on, 1 = off"))

        val parsed = CarCodes.parse(codesFile().readText(), "test").signals.getValue(FctbLogic.KEY)
        assertEquals("on", parsed.labelOf(1.0))
        assertEquals("off", parsed.labelOf(0.0))
        assertEquals("on", parsed.labelOf(2.0))
        assertEquals(2, (parsed.writeLabels.getValue("on").first().args.first() as Number).toInt())
        assertEquals(1, (parsed.writeLabels.getValue("off").first().args.first() as Number).toInt())
    }

    @Test
    fun startupMemoryAlwaysWritesFctbOnBootWakeStart() {
        assertTrue(FctbLogic.KEY in StartupMemoryLogic.BYD_RESET_ADAS)
        for (reason in listOf("boot", "wake", "start")) {
            assertTrue(StartupMemoryLogic.alwaysWrite(reason, FctbLogic.KEY), reason)
        }
        assertEquals(false, StartupMemoryLogic.alwaysWrite("manual", FctbLogic.KEY))
    }

    private fun codes(): JSONObject = JSONObject(codesFile().readText())

    private fun codesFile(): File {
        val candidates = listOf(
            File("src/main/assets/shark6_codes.json"),
            File("app/src/main/assets/shark6_codes.json"),
        )
        return candidates.first { it.isFile }
    }

    private fun ints(arr: org.json.JSONArray): List<Int> = (0 until arr.length()).map { arr.getInt(it) }
}
