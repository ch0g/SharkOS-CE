package com.sharkhome.launcher.car

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LaneLogicTest {
    @Test
    fun writeOrderIsLaneTypeThenElka() {
        assertEquals(listOf(LaneLogic.Step.LANE_TYPE, LaneLogic.Step.ELKA), LaneLogic.writeOrder())
    }

    @Test
    fun typeWritesStayAtVerifiedCanCodes() {
        assertEquals(1, LaneLogic.typeWriteValue(false))
        assertEquals(4, LaneLogic.typeWriteValue(true))
        assertEquals(listOf(1, 0), LaneLogic.typeFallbackWrites(false))
        assertEquals(listOf(4, 5, 2), LaneLogic.typeFallbackWrites(true))
    }

    @Test
    fun elkaWritesUseDiPilotOffOnCodes() {
        assertEquals(1, LaneLogic.elkaWriteValue(false))
        assertEquals(2, LaneLogic.elkaWriteValue(true))
        assertEquals("setEmergencyLaneAssistanceState", LaneLogic.ELKA_SETTER)
        assertEquals("getEmergencyLaneAssistance32FState", LaneLogic.ELKA_GETTER_32F)
    }

    @Test
    fun typeReadMatchesOwnerLog() {
        assertTrue(LaneLogic.typeMatches(0, wantOn = false))
        assertTrue(LaneLogic.typeMatches(3, wantOn = true))
        assertFalse(LaneLogic.typeMatches(3, wantOn = false))
        assertFalse(LaneLogic.typeMatches(0, wantOn = true))
        assertEquals(false, LaneLogic.typeIsOn(0))
        assertEquals(true, LaneLogic.typeIsOn(3))
    }

    @Test
    fun elka32FReadMatchesOwnerLog() {
        assertEquals(true, LaneLogic.elkaIsOn(1))
        assertEquals(false, LaneLogic.elkaIsOn(0))
        assertEquals(true, LaneLogic.elkaIsOn(2))
        assertTrue(LaneLogic.elkaMatches(0, wantOn = false))
        assertTrue(LaneLogic.elkaMatches(1, wantOn = true))
        assertFalse(LaneLogic.elkaMatches(1, wantOn = false))
        assertFalse(LaneLogic.elkaMatches(0, wantOn = true))
    }
}
