package com.sharkhome.launcher.system

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HomeRoleTest {
    @Test
    fun healOnlyWhenUserWantsHomeAndCarResetIt() {
        assertTrue(HomeRole.shouldHeal(wantHome = true, actuallyHome = false))
        assertFalse(HomeRole.shouldHeal(wantHome = true, actuallyHome = true))
        assertFalse(HomeRole.shouldHeal(wantHome = false, actuallyHome = false))
        assertFalse(HomeRole.shouldHeal(wantHome = false, actuallyHome = true))
    }

    @Test
    fun offSwitchNeverFightsTheUser() {
        assertTrue(HomeRole.shouldSkipBecauseOff(wantHome = false))
        assertFalse(HomeRole.shouldSkipBecauseOff(wantHome = true))
    }
}
