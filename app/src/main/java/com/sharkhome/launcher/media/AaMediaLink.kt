package com.sharkhome.launcher.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Binder
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.util.Log

/**
 * Second source of Android Auto now-playing: ThunderSoft's projection service
 * (com.ts.androidauto.projectionservice, action com.ts.androidauto.action.AndroidAutoService,
 * interface com.ts.androidauto.sdk.aidl.IAndroidAutoService). Raw binder calls, no SDK jar:
 * 11 = add an IMediaDataCallback, 21 = play status (1 playing), 35 = song (0 = none, else the song), 36 = position (s).
 * The callback pushes 1 = status, 2 = song, 3 = position. Song layout: title, album, artist, art path, duration (s),
 * art byte count + bytes.
 *
 * Used by MediaRepository only to fill what its main source (IAndroidAutoAppManager) leaves blank.
 */
internal class AaMediaLink(ctx: Context, private val onFrame: (Frame) -> Unit) {
    data class Frame(val title: String, val artist: String, val durationMs: Long, val positionMs: Long, val playing: Boolean, val art: Bitmap?, val artKey: String)

    private class Song(val title: String, val artist: String, val path: String, val durationS: Int, val image: ByteArray?)

    private val app = ctx.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("aa-media-link").apply { start() }
    private val io = Handler(thread.looper)
    @Volatile private var remote: IBinder? = null
    private var bound = false
    private var closed = false
    private var loggedFail = false
    private var pushStatus = 0
    private var pushPos = 0
    private var pushSong: Song? = null
    private var artKey = ""
    private var art: Bitmap? = null

    private val callback = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) { reply?.writeString(CALLBACK); return true }
            if (code !in 1..3) return super.onTransact(code, data, reply, flags)
            runCatching {
                runCatching { data.enforceInterface(CALLBACK) }.onFailure { data.setDataPosition(0) }
                if (data.dataAvail() >= 4) {
                    val v = data.readInt()
                    val song = if (code == 2 && v != 0) readSong(data) else null
                    io.post {
                        when (code) { 1 -> pushStatus = v; 2 -> if (song != null) pushSong = song; 3 -> pushPos = v }
                        emit(pushSong, pushStatus, pushPos)
                    }
                }
            }
            reply?.writeNoException()
            return true
        }
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (closed || service == null) return
            remote = service
            io.post {
                runCatching { call(service, ADD_LISTENER) }.onFailure { Log.e(TAG, "AA media link: no listener, polling ($it)") }
                poll()
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) { lost() }
        override fun onBindingDied(name: ComponentName?) { lost() }
        override fun onNullBinding(name: ComponentName?) { lost() }
    }

    init { main.post { bind() } }

    private fun bind() {
        if (closed || bound) return
        bound = runCatching { app.bindService(Intent(ACTION).setPackage(PKG), conn, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if (!bound) { runCatching { app.unbindService(conn) }; main.postDelayed({ bind() }, 30_000) }
    }

    private fun lost() {
        remote = null
        if (bound) { bound = false; runCatching { app.unbindService(conn) } }
        if (!closed) main.postDelayed({ bind() }, 10_000)
    }

    private fun poll() {
        val r = remote ?: return
        try {
            val song = call(r, MEDIA) as Song?
            val status = call(r, STATUS) as? Int ?: 0
            val pos = call(r, POSITION) as? Int ?: 0
            emit(song, status, pos)
            loggedFail = false
        } catch (t: Throwable) {
            if (!loggedFail) Log.e(TAG, "AA media link: poll failed ${t.javaClass.simpleName}")
            loggedFail = true
            if (!r.isBinderAlive) { main.post { lost() }; return }
        }
        if (remote === r) io.postDelayed({ poll() }, 1500)
    }

    private fun call(r: IBinder, code: Int): Any? {
        val d = Parcel.obtain(); val rep = Parcel.obtain()
        try {
            d.writeInterfaceToken(SERVICE)
            if (code == ADD_LISTENER) d.writeStrongBinder(callback)
            if (!r.transact(code, d, rep, 0)) throw IllegalStateException("unsupported $code")
            rep.setDataPosition(0)
            rep.readException()
            if (code == ADD_LISTENER) return null
            if (rep.dataAvail() < 4) return if (code == MEDIA) null else 0
            val v = rep.readInt()
            return if (code == MEDIA) (if (v != 0) readSong(rep) else null) else v
        } finally { d.recycle(); rep.recycle() }
    }

    private fun readSong(p: Parcel): Song {
        val title = p.readString().orEmpty()
        val album = p.readString().orEmpty()
        val artist = p.readString().orEmpty()
        val path = p.readString().orEmpty()
        val dur = p.readInt()
        val n = p.readInt()
        val img = if (n in 1 until 4_000_000 && p.dataAvail() >= n + 4) ByteArray(n).also { p.readByteArray(it) } else null
        return Song(title, artist.ifEmpty { album }, path, dur, img)
    }

    private fun emit(song: Song?, status: Int, posS: Int) {
        if (song == null && status != 1) return
        val s = song ?: Song("", "", "", 0, null)
        val key = "${s.title}|${s.artist}|${s.image?.size ?: 0}|${s.path}"
        if (key != artKey) {
            artKey = key
            art = runCatching {
                when {
                    s.image != null -> BitmapFactory.decodeByteArray(s.image, 0, s.image.size)
                    s.path.isNotEmpty() && java.io.File(s.path).isFile -> BitmapFactory.decodeFile(s.path)
                    else -> null
                }
            }.getOrNull()
        }
        val f = Frame(s.title.trim(), s.artist.trim(), s.durationS * 1000L, posS.coerceAtLeast(0) * 1000L, status == 1, art, key)
        main.post { if (!closed) onFrame(f) }
    }

    fun close() {
        closed = true
        main.removeCallbacksAndMessages(null)
        if (bound) { bound = false; runCatching { app.unbindService(conn) } }
        remote = null
        thread.quitSafely()
    }

    private companion object {
        const val TAG = "SharkCar"
        const val PKG = "com.ts.androidauto.projectionservice"
        const val ACTION = "com.ts.androidauto.action.AndroidAutoService"
        const val SERVICE = "com.ts.androidauto.sdk.aidl.IAndroidAutoService"
        const val CALLBACK = "com.ts.androidauto.sdk.aidl.IMediaDataCallback"
        const val ADD_LISTENER = 11
        const val STATUS = 21
        const val MEDIA = 35
        const val POSITION = 36
    }
}
