package com.sharkhome.launcher.media

/**
 * Pure CarPlay now-playing rules used by [MediaRepository]: disconnect debounce and artwork
 * retention. Kept free of Android types so JVM unit tests can cover them.
 */
object CarPlayNowPlayingLogic {
    /** Status polls that must report disconnected before now-playing is wiped. */
    const val DISCONNECT_MISSES_REQUIRED = 2

    fun nextDisconnectMisses(reportedConnected: Boolean, previousMisses: Int): Int =
        if (reportedConnected) 0 else previousMisses + 1

    fun shouldClearAfterMisses(
        consecutiveMisses: Int,
        required: Int = DISCONNECT_MISSES_REQUIRED,
    ): Boolean = consecutiveMisses >= required

    /**
     * True when title, artist, or album identifies a different track. Empty fields in the new
     * payload keep the previous value, matching CarPlay progress/state updates that omit metadata.
     */
    fun trackIdentityChanged(
        prevTitle: String,
        prevArtist: String,
        prevAlbum: String,
        title: String,
        artist: String,
        album: String,
    ): Boolean {
        val nextTitle = title.ifEmpty { prevTitle }
        val nextArtist = artist.ifEmpty { prevArtist }
        val nextAlbum = album.ifEmpty { prevAlbum }
        return nextTitle != prevTitle || nextArtist != prevArtist || nextAlbum != prevAlbum
    }

    /**
     * Artwork to keep after a now-playing update.
     *
     * New artwork always wins. A same-track progress/state update with no artwork keeps [previous].
     * A track change with no artwork clears the previous cover so the old album art cannot linger.
     */
    fun <T> artworkAfterUpdate(
        identityChanged: Boolean,
        hasNewArtwork: Boolean,
        decoded: T?,
        previous: T?,
    ): T? = when {
        hasNewArtwork -> decoded
        identityChanged -> null
        else -> previous
    }
}
