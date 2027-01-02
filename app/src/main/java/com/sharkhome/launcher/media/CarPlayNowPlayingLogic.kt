package com.sharkhome.launcher.media

/**
 * Pure CarPlay now-playing and reconnect rules used by [MediaRepository].
 * Kept free of Android types so JVM unit tests can cover them.
 */
object CarPlayNowPlayingLogic {
    /** Status polls that must report disconnected before now-playing is wiped. */
    const val DISCONNECT_MISSES_REQUIRED = 2
    const val INIT_BACKOFF_START_MS = 2_000L
    const val INIT_BACKOFF_MAX_MS = 30_000L
    /** ThunderSoft NowPlayingInfo playback status: 1 = playing. */
    const val PLAYBACK_PLAYING = 1

    fun nextDisconnectMisses(reportedConnected: Boolean, previousMisses: Int): Int =
        if (reportedConnected) 0 else previousMisses + 1

    fun shouldClearAfterMisses(
        consecutiveMisses: Int,
        required: Int = DISCONNECT_MISSES_REQUIRED,
    ): Boolean = consecutiveMisses >= required

    /**
     * Wipe now-playing only on the poll that first confirms a disconnect.
     * Later disconnected polls must not keep calling clear, which previously
     * reset the miss counter and wiped state every other tick.
     */
    fun shouldClearOnDisconnectPoll(
        reportedConnected: Boolean,
        consecutiveMisses: Int,
        alreadyCleared: Boolean,
        required: Int = DISCONNECT_MISSES_REQUIRED,
    ): Boolean = !reportedConnected && !alreadyCleared && shouldClearAfterMisses(consecutiveMisses, required)

    /**
     * True when title, artist, or album identifies a different track.
     *
     * Empty fields in the new payload keep the previous value. Filling in a previously empty
     * artist or album is metadata for the same track, not a skip: CarPlay often sends title+art
     * first, then a later callback with album/artist and no cover.
     */
    fun trackIdentityChanged(
        prevTitle: String,
        prevArtist: String,
        prevAlbum: String,
        title: String,
        artist: String,
        album: String,
    ): Boolean = fieldChanged(prevTitle, title) || fieldChanged(prevArtist, artist) || fieldChanged(prevAlbum, album)

    /** A non-empty incoming value that disagrees with a non-empty previous value. */
    fun fieldChanged(prev: String, next: String): Boolean =
        next.isNotEmpty() && prev.isNotEmpty() && next != prev

    /**
     * Artwork to keep after a now-playing update.
     *
     * New decoded artwork always wins. A same-track update with no artwork, or with artwork
     * that failed to decode, keeps [previous]. A track change with no usable artwork clears
     * the previous cover so the old album art cannot linger.
     */
    fun <T> artworkAfterUpdate(
        identityChanged: Boolean,
        hasNewArtwork: Boolean,
        decoded: T?,
        previous: T?,
    ): T? = when {
        hasNewArtwork && decoded != null -> decoded
        identityChanged -> null
        else -> previous
    }

    /**
     * Keep the last cover on the published now-playing card when a later source update for the
     * same title/artist has no art. Clear only when the track changes or playback stops.
     */
    fun <T> publishedArtAfterUpdate(
        prevTitle: String?,
        prevArtist: String?,
        prevArt: T?,
        title: String,
        artist: String,
        art: T?,
        stopped: Boolean,
    ): T? {
        if (art != null) return art
        if (stopped) return null
        if (prevArt == null) return null
        val sameTrack = !trackIdentityChanged(
            prevTitle.orEmpty(), prevArtist.orEmpty(), "",
            title, artist, "",
        )
        return if (sameTrack) prevArt else null
    }

    /**
     * Artwork-only callbacks often omit playback status (or leave the default 0). Treat those
     * payloads as missing status so a cover update cannot flip a playing track to paused.
     */
    fun playbackStatusPresent(
        getterSucceeded: Boolean,
        status: Int?,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        elapsedMs: Long,
        hasArtwork: Boolean,
    ): Boolean {
        if (!getterSucceeded || status == null) return false
        val artworkOnly = title.isEmpty() && artist.isEmpty() && album.isEmpty() &&
            durationMs <= 0L && elapsedMs <= 0L && hasArtwork
        if (artworkOnly && status != PLAYBACK_PLAYING) return false
        return true
    }

    /**
     * Resolve play/pause from a now-playing payload.
     *
     * An explicit status wins. A missing status keeps [previousPlaying], unless a new track
     * or an advancing playback position arrived — those updates usually mean audio is running.
     */
    fun playingAfterUpdate(
        statusPresent: Boolean,
        status: Int,
        previousPlaying: Boolean,
        trackChanged: Boolean,
        positionAdvanced: Boolean,
    ): Boolean = when {
        statusPresent -> status == PLAYBACK_PLAYING
        trackChanged || positionAdvanced -> true
        else -> previousPlaying
    }

    fun positionAdvanced(previousElapsedMs: Long, elapsedMs: Long): Boolean =
        elapsedMs > 0L && elapsedMs > previousElapsedMs

    /**
     * Play/pause on CarPlay is HID toggle 64. The icon must follow the next now-playing
     * callback instead of inverting immediately, or a missed callback leaves it out of phase.
     */
    fun playingAfterToggleCommand(previousPlaying: Boolean): Boolean = previousPlaying

    fun shouldAttemptReconnect(
        released: Boolean,
        bridgeConnected: Boolean,
        nowMs: Long,
        retryAtMs: Long,
        force: Boolean,
    ): Boolean {
        if (released) return false
        if (bridgeConnected) return false
        if (!force && nowMs < retryAtMs) return false
        return true
    }

    fun nextBackoffMs(
        currentMs: Long,
        maxMs: Long = INIT_BACKOFF_MAX_MS,
    ): Long = (currentMs * 2).coerceAtMost(maxMs)

    fun resetBackoffMs(): Long = INIT_BACKOFF_START_MS
}
