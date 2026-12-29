package com.sharkhome.launcher.homeassistant

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HaCapabilitiesAndPayloadsTest {

    @Test
    fun `parseStatesJson retains full entity attributes and classifies domains`() {
        val json = """
            [
              {
                "entity_id": "climate.daikin",
                "state": "cool",
                "last_updated": "2026-11-22T06:00:00+00:00",
                "attributes": {
                  "friendly_name": "Daikin Ducted",
                  "current_temperature": 24.4,
                  "temperature": 22.0,
                  "min_temp": 16,
                  "max_temp": 30,
                  "target_temp_step": 0.5,
                  "hvac_modes": ["off", "cool", "heat", "fan_only"],
                  "fan_modes": ["low", "medium", "high"],
                  "fan_mode": "medium",
                  "swing_modes": ["off", "vertical"],
                  "swing_mode": "vertical",
                  "supported_features": 41
                }
              },
              {
                "entity_id": "sensor.total_dc_power",
                "state": "4060",
                "attributes": {
                  "friendly_name": "Total DC Power",
                  "unit_of_measurement": "W",
                  "device_class": "power",
                  "state_class": "measurement"
                }
              },
              {
                "entity_id": "switch.porch_light",
                "state": "on",
                "attributes": {
                  "friendly_name": "Porch"
                }
              }
            ]
        """.trimIndent()

        val parsed = HomeAssistantRepository.parseStatesJson(json)
        assertEquals(3, parsed.size)

        val climate = parsed.getValue("climate.daikin")
        assertTrue(climate.isControl)
        assertTrue(climate.isMultiOptionControl)
        assertFalse(climate.isQuickToggle)
        assertFalse(climate.isSensor)
        assertEquals(24.4, climate.currentTemp)
        assertEquals(22.0, climate.targetTemp)
        assertEquals(listOf("low", "medium", "high"), (climate.attributes["fan_modes"] as List<*>))

        val sensor = parsed.getValue("sensor.total_dc_power")
        assertTrue(sensor.isSensor)
        assertFalse(sensor.isControl)
        assertEquals("measurement", sensor.attributes["state_class"])

        val sw = parsed.getValue("switch.porch_light")
        assertTrue(sw.isControl)
        assertTrue(sw.isQuickToggle)
        assertFalse(sw.isMultiOptionControl)
    }

    @Test
    fun `climate capabilities omit missing mode lists and build exact payloads`() {
        val minimalClimate = HaEntity(
            entityId = "climate.simple",
            domain = "climate",
            name = "Simple AC",
            state = "heat",
            unit = "°C",
            deviceClass = null,
            currentTemp = 21.0,
            targetTemp = 23.0,
            lastUpdated = null,
            attributes = mapOf(
                "hvac_modes" to listOf("off", "heat"),
                "min_temp" to 16.0,
                "max_temp" to 28.0,
            ),
        )
        val caps = HaCapabilities.from(minimalClimate) as HaCapabilities.Climate
        assertTrue(caps.canSetTemp)
        assertEquals(0.5, caps.tempStep)
        assertEquals(listOf("off", "heat"), caps.hvacModes)
        assertTrue(caps.fanModes.isEmpty())
        assertTrue(caps.swingModes.isEmpty())

        assertEquals(
            HaServiceCall("climate", "set_temperature", mapOf("entity_id" to "climate.simple", "temperature" to 23.5)),
            HaServicePayloads.climateSetTemperature("climate.simple", 23.5),
        )
        assertEquals(
            HaServiceCall("climate", "set_hvac_mode", mapOf("entity_id" to "climate.simple", "hvac_mode" to "heat")),
            HaServicePayloads.climateSetHvacMode("climate.simple", "heat"),
        )
        assertEquals(
            HaServiceCall("climate", "set_fan_mode", mapOf("entity_id" to "climate.simple", "fan_mode" to "high")),
            HaServicePayloads.climateSetFanMode("climate.simple", "high"),
        )
        assertEquals(
            HaServiceCall("climate", "set_swing_mode", mapOf("entity_id" to "climate.simple", "swing_mode" to "vertical")),
            HaServicePayloads.climateSetSwingMode("climate.simple", "vertical"),
        )
    }

    @Test
    fun `light capabilities gate brightness and color temp and convert mireds to kelvin`() {
        val onOffOnly = HaEntity(
            entityId = "light.relay",
            domain = "light",
            name = "Relay Light",
            state = "on",
            unit = null,
            deviceClass = null,
            currentTemp = null,
            targetTemp = null,
            lastUpdated = null,
            attributes = mapOf("supported_color_modes" to listOf("onoff")),
        )
        val onOffCaps = HaCapabilities.from(onOffOnly) as HaCapabilities.Light
        assertFalse(onOffCaps.supportsBrightness)
        assertFalse(onOffCaps.supportsColorTemp)

        val miredLight = HaEntity(
            entityId = "light.desk",
            domain = "light",
            name = "Desk",
            state = "on",
            unit = null,
            deviceClass = null,
            currentTemp = null,
            targetTemp = null,
            lastUpdated = null,
            attributes = mapOf(
                "supported_color_modes" to listOf("color_temp"),
                "brightness" to 128,
                "color_temp" to 250,
                "min_mireds" to 153,
                "max_mireds" to 500,
            ),
        )
        val miredCaps = HaCapabilities.from(miredLight) as HaCapabilities.Light
        assertTrue(miredCaps.supportsBrightness)
        assertEquals(50, miredCaps.brightnessPct)
        assertTrue(miredCaps.supportsColorTemp)
        assertEquals(4000, miredCaps.kelvin)
        assertEquals(2000, miredCaps.minKelvin)
        assertEquals(6536, miredCaps.maxKelvin)

        val onCall = HaServicePayloads.lightTurnOn("light.desk", brightnessPct = 120, colorTempKelvin = 4000)
        assertEquals("light", onCall.domain)
        assertEquals("turn_on", onCall.service)
        assertEquals(100, onCall.data["brightness_pct"])
        assertEquals(4000, onCall.data["color_temp_kelvin"])
        assertEquals(
            HaServiceCall("light", "turn_off", mapOf("entity_id" to "light.desk")),
            HaServicePayloads.lightTurnOff("light.desk"),
        )
    }

    @Test
    fun `fan capabilities omit unsupported speed and presets and clamp percentage`() {
        val basicFan = HaEntity(
            entityId = "fan.exhaust",
            domain = "fan",
            name = "Exhaust",
            state = "off",
            unit = null,
            deviceClass = null,
            currentTemp = null,
            targetTemp = null,
            lastUpdated = null,
            attributes = mapOf("supported_features" to 0),
        )
        val basicCaps = HaCapabilities.from(basicFan) as HaCapabilities.Fan
        assertFalse(basicCaps.supportsSpeed)
        assertTrue(basicCaps.presetModes.isEmpty())

        val smartFan = HaEntity(
            entityId = "fan.bedroom",
            domain = "fan",
            name = "Bedroom Fan",
            state = "on",
            unit = null,
            deviceClass = null,
            currentTemp = null,
            targetTemp = null,
            lastUpdated = null,
            attributes = mapOf(
                "supported_features" to 9,
                "percentage" to 66,
                "percentage_step" to 33.3,
                "preset_modes" to listOf("auto", "sleep"),
                "preset_mode" to "auto",
            ),
        )
        val smartCaps = HaCapabilities.from(smartFan) as HaCapabilities.Fan
        assertTrue(smartCaps.supportsSpeed)
        assertEquals(66, smartCaps.percentage)
        assertEquals(listOf("auto", "sleep"), smartCaps.presetModes)
        assertEquals(
            HaServiceCall("fan", "set_percentage", mapOf("entity_id" to "fan.bedroom", "percentage" to 100)),
            HaServicePayloads.fanSetPercentage("fan.bedroom", 140),
        )
        assertEquals(
            HaServiceCall("fan", "set_preset_mode", mapOf("entity_id" to "fan.bedroom", "preset_mode" to "sleep")),
            HaServicePayloads.fanSetPresetMode("fan.bedroom", "sleep"),
        )
    }

    @Test
    fun `cover capabilities respect supported_features for stop and position`() {
        val openCloseOnly = HaEntity(
            entityId = "cover.garage",
            domain = "cover",
            name = "Garage",
            state = "closed",
            unit = null,
            deviceClass = "garage",
            currentTemp = null,
            targetTemp = null,
            lastUpdated = null,
            attributes = mapOf("supported_features" to 3), // OPEN | CLOSE only
        )
        val simpleCaps = HaCapabilities.from(openCloseOnly) as HaCapabilities.Cover
        assertFalse(simpleCaps.supportsStop)
        assertFalse(simpleCaps.supportsPosition)
        assertNull(simpleCaps.currentPosition)

        val fullCover = HaEntity(
            entityId = "cover.blinds",
            domain = "cover",
            name = "Blinds",
            state = "open",
            unit = null,
            deviceClass = "blind",
            currentTemp = null,
            targetTemp = null,
            lastUpdated = null,
            attributes = mapOf("supported_features" to 15, "current_position" to 45),
        )
        val fullCaps = HaCapabilities.from(fullCover) as HaCapabilities.Cover
        assertTrue(fullCaps.supportsStop)
        assertTrue(fullCaps.supportsPosition)
        assertEquals(45, fullCaps.currentPosition)

        assertEquals("open_cover", HaServicePayloads.coverOpen("cover.blinds").service)
        assertEquals("stop_cover", HaServicePayloads.coverStop("cover.blinds").service)
        assertEquals("close_cover", HaServicePayloads.coverClose("cover.blinds").service)
        assertEquals(
            HaServiceCall("cover", "set_cover_position", mapOf("entity_id" to "cover.blinds", "position" to 0)),
            HaServicePayloads.coverSetPosition("cover.blinds", -5),
        )
    }

    @Test
    fun `select and number capabilities extract bounds and clamp set_value`() {
        val select = HaEntity(
            entityId = "input_select.house_mode",
            domain = "input_select",
            name = "House Mode",
            state = "Home",
            unit = null,
            deviceClass = null,
            currentTemp = null,
            targetTemp = null,
            lastUpdated = null,
            attributes = mapOf("options" to listOf("Home", "Away", "Night")),
        )
        val selectCaps = HaCapabilities.from(select) as HaCapabilities.Select
        assertEquals(listOf("Home", "Away", "Night"), selectCaps.options)
        assertEquals("Home", selectCaps.currentOption)
        assertEquals(
            HaServiceCall("input_select", "select_option", mapOf("entity_id" to "input_select.house_mode", "option" to "Away")),
            HaServicePayloads.selectOption("input_select", "input_select.house_mode", "Away"),
        )

        val number = HaEntity(
            entityId = "number.charge_amps",
            domain = "number",
            name = "Charge Amps",
            state = "16",
            unit = "A",
            deviceClass = null,
            currentTemp = null,
            targetTemp = null,
            lastUpdated = null,
            attributes = mapOf("min" to 6.0, "max" to 32.0, "step" to 2.0),
        )
        val numCaps = HaCapabilities.from(number) as HaCapabilities.NumberValue
        assertEquals(6.0, numCaps.min)
        assertEquals(32.0, numCaps.max)
        assertEquals(2.0, numCaps.step)
        assertEquals(16.0, numCaps.value)
        assertEquals(
            HaServiceCall("number", "set_value", mapOf("entity_id" to "number.charge_amps", "value" to 32.0)),
            HaServicePayloads.numberSetValue("number", "number.charge_amps", 40.0, min = 6.0, max = 32.0),
        )
        assertEquals(
            HaServiceCall("number", "set_value", mapOf("entity_id" to "number.charge_amps", "value" to 6.0)),
            HaServicePayloads.numberSetValue("number", "number.charge_amps", 2.0, min = 6.0, max = 32.0),
        )
    }

    @Test
    fun `media_player and vacuum filter by supported_features and build exact payloads`() {
        val player = HaEntity(
            entityId = "media_player.lounge",
            domain = "media_player",
            name = "Lounge",
            state = "playing",
            unit = null,
            deviceClass = null,
            currentTemp = null,
            targetTemp = null,
            lastUpdated = null,
            attributes = mapOf(
                "supported_features" to (1 or 4 or 8 or 16 or 32 or 2048),
                "volume_level" to 0.42,
                "is_volume_muted" to false,
                "source_list" to listOf("Spotify", "HDMI 1"),
                "source" to "Spotify",
                "media_title" to "Track",
                "media_artist" to "Artist",
            ),
        )
        val mpCaps = HaCapabilities.from(player) as HaCapabilities.MediaPlayer
        assertTrue(mpCaps.isPlaying)
        assertTrue(mpCaps.supportsPlayPause)
        assertTrue(mpCaps.supportsPrev)
        assertTrue(mpCaps.supportsNext)
        assertTrue(mpCaps.supportsVolume)
        assertEquals(42, mpCaps.volumePct)
        assertTrue(mpCaps.supportsMute)
        assertEquals(false, mpCaps.isMuted)
        assertTrue(mpCaps.supportsSource)
        assertEquals(listOf("Spotify", "HDMI 1"), mpCaps.sourceList)

        val limitedPlayer = player.copy(
            attributes = mapOf("supported_features" to 4, "volume_level" to 0.25),
        )
        val limitedCaps = HaCapabilities.from(limitedPlayer) as HaCapabilities.MediaPlayer
        assertFalse(limitedCaps.supportsPlayPause)
        assertFalse(limitedCaps.supportsPrev)
        assertFalse(limitedCaps.supportsNext)
        assertTrue(limitedCaps.supportsVolume)
        assertFalse(limitedCaps.supportsMute)
        assertFalse(limitedCaps.supportsSource)

        assertEquals("media_play_pause", HaServicePayloads.mediaPlayPause("media_player.lounge").service)
        assertEquals("media_previous_track", HaServicePayloads.mediaPrevious("media_player.lounge").service)
        assertEquals("media_next_track", HaServicePayloads.mediaNext("media_player.lounge").service)
        assertEquals(0.75, HaServicePayloads.mediaVolumeSet("media_player.lounge", 75).data["volume_level"])
        assertEquals(true, HaServicePayloads.mediaVolumeMute("media_player.lounge", true).data["is_volume_muted"])
        assertEquals("HDMI 1", HaServicePayloads.mediaSelectSource("media_player.lounge", "HDMI 1").data["source"])

        val vacuum = HaEntity(
            entityId = "vacuum.roborock",
            domain = "vacuum",
            name = "Roborock",
            state = "cleaning",
            unit = null,
            deviceClass = null,
            currentTemp = null,
            targetTemp = null,
            lastUpdated = null,
            attributes = mapOf("supported_features" to (8192 or 4 or 16)),
        )
        assertTrue(vacuum.isActive)
        assertTrue(vacuum.isMultiOptionControl)
        val vacCaps = HaCapabilities.from(vacuum) as HaCapabilities.Vacuum
        assertTrue(vacCaps.supportsStart)
        assertTrue(vacCaps.supportsPause)
        assertFalse(vacCaps.supportsStop)
        assertTrue(vacCaps.supportsDock)
        assertEquals("start", HaServicePayloads.vacuumStart("vacuum.roborock").service)
        assertEquals("pause", HaServicePayloads.vacuumPause("vacuum.roborock").service)
        assertEquals("return_to_base", HaServicePayloads.vacuumDock("vacuum.roborock").service)
    }

    @Test
    fun `lock switch and read-only sensors expose only valid capabilities`() {
        val lock = HaEntity("lock.front_door", "lock", "Front Door", "locked", null, null, null, null, null)
        assertTrue(lock.isQuickToggle)
        assertTrue(lock.isActive)
        assertTrue((HaCapabilities.from(lock) as HaCapabilities.Lock).isLocked)
        assertEquals("unlock", HaServicePayloads.quickTrigger(lock)?.service)

        val binary = HaEntity("binary_sensor.gate", "binary_sensor", "Gate", "on", null, "door", null, null, null)
        assertTrue(binary.isSensor)
        assertFalse(binary.isControl)
        assertTrue(HaCapabilities.from(binary) is HaCapabilities.ReadOnly)
        assertNull(HaServicePayloads.quickTrigger(binary))
        assertEquals("Open", binary.displayValue())
    }
}
