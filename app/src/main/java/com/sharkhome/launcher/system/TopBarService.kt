package com.sharkhome.launcher.system

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Hosts the top bar icon. An accessibility service may add TYPE_ACCESSIBILITY_OVERLAY windows, which are drawn above BYD's
 * status bar (a normal overlay is drawn underneath it and gets hidden). It also reads BYD's status bar (only
 * com.android.systemui, see res/xml/top_bar_service.xml) to find where its right-hand icon box starts, so the icon can sit
 * just left of it. That box grows leftwards as icons appear (hotspot, CarPlay, Bluetooth...).
 */
class TopBarService : AccessibilityService() {
    override fun onServiceConnected() { instance = this; onChange?.invoke() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) { onChange?.invoke() }
    override fun onInterrupt() {}
    override fun onUnbind(intent: android.content.Intent?): Boolean { if (instance === this) instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    /** Where BYD's top bar icons start, and the left edge of another app's icon window on the bar (if any). */
    data class Bar(val byd: Int?, val by: String?, val others: List<Int>)

    /**
     * Reads the status bar window. Slow (up to ~1 s on this head unit): call it off the main thread.
     * Returns null if no status bar window was found.
     */
    fun readBar(ownWindowLeft: Int?): Bar? {
        val r = Rect()
        var byd: Int? = null; var by: String? = null
        val others = mutableListOf<Int>()
        var found = false
        for (w in runCatching { windows }.getOrNull().orEmpty()) {
            w.getBoundsInScreen(r)
            if (r.top != 0 || r.height() > 100) continue
            if (w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) {
                // Another app's icon drawn the same way. Ours is skipped by its position.
                if (r.width() in 1..200 && (ownWindowLeft == null || kotlin.math.abs(r.left - ownWindowLeft) > 4)) others += r.left
                continue
            }
            val root = w.root ?: continue
            try {
                if (root.packageName != SYSTEMUI) continue
                found = true
                if (byd == null) for ((box, inner) in NAMES) {
                    val hit = seen(root, box, r) ?: inner?.let { seen(root, it, r) }
                    if (hit != null) { byd = hit; by = box; break }
                }
            } finally { runCatching { root.recycle() } }
        }
        return if (found || others.isNotEmpty()) Bar(byd, by, others) else null
    }

    private fun seen(root: android.view.accessibility.AccessibilityNodeInfo, id: String, r: Rect): Int? {
        val nodes = root.findAccessibilityNodeInfosByViewId("$SYSTEMUI:id/$id")
        try {
            val n = nodes.firstOrNull() ?: return null
            n.getBoundsInScreen(r)
            return if (n.isVisibleToUser && r.right > r.left) r.left else null
        } finally { nodes.forEach { runCatching { it.recycle() } } }
    }

    companion object {
        @Volatile var instance: TopBarService? = null
        /** Called (on the main thread) when the service connects or the status bar changes. */
        @Volatile var onChange: (() -> Unit)? = null
        private const val SYSTEMUI = "com.android.systemui"
        /**
         * BYD SystemUI view ids, tried in order (read 29 Dec 2026 on SOC_260811_S: ly_end is the right-hand icon box).
         * Each pair is a box and the icon inside it.
         */
        private val NAMES = listOf(
            "ly_end" to null, "ll_android_auto" to "img_android_auto_btn", "ll_carplay" to "img_carplay_btn",
            "sysui_icon_mute" to null, "ll_bt" to "img_bt_btn",
        )
    }
}
