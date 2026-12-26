package com.sharkhome.launcher.media

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CarPlayNowPlayingLogicTest {
    @Test
    fun disconnectNeedsTwoConsecutiveMisses() {
        var misses = 0
        misses = CarPlayNowPlayingLogic.nextDisconnectMisses(reportedConnected = false, previousMisses = misses)
        assertEquals(1, misses)
        assertFalse(CarPlayNowPlayingLogic.shouldClearAfterMisses(misses))

        misses = CarPlayNowPlayingLogic.nextDisconnectMisses(reportedConnected = false, previousMisses = misses)
        assertEquals(2, misses)
        assertTrue(CarPlayNowPlayingLogic.shouldClearAfterMisses(misses))
    }

    @Test
    fun connectedPollResetsDisconnectMisses() {
        var misses = CarPlayNowPlayingLogic.nextDisconnectMisses(reportedConnected = false, previousMisses = 0)
        assertEquals(1, misses)
        misses = CarPlayNowPlayingLogic.nextDisconnectMisses(reportedConnected = true, previousMisses = misses)
        assertEquals(0, misses)
        assertFalse(CarPlayNowPlayingLogic.shouldClearAfterMisses(misses))

        misses = CarPlayNowPlayingLogic.nextDisconnectMisses(reportedConnected = false, previousMisses = misses)
        assertEquals(1, misses)
        assertFalse(CarPlayNowPlayingLogic.shouldClearAfterMisses(misses))
    }

    @Test
    fun trackChangeWithoutArtworkClearsPreviousCover() {
        assertTrue(
            CarPlayNowPlayingLogic.trackIdentityChanged(
                prevTitle = "Old Song", prevArtist = "Old Artist", prevAlbum = "Old Album",
                title = "New Song", artist = "New Artist", album = "New Album",
            ),
        )
        assertNull(
            CarPlayNowPlayingLogic.artworkAfterUpdate(
                identityChanged = true,
                hasNewArtwork = false,
                decoded = "new-art",
                previous = "old-art",
            ),
        )
    }

    @Test
    fun sameTrackProgressUpdateKeepsArtwork() {
        assertFalse(
            CarPlayNowPlayingLogic.trackIdentityChanged(
                prevTitle = "Same Song", prevArtist = "Same Artist", prevAlbum = "Same Album",
                title = "Same Song", artist = "Same Artist", album = "Same Album",
            ),
        )
        assertFalse(
            CarPlayNowPlayingLogic.trackIdentityChanged(
                prevTitle = "Same Song", prevArtist = "Same Artist", prevAlbum = "Same Album",
                title = "", artist = "", album = "",
            ),
        )
        assertEquals(
            "old-art",
            CarPlayNowPlayingLogic.artworkAfterUpdate(
                identityChanged = false,
                hasNewArtwork = false,
                decoded = "ignored",
                previous = "old-art",
            ),
        )
    }

    @Test
    fun newArtworkReplacesPreviousCover() {
        assertEquals(
            "new-art",
            CarPlayNowPlayingLogic.artworkAfterUpdate(
                identityChanged = true,
                hasNewArtwork = true,
                decoded = "new-art",
                previous = "old-art",
            ),
        )
    }
}
