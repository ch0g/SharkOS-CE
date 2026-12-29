package com.sharkhome.launcher.car

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.sharkhome.launcher.container
import com.sharkhome.launcher.dashcam.Cam

/**
 * One live camera box on the instrument cluster (used by [BlindSpot] and [HomeCamera]).
 *
 * Drawn on the cluster widgets window when it is up (above the widgets), otherwise in a small window of its own on the
 * cluster display. Positions are in cluster display px (1920 x 720; BYD's own bars cover y < 160 and y > 600). Frames come
 * from the dash cam live stream; the owner holds the stream (acquireLive / releaseLive). Main thread only.
 */
class ClusterCamBox(private val name: String) {
    private var box: View? = null
    private var boxHost: FrameLayout? = null
    private var ownWm: WindowManager? = null
    private var shownKey: String? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    val showing: Boolean get() = box != null

    /**
     * Shows [cam] in [rect] (left, top, width, height) with [label], or keeps it if already showing the same; moves it to the
     * widgets window when that comes or goes.
     */
    fun show(ctx: Context, cam: Cam, rect: IntArray, label: String, labelEnd: Boolean) {
        val key = "${cam.folder}|${rect.joinToString()}|$label"
        val root = TestLabBridge.clusterRoot
        val wrongHost = (boxHost != null && boxHost !== root) || (ownWm != null && root != null)
        if (key == shownKey && box != null && !wrongHost) return
        hide(fade = false)
        val (l, t, w, h) = rect.toList()
        if (root != null && root.width > 0) {
            val s = root.width / 1920f
            val v = build(root.context, cam, label, labelEnd)
            val lp = FrameLayout.LayoutParams((w * s).toInt(), (h * s).toInt()).apply { leftMargin = (l * s).toInt(); topMargin = (t * s).toInt() }
            root.addView(v, lp)   // last child: above the widgets
            box = v; boxHost = root
        } else {
            val dm = ctx.getSystemService(DisplayManager::class.java) ?: return
            val display = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull() ?: dm.getDisplay(1) ?: return
            if (!android.provider.Settings.canDrawOverlays(ctx)) return
            val dctx = ctx.createDisplayContext(display)
            val wm = dctx.getSystemService(WindowManager::class.java) ?: return
            val s = dctx.resources.displayMetrics.widthPixels / 1920f
            val v = build(dctx, cam, label, labelEnd)
            val lp = WindowManager.LayoutParams(
                (w * s).toInt(), (h * s).toInt(), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                // See-through, so the fade-out ends on the cluster's own picture. An opaque window faded to a black box instead.
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or Gravity.START; x = (l * s).toInt(); y = (t * s).toInt(); title = "SharkOS-CE $name" }
            if (runCatching { wm.addView(v, lp) }.onFailure { Log.e("SharkCar", "$name window failed: $it") }.isFailure) return
            box = v; ownWm = wm
        }
        shownKey = key
        box?.let { v -> v.alpha = 0f; v.animate().alpha(1f).setDuration(FADE_IN_MS).start() }
    }

    fun hide(fade: Boolean) {
        val v = box ?: return
        val host = boxHost; val wm = ownWm
        box = null; boxHost = null; ownWm = null; shownKey = null
        var dropped = false
        val drop = {
            if (!dropped) {
                dropped = true
                v.animate().cancel()
                if (host != null) runCatching { host.removeView(v) }
                if (wm != null) runCatching { wm.removeViewImmediate(v) }
            }
        }
        if (fade && v.isAttachedToWindow) {
            v.animate().alpha(0f).setDuration(FADE_OUT_MS).start()
            // Removed on a timer, not when the animation says it finished: that never comes if the animation is interrupted.
            main.postDelayed({ drop() }, FADE_OUT_MS + 50)
        } else drop()
    }

    private fun build(ctx: Context, cam: Cam, label: String, labelEnd: Boolean): View {
        val theme = TestLabBridge.frame.value.theme
        val radius = 18f * ctx.resources.displayMetrics.widthPixels / 1920f
        return FrameLayout(ctx).apply {
            setBackgroundColor(Color.BLACK)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, o: Outline) { o.setRoundRect(0, 0, view.width, view.height, radius) }
            }
            clipToOutline = true
            addView(com.sharkhome.launcher.ui.screens.newLiveStreamView(ctx, ctx.container.dashcam, cam, fill = true), FrameLayout.LayoutParams(-1, -1))
            // Accent frame, and the name in a dark pill at a bottom corner.
            foreground = GradientDrawable().apply { cornerRadius = radius; setStroke(4, theme.accent); setColor(Color.TRANSPARENT) }
            addView(TextView(ctx).apply {
                text = label
                setTextColor(theme.ink)
                textSize = 13f
                setPadding(14, 4, 14, 4)
                background = GradientDrawable().apply { cornerRadius = 40f; setColor(0xB3000000.toInt()) }
            }, FrameLayout.LayoutParams(-2, -2).apply {
                gravity = Gravity.BOTTOM or (if (labelEnd) Gravity.END else Gravity.START)
                setMargins(14, 14, 14, 14)
            })
        }
    }

    companion object {
        const val FADE_IN_MS = 150L
        const val FADE_OUT_MS = 300L
    }
}
