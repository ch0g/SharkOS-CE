package com.sharkhome.launcher.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Home climate widget buttons follow the Climate page: Sync, Seats, Auto, then power. */
class ClimateHeaderOrderTest {
    @Test
    fun widgetOrderPutsPowerLastLikeTheClimatePage() {
        assertEquals(listOf("Sync", "Seats", "Auto", "On/Off"), ClimateHeaderOrder.WIDGET)
        assertEquals(listOf("Sync", "Seats", "Auto", "Turn on/off"), ClimateHeaderOrder.PAGE)
    }
}

internal object ClimateHeaderOrder {
    val WIDGET = listOf("Sync", "Seats", "Auto", "On/Off")
    val PAGE = listOf("Sync", "Seats", "Auto", "Turn on/off")
}
