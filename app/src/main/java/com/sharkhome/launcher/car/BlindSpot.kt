package com.sharkhome.launcher.car

import android.content.Context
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
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Blind-spot view: while an indicator is on, that side's camera shows in a corner of the instrument cluster (left
 * indicator = left camera, top-left corner; right = right camera, top-right corner).
 *
 * - Indicator: `light.turnSignal` (1 off, 2 left, 4 right, 6 hazards; steady while the bulbs flash), read every 150 ms.
 *   Hazards show nothing. Nothing in reverse or while the gear can't be read.
 * - Cameras: physical inputs 4 = left, 9 = right (the dash cam's Passenger / Driver side on this right-hand-drive car).
 *   Frames come from the dash cam's live stream (the recorder when it is recording, otherwise the live-only helper).
 *   The stream is kept open for [HOLD_MS] after the indicator goes off, so the next one shows at once.
 * - Drawn by [ClusterCamBox]. Like the widgets, the cluster only shows it while BYD's map is on Full.
 */
object BlindSpot {
    private const val TAG = "SharkCar"
    private const val HOLD_MS = 180_000L
    /** One missed or odd reading doesn't close the view; the indicator reads steady while the bulbs flash, so this can be short. */
    private const val LINGER_MS = 250L
    /** No answer from the car for this long counts as "indicator off", so the view can't stay up on an old reading. */
    private const val STALE_MS = 1_000L

    enum class Side(val cam: Cam, val label: String) { LEFT(Cam.PASSENGER, "Left"), RIGHT(Cam.DRIVER, "Right") }

    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled
    private val _large = MutableStateFlow(false)
    /** Large box (620 x 420 px) instead of the standard 564 x 382 px. */
    val large: StateFlow<Boolean> = _large

    private var appCtx: Context? = null
    private var shown: Side? = null
    private var lastWantMs = 0L
    private var holding = false
    private var releaseAtMs = 0L
    private var lastWhy: String? = null
    private val box = ClusterCamBox("blind spot")

    fun configure(ctx: Context, scope: CoroutineScope) {
        appCtx = ctx.applicationContext
        val sp = ctx.getSharedPreferences("cluster", Context.MODE_PRIVATE)
        _enabled.value = sp.getBoolean("blindSpot", true)
        _large.value = sp.getBoolean("blindSpotLarge", false)
        scope.whileOn(ctx.container.prefs, AppTab.CLUSTER, Dispatchers.Main, also = _enabled, onOff = { putAway() }) {
            while (true) {
                runCatching { step() }.onFailure {
                    Log.e(TAG, "blind spot: $it")
                    // Never leave a camera on the cluster because something went wrong.
                    runCatching { box.hide(fade = false) }
                    shown = null
                }
                delay(100)
            }
        }
    }

    fun setEnabled(ctx: Context, on: Boolean) {
        _enabled.value = on
        ctx.getSharedPreferences("cluster", Context.MODE_PRIVATE).edit().putBoolean("blindSpot", on).apply()
    }

    fun setLarge(ctx: Context, on: Boolean) {
        _large.value = on
        ctx.getSharedPreferences("cluster", Context.MODE_PRIVATE).edit().putBoolean("blindSpotLarge", on).apply()
    }

    private fun putAway() {
        shown = null
        if (holding) { holding = false; appCtx?.container?.dashcam?.releaseLive() }
        box.hide(fade = false)
    }

    /** Reads the indicator itself, so closing the view doesn't depend on the shared polling loop still running. */
    private suspend fun indicator(c: com.sharkhome.launcher.AppContainer): Int? {
        val sig = c.vehicle.codes.signals["light.turnSignal"] ?: return null
        val raw = withTimeoutOrNull(STALE_MS) {
            // On its own thread: a car service that has stopped answering must not hold up the time limit.
            c.scope.async(Dispatchers.IO) { runCatching { c.vehicle.read(sig).raw }.getOrNull() }.await()
        }
        return raw?.toInt()
    }

    private suspend fun step() {
        val ctx = appCtx ?: return
        val c = ctx.container
        val r = c.vehicle.readings.value
        // The shared reading opens the view; while it's up, the car is asked directly each time.
        val turn = if (shown != null) indicator(c) else r["light.turnSignal"]?.raw?.toInt()
        val gear = r["vehicle.gear"]?.raw?.toInt()   // 1 P, 2 R, 3 N, 4 D
        val side = when (turn) { 2 -> Side.LEFT; 4 -> Side.RIGHT; else -> null }
        val why = when {
            side == null -> null
            !_enabled.value -> "switched off"
            gear == null -> "the gear can't be read"
            gear == 2 -> "in reverse"
            else -> null
        }
        val want = if (why == null) side else null
        if (side != null && why != null && why != lastWhy) Log.e(TAG, "blind spot: ${side.label.lowercase()} indicator, not shown ($why)")
        lastWhy = why
        val now = SystemClock.uptimeMillis()
        if (want != null) lastWantMs = now

        // Keep the live stream open while showing and for a while after.
        val engine = c.dashcam
        if (want != null) {
            releaseAtMs = now + HOLD_MS
            if (!holding) { holding = true; engine.acquireLive() }
        } else if (holding && now >= releaseAtMs) { holding = false; engine.releaseLive() }

        val target = want ?: if (shown != null && now - lastWantMs < LINGER_MS) shown else null
        if (target != shown) {
            shown = target
            Log.e(TAG, "blind spot: ${target?.let { "${it.label.lowercase()} camera on the cluster (indicator $turn, gear $gear)" } ?: "off (indicator $turn)"}")
        }
        if (target != null) box.show(ctx, target.cam, rect(target), target.label, labelEnd = target == Side.RIGHT)
        else box.hide(fade = true)
    }

    /** The box in cluster display px (1920 x 720; BYD's own bars cover y < 160 and y > 600). */
    private fun rect(side: Side): IntArray {
        val w = if (_large.value) 620 else 564
        val h = if (_large.value) 420 else 382
        val top = 160 + (440 - h) / 2
        val left = if (side == Side.LEFT) 16 else 1920 - 16 - w
        return intArrayOf(left, top, w, h)
    }
}
