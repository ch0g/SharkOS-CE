package com.sharkhome.launcher.system

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.sharkhome.launcher.MainActivity
import com.sharkhome.launcher.container
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Back to SharkOS-CE after reversing. BYD's reverse camera (com.byd.avm) takes the screen in R; when it closes after
 * shifting out of R, BYD goes to its own Home screen, not the app that was showing (owner report, 29 Dec 2026).
 *
 * If SharkOS-CE was on screen when R came in, then after leaving R this watches the foreground app (usage stats, allowed
 * through the app's own shell): while BYD's camera app is in front it waits; once another app (BYD's Home) has taken over,
 * SharkOS-CE is brought back once. Only the first app after the camera counts (an app the driver opens later is left
 * alone), and it gives up after [WATCH_MS].
 *
 * Also sets which fast car readings keep updating while the app is in the background (see
 * VehicleRepository.backgroundFastKeys), for this, the cluster side camera and the home camera.
 */
object ReverseReturn {
    private const val TAG = "SharkCar"
    private const val WATCH_MS = 90_000L
    private val CAMERA_APPS = setOf("com.byd.avm", "com.ts.avm")

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled

    @Volatile private var resumed = false
    @Volatile private var pausedAt = 0L
    private var appCtx: Context? = null
    private var lastGear: Int? = null
    private var armed = false
    private var watchUntil = 0L
    private var triedGrant = false

    /** From MainActivity.onResume / onPause. */
    fun uiResumed(on: Boolean) { resumed = on; if (!on) pausedAt = SystemClock.uptimeMillis() }

    fun configure(ctx: Context, scope: CoroutineScope) {
        appCtx = ctx.applicationContext
        _enabled.value = ctx.getSharedPreferences("startup", Context.MODE_PRIVATE).getBoolean("reverseReturn", true)
        scope.launch(Dispatchers.Main) {
            while (true) {
                runCatching { step() }.onFailure { Log.e(TAG, "reverse return: $it") }
                delay(400)
            }
        }
    }

    fun setEnabled(ctx: Context, on: Boolean) {
        _enabled.value = on
        ctx.getSharedPreferences("startup", Context.MODE_PRIVATE).edit().putBoolean("reverseReturn", on).apply()
    }

    private suspend fun step() {
        val ctx = appCtx ?: return
        val c = ctx.container
        // Fast readings needed behind other apps.
        val keys = mutableSetOf<String>()
        val cluster = c.prefs.tabOn(com.sharkhome.launcher.settings.AppTab.CLUSTER)
        if (cluster && com.sharkhome.launcher.car.BlindSpot.enabled.value) keys += setOf("light.turnSignal", "vehicle.gear")
        if (cluster && com.sharkhome.launcher.car.HomeCamera.enabled.value) keys += setOf("vehicle.gear", "vehicle.speedKmh")
        if (_enabled.value) keys += "vehicle.gear"
        // These act on the gear and speed (start and stop recording, end Camp, the cluster's own widgets), so stale ones won't do.
        if (c.prefs.tabOn(com.sharkhome.launcher.settings.AppTab.DASHCAM)) keys += setOf("vehicle.gear", "vehicle.speedKmh")
        if (com.sharkhome.launcher.car.CampMode.state.value != com.sharkhome.launcher.car.CampMode.State.OFF) keys += "vehicle.gear"
        if (com.sharkhome.launcher.car.TestLabBridge.presenting.value) keys += setOf("vehicle.gear", "vehicle.speedKmh", "vehicle.powerKw")
        if (c.vehicle.backgroundFastKeys != keys) c.vehicle.backgroundFastKeys = keys

        if (!_enabled.value) { armed = false; watchUntil = 0L; return }
        val gear = c.vehicle.readings.value["vehicle.gear"]?.raw?.toInt()   // 1 P, 2 R, 3 N, 4 D
        val now = SystemClock.uptimeMillis()
        if (gear == 2 && lastGear != 2) {
            // BYD's camera can cover the app a moment before the gear reading changes.
            armed = resumed || now - pausedAt < 5000
            watchUntil = 0L
            if (armed) {
                val trailer = c.vehicle.readings.value["trailer.mode"]?.raw
                Log.e(TAG, "reverse return: in R with SharkOS-CE showing; will come back after the camera closes; trailer.mode=$trailer")
                Log.i("SharkStartup", "reverse-return armed gear=R trailer.mode=$trailer resumed=$resumed")
                ensureUsageAccess(ctx)
            }
        }
        if (gear != null && gear != 2 && lastGear == 2 && armed) watchUntil = now + WATCH_MS
        lastGear = gear ?: lastGear

        if (watchUntil == 0L) return
        if (now > watchUntil) { watchUntil = 0L; armed = false; Log.e(TAG, "reverse return: gave up (camera still up or no answer)"); return }
        if (resumed) { watchUntil = 0L; armed = false; return }   // already back
        val fg = withContext(Dispatchers.IO) { foreground(ctx) }
        when {
            fg == null -> return                     // can't tell yet (no usage access): keep waiting
            fg == ctx.packageName -> { watchUntil = 0L; armed = false }
            fg in CAMERA_APPS -> return              // BYD's camera still up (it may show the front camera in D)
            else -> {
                Log.e(TAG, "reverse return: $fg came up after the camera; bringing SharkOS-CE back")
                Log.i("SharkStartup", "reverse-return bringing SharkOS-CE back; foreground=$fg trailer.mode=${c.vehicle.readings.value["trailer.mode"]?.raw}")
                ctx.startActivity(Intent(ctx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                watchUntil = 0L; armed = false
            }
        }
    }

    /** The app most recently brought to the front in the last 2 minutes, or null if usage access isn't allowed. */
    private fun foreground(ctx: Context): String? {
        if (!hasUsageAccess(ctx)) return null
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return null
        val end = System.currentTimeMillis()
        val events = usm.queryEvents(end - 120_000, end)
        val e = UsageEvents.Event()
        var last: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last = e.packageName
        }
        return last
    }

    private fun hasUsageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java) ?: return false
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) == AppOpsManager.MODE_ALLOWED
    }

    /** Usage access is allowed through the app's own shell, once per run. */
    private suspend fun ensureUsageAccess(ctx: Context) {
        if (triedGrant || hasUsageAccess(ctx)) return
        triedGrant = true
        withContext(Dispatchers.IO) {
            val adb = ctx.container.adb
            runCatching { if (adb.state.value == LocalAdb.State.CONNECTED || adb.connect()) adb.shell("appops set ${ctx.packageName} GET_USAGE_STATS allow") }
        }
        Log.e(TAG, "reverse return: usage access ${if (hasUsageAccess(ctx)) "allowed" else "not allowed"}")
    }

    /** Called once at start so the first reverse doesn't wait for the grant. */
    fun prepare(ctx: Context, scope: CoroutineScope) {
        scope.launch { delay(30_000); if (_enabled.value) ensureUsageAccess(ctx.applicationContext) }
    }
}
