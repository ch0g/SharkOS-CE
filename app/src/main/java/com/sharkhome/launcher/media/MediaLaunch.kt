package com.sharkhome.launcher.media

/**
 * Where the media widget Search button and Source row should open.
 *
 * ThunderSoft CarPlay (`com.ts.carplay.app`) and Android Auto (`com.ts.androidauto.app`) have no
 * launcher icon, so [android.content.pm.PackageManager.getLaunchIntentForPackage] returns null.
 * Those packages must be opened through the explicit projection activities instead.
 */
object MediaLaunch {
    const val NO_MUSIC_APP = "No music app active"

    sealed class Target {
        data object CarPlay : Target()
        data object AndroidAuto : Target()
        data class Package(val pkg: String) : Target()
        data object None : Target()
    }

    /**
     * Search-button routing: prefer the current now-playing package, then a connected projection
     * session, otherwise [Target.None] so the UI can toast [NO_MUSIC_APP].
     */
    fun searchTarget(
        nowPlayingPkg: String?,
        carPlayConnected: Boolean,
        androidAutoConnected: Boolean,
    ): Target = when (nowPlayingPkg) {
        MediaRepository.CP_PKG -> Target.CarPlay
        MediaRepository.AA_PKG -> Target.AndroidAuto
        null, "" -> when {
            carPlayConnected -> Target.CarPlay
            androidAutoConnected -> Target.AndroidAuto
            else -> Target.None
        }
        else -> Target.Package(nowPlayingPkg)
    }

    /** Source-row routing for CarPlay / Android Auto; other sources stay with the app list. */
    fun sourceTarget(sourceName: String): Target? = when (sourceName) {
        "CarPlay" -> Target.CarPlay
        "Android Auto" -> Target.AndroidAuto
        else -> null
    }
}
