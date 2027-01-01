package com.sharkhome.launcher.car

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Client for BYD's Cabin Perception DMS settings: bind com.ts.appservice.settings/.SettingsService,
 * get the "dms" adapter, talk to IDmsSettingsService. Documented and car-tested on DiLink 5 by
 * Overdrive and byd-nag-killer. Values: 0 = off, 1 = on. Queries answer through a callback.
 *
 * Read-only from the watcher's point of view when [writesAllowed] is false. Catch everything.
 */
class DmsSettingsClient(private val ctx: Context) {

    @Volatile var monitoring: Int = UNKNOWN
        private set
    @Volatile var fatigue: Int = UNKNOWN
        private set
    @Volatile var attention: Int = UNKNOWN
        private set
    @Volatile var connected: Boolean = false
        private set
    @Volatile var lastError: String? = null
        private set

    @Volatile var writesAllowed: Boolean = true

    private var dms: IBinder? = null
    private var bound = false
    private val answers = AtomicInteger(0)

    private val callback = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(CALLBACK_DESCRIPTOR)
                return true
            }
            return try {
                data.enforceInterface(CALLBACK_DESCRIPTOR)
                val v = if (data.dataAvail() >= 4) data.readInt() else UNKNOWN
                when (code) {
                    1 -> monitoring = v
                    2 -> fatigue = v
                    3 -> attention = v
                }
                answers.incrementAndGet()
                reply?.writeNoException()
                true
            } catch (t: Throwable) {
                lastError = t.message ?: t.javaClass.simpleName
                false
            }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (service == null) {
                lastError = "settings service returned no binder"
                return
            }
            attach(service)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            dms = null
            connected = false
        }
    }

    @Synchronized
    fun connect(timeoutMs: Long = 2_000): Boolean {
        if (connected && dms?.isBinderAlive == true) return true
        disconnect()
        val intent = Intent(ADAPTER_DESCRIPTOR).setClassName(SETTINGS_PACKAGE, SETTINGS_SERVICE)
        val latch = CountDownLatch(1)
        val holder = arrayOfNulls<IBinder>(1)
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                holder[0] = service
                latch.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                dms = null
                connected = false
            }
        }
        return try {
            bound = ctx.bindService(intent, conn, Context.BIND_AUTO_CREATE)
            if (!bound) {
                lastError = "bindService returned false"
                return false
            }
            // Keep the connection that actually bound.
            boundConnection = conn
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                lastError = "timed out binding SettingsService"
                disconnect()
                return false
            }
            val root = holder[0] ?: run {
                lastError = "null settings binder"
                disconnect()
                return false
            }
            attach(root)
            connected
        } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            Log.e(TAG, "DMS settings bind failed: $t")
            false
        }
    }

    @Volatile private var boundConnection: ServiceConnection? = null

    private fun attach(root: IBinder) {
        try {
            val adapter = getAdapter(root) ?: run {
                lastError = "getAdapter(dms) returned null"
                return
            }
            subscribe(adapter)
            dms = adapter
            connected = true
            lastError = null
            query()
        } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            connected = false
        }
    }

    fun query() {
        val b = dms ?: return
        send(b, TX_QUERY_SWITCH, null)
        send(b, TX_QUERY_FATIGUE, null)
        send(b, TX_QUERY_ATTENTION, null)
    }

    fun setFatigue(on: Boolean): Boolean = set(TX_FATIGUE, DmsLogic.writeValue(on, DmsLogic.Encoding.SETTINGS))
    fun setAttention(on: Boolean): Boolean = set(TX_ATTENTION, DmsLogic.writeValue(on, DmsLogic.Encoding.SETTINGS))
    fun setMaster(on: Boolean): Boolean = set(TX_SWITCH, DmsLogic.writeValue(on, DmsLogic.Encoding.SETTINGS))

    fun snapshot(): Map<DmsLogic.Switch, Int?> = mapOf(
        DmsLogic.Switch.MASTER to monitoring.takeIf { it != UNKNOWN },
        DmsLogic.Switch.FATIGUE to fatigue.takeIf { it != UNKNOWN },
        DmsLogic.Switch.ATTENTION to attention.takeIf { it != UNKNOWN },
    )

    @Synchronized
    fun disconnect() {
        val b = dms
        dms = null
        connected = false
        if (b != null) runCatching { unsubscribe(b) }
        boundConnection?.let { runCatching { ctx.unbindService(it) } }
        boundConnection = null
        bound = false
    }

    private fun set(tx: Int, value: Int): Boolean {
        if (!writesAllowed) return false
        val b = dms ?: return false
        return send(b, tx, value)
    }

    private fun send(binder: IBinder, tx: Int, value: Int?): Boolean {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DMS_DESCRIPTOR)
            if (value != null) data.writeInt(value)
            binder.transact(tx, data, reply, 0)
            reply.readException()
            true
        } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            false
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun getAdapter(root: IBinder): IBinder? {
        // Overdrive: getAdapter("dms") tx 2. nag-killer: getSettingsAdapterService("dms") tx 2.
        for (token in listOf(ADAPTER_DESCRIPTOR, ADAPTER_DESCRIPTOR_ALT)) {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(token)
                data.writeString(ADAPTER_DMS)
                if (root.transact(TX_GET_ADAPTER, data, reply, 0)) {
                    reply.readException()
                    val b = reply.readStrongBinder()
                    if (b != null) return b
                }
            } catch (_: Throwable) {
            } finally {
                reply.recycle()
                data.recycle()
            }
        }
        // Named methods, if the Stub is on the classpath.
        return try {
            val desc = root.interfaceDescriptor ?: return null
            val stubName = "$desc\$Stub"
            val stub = try {
                Class.forName(stubName)
            } catch (_: ClassNotFoundException) {
                Class.forName(stubName, true, SystemApk.classLoader(ctx, SETTINGS_PACKAGE))
            }
            val iface = stub.getMethod("asInterface", IBinder::class.java).invoke(null, root) ?: return null
            val named = listOf("getAdapter", "getSettingsAdapterService", "getCarAdapterService")
            for (m in named) {
                val v = runCatching { Reflect.invoke(iface, m, listOf(ADAPTER_DMS)) }.getOrNull()
                if (v is IBinder) return v
            }
            null
        } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            null
        }
    }

    private fun subscribe(adapter: IBinder) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(DMS_DESCRIPTOR)
            data.writeStrongBinder(callback)
            adapter.transact(TX_SUBSCRIBE, data, null, IBinder.FLAG_ONEWAY)
        } finally {
            data.recycle()
        }
    }

    private fun unsubscribe(adapter: IBinder) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(DMS_DESCRIPTOR)
            data.writeStrongBinder(callback)
            adapter.transact(TX_UNSUBSCRIBE, data, null, IBinder.FLAG_ONEWAY)
        } finally {
            data.recycle()
        }
    }

    companion object {
        const val TAG = "SharkAdas"
        const val UNKNOWN = -1
        const val SETTINGS_PACKAGE = "com.ts.appservice.settings"
        const val SETTINGS_SERVICE = "com.ts.appservice.settings.SettingsService"
        const val ADAPTER_DESCRIPTOR = "com.ts.lib.settings.ISettingsAdapterService"
        const val ADAPTER_DESCRIPTOR_ALT = "com.ts.lib.settings.ISettingsAdapterService"
        const val DMS_DESCRIPTOR = "com.ts.lib.settings.dms.IDmsSettingsService"
        const val CALLBACK_DESCRIPTOR = "com.ts.lib.settings.dms.IDmsSettingsCallback"
        const val ADAPTER_DMS = "dms"
        const val TX_GET_ADAPTER = 2
        const val TX_SWITCH = 2
        const val TX_FATIGUE = 4
        const val TX_ATTENTION = 5
        const val TX_QUERY_SWITCH = 6
        const val TX_QUERY_FATIGUE = 7
        const val TX_QUERY_ATTENTION = 8
        const val TX_SUBSCRIBE = 11
        const val TX_UNSUBSCRIBE = 12
    }
}
