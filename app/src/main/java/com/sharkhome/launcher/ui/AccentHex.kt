package com.sharkhome.launcher.ui

/** Parse `#RRGGBB` or `RRGGBB` into a 24-bit RGB int, or null if the text is not a valid colour. */
internal fun parseHexRgb(raw: String): Int? {
    val hex = raw.trim().removePrefix("#")
    if (hex.length != 6 || hex.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
    return hex.toInt(16)
}

internal fun formatAccentHex(argb: Long): String = "#%06X".format(argb and 0xFFFFFFL)

/** Opaque ARGB long stored in prefs, from a 24-bit RGB value. */
internal fun accentArgbFromRgb(rgb: Int): Long = 0xFF000000L or (rgb.toLong() and 0xFFFFFFL)
