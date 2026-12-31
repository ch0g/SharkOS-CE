package com.sharkhome.launcher.system

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WakeHelperControlTest {
    @Test
    fun startsOnlyWhenInstalledAndEnabled() {
        assertTrue(
            WakeHelperControl.shouldStartHelper(
                WakeHelperControl.Status(installed = true, supported = true, enabled = true),
            ),
        )
        assertFalse(
            WakeHelperControl.shouldStartHelper(
                WakeHelperControl.Status(installed = true, supported = true, enabled = false),
            ),
        )
        assertFalse(
            WakeHelperControl.shouldStartHelper(
                WakeHelperControl.Status(installed = false, enabled = false),
            ),
        )
    }

    @Test
    fun oldHelperIsNotTreatedAsControllable() {
        val old = WakeHelperControl.Status(
            installed = true,
            supported = false,
            enabled = true,
            versionCode = 1,
            note = "too old",
        )
        assertFalse(old.supported)
        assertTrue(old.versionCode < WakeHelperControl.CONTROL_VERSION)
    }
}
