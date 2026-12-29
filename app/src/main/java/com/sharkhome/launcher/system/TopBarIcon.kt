package com.sharkhome.launcher.system

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import com.sharkhome.launcher.MainActivity
import com.sharkhome.launcher.dashcam.DashCamEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A small SharkOS-CE icon in BYD's top bar, beside the Bluetooth/Wi-Fi icons. A red dot shows while the dash cam is
 * recording; tapping it brings the app to the front. Kept in step with the "Show icon in the top bar" setting.
 *
 * With [TopBarService] bound, the icon is an accessibility overlay drawn above BYD's bar, and its place is read from BYD's
 * status bar views (the right-hand icon box `ly_end`), right after the bar changes. Without it, the icon is a plain overlay
 * (under the bar) placed from a screenshot every 8 s.
 */
class TopBarIcon(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val engine: DashCamEngine,
    private val adb: LocalAdb,
) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var view: IconView? = null
    private var triedGrant = false
    private var lp: WindowManager.LayoutParams? = null
    @Volatile private var iconX = ICON_X
    private var viewAcc = false
    private var viewWm: WindowManager? = null

    // Rebinding the service (Android leaves it "crashed" after the car force-stops the app): every 15 s for the first
    // 4 tries, then every minute, instead of once per run.
    private var lastFix = 0L
    private var fixTries = 0

    // Reading BYD's bar: every 2 s for 6 s after a change, otherwise every 30 s.
    @Volatile private var followUntil = 0L
    @Volatile private var lastRead = 0L
    private val readNow = Channel<Unit>(Channel.CONFLATED)
    private var lastHow: String? = null

    fun start() {
        TopBarService.onChange = { follow() }
        scope.launch(Dispatchers.IO) {
            while (true) {
                withTimeoutOrNull(2000) { readNow.receive() }
                if (view == null) continue
                val now = SystemClock.elapsedRealtime()
                if (viewAcc) {
                    if (now < followUntil || now - lastRead >= 30_000) {
                        lastRead = now
                        runCatching { placeFromBar() }.onFailure { Log.e(TAG, "bar read: $it") }
                    }
                } else if (now - lastRead >= 8000) {
                    lastRead = now
                    runCatching { autoPlace() }.onFailure { Log.e(TAG, "auto place: $it") }
                }
            }
        }
        scope.launch(Dispatchers.Main) {
            while (true) {
                runCatching { sync() }.onFailure { Log.e(TAG, "top bar icon: $it") }
                delay(1000)
            }
        }
    }

    private fun follow() {
        followUntil = SystemClock.elapsedRealtime() + 6000
        readNow.trySend(Unit)
    }

    private suspend fun sync() {
        val want = engine.settings.value.topBarIcon
        if (!want) { remove(); return }
        val svc = TopBarService.instance
        if (svc == null) {
            // Turn the accessibility service on (or off and on again if Android marked it crashed), keeping any services
            // already enabled. Retried: the first try can come before Android has finished with the old process.
            val now = SystemClock.elapsedRealtime()
            if (now - lastFix >= if (fixTries < 4) 15_000 else 60_000) {
                lastFix = now; fixTries++
                withContext(Dispatchers.IO) { runCatching { enableService() }.onFailure { Log.e(TAG, "enable service: $it") } }
            }
        } else fixTries = 0
        // Moved between the two window kinds (service came or went): rebuild the icon.
        if (view != null && viewAcc != (svc != null)) remove()
        if (svc == null && !Settings.canDrawOverlays(ctx)) {
            // Display over other apps is allowed through the app's own shell if the user hasn't granted it yet (once per run).
            if (!triedGrant) {
                triedGrant = true
                withContext(Dispatchers.IO) {
                    runCatching { if (adb.state.value == LocalAdb.State.CONNECTED || adb.connect()) adb.shell("appops set ${ctx.packageName} SYSTEM_ALERT_WINDOW allow") }
                }
            }
            if (!Settings.canDrawOverlays(ctx)) return
        }
        val v = view ?: IconView(ctx).also { iv ->
            iv.setOnClickListener {
                ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }
            // The window is the full bar height so the whole column is tappable; the tile is drawn in its middle.
            val p = WindowManager.LayoutParams(
                WIN_W, BAR, if (svc != null) TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or Gravity.START; x = iconX; y = 0 }
            // Hidden (and not taking touches) while BYD's bar is hidden, e.g. a full-screen app or camera view.
            iv.setOnApplyWindowInsetsListener { vv, ins ->
                val sb = WindowInsets.Type.statusBars()
                val hidden = !ins.isVisible(sb) && ins.getInsetsIgnoringVisibility(sb).top > 0
                vv.post { setBarHidden(hidden) }
                ins
            }
            lp = p
            val w = svc?.getSystemService(WindowManager::class.java) ?: wm
            w.addView(iv, p)
            view = iv; viewWm = w; viewAcc = svc != null
            lastRead = 0L; follow()
            Log.e(TAG, "top bar icon shown at x=$iconX (${if (svc != null) "accessibility overlay, above the bar" else "plain overlay, under the bar"})")
        }
        v.recording = engine.status.value.running
    }

    /**
     * Reads BYD's status bar through the accessibility service. The icon goes [STEP] px left of BYD's right-hand icon box,
     * and further left past any other app's icon window already there. If the bar can't be read it stays where it is.
     */
    private suspend fun placeFromBar() {
        val svc = TopBarService.instance ?: return
        val bar = svc.readBar(lp?.x) ?: return
        val width = ctx.resources.displayMetrics.widthPixels
        val edge = bar.byd?.takeIf { it >= width / 4 }
        if (edge == null) { logHow(null, if (bar.byd == null) "BYD's icons not found" else "BYD's icons too far left (${bar.byd})"); return }
        var want = edge - STEP
        var moved = true
        while (moved) {
            moved = false
            for (o in bar.others) if (o < want + WIN_W && o + WIN_W > want) { want = o - STEP; moved = true }
        }
        want = want.coerceIn(0, width - WIN_W)
        logHow(want, "by ${bar.by}" + if (bar.others.isNotEmpty()) ", other icons at ${bar.others}" else "")
        if (want != iconX) {
            iconX = want
            withContext(Dispatchers.Main) { lp?.let { it.x = want; view?.let { v -> runCatching { (viewWm ?: wm).updateViewLayout(v, it) } } } }
        }
    }

    private fun logHow(x: Int?, how: String) {
        if (how == lastHow && (x == null || x == iconX)) return
        lastHow = how
        Log.e(TAG, "top bar icon ${if (x != null) "at x=$x" else "left at x=$iconX"} ($how)")
    }

    private fun setBarHidden(hidden: Boolean) {
        val v = view ?: return
        val p = lp ?: return
        v.visibility = if (hidden) View.INVISIBLE else View.VISIBLE
        val f = if (hidden) p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        if (f != p.flags) { p.flags = f; runCatching { (viewWm ?: wm).updateViewLayout(v, p) } }
        if (!hidden) follow()
    }

    /**
     * Fallback without the service: BYD's status bar is drawn above this window and its icons spread leftwards when more
     * appear, so screenshot the bar (through the app's own shell), find the leftmost BYD icon in the right-hand group, and sit
     * just to its left. Our own icon is ignored; a failed capture changes nothing.
     */
    private suspend fun autoPlace() {
        if (view == null || (adb.state.value != LocalAdb.State.CONNECTED && !adb.connect())) return
        val dir = ctx.getExternalFilesDir(null) ?: return
        val file = java.io.File(dir, "bar.png")
        adb.shell("screencap -p ${file.absolutePath}; chmod 644 ${file.absolutePath}")
        val bmp = android.graphics.BitmapFactory.decodeFile(file.absolutePath) ?: return
        try {
            if (bmp.width < 1800) return
            val own = iconX + (WIN_W - TILE) / 2
            val px = IntArray(bmp.width)
            val lit = BooleanArray(bmp.width)
            for (y in 20..64 step 3) {
                bmp.getPixels(px, 0, bmp.width, 0, y, bmp.width, 1)
                for (x in 0 until bmp.width) {
                    val p = px[x]
                    val r = (p shr 16) and 255; val g = (p shr 8) and 255; val b = p and 255
                    // BYD's icons are white or near-white; the bar can be see-through over a bright wallpaper (sky),
                    // so only light grey to white pixels count (a dimmed icon is light grey).
                    if (minOf(r, g, b) > 100 && maxOf(r, g, b) - minOf(r, g, b) < 20) lit[x] = true
                    // Bright, strongly coloured icons count too (another app's cyan icon, 5 Dec 2026).
                    else if (maxOf(r, g, b) > 170 && maxOf(r, g, b) - minOf(r, g, b) > 90) lit[x] = true
                }
            }
            for (x in (own - 6).coerceAtLeast(0)..(own + TILE + 6).coerceAtMost(bmp.width - 1)) lit[x] = false
            // Most of the bar lit means the capture caught a bright picture, not icons: leave the icon where it is.
            if ((300..1895).count { lit[it] } > 700) return
            var edge = -1
            var x = 1895
            while (x >= 300) {
                if (lit[x]) { if (edge < 0 || edge - x <= 110) edge = x else break }
                x--
            }
            if (edge < 0) return
            val want = (edge - 30 - TILE - (WIN_W - TILE) / 2).coerceIn(300, 1500)
            if (kotlin.math.abs(want - iconX) >= 10) {
                Log.e(TAG, "auto place: leftmost BYD icon at x=$edge -> icon x $iconX -> $want")
                iconX = want
                withContext(Dispatchers.Main) { lp?.let { it.x = want; view?.let { v -> runCatching { (viewWm ?: wm).updateViewLayout(v, it) } } } }
            }
        } finally { bmp.recycle() }
    }

    /** Android may list the service as pkg/.system.TopBarService or with the full class name: both are ours. */
    private fun isOurs(entry: String): Boolean = android.content.ComponentName.unflattenFromString(entry.trim())
        ?.let { it.packageName == ctx.packageName && it.className == TopBarService::class.java.name } == true

    private suspend fun enableService() {
        val comp = "${ctx.packageName}/${TopBarService::class.java.name}"
        if (ctx.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED) {
            // Granted to the app: no shell needed. Already listed but not bound means Android marked it crashed (the car
            // turning off stops the app) and won't bind it again until it is switched off and on, so take it out first.
            val cr = ctx.contentResolver
            val cur = Settings.Secure.getString(cr, "enabled_accessibility_services").orEmpty()
            val others = cur.split(":").filter { it.isNotBlank() && !isOurs(it) }
            if (cur.split(":").any { isOurs(it) }) { Settings.Secure.putString(cr, "enabled_accessibility_services", others.joinToString(":")); delay(500) }
            Settings.Secure.putString(cr, "enabled_accessibility_services", (others + comp).joinToString(":"))
            Settings.Secure.putInt(cr, "accessibility_enabled", 1)
            Log.e(TAG, "accessibility service enabled for the top bar icon (try $fixTries, settings)")
            return
        }
        if (adb.state.value != LocalAdb.State.CONNECTED && !adb.connect()) return
        val cur = adb.shell("settings get secure enabled_accessibility_services").output.trim().let { if (it == "null") "" else it }
        val others = cur.split(":").filter { it.isNotBlank() && !isOurs(it) }
        if (cur.split(":").any { isOurs(it) }) {
            adb.shell("settings put secure enabled_accessibility_services '${others.joinToString(":")}'")
            delay(500)
        }
        adb.shell("settings put secure enabled_accessibility_services '${(others + comp).joinToString(":")}'")
        adb.shell("settings put secure accessibility_enabled 1")
        Log.e(TAG, "accessibility service enabled for the top bar icon (try $fixTries, shell)")
    }

    private fun remove() {
        val v = view ?: return
        runCatching { (viewWm ?: wm).removeView(v) }
        view = null
    }

    private class IconView(ctx: Context) : View(ctx) {
        var recording = false
            set(value) { if (field != value) { field = value; invalidate() } }
        private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2F6FED.toInt() }
        private val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE5322D.toInt() }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 2f }
        private val clip = Path()
        private val launcher = runCatching { ctx.getDrawable(com.sharkhome.launcher.R.drawable.ic_launcher)?.mutate() }.getOrNull()

        init { contentDescription = "Open SharkOS-CE" }

        override fun onDraw(c: Canvas) {
            // The tile is TILE px square in the middle of the (taller, wider) window.
            val l = (width - TILE) / 2f; val t = (height - TILE) / 2f
            val w = TILE.toFloat(); val h = TILE.toFloat()
            c.save()
            c.translate(l, t)
            // The app's own launcher icon (adaptive: only its centre two thirds show), clipped to rounded corners.
            val ic = launcher
            if (ic != null) {
                c.save()
                clip.reset(); clip.addRoundRect(RectF(0f, 0f, w, h), 8f, 8f, Path.Direction.CW); c.clipPath(clip)
                val e = (w * 0.25f).toInt()
                ic.setBounds(-e, -e, w.toInt() + e, h.toInt() + e)
                ic.draw(c)
                c.restore()
            } else c.drawRoundRect(RectF(0f, 0f, w, h), 8f, 8f, bg)
            if (recording) {
                val r = w * 0.15f
                c.drawCircle(w - r - 1f, r + 1f, r, red)
                c.drawCircle(w - r - 1f, r + 1f, r, ring)
            }
            c.restore()
        }
    }

    companion object {
        private const val TAG = "SharkTopBar"
        private const val TYPE_ACCESSIBILITY_OVERLAY = 2032
        private const val TILE = 36          // px, same size as the other top bar icons
        private const val WIN_W = 60         // px, window width (the tile plus a margin to tap)
        private const val BAR = 84           // px, height of BYD's top bar
        private const val STEP = 72          // px from the left edge of the icon box (or another icon) to our window's left edge
        /** Left edge in px until the bar has been read (1112 sits clear of BYD's icons on the 1920 px screen). */
        private const val ICON_X = 1112
    }
}
