package com.sharkhome.launcher.homeassistant

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HaTabStoreTest {

    private class FakeStorage(
        override var haDefaultEntities: List<String> = emptyList(),
        override var haTabCards: List<HaTabCard> = emptyList(),
        override var haTabCardsSeeded: Boolean = false,
        override var haTabVisible: Boolean = false,
        override var haTabAutoShown: Boolean = false,
    ) : HaTabStorage

    @Test
    fun `one-time seeding imports haDefaultEntities and never re-seeds after delete`() {
        val storage = FakeStorage(
            haDefaultEntities = listOf("climate.daikin", "sensor.total_dc_power", "climate.daikin"),
        )

        val first = HaTabStore.seedStorageIfNeeded(storage)
        assertEquals(1, first.size)
        assertEquals("Pinned", first[0].title)
        assertEquals(listOf("climate.daikin", "sensor.total_dc_power"), first[0].entityIds)
        assertTrue(storage.haTabCardsSeeded)

        // Delete all cards
        storage.haTabCards = HaTabStore.deleteCard(storage.haTabCards, first[0].id)
        assertTrue(storage.haTabCards.isEmpty())

        // Re-running seed must stay empty
        val second = HaTabStore.seedStorageIfNeeded(storage)
        assertTrue(second.isEmpty())
        assertTrue(storage.haTabCardsSeeded)
    }

    @Test
    fun `empty haDefaultEntities marks seeded without creating phantom cards`() {
        val storage = FakeStorage(haDefaultEntities = emptyList())
        val seeded = HaTabStore.seedStorageIfNeeded(storage)
        assertTrue(seeded.isEmpty())
        assertTrue(storage.haTabCardsSeeded)
    }

    @Test
    fun `add rename move delete and entity picking maintain order and deduplication`() {
        var cards = emptyList<HaTabCard>()
        cards = HaTabStore.addCard(cards, "Climate")
        cards = HaTabStore.addCard(cards, "Solar & Battery")
        assertEquals(listOf("Climate", "Solar & Battery"), cards.map { it.title })

        val id1 = cards[0].id
        val id2 = cards[1].id

        cards = HaTabStore.renameCard(cards, id1, "Downstairs AC")
        assertEquals("Downstairs AC", cards[0].title)

        // Blank rename is ignored
        cards = HaTabStore.renameCard(cards, id1, "   ")
        assertEquals("Downstairs AC", cards[0].title)

        // Toggle entities preserves order and toggles off cleanly
        cards = HaTabStore.toggleEntity(cards, id1, "climate.daikin")
        cards = HaTabStore.toggleEntity(cards, id1, "climate.media_room_2")
        assertEquals(listOf("climate.daikin", "climate.media_room_2"), cards[0].entityIds)
        cards = HaTabStore.toggleEntity(cards, id1, "climate.daikin")
        assertEquals(listOf("climate.media_room_2"), cards[0].entityIds)

        // Reorder cards
        cards = HaTabStore.moveCard(cards, 0, 1)
        assertEquals(listOf(id2, id1), cards.map { it.id })

        // Delete card
        cards = HaTabStore.deleteCard(cards, id2)
        assertEquals(listOf(id1), cards.map { it.id })
    }

    @Test
    fun `json encode and decode roundtrip handles special characters and corrupt input`() {
        val original = listOf(
            HaTabCard("card_1", "Living \"Main\" \\ Zone", listOf("light.living", "climate.daikin")),
            HaTabCard("card_2", "Energy", listOf("sensor.total_dc_power")),
        )
        val encoded = HaTabStore.encodeCards(original)
        val decoded = HaTabStore.decodeCards(encoded)
        assertEquals(original, decoded)

        assertTrue(HaTabStore.decodeCards("").isEmpty())
        assertTrue(HaTabStore.decodeCards("{corrupt json").isEmpty())
    }

    @Test
    fun `auto-show triggers once on connect, respects manual hide, and resets on clear`() {
        val storage = FakeStorage()
        assertFalse(storage.haTabVisible)
        assertFalse(storage.haTabAutoShown)

        // First connection auto-shows tab
        HaTabStore.onConnected(storage)
        assertTrue(storage.haTabVisible)
        assertTrue(storage.haTabAutoShown)

        // User hides tab in Settings › Home Assistant
        HaTabStore.setSidebarVisible(storage, false)
        assertFalse(storage.haTabVisible)
        assertTrue(storage.haTabAutoShown)

        // Subsequent polls do not override user's hidden preference
        HaTabStore.onConnected(storage)
        assertFalse(storage.haTabVisible)

        // User turns it back on
        HaTabStore.setSidebarVisible(storage, true)
        assertTrue(storage.haTabVisible)

        // Clearing credentials resets both flags
        HaTabStore.onClearCredentials(storage)
        assertFalse(storage.haTabVisible)
        assertFalse(storage.haTabAutoShown)

        // Re-connecting later auto-shows again
        HaTabStore.onConnected(storage)
        assertTrue(storage.haTabVisible)
        assertTrue(storage.haTabAutoShown)
    }
}
