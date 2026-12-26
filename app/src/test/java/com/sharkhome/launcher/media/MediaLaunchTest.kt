package com.sharkhome.launcher.media

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MediaLaunchTest {
    @Test
    fun searchOpensCarPlayWhenNowPlayingIsCarPlay() {
        assertEquals(
            MediaLaunch.Target.CarPlay,
            MediaLaunch.searchTarget(MediaRepository.CP_PKG, carPlayConnected = false, androidAutoConnected = true),
        )
    }

    @Test
    fun searchOpensAndroidAutoWhenNowPlayingIsAndroidAuto() {
        assertEquals(
            MediaLaunch.Target.AndroidAuto,
            MediaLaunch.searchTarget(MediaRepository.AA_PKG, carPlayConnected = true, androidAutoConnected = false),
        )
    }

    @Test
    fun searchLaunchesOrdinaryMusicPackage() {
        assertEquals(
            MediaLaunch.Target.Package("com.spotify.music"),
            MediaLaunch.searchTarget("com.spotify.music", carPlayConnected = true, androidAutoConnected = true),
        )
    }

    @Test
    fun searchOpensConnectedProjectionWhenNothingIsPlaying() {
        assertEquals(
            MediaLaunch.Target.CarPlay,
            MediaLaunch.searchTarget(null, carPlayConnected = true, androidAutoConnected = true),
        )
        assertEquals(
            MediaLaunch.Target.AndroidAuto,
            MediaLaunch.searchTarget(null, carPlayConnected = false, androidAutoConnected = true),
        )
    }

    @Test
    fun searchReportsNoneWhenIdleAndNoProjection() {
        assertEquals(
            MediaLaunch.Target.None,
            MediaLaunch.searchTarget(null, carPlayConnected = false, androidAutoConnected = false),
        )
        assertEquals("No music app active", MediaLaunch.NO_MUSIC_APP)
    }

    @Test
    fun sourceRowUsesProjectionActivities() {
        assertEquals(MediaLaunch.Target.CarPlay, MediaLaunch.sourceTarget("CarPlay"))
        assertEquals(MediaLaunch.Target.AndroidAuto, MediaLaunch.sourceTarget("Android Auto"))
        assertEquals(null, MediaLaunch.sourceTarget("Bluetooth"))
    }
}
