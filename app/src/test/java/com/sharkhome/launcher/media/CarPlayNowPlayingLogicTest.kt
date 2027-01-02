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
    fun confirmedDisconnectClearsOnce() {
        assertFalse(
            CarPlayNowPlayingLogic.shouldClearOnDisconnectPoll(
                reportedConnected = false,
                consecutiveMisses = 1,
                alreadyCleared = false,
            ),
        )
        assertTrue(
            CarPlayNowPlayingLogic.shouldClearOnDisconnectPoll(
                reportedConnected = false,
                consecutiveMisses = 2,
                alreadyCleared = false,
            ),
        )
        assertFalse(
            CarPlayNowPlayingLogic.shouldClearOnDisconnectPoll(
                reportedConnected = false,
                consecutiveMisses = 3,
                alreadyCleared = true,
            ),
        )
        assertFalse(
            CarPlayNowPlayingLogic.shouldClearOnDisconnectPoll(
                reportedConnected = true,
                consecutiveMisses = 0,
                alreadyCleared = false,
            ),
        )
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
    fun fillingInAlbumOrArtistIsNotATrackChange() {
        assertFalse(
            CarPlayNowPlayingLogic.trackIdentityChanged(
                prevTitle = "Same Song", prevArtist = "", prevAlbum = "",
                title = "Same Song", artist = "Same Artist", album = "Same Album",
            ),
        )
        assertEquals(
            "old-art",
            CarPlayNowPlayingLogic.artworkAfterUpdate(
                identityChanged = false,
                hasNewArtwork = false,
                decoded = null,
                previous = "old-art",
            ),
        )
    }

    @Test
    fun failedDecodeOnSameTrackKeepsPreviousArtwork() {
        assertEquals(
            "old-art",
            CarPlayNowPlayingLogic.artworkAfterUpdate(
                identityChanged = false,
                hasNewArtwork = true,
                decoded = null,
                previous = "old-art",
            ),
        )
    }

    @Test
    fun publishedCardKeepsArtForSameTrackUntilStopOrSkip() {
        assertEquals(
            "cover",
            CarPlayNowPlayingLogic.publishedArtAfterUpdate(
                prevTitle = "Song", prevArtist = "Artist", prevArt = "cover",
                title = "Song", artist = "Artist", art = null,
                stopped = false,
            ),
        )
        assertNull(
            CarPlayNowPlayingLogic.publishedArtAfterUpdate(
                prevTitle = "Song", prevArtist = "Artist", prevArt = "cover",
                title = "Other", artist = "Artist", art = null,
                stopped = false,
            ),
        )
        assertNull(
            CarPlayNowPlayingLogic.publishedArtAfterUpdate(
                prevTitle = "Song", prevArtist = "Artist", prevArt = "cover",
                title = "Song", artist = "Artist", art = null,
                stopped = true,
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

    @Test
    fun missingPlaybackStatusKeepsPreviousPlayState() {
        assertFalse(
            CarPlayNowPlayingLogic.playbackStatusPresent(
                getterSucceeded = false,
                status = null,
                title = "Song",
                artist = "Artist",
                album = "Album",
                durationMs = 180_000L,
                elapsedMs = 12_000L,
                hasArtwork = false,
            ),
        )
        assertTrue(
            CarPlayNowPlayingLogic.playingAfterUpdate(
                statusPresent = false,
                status = 0,
                previousPlaying = true,
                trackChanged = false,
                positionAdvanced = false,
            ),
        )
        assertFalse(
            CarPlayNowPlayingLogic.playingAfterUpdate(
                statusPresent = false,
                status = 0,
                previousPlaying = false,
                trackChanged = false,
                positionAdvanced = false,
            ),
        )
    }

    @Test
    fun artworkOnlyPayloadDoesNotDefaultToPaused() {
        assertFalse(
            CarPlayNowPlayingLogic.playbackStatusPresent(
                getterSucceeded = true,
                status = 0,
                title = "",
                artist = "",
                album = "",
                durationMs = 0L,
                elapsedMs = 0L,
                hasArtwork = true,
            ),
        )
        assertTrue(
            CarPlayNowPlayingLogic.playingAfterUpdate(
                statusPresent = false,
                status = 0,
                previousPlaying = true,
                trackChanged = false,
                positionAdvanced = false,
            ),
        )
    }

    @Test
    fun explicitPausedStatusWins() {
        assertTrue(
            CarPlayNowPlayingLogic.playbackStatusPresent(
                getterSucceeded = true,
                status = 0,
                title = "Song",
                artist = "Artist",
                album = "Album",
                durationMs = 180_000L,
                elapsedMs = 12_000L,
                hasArtwork = false,
            ),
        )
        assertFalse(
            CarPlayNowPlayingLogic.playingAfterUpdate(
                statusPresent = true,
                status = 0,
                previousPlaying = true,
                trackChanged = false,
                positionAdvanced = true,
            ),
        )
    }

    @Test
    fun newTrackOrAdvancingPositionInfersPlayingWhenStatusMissing() {
        assertTrue(
            CarPlayNowPlayingLogic.playingAfterUpdate(
                statusPresent = false,
                status = 0,
                previousPlaying = false,
                trackChanged = true,
                positionAdvanced = false,
            ),
        )
        assertTrue(CarPlayNowPlayingLogic.positionAdvanced(previousElapsedMs = 4_000L, elapsedMs = 5_000L))
        assertTrue(
            CarPlayNowPlayingLogic.playingAfterUpdate(
                statusPresent = false,
                status = 0,
                previousPlaying = false,
                trackChanged = false,
                positionAdvanced = true,
            ),
        )
        assertFalse(CarPlayNowPlayingLogic.positionAdvanced(previousElapsedMs = 5_000L, elapsedMs = 5_000L))
    }

    @Test
    fun playPauseToggleDoesNotInvertIconUntilCallback() {
        assertTrue(CarPlayNowPlayingLogic.playingAfterToggleCommand(previousPlaying = true))
        assertFalse(CarPlayNowPlayingLogic.playingAfterToggleCommand(previousPlaying = false))
    }

    @Test
    fun reconnectIsGatedByReleaseConnectionAndBackoff() {
        assertFalse(
            CarPlayNowPlayingLogic.shouldAttemptReconnect(
                released = true,
                bridgeConnected = false,
                nowMs = 10_000L,
                retryAtMs = 0L,
                force = true,
            ),
        )
        assertFalse(
            CarPlayNowPlayingLogic.shouldAttemptReconnect(
                released = false,
                bridgeConnected = true,
                nowMs = 10_000L,
                retryAtMs = 0L,
                force = true,
            ),
        )
        assertFalse(
            CarPlayNowPlayingLogic.shouldAttemptReconnect(
                released = false,
                bridgeConnected = false,
                nowMs = 1_000L,
                retryAtMs = 2_000L,
                force = false,
            ),
        )
        assertTrue(
            CarPlayNowPlayingLogic.shouldAttemptReconnect(
                released = false,
                bridgeConnected = false,
                nowMs = 1_000L,
                retryAtMs = 2_000L,
                force = true,
            ),
        )
        assertTrue(
            CarPlayNowPlayingLogic.shouldAttemptReconnect(
                released = false,
                bridgeConnected = false,
                nowMs = 2_000L,
                retryAtMs = 2_000L,
                force = false,
            ),
        )
        assertEquals(4_000L, CarPlayNowPlayingLogic.nextBackoffMs(2_000L))
        assertEquals(30_000L, CarPlayNowPlayingLogic.nextBackoffMs(20_000L))
        assertEquals(2_000L, CarPlayNowPlayingLogic.resetBackoffMs())
    }
}
