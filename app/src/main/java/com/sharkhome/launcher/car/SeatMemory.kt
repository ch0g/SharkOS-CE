package com.sharkhome.launcher.car

/**
 * Seat heat and ventilation startup-memory helpers.
 *
 * On the Shark 6 each front seat has separate heat and vent signals (`seat.heatDriver`,
 * `seat.ventDriver`, and the passenger pair). Heat and vent cannot run together on the same
 * seat, so Remember stores one exclusive label per seat: off, a heat level, or a vent level.
 *
 * Nothing is restored unless the user ticks Remember for that seat.
 */
object SeatMemory {
    const val DRIVER = "seat.Driver"
    const val PASSENGER = "seat.Passenger"

    val KEYS = listOf(DRIVER, PASSENGER)
    val LEVELS = setOf("off", "low", "high")
    val OPTIONS = listOf("off", "heat low", "heat high", "vent low", "vent high")

    data class Seat(
        val who: String,
        val memoryKey: String,
        val heatKey: String,
        val ventKey: String,
        val title: String,
    )

    val SEATS = listOf(
        Seat("Driver", DRIVER, "seat.heatDriver", "seat.ventDriver", "Driver seat"),
        Seat("Passenger", PASSENGER, "seat.heatPassenger", "seat.ventPassenger", "Passenger seat"),
    )

    fun isSeatKey(key: String) = key == DRIVER || key == PASSENGER

    fun seatForKey(key: String): Seat? = SEATS.firstOrNull { it.memoryKey == key }

    fun seatForWho(who: String): Seat? = SEATS.firstOrNull { it.who == who }

    fun seatForSignal(key: String): Seat? = SEATS.firstOrNull { it.heatKey == key || it.ventKey == key }

    fun cleanLevel(label: String?): String = label?.takeIf { it in LEVELS } ?: "off"

    /**
     * Combined exclusive label. If the car reports heat and vent both on, heat wins so a later
     * restore never writes both on for the same seat.
     */
    fun encode(heat: String?, vent: String?): String {
        val h = cleanLevel(heat)
        val v = cleanLevel(vent)
        return when {
            h != "off" -> "heat $h"
            v != "off" -> "vent $v"
            else -> "off"
        }
    }

    fun decode(label: String): Pair<String, String> = when (label) {
        "heat low" -> "low" to "off"
        "heat high" -> "high" to "off"
        "vent low" -> "off" to "low"
        "vent high" -> "off" to "high"
        else -> "off" to "off"
    }

    fun display(label: String): String = when (label) {
        "off" -> "Off"
        "heat low" -> "Heat low"
        "heat high" -> "Heat high"
        "vent low" -> "Vent low"
        "vent high" -> "Vent high"
        else -> label.replaceFirstChar { it.uppercase() }
    }

    fun matches(heat: String?, vent: String?, label: String): Boolean {
        val (wantHeat, wantVent) = decode(label)
        return cleanLevel(heat) == wantHeat && cleanLevel(vent) == wantVent
    }

    /**
     * Writes that restore [label] on [seat]. The opposite function is turned off first so heat
     * and vent are never asked to run together.
     */
    fun restoreWrites(seat: Seat, label: String): List<Pair<String, String>> {
        val (heat, vent) = decode(label)
        return when {
            heat != "off" -> listOf(seat.ventKey to "off", seat.heatKey to heat)
            vent != "off" -> listOf(seat.heatKey to "off", seat.ventKey to vent)
            else -> listOf(seat.heatKey to "off", seat.ventKey to "off")
        }
    }

    /** After a heat change: heat takes [heat], and vent is forced off when heat is on. */
    fun afterHeat(heat: String, vent: String): Pair<String, String> {
        val h = cleanLevel(heat)
        return h to if (h != "off") "off" else cleanLevel(vent)
    }

    /** After a vent change: vent takes [vent], and heat is forced off when vent is on. */
    fun afterVent(heat: String, vent: String): Pair<String, String> {
        val v = cleanLevel(vent)
        return (if (v != "off") "off" else cleanLevel(heat)) to v
    }

    /**
     * Default-off opt-in: the remembered startup value changes only when this seat is already
     * in [memory]. An unticked seat is left alone.
     */
    fun updateIfRemembered(
        memory: Map<String, String>,
        who: String,
        heat: String?,
        vent: String?,
    ): Map<String, String> {
        val seat = seatForWho(who) ?: return memory
        if (seat.memoryKey !in memory) return memory
        return memory + (seat.memoryKey to encode(heat, vent))
    }

    /** Seats the user opted in, in driver-then-passenger order. Empty when nothing is remembered. */
    fun restorePlan(memory: Map<String, String>): List<Pair<Seat, String>> =
        SEATS.mapNotNull { seat -> memory[seat.memoryKey]?.let { seat to it } }
}
