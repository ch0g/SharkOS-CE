package com.sharkhome.launcher.system

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import com.sharkhome.launcher.StartupService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Turns the wake helper (`tunein.player`) on or off from SharkOS-CE.
 *
 * Preferred path: a signature-protected explicit broadcast to the helper's always-enabled
 * ControlReceiver. The helper then enables or disables its own service and boot receivers
 * with PackageManager.setComponentEnabledSetting. That works for a normal app and does not
 * need ADB. Old helper builds without ControlReceiver cannot do this; the UI then asks
 * for a helper update. `pm disable-user` is only a fallback when local ADB is already up.
 */
object WakeHelperControl {
    private const val TAG = "SharkStartup"
    const val HELPER_PKG = StartupService.HELPER_PKG
    const val CONTROL_CLASS = "com.sharkhome.wakehelper.ControlReceiver"
    const val ACTION_SET = "com.sharkhome.wakehelper.SET_ENABLED"
    const val ACTION_STATUS = "com.sharkhome.wakehelper.STATUS"
    const val EXTRA_ENABLED = "enabled"
    const val EXTRA_SUPPORTED = "supported"
    /** Helper versionCode that first shipped ControlReceiver. */
    const val CONTROL_VERSION = 2

    data class Status(
        val installed: Boolean = false,
        val supported: Boolean = false,
        val enabled: Boolean = true,
        val versionCode: Int = 0,
        val note: String = "",
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    fun refresh(ctx: Context): Status {
        val next = read(ctx)
        _status.value = next
        return next
    }

    fun read(ctx: Context): Status {
        val pm = ctx.packageManager
        val pkg = runCatching { pm.getPackageInfo(HELPER_PKG, 0) }.getOrNull()
            ?: return Status(installed = false, enabled = false, note = "Wake helper is not installed")
        @Suppress("DEPRECATION")
        val version = pkg.versionCode
        val supported = version >= CONTROL_VERSION && hasControlReceiver(pm)
        if (!supported) {
            val enabled = helperLooksEnabled(pm)
            return Status(
                installed = true,
                supported = false,
                enabled = enabled,
                versionCode = version,
                note = "This helper is too old to switch from SharkOS-CE. Update the helper, or run: adb shell pm disable-user --user 0 tunein.player",
            )
        }
        val queried = queryStatus(ctx)
        val enabled = queried ?: helperLooksEnabled(pm)
        return Status(
            installed = true,
            supported = true,
            enabled = enabled,
            versionCode = version,
            note = if (enabled) "On" else "Off",
        )
    }

    suspend fun setEnabled(ctx: Context, enabled: Boolean, adb: LocalAdb? = null): Status = withContext(Dispatchers.IO) {
        val current = read(ctx)
        if (!current.installed) return@withContext current
        if (current.supported) {
            val ok = sendSet(ctx, enabled)
            if (ok) {
                val next = refresh(ctx)
                Log.i(TAG, "wake helper setEnabled=$enabled -> actual=${next.enabled}")
                return@withContext next
            }
            Log.w(TAG, "wake helper control broadcast failed")
        }
        if (adb != null) {
            val fallback = runCatching {
                if (adb.state.value != LocalAdb.State.CONNECTED) adb.connect()
                val cmd = if (enabled) "pm enable $HELPER_PKG" else "pm disable-user --user 0 tunein.player"
                adb.shell(cmd)
            }.getOrNull()
            Log.w(TAG, "wake helper ADB fallback ${fallback?.output?.trim()} exit=${fallback?.exitCode}")
        }
        refresh(ctx).let { status ->
            if (status.enabled != enabled) {
                status.copy(
                    note = if (!current.supported) current.note
                    else "Couldn't change the wake helper. Update the helper, or use ADB.",
                )
            } else status
        }.also { _status.value = it }
    }

    /** SharkOS-CE should start the helper only when it is installed and actually enabled. */
    fun shouldStartHelper(status: Status): Boolean = status.installed && status.enabled

    private fun hasControlReceiver(pm: PackageManager): Boolean =
        runCatching {
            pm.getReceiverInfo(ComponentName(HELPER_PKG, CONTROL_CLASS), 0)
            true
        }.getOrDefault(false)

    private fun helperLooksEnabled(pm: PackageManager): Boolean {
        val app = runCatching { pm.getApplicationEnabledSetting(HELPER_PKG) }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        if (app == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
            app == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
        ) {
            return false
        }
        val svc = runCatching {
            pm.getComponentEnabledSetting(ComponentName(HELPER_PKG, "com.sharkhome.wakehelper.WakeService"))
        }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        return svc != PackageManager.COMPONENT_ENABLED_STATE_DISABLED &&
            svc != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
    }

    private fun sendSet(ctx: Context, enabled: Boolean): Boolean {
        val latch = CountDownLatch(1)
        var ok = false
        val intent = Intent(ACTION_SET)
            .setClassName(HELPER_PKG, CONTROL_CLASS)
            .putExtra(EXTRA_ENABLED, enabled)
            .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
        return try {
            ctx.sendOrderedBroadcast(
                intent,
                "com.sharkhome.launcher.permission.WAKE",
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        ok = getResultExtras(true)?.getBoolean(EXTRA_SUPPORTED) == true || resultData != null
                        latch.countDown()
                    }
                },
                resultHandler(),
                0,
                null,
                null,
            )
            latch.await(1500, TimeUnit.MILLISECONDS)
            ok
        } catch (t: Throwable) {
            Log.w(TAG, "wake helper SET_ENABLED failed: ${t.message}")
            false
        }
    }

    private fun queryStatus(ctx: Context): Boolean? {
        val latch = CountDownLatch(1)
        var enabled: Boolean? = null
        val intent = Intent(ACTION_STATUS)
            .setClassName(HELPER_PKG, CONTROL_CLASS)
            .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
        return try {
            ctx.sendOrderedBroadcast(
                intent,
                "com.sharkhome.launcher.permission.WAKE",
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        val extras = getResultExtras(true)
                        if (extras?.getBoolean(EXTRA_SUPPORTED) == true) {
                            enabled = extras.getBoolean(EXTRA_ENABLED, resultCode == 1)
                        }
                        latch.countDown()
                    }
                },
                resultHandler(),
                0,
                null,
                null,
            )
            latch.await(1500, TimeUnit.MILLISECONDS)
            enabled
        } catch (t: Throwable) {
            Log.w(TAG, "wake helper STATUS failed: ${t.message}")
            null
        }
    }

    private fun resultHandler(): Handler {
        val thread = HandlerThread("wake-helper-ctl").apply { start() }
        return Handler(thread.looper)
    }
}
