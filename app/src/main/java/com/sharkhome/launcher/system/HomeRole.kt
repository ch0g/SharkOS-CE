package com.sharkhome.launcher.system

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import com.sharkhome.launcher.container
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Makes SharkOS-CE the default Home app so BYD's Home key and the idle return land here.
 *
 * How it works today: Settings › Start-up runs `cmd package set-home-activity` through the
 * head unit's own ADB shell. A normal app cannot hold WRITE_SECURE_SETTINGS or change the
 * preferred home activity itself. The live Home app is read with PackageManager.resolveActivity.
 *
 * Why it reverts: the toggle never stored a preference — it only showed the live resolver
 * result. After a cold boot or crash BYD firmware puts `com.android.launcher3` back as Home.
 * Re-apply needs the same ADB shell used to set it.
 */
object HomeRole {
    private const val TAG = "SharkStartup"
    const val SHARK_HOME = "com.sharkhome.launcher/.MainActivity"
    const val BYD_HOME = "com.android.launcher3/.home.MainActivity"
    private const val DEBOUNCE_MS = 8_000L

    data class UiState(
        val wantHome: Boolean = false,
        val actuallyHome: Boolean = false,
        val message: String = "",
        val lastReappliedAt: Long = 0L,
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    @Volatile private var lastAttemptAt = 0L
    @Volatile private var applying = false

    fun isOurHome(ctx: Context): Boolean {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = ctx.packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        return resolved?.activityInfo?.packageName == ctx.packageName
    }

    fun refresh(ctx: Context): UiState {
        val prefs = ctx.container.prefs
        migratePref(ctx, prefs)
        val actual = isOurHome(ctx)
        val want = prefs.useSharkAsHome
        val current = _ui.value
        val message = when {
            !want && !actual -> "BYD launcher is Home"
            want && actual -> "Active"
            want && !actual && current.message.startsWith("Couldn't") -> current.message
            want && !actual -> "Reset by the car"
            else -> "SharkOS-CE is still Home; turn the switch off to give it back"
        }
        val next = current.copy(wantHome = want, actuallyHome = actual, message = message)
        _ui.value = next
        return next
    }

    suspend fun setWanted(ctx: Context, want: Boolean): UiState {
        val prefs = ctx.container.prefs
        prefs.useSharkAsHome = want
        return apply(ctx, want, reason = "toggle")
    }

    /**
     * When the user wants SharkOS-CE as Home, put it back if the car reset the preferred activity.
     * Does nothing when the switch is Off.
     */
    suspend fun heal(ctx: Context, reason: String): UiState {
        val prefs = ctx.container.prefs
        migratePref(ctx, prefs)
        if (!prefs.useSharkAsHome) {
            Log.i(TAG, "home role heal skipped ($reason); switch is off")
            return refresh(ctx)
        }
        if (isOurHome(ctx)) {
            Log.i(TAG, "home role already active ($reason)")
            return refresh(ctx)
        }
        return apply(ctx, want = true, reason = reason)
    }

    fun shouldHeal(wantHome: Boolean, actuallyHome: Boolean): Boolean = wantHome && !actuallyHome

    fun shouldSkipBecauseOff(wantHome: Boolean): Boolean = !wantHome

    private suspend fun apply(ctx: Context, want: Boolean, reason: String): UiState {
        val now = SystemClock.elapsedRealtime()
        if (applying || now - lastAttemptAt < DEBOUNCE_MS && reason != "toggle") {
            Log.i(TAG, "home role apply debounced ($reason)")
            return refresh(ctx)
        }
        applying = true
        lastAttemptAt = now
        try {
            val adb = ctx.container.adb
            val connected = adb.state.value == LocalAdb.State.CONNECTED || adb.connect()
            if (!connected) {
                val msg = "Couldn't re-apply: ADB isn't connected (Apps › Install apps / USB debugging)"
                Log.w(TAG, "home role $reason: $msg")
                _ui.value = refresh(ctx).copy(message = msg)
                return _ui.value
            }
            val target = if (want) SHARK_HOME else BYD_HOME
            val result = runCatching { adb.shell("cmd package set-home-activity $target") }.getOrNull()
            val actual = isOurHome(ctx)
            Log.i(TAG, "home role $reason target=$target exit=${result?.exitCode} out=${result?.output?.trim()} ourHome=$actual")
            val message = when {
                actual == want && want && reason != "toggle" ->
                    "Reset by the car — re-applied at ${clock()}"
                actual == want && want -> "Active"
                actual == want -> "BYD launcher is Home"
                result == null || !result.ok ->
                    "Couldn't re-apply: the head unit didn't accept set-home-activity"
                else -> "Couldn't re-apply: Home is still ${if (actual) "SharkOS-CE" else "BYD launcher"}"
            }
            val reapplied = if (actual && want && reason != "toggle") System.currentTimeMillis() else _ui.value.lastReappliedAt
            _ui.value = UiState(wantHome = want, actuallyHome = actual, message = message, lastReappliedAt = reapplied)
            return _ui.value
        } finally {
            applying = false
        }
    }

    private fun migratePref(ctx: Context, prefs: com.sharkhome.launcher.settings.Prefs) {
        if (prefs.hasUseSharkAsHome) return
        prefs.useSharkAsHome = isOurHome(ctx)
        Log.i(TAG, "home role migrated pref useSharkAsHome=${prefs.useSharkAsHome}")
    }

    private fun clock(): String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
}
