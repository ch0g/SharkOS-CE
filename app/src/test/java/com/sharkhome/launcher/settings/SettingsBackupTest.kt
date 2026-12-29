package com.sharkhome.launcher.settings

import org.json.JSONObject
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SettingsBackupTest {
    private val files = mapOf(
        "sharkhome" to mapOf("theme" to "dark", "accent2" to 0xFF005AFFL, "textSize" to 2, "fuelTankL" to 60.5f, "autoStart" to true, "companionOn" to true, "weatherCacheJson" to "{}", "wallpaper" to "content://x"),
        "dashcam" to mapOf("quality" to "high", "liveToken" to "secret", "autoStarted" to true),
        "camp" to mapOf("steps" to "dark,drl", "on" to true, "mirrors" to 2f),
    )

    @Test fun `comes back with the same values and types`() {
        val back = SettingsBackup.decode(JSONObject(SettingsBackup.encode(files, "1.0", 5).toString()))
        assertEquals(mapOf("theme" to "dark", "accent2" to 0xFF005AFFL, "textSize" to 2, "fuelTankL" to 60.5f, "autoStart" to true), back["sharkhome"])
        assertEquals(mapOf("quality" to "high"), back["dashcam"]); assertEquals(mapOf("steps" to "dark,drl"), back["camp"])
    }

    @Test fun `never takes in what belongs to one install`() {
        val o = JSONObject().put("format", SettingsBackup.FORMAT).put("files", JSONObject()
            .put("companion", JSONObject().put("phones", JSONObject().put("s", "x"))).put("sharkhome", JSONObject().put("companionOn", JSONObject().put("b", true))))
        assertEquals(mapOf("sharkhome" to emptyMap<String, Any>()), SettingsBackup.decode(o))
    }

    @Test fun `refuses other files and damaged ones`() {
        assertThrows(IllegalArgumentException::class.java) { SettingsBackup.decode(JSONObject("{\"a\":1}")) }
        for (bad in listOf("{\"i\":\"x\"}", "{\"q\":1}", "{}", "3")) assertThrows(IllegalArgumentException::class.java) {
            SettingsBackup.decode(JSONObject("{\"format\":\"${SettingsBackup.FORMAT}\",\"files\":{\"sharkhome\":{\"theme\":$bad}}}"))
        }
    }
}
