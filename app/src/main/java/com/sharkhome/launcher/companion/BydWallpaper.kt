package com.sharkhome.launcher.companion

import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import android.content.ComponentName
import android.os.Build
import com.sharkhome.launcher.system.LocalAdb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Puts a picture behind BYD's own home screen, and takes it away again.
 *
 * BYD's choice lives in its theme app (content provider, table "external": wallpaper_type 1 = photo carousel, 2 = animated,
 * 15 = time of day). BYD's launcher watches that row and switches the system wallpaper to match. For types 2 and 15 its home
 * screen is see-through to the system wallpaper, so [PictureWallpaper] shows there. Handing Android a picture file instead is
 * refused by BYD's security policy (SELinux; it surfaces as DeadSystemException and leaves a blank wallpaper), and choosing a
 * live wallpaper needs a permission only the adb shell has, so that one call goes over the head unit's own adb. A carousel is drawn by the launcher
 * on top of it, so that one is switched to animated first. Nothing of BYD's is deleted: writing the saved row back makes the
 * launcher restore the original by itself.
 */
class BydWallpaper(private val ctx: Context, private val adb: LocalAdb) {
    private val sp = ctx.getSharedPreferences("companion", Context.MODE_PRIVATE)
    private val file = File(ctx.filesDir, PictureWallpaper.FILE)
    private val lock = Mutex()

    val isCustom: Boolean get() = sp.contains(KEY_ROW) && file.isFile

    /** BYD's current choice, or null when its theme app can't be read (another firmware, or an emulator). */
    private fun row(): JSONObject? = runCatching {
        ctx.contentResolver.query(EXTERNAL, null, "_id = ?", arrayOf("1"), null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            JSONObject().apply { for (i in 0 until c.columnCount) put(c.getColumnName(i), c.getString(i) ?: "") }
        }
    }.onFailure { Log.e(TAG, "read BYD wallpaper row: $it") }.getOrNull()

    private fun writeRow(o: JSONObject) {
        val v = ContentValues()
        for (k in o.keys()) if (k in INT_COLUMNS) v.put(k, o.optString(k).toIntOrNull() ?: 0) else v.put(k, o.optString(k))
        ctx.contentResolver.insert(EXTERNAL, v) ?: error("BYD's theme app refused the change")
    }

    private fun sameChoice(a: JSONObject, b: JSONObject) =
        a.optString("wallpaper_type") == b.optString("wallpaper_type") && a.optString("res_id") == b.optString("res_id")

    /** Shows [jpeg] behind BYD's home screen. Throws with a readable message when it can't. */
    suspend fun set(jpeg: ByteArray) = withContext(Dispatchers.IO) {
        lock.withLock {
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, it) }
            require(size.outWidth in 1..MAX_SIDE && size.outHeight in 1..MAX_SIDE) { "That picture can't be read" }
            val now = row()
            // Keep the first original: a second picture must not save the first one's temporary row over it.
            val shownRow = sp.getString(KEY_SHOWN, null)?.let { JSONObject(it) }
            if (now != null && (!isCustom || shownRow == null || !sameChoice(now, shownRow))) sp.edit().putString(KEY_ROW, now.toString()).commit()
            else if (now == null && !sp.contains(KEY_ROW)) sp.edit().putString(KEY_ROW, "{}").commit()
            val tmp = File(file.path + ".tmp").apply { writeBytes(jpeg) }
            if (!tmp.renameTo(file)) { file.delete(); check(tmp.renameTo(file)) { "Couldn't save the picture" } }
            try { show(now) } catch (e: Exception) {
                // Nothing half done: back to BYD's own, and no picture remembered.
                Log.e(TAG, "wallpaper failed, putting BYD's back", e)
                undo()
                throw if (e is IllegalStateException) e else IllegalStateException("The car wouldn't change its wallpaper")
            }
        }
    }

    private val isOurs get() = WallpaperManager.getInstance(ctx).wallpaperInfo?.packageName == ctx.packageName

    private suspend fun show(now: JSONObject?) {
        var current = now
        if (now != null && now.optString("wallpaper_type") == TYPE_CAROUSEL) {
            current = JSONObject(now.toString()).put("wallpaper_type", TYPE_ANIMATED).put("res_id", ANIMATED_RES)
            writeRow(current)
            kotlinx.coroutines.delay(2_500) // the launcher swaps to its animated wallpaper first; ours has to land after it
        }
        if (now == null) file.inputStream().use { WallpaperManager.getInstance(ctx).setStream(it, null, false, WallpaperManager.FLAG_SYSTEM) }
        else if (isOurs) withContext(Dispatchers.Main) { PictureWallpaper.redraw() }
        else {
            // IWallpaperManager.setWallpaperComponent is call 3 on Android 11 (read from this head unit's framework).
            check(Build.VERSION.SDK_INT == 30) { "Changing the wallpaper isn't supported on this head unit" }
            val c = ComponentName(ctx, PictureWallpaper::class.java)
            val r = adb.shell("service call wallpaper 3 i32 1 s16 ${c.packageName} s16 ${c.className}")
            check(r.ok) { "SharkOS-CE isn't connected to the car's debugging. Check Settings › Permissions & ADB in the car." }
            var tries = 0
            while (!isOurs && tries++ < 20) kotlinx.coroutines.delay(150)
            check(isOurs) { "The car wouldn't change its wallpaper" }
        }
        sp.edit().putString(KEY_SHOWN, (current ?: JSONObject()).toString()).apply()
        Log.e(TAG, "custom wallpaper shown, BYD type ${now?.optString("wallpaper_type")}")
    }

    /** Puts BYD's own wallpaper back. */
    suspend fun restore() = withContext(Dispatchers.IO) {
        lock.withLock { undo() }
    }

    private suspend fun undo() {
        val saved = sp.getString(KEY_ROW, null) ?: return
        val o = JSONObject(saved)
        if (o.length() > 0) {
            writeRow(o)
            // A choice BYD's launcher doesn't act on would leave our empty picture up, so fall back to one it does.
            if (!goneWithin(3_000)) { writeRow(JSONObject(saved).put("wallpaper_type", TYPE_ANIMATED).put("res_id", ANIMATED_RES)); goneWithin(3_000) }
        } else WallpaperManager.getInstance(ctx).clear(WallpaperManager.FLAG_SYSTEM)
        sp.edit().remove(KEY_ROW).remove(KEY_SHOWN).commit()
        file.delete()
        Log.e(TAG, "BYD wallpaper restored: $saved")
    }

    private suspend fun goneWithin(ms: Long): Boolean {
        val end = android.os.SystemClock.elapsedRealtime() + ms
        while (isOurs) { if (android.os.SystemClock.elapsedRealtime() > end) return false; kotlinx.coroutines.delay(150) }
        return true
    }

    /**
     * Call when Android says the wallpaper changed. If someone picked another one in the car (BYD's album or Themes), that
     * wins and the phone's picture is forgotten. BYD's launcher putting its own back by itself doesn't count.
     */
    suspend fun changedOutside() = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!isCustom || isOurs) return@withLock
            val now = row() ?: return@withLock
            val shown = JSONObject(sp.getString(KEY_SHOWN, null) ?: return@withLock)
            if (WallpaperManager.getInstance(ctx).wallpaperInfo != null && sameChoice(now, shown)) return@withLock
            sp.edit().remove(KEY_ROW).remove(KEY_SHOWN).commit(); file.delete()
            Log.e(TAG, "another wallpaper was picked in the car, phone picture forgotten")
        }
    }

    /**
     * BYD's launcher applies its own choice again whenever it starts, so the picture is put back after start-up.
     * If a different wallpaper was picked in BYD's Themes since, that choice wins and ours is forgotten.
     */
    suspend fun reapplyAfterStart() = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!isCustom) return@withLock
            val shown = JSONObject(sp.getString(KEY_SHOWN, null) ?: return@withLock)
            val now = row()
            if (now != null && !sameChoice(now, shown)) {
                sp.edit().remove(KEY_ROW).remove(KEY_SHOWN).commit(); file.delete()
                return@withLock
            }
            // Standby force-stops this app, which makes Android drop its wallpaper too.
            if (now != null && !isOurs) runCatching { show(now) }.onFailure { Log.e(TAG, "reapply: $it") }
        }
    }

    private companion object {
        const val TAG = "SharkPhone"
        const val KEY_ROW = "bydWallpaper"
        const val KEY_SHOWN = "bydWallpaperShown"
        const val TYPE_CAROUSEL = "1"
        const val TYPE_ANIMATED = "2"
        /** One of BYD's animated wallpapers (the one this car came with), shown for a moment while leaving a carousel. */
        const val ANIMATED_RES = "100000013"
        const val MAX_SIDE = 8000
        val INT_COLUMNS = setOf("_id", "wallpaper_type", "res_id")
        val EXTERNAL: Uri = Uri.parse("content://com.byd.automultipletheme.ContentProvider/external")
    }
}
