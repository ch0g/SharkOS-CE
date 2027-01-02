package com.sharkhome.launcher.ui

import androidx.compose.ui.graphics.Color

/**
 * Drive-mode pill on the home Drive widget.
 * Labels come from drive.mode (setting.getDriveMode): Normal 1, Eco 2, Sport 3,
 * Snow 4, Sand 5, Mud 6, Mountain 7.
 */
internal object DriveModeLook {
    val SPORT = Color(0xFFFF00E1)
    val ECO = Color(0xFF00E1FF)
    val NORMAL = Color(0xFFE1FF00)

    /** Uppercase pill text, or null when the mode was not read. */
    fun pillText(mode: String?): String? =
        mode?.trim()?.takeIf { it.isNotEmpty() }?.uppercase()

    /**
     * SPORT / ECO / NORMAL use the fixed neon colours. Any other known mode uses [accent].
     * Null when there is no mode to show.
     */
    fun color(mode: String?, accent: Color): Color? {
        val key = mode?.trim()?.lowercase() ?: return null
        if (key.isEmpty()) return null
        return when (key) {
            "sport" -> SPORT
            "eco" -> ECO
            "normal" -> NORMAL
            else -> accent
        }
    }

    /** Top-right unless speed sits on the right, then top-left so the pill never covers speed. */
    fun pillOnRight(speedOnRight: Boolean): Boolean = !speedOnRight
}
