package com.sharkhome.launcher.car

import android.content.Context
import android.location.Location
import android.os.SystemClock
import android.util.Log
import com.sharkhome.launcher.container
import com.sharkhome.launcher.dashcam.Cam
import com.sharkhome.launcher.settings.AppTab
import com.sharkhome.launcher.settings.whileOn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Camera near home: arriving or leaving home (within [radiusM] of the saved spot, out of Park, at parking speed), the front
 * or rear camera shows in the middle of the instrument cluster, to help in the driveway and garage.
 *
 * - Home: saved from the GPS fix with "Set home here" (cluster prefs homeLat / homeLon).
 * - Shows in R, N or D (not P, so it isn't on all night in the garage), at up to [MAX_KMH] km/h, with a GPS fix less than
 *   30 s old. It goes away a little further out ([EXIT_EXTRA_M]) or faster ([EXIT_KMH]) so it doesn't flicker at the edge.
 * - Camera: follow the gear (rear in R, front otherwise), always front, or always rear.
 * - Drawn by [ClusterCamBox] in the middle of the cluster's visible area; the side camera ([BlindSpot]) uses the corners,
 *   so both can show at once.
 */
object HomeCamera {
    private const val TAG = "SharkCar"
    private const val MAX_KMH = 20.0
    private const val EXIT_KMH = 28.0
    private const val EXIT_EXTRA_M = 60f
    private const val FIX_MAX_AGE_NS = 30_000_000_000L
    val RADII = listOf(100, 200, 400)

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled
    /** 0 follows the gear (rear in R, front otherwise), 1 always front, 2 always rear. */
    private val _source = MutableStateFlow(0)
    val source: StateFlow<Int> = _source
    private val _radiusM = MutableStateFlow(200)
    val radiusM: StateFlow<Int> = _radiusM
    private val _home = MutableStateFlow<Pair<Double, Double>?>(null)
    val home: StateFlow<Pair<Double, Double>?> = _home
    /** Live distance to home in metres (null without a fix or a home), for the settings row. */
    private val _distanceM = MutableStateFlow<Int?>(null)
    val distanceM: StateFlow<Int?> = _distanceM

    private var appCtx: Context? = null
    private var active = false
    private var holding = false
    private val box = ClusterCamBox("home camera")

    fun configure(ctx: Context, scope: CoroutineScope) {
        appCtx = ctx.applicationContext
        val sp = sp(ctx)
        _enabled.value = sp.getBoolean("homeCam", false)
        _source.value = sp.getInt("homeCamSource", 0).coerceIn(0, 2)
        _radiusM.value = sp.getInt("homeCamRadius", 200)
        if (sp.contains("homeLat")) _home.value = sp.getFloat("homeLat", 0f).toDouble() to sp.getFloat("homeLon", 0f).toDouble()
        // Also runs with the switch off while the Cluster tab is on, for the distance shown on its row.
        scope.whileOn(ctx.container.prefs, AppTab.CLUSTER, Dispatchers.Main, onOff = { putAway() }) {
            while (true) {
                runCatching { step() }.onFailure { Log.e(TAG, "home camera: $it") }
                delay(250)
            }
        }
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences("cluster", Context.MODE_PRIVATE)

    fun setEnabled(ctx: Context, on: Boolean) { _enabled.value = on; sp(ctx).edit().putBoolean("homeCam", on).apply() }
    fun setSource(ctx: Context, v: Int) { _source.value = v.coerceIn(0, 2); sp(ctx).edit().putInt("homeCamSource", _source.value).apply() }
    fun setRadius(ctx: Context, m: Int) { _radiusM.value = m; sp(ctx).edit().putInt("homeCamRadius", m).apply() }

    /** Saves where the ute is now as home. Returns false without a recent GPS fix. */
    fun setHomeHere(ctx: Context): Boolean {
        val f = freshFix(ctx) ?: return false
        _home.value = f.latitude to f.longitude
        // Floats keep ~1 m at these latitudes, plenty for a radius of 100 m or more.
        sp(ctx).edit().putFloat("homeLat", f.latitude.toFloat()).putFloat("homeLon", f.longitude.toFloat()).apply()
        Log.e(TAG, "home camera: home set (accuracy ${f.accuracy.toInt()} m)")
        return true
    }

    private fun freshFix(ctx: Context): Location? = ctx.container.motion.fix.value
        ?.takeIf { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < FIX_MAX_AGE_NS }

    private fun putAway() {
        active = false
        if (holding) { holding = false; appCtx?.container?.dashcam?.releaseLive() }
        box.hide(fade = false)
        _distanceM.value = null
    }

    private fun step() {
        val ctx = appCtx ?: return
        val c = ctx.container
        val r = c.vehicle.readings.value
        val gear = r["vehicle.gear"]?.raw?.toInt()   // 1 P, 2 R, 3 N, 4 D
        val fix = freshFix(ctx)
        val home = _home.value
        val dist = if (fix != null && home != null) FloatArray(1).also { Location.distanceBetween(fix.latitude, fix.longitude, home.first, home.second, it) }[0] else null
        _distanceM.value = dist?.toInt()
        val kmh = r["vehicle.speedKmh"]?.value ?: fix?.takeIf { it.hasSpeed() }?.speed?.times(3.6)

        val radius = _radiusM.value.toFloat()
        val inside = dist != null && (dist <= radius || (active && dist <= radius + EXIT_EXTRA_M))
        val slow = kmh != null && (kmh <= MAX_KMH || (active && kmh <= EXIT_KMH))
        val want = _enabled.value && inside && slow && gear != null && gear != 1
        if (want != active) {
            active = want
            Log.e(TAG, "home camera: ${if (want) "on" else "off"} (distance ${dist?.toInt()} m, ${kmh?.toInt()} km/h, gear $gear)")
        }
        if (want != holding) { holding = want; if (want) c.dashcam.acquireLive() else c.dashcam.releaseLive() }
        if (want) {
            val cam = when (_source.value) { 1 -> Cam.FRONT; 2 -> Cam.REAR; else -> if (gear == 2) Cam.REAR else Cam.FRONT }
            box.show(ctx, cam, RECT, "Home · ${if (cam == Cam.REAR) "Rear" else "Front"}", labelEnd = false)
        } else box.hide(fade = true)
    }

    /** Middle of the cluster's visible area (y 160-600), at the cameras' 1.48 shape, between the two side boxes. */
    private val RECT = intArrayOf(640, 164, 640, 432)
}
