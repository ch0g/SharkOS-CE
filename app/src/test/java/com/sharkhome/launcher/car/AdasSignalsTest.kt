package com.sharkhome.launcher.car

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AdasSignalsTest {
    @Test
    fun tableIncludesFctaAndFctbGetters() {
        val names = AdasSignals.ALL.flatMap { it.methods }.toSet()
        assertTrue("getFrontTrafficCrossAlertState" in names)
        assertTrue("getFrontTrafficBrakeAlertState" in names)
        assertTrue(AdasSignals.ALL.any { it.name == "adas.fcta" })
        assertTrue(AdasSignals.ALL.any { it.name == "adas.fctb" })
        assertTrue(AdasSignals.ALL.filter { it.name == "adas.fctb" }.all { it.verified })
        assertTrue(AdasSignals.ALL.filter { it.name == "adas.fctb" }.all { "1=on, 0=off" in it.note })
        assertTrue(AdasSignals.ALL.any { it.name == "adas.rcta" })
        assertTrue(AdasSignals.ALL.any { it.name == "adas.rctb" })
        assertTrue(AdasSignals.ALL.any { it.name == "adas.aeb" })
        assertTrue(AdasSignals.ALL.any { it.name == "adas.fcw" })
        assertTrue(AdasSignals.ALL.any { it.name == "adas.bsd" })
        assertTrue(AdasSignals.ALL.any { it.name == "adas.dow" })
        assertTrue(AdasSignals.ALL.any { it.name == "adas.rcw" })
    }

    @Test
    fun watchAllAcceptsZeroArgIntAndBooleanOnly() {
        assertTrue(AdasWatchAll.isPollable(Sample::class.java.getMethod("getFrontTrafficBrakeAlertState")))
        assertTrue(AdasWatchAll.isPollable(Sample::class.java.getMethod("isOpenDoorWarning")))
        assertFalse(AdasWatchAll.isPollable(Sample::class.java.getMethod("getFeatureList")))
        assertFalse(AdasWatchAll.isPollable(Sample::class.java.getMethod("getName")))
        assertFalse(AdasWatchAll.isPollable(Sample::class.java.getMethod("setFrontTrafficBrakeAlertState", Int::class.javaPrimitiveType)))
        assertFalse(AdasWatchAll.isPollable(Sample::class.java.getMethod("getBlindFault")))
    }

    class Sample {
        fun getFrontTrafficBrakeAlertState(): Int = 1
        fun isOpenDoorWarning(): Boolean = true
        fun getFeatureList(): IntArray = intArrayOf()
        fun getName(): String = "x"
        fun setFrontTrafficBrakeAlertState(v: Int) {}
        fun getBlindFault(): Byte = 0
    }
}
