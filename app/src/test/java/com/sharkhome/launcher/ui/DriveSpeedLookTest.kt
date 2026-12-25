package com.sharkhome.launcher.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Drive-widget speed side: Left is the default; only an explicit Right value flips it. */
class DriveSpeedLookTest {
    @Test
    fun positionFallsBackToLeft() {
        assertEquals(DriveSpeedLook.LEFT, DriveSpeedLook.position(null))
        assertEquals(DriveSpeedLook.LEFT, DriveSpeedLook.position(""))
        assertEquals(DriveSpeedLook.LEFT, DriveSpeedLook.position("nope"))
        assertEquals(DriveSpeedLook.LEFT, DriveSpeedLook.position("left"))
        assertEquals(DriveSpeedLook.LEFT, DriveSpeedLook.position("Left"))
        assertEquals(DriveSpeedLook.RIGHT, DriveSpeedLook.position("right"))
        assertEquals(DriveSpeedLook.RIGHT, DriveSpeedLook.position("Right"))
    }

    @Test
    fun speedOnRightOnlyWhenStoredRight() {
        assertFalse(DriveSpeedLook.speedOnRight(null))
        assertFalse(DriveSpeedLook.speedOnRight("left"))
        assertFalse(DriveSpeedLook.speedOnRight("nope"))
        assertTrue(DriveSpeedLook.speedOnRight("right"))
        assertTrue(DriveSpeedLook.speedOnRight("RIGHT"))
    }
}
