package com.sharkhome.launcher.settings

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.SystemClock
import org.json.JSONObject

/**
 * SharkOS-CE's layout and settings as one JSON file, for the phone app to keep and put back.
 *
 * Pictures, recordings and paired phones are left out, and so is anything that only describes this install or this moment
 * (update checks, the weather cache, a Camp that is still running). Every value keeps its type, because Android's settings
 * store fails on a number read back as another kind.
 */
object SettingsBackup {
    const val FORMAT = "sharkos-backup-1"

    /** Settings that stay as they are on this install, by file. */
    private val LEAVE = mapOf(
        "sharkhome" to setOf(
            "companionOn", "setupDone", "helperHash", "lastUpdateCheckMs", "dismissedUpdateTag", "dismissedUpdateAlertTag", "supportShownBuild",
            "reopenAfterUpdateAt", "disabledInstallers", "weatherCacheJson", "weatherLastLat", "weatherLastLon", "wallpaper", "video", "carImage",
        ),
        "cluster" to emptySet(), "trail_mode" to emptySet(), "sound" to emptySet(), "startup" to emptySet(),
    )

    /** Files that mostly hold work in progress: only these are settings. */
    private val ONLY = mapOf(
        "camp" to setOf("steps", "brightness"),
        "dashcam" to setOf("flatLive", "flatPhotos", "photoGps", "topBarIcon", "saveMinutes", "storageGb", "storagePath", "cams", "quality", "startMode"),
    )

    private val FILES = LEAVE.keys + ONLY.keys

    fun included(file: String, key: String): Boolean = LEAVE[file]?.let { key !in it } ?: (ONLY[file]?.contains(key) == true)

    fun encode(files: Map<String, Map<String, Any?>>, version: String, at: Long): JSONObject {
        val out = JSONObject()
        files.forEach { (file, all) ->
            val o = JSONObject()
            all.toSortedMap().forEach { (k, v) ->
                if (!included(file, k)) return@forEach
                val typed = when (v) {
                    is Boolean -> "b" to v
                    is Int -> "i" to v
                    is Long -> "l" to v.toString()
                    is Float -> "f" to v.toString()
                    is String -> "s" to v
                    else -> return@forEach
                }
                o.put(k, JSONObject().put(typed.first, typed.second))
            }
            out.put(file, o)
        }
        return JSONObject().put("format", FORMAT).put("version", version).put("at", at).put("files", out)
    }

    /** Reads a backup back, refusing anything that isn't one. Settings this version doesn't take from a backup are skipped. */
    fun decode(o: JSONObject): Map<String, Map<String, Any>> {
        require(o.optString("format") == FORMAT) { "That isn't a SharkOS-CE backup" }
        val files = requireNotNull(o.optJSONObject("files")) { "The backup is damaged" }
        return files.keys().asSequence().filter { it in FILES }.associateWith { file ->
            val f = requireNotNull(files.optJSONObject(file)) { "The backup is damaged" }
            f.keys().asSequence().filter { included(file, it) }.associateWith { k ->
                val v = requireNotNull(f.optJSONObject(k)) { "The backup is damaged" }
                val type = v.keys().asSequence().singleOrNull()
                requireNotNull(when (type) {
                    "b" -> v.opt("b") as? Boolean
                    "i" -> (v.opt("i") as? Number)?.toInt()
                    "l" -> v.optString("l").toLongOrNull()
                    "f" -> v.optString("f").toFloatOrNull()
                    "s" -> v.opt("s") as? String
                    else -> null
                }) { "The backup is damaged" }
            }
        }
    }

    private fun open(ctx: Context, file: String): SharedPreferences = ctx.getSharedPreferences(file, Context.MODE_PRIVATE)

    fun read(ctx: Context, version: String): JSONObject = encode(FILES.associateWith { open(ctx, it).all }, version, System.currentTimeMillis())

    /** Replaces the settings on this install. Everything is checked first, so a bad backup changes nothing. */
    @SuppressLint("ApplySharedPref")
    fun write(ctx: Context, o: JSONObject) {
        val files = decode(o)
        files.forEach { (file, new) ->
            val now = open(ctx, file).all
            new.forEach { (k, v) -> val old = now[k]; require(old == null || old::class == v::class) { "The backup doesn't fit this version of SharkOS-CE" } }
        }
        files.forEach { (file, new) ->
            val sp = open(ctx, file); val e = sp.edit()
            sp.all.keys.filter { included(file, it) && it !in new }.forEach { e.remove(it) }
            new.forEach { (k, v) ->
                when (v) { is Boolean -> e.putBoolean(k, v); is Int -> e.putInt(k, v); is Long -> e.putLong(k, v); is Float -> e.putFloat(k, v); is String -> e.putString(k, v) }
            }
            check(e.commit()) { "The car couldn't save the settings" }
        }
    }

    /** Closes SharkOS-CE and opens it again. Much of it reads its settings only once, as it starts. */
    @SuppressLint("ScheduleExactAlarm", "MissingPermission")
    fun restart(ctx: Context) {
        val open = Intent(ctx, com.sharkhome.launcher.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val later = PendingIntent.getActivity(ctx, 77, open, PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alarms = ctx.getSystemService(AlarmManager::class.java)
        val at = SystemClock.elapsedRealtime() + 1_000
        // Newer Androids than the car's want a permission for an exact time. Close either way: running on would save the old settings over the restored ones.
        try { alarms.setExact(AlarmManager.ELAPSED_REALTIME, at, later) } catch (e: SecurityException) { alarms.set(AlarmManager.ELAPSED_REALTIME, at, later) }
        Runtime.getRuntime().exit(0)
    }
}
