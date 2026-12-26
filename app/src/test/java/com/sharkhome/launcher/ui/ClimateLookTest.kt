package com.sharkhome.launcher.ui

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Climate mode / toggle colours: Classic stays on accent and link; Cyberpunk uses the neon triad. */
class ClimateLookTest {
    private val darkInk = Color(0xFF111111)
    private val pink = Color(0xFFFF00E1)
    private val cyan = Color(0xFF00E1FF)
    private val yellow = Color(0xFFE1FF00)
    private val accent = Color(0xFF005AFF)
    private val surfaceRaised = Color(0xFF34353A)
    private val btnLightest = Color(0xFF232427)
    private val line = Color(0xFFD0D1D2)
    private val link = Color(0xFF6EA0FF)
    private val ink = Color(0xFFFFFFFF)
    private val inkMuted = Color(0xFF8E9096)
    private val inkSecondary = Color(0xFFD9DADC)

    @Test
    fun unknownPaletteStaysClassic() {
        assertFalse(ClimateLook.cyberpunk(null))
        assertFalse(ClimateLook.cyberpunk("nope"))
        assertFalse(ClimateLook.cyberpunk("classic"))
        assertTrue(ClimateLook.cyberpunk("cyberpunk"))
        assertTrue(ClimateLook.cyberpunk("Cyberpunk"))
    }

    @Test
    fun labelsMapOntoTheNeonTriad() {
        assertEquals(ClimateLook.COOL, ClimateLook.kind("A/C"))
        assertEquals(ClimateLook.COOL, ClimateLook.kind("Max Cool"))
        assertEquals(ClimateLook.COOL, ClimateLook.kind("Recirculate"))
        assertEquals(ClimateLook.HEAT, ClimateLook.kind("Front Demist"))
        assertEquals(ClimateLook.HEAT, ClimateLook.kind("Rear Demist"))
        assertEquals(ClimateLook.HEAT, ClimateLook.kind("Wheel"))
        assertEquals(ClimateLook.HEAT, ClimateLook.kind("Wheel Heat"))
        assertEquals(ClimateLook.MODE, ClimateLook.kind("Face"))
        assertEquals(ClimateLook.MODE, ClimateLook.kind("Face + Feet"))
        assertEquals(ClimateLook.MODE, ClimateLook.kind("Feet"))
        assertEquals(ClimateLook.MODE, ClimateLook.kind("Auto"))
        assertEquals(ClimateLook.MODE, ClimateLook.kind("Sync"))
        assertEquals(ClimateLook.MODE, ClimateLook.kind("Seats"))
        assertEquals(ClimateLook.MODE, ClimateLook.kind("Dual Sync"))
    }

    @Test
    fun classicToneKeepsThePassedClassicColour() {
        assertEquals(accent, ClimateLook.tone(SeatLook.CLASSIC, "Face", accent))
        assertEquals(link, ClimateLook.tone(SeatLook.CLASSIC, "Recirculate", link))
        assertEquals(accent, ClimateLook.tone(null, "A/C", accent))
        assertEquals(accent, ClimateLook.selectedFill(SeatLook.CLASSIC, "Auto", accent))
        assertEquals(C.onFill(accent), ClimateLook.selectedInk(SeatLook.CLASSIC, "Auto", accent))
    }

    @Test
    fun cyberpunkToneUsesCyanPinkAndYellow() {
        assertEquals(cyan, ClimateLook.tone(SeatLook.CYBERPUNK, "A/C", accent))
        assertEquals(cyan, ClimateLook.tone(SeatLook.CYBERPUNK, "Recirculate", accent))
        assertEquals(cyan, ClimateLook.tone(SeatLook.CYBERPUNK, "Max Cool", accent))
        assertEquals(pink, ClimateLook.tone(SeatLook.CYBERPUNK, "Front Demist", accent))
        assertEquals(pink, ClimateLook.tone(SeatLook.CYBERPUNK, "Wheel", accent))
        assertEquals(yellow, ClimateLook.tone(SeatLook.CYBERPUNK, "Face", accent))
        assertEquals(yellow, ClimateLook.tone(SeatLook.CYBERPUNK, "Feet", accent))
        assertEquals(yellow, ClimateLook.tone(SeatLook.CYBERPUNK, "Auto", accent))
        assertEquals(yellow, ClimateLook.NeonMode)
        assertEquals(darkInk, ClimateLook.selectedInk(SeatLook.CYBERPUNK, "Face", accent))
        assertEquals(darkInk, ClimateLook.selectedInk(SeatLook.CYBERPUNK, "Recirculate", accent))
        assertEquals(darkInk, ClimateLook.selectedInk(SeatLook.CYBERPUNK, "Front Demist", accent))
        assertEquals(darkInk, C.onFill(yellow))
    }

    @Test
    fun classicJoinedFaceKeepsAccentAndLink() {
        val onDark = joined(SeatLook.CLASSIC, SeatLook.FILL, on = true, label = "Face", dark = true)
        assertEquals(accent, onDark.fill)
        assertEquals(0, onDark.borderDp)
        assertEquals(C.onFill(accent), onDark.icon)
        assertEquals(C.onFill(accent), onDark.text)

        val onLight = joined(SeatLook.CLASSIC, SeatLook.FILL, on = true, label = "Recirculate", dark = false)
        assertEquals(surfaceRaised, onLight.fill)
        assertEquals(accent, onLight.border)
        assertEquals(2, onLight.borderDp)
        assertEquals(link, onLight.icon)
        assertEquals(link, onLight.text)

        val off = joined(SeatLook.CLASSIC, SeatLook.FILL, on = false, label = "Face", dark = true)
        assertEquals(Color.Transparent, off.fill)
        assertEquals(inkSecondary, off.icon)
        assertEquals(inkSecondary, off.text)
    }

    @Test
    fun cyberpunkJoinedFillUsesNeonAndDarkLabels() {
        val face = joined(SeatLook.CYBERPUNK, SeatLook.FILL, on = true, label = "Face", dark = true)
        assertEquals(yellow, face.fill)
        assertEquals(Color.Transparent, face.overlay)
        assertEquals(0, face.borderDp)
        assertEquals(darkInk, face.icon)
        assertEquals(darkInk, face.text)

        val recirc = joined(SeatLook.CYBERPUNK, SeatLook.FILL, on = true, label = "Recirculate", dark = false)
        assertEquals(cyan, recirc.fill)
        assertEquals(darkInk, recirc.text)

        val demist = joined(SeatLook.CYBERPUNK, SeatLook.FILL, on = true, label = "Front Demist", dark = true)
        assertEquals(pink, demist.fill)
        assertEquals(darkInk, demist.icon)

        val off = joined(SeatLook.CYBERPUNK, SeatLook.FILL, on = false, label = "Face", dark = true)
        assertEquals(Color.Transparent, off.fill)
        assertEquals(yellow.copy(alpha = 0.55f), off.icon)
        assertEquals(inkSecondary, off.text)
    }

    @Test
    fun cyberpunkJoinedOutlineAndDashesFollowSeatStyle() {
        val outline = joined(SeatLook.CYBERPUNK, SeatLook.OUTLINE, on = true, label = "Feet", dark = true)
        assertEquals(btnLightest, outline.fill)
        assertEquals(yellow.copy(alpha = 0.12f), outline.overlay)
        assertEquals(yellow, outline.border)
        assertEquals(2, outline.borderDp)
        assertEquals(yellow, outline.icon)
        assertEquals(ink, outline.text)

        val dashes = joined(SeatLook.CYBERPUNK, SeatLook.DASHES, on = true, label = "A/C", dark = true)
        assertEquals(btnLightest, dashes.fill)
        assertEquals(cyan, dashes.icon)
        assertEquals(ink, dashes.text)
        assertEquals(1, dashes.borderDp)
    }

    @Test
    fun classicCardFaceKeepsAccentFill() {
        val on = card(SeatLook.CLASSIC, SeatLook.FILL, on = true, label = "A/C")
        assertEquals(accent, on.fill)
        assertEquals(accent, on.border)
        assertEquals(1, on.borderDp)
        assertEquals(C.onFill(accent), on.icon)

        val off = card(SeatLook.CLASSIC, SeatLook.FILL, on = false, label = "A/C")
        assertEquals(btnLightest, off.fill)
        assertEquals(line, off.border)
        assertEquals(inkSecondary, off.text)
    }

    @Test
    fun cyberpunkCardFaceFollowsSeatLook() {
        val on = card(SeatLook.CYBERPUNK, SeatLook.FILL, on = true, label = "Recirculate")
        assertEquals(cyan, on.fill)
        assertEquals(darkInk, on.icon)
        assertEquals(darkInk, on.text)

        val outline = card(SeatLook.CYBERPUNK, SeatLook.OUTLINE, on = true, label = "Rear Demist")
        assertEquals(btnLightest, outline.fill)
        assertEquals(pink, outline.border)
        assertEquals(2, outline.borderDp)
        assertEquals(ink, outline.text)
    }

    private fun joined(
        palette: String,
        style: String,
        on: Boolean,
        label: String,
        dark: Boolean,
    ) = ClimateLook.joinedFace(
        palette = palette,
        style = style,
        on = on,
        label = label,
        dark = dark,
        accent = accent,
        surfaceRaised = surfaceRaised,
        btnLightest = btnLightest,
        line = line,
        link = link,
        ink = ink,
        inkMuted = inkMuted,
        inkSecondary = inkSecondary,
    )

    private fun card(
        palette: String,
        style: String,
        on: Boolean,
        label: String,
    ) = ClimateLook.cardFace(
        palette = palette,
        style = style,
        on = on,
        label = label,
        accent = accent,
        btnLightest = btnLightest,
        line = line,
        ink = ink,
        inkMuted = inkMuted,
        inkSecondary = inkSecondary,
    )
}
