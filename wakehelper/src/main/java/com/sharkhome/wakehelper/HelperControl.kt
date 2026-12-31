package com.sharkhome.wakehelper

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log

/**
 * Turns the helper's own wake components on or off. The control receiver stays enabled so SharkOS-CE
 * can switch the helper back on without ADB.
 */
object HelperControl {
    const val PREFS = "wakehelper"
    const val KEY_ENABLED = "enabled"
    const val ACTION_SET = "com.sharkhome.wakehelper.SET_ENABLED"
    const val ACTION_STATUS = "com.sharkhome.wakehelper.STATUS"
    const val EXTRA_ENABLED = "enabled"
    const val EXTRA_RUNNING = "running"
    const val EXTRA_SUPPORTED = "supported"
    const val CONTROL_CLASS = "com.sharkhome.wakehelper.ControlReceiver"

    fun isEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(ctx: Context, enabled: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply()
        val pm = ctx.packageManager
        val flags = PackageManager.DONT_KILL_APP
        val state = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        listOf(
            ComponentName(ctx, WakeService::class.java),
            ComponentName(ctx, StartReceiver::class.java),
            ComponentName(ctx, BootReceiver::class.java),
        ).forEach { cn ->
            runCatching { pm.setComponentEnabledSetting(cn, state, flags) }
                .onFailure { Log.e(WakeService.TAG, "component ${cn.className} -> $enabled failed", it) }
        }
        // Keep the control receiver reachable even when everything else is off.
        runCatching {
            pm.setComponentEnabledSetting(
                ComponentName(ctx, ControlReceiver::class.java),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                flags,
            )
        }
        if (enabled) {
            WakeService.start(ctx)
            Log.e(WakeService.TAG, "helper enabled")
        } else {
            runCatching { ctx.stopService(Intent(ctx, WakeService::class.java)) }
            Log.e(WakeService.TAG, "helper disabled; service stopped")
        }
    }
}
