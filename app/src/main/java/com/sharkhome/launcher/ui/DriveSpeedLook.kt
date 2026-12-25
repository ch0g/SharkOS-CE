package com.sharkhome.launcher.ui

/**
 * Where the big speed sits on the car widget while driving.
 * Stored values are [LEFT] (the original layout) and [RIGHT].
 */
internal object DriveSpeedLook {
    const val LEFT = "left"
    const val RIGHT = "right"

    /** Unknown or missing values keep speed on the left. */
    fun position(stored: String?): String =
        if (stored.equals(RIGHT, ignoreCase = true)) RIGHT else LEFT

    fun speedOnRight(stored: String?): Boolean = position(stored) == RIGHT
}
