package com.sharkhome.launcher.car

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import com.sharkhome.launcher.settings.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Opt-in DMS, lane-keeping and safety-assist watcher. Polls readable getters every 1 s on a
 * background thread and logs only when a value changes. Optional watch-all mode also polls every
 * zero-arg int/boolean getter on DiPilot and ADAS. Stops when toggled off, and pauses after the
 * app has been in the background for [BACKGROUND_STOP_MS].
 */
class AdasWatcher(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val prefs: Prefs,
    private val carAdapter: CarAdapterBackend,
    private val bydAuto: BydAutoBackend,
    private val settings: DmsSettingsClient,
    private val dms: DmsController,
    private val lane: LaneController,
) {
    data class Live(val name: String, val value: String, val source: String)

    private val _enabled = MutableStateFlow(prefs.adasWatcher)
    val enabled: StateFlow<Boolean> = _enabled

    private val _watchAll = MutableStateFlow(prefs.adasWatchAll)
    val watchAll: StateFlow<Boolean> = _watchAll

    private val _live = MutableStateFlow<List<Live>>(emptyList())
    val live: StateFlow<List<Live>> = _live

    private val _status = MutableStateFlow("Off")
    val status: StateFlow<String> = _status

    private val logFile: AdasWatchLog? = ctx.getExternalFilesDir(null)?.let { AdasWatchLog(AdasWatchLog.dir(it)) }

    private val last = LinkedHashMap<String, String>()
    private var job: Job? = null
    private var pauseJob: Job? = null
    @Volatile var appVisible: Boolean = true
    @Volatile private var pausedForBackground = false

    fun startIfEnabled() {
        if (prefs.adasWatcher) setEnabled(true)
    }

    fun setEnabled(on: Boolean) {
        if (!on) emit("watcher toggled off")
        prefs.adasWatcher = on
        _enabled.value = on
        if (on) start() else stop("toggled off")
    }

    fun setWatchAll(on: Boolean) {
        prefs.adasWatchAll = on
        _watchAll.value = on
        emit(if (on) "watch all ADAS getters on" else "watch all ADAS getters off")
        if (_enabled.value && !pausedForBackground) snapshot(if (on) "watch-all on" else "watch-all off")
    }

    fun setUiVisible(visible: Boolean) {
        appVisible = visible
        if (!_enabled.value) return
        if (visible) {
            pauseJob?.cancel()
            if (pausedForBackground) {
                pausedForBackground = false
                start()
            }
        } else {
            pauseJob?.cancel()
            pauseJob = scope.launch(Dispatchers.IO) {
                delay(BACKGROUND_STOP_MS)
                if (!appVisible && _enabled.value) {
                    pausedForBackground = true
                    stop("backgrounded")
                    _status.value = "Paused (app in background)"
                }
            }
        }
    }

    fun snapshot(reason: String) {
        if (!_enabled.value || pausedForBackground) return
        scope.launch(Dispatchers.IO) { dumpSnapshot(reason) }
    }

    fun afterWrite(key: String, label: String) {
        if (key != DmsLogic.KEY && key != LANE_KEY) return
        snapshot("after $key $label")
        scope.launch(Dispatchers.IO) {
            delay(1_000)
            snapshot("1s after $key $label")
            delay(2_000)
            snapshot("3s after $key $label")
        }
    }

    fun beforeWrite(key: String, label: String) {
        if (!_enabled.value) return
        if (key != DmsLogic.KEY && key != LANE_KEY) return
        snapshot("before $key $label")
    }

    fun logWrite(line: String) {
        emit(line)
    }

    /** DMS controller logs every write; file only while the watcher is on. */
    fun appendIfOn(line: String) {
        if (_enabled.value) logFile?.append(line)
    }

    fun clearLog() {
        logFile?.clear()
        emit("log cleared")
    }

    fun share(ctx: Context) {
        val log = logFile ?: return
        log.flush()
        val files = log.snapshotFiles()
        if (files.isEmpty()) return
        val uris = ArrayList<android.net.Uri>()
        for (f in files) {
            uris.add(FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f))
        }
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).setType("text/plain").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(Intent.createChooser(send, "Share ADAS log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun logPresent(): Boolean = logFile?.snapshotFiles()?.isNotEmpty() == true

    /**
     * Copies the rolling log into public Downloads so `adb pull /sdcard/Download/` works.
     * Uses the same MediaStore Downloads insert as AppUpdater, then a direct `/sdcard/Download/` write.
     * Returns the saved path, or null if there was nothing to copy or both writes failed.
     */
    fun saveToDownloads(ctx: Context): String? {
        val log = logFile ?: return null
        log.flush()
        val bytes = log.concatenatedBytes()
        if (bytes.isEmpty()) return null
        val name = AdasWatchLog.exportFileName()
        mediaStoreSave(ctx, name, bytes)?.let { return it }
        return directSave(name, bytes)
    }

    private fun mediaStoreSave(ctx: Context, name: String, bytes: ByteArray): String? = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return null
        "${AdasWatchLog.DOWNLOADS_DIR}/$name"
    }.getOrNull()

    private fun directSave(name: String, bytes: ByteArray): String? = runCatching {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.isDirectory && !dir.mkdirs()) return null
        val out = File(dir, name)
        out.writeBytes(bytes)
        "${AdasWatchLog.DOWNLOADS_DIR}/$name"
    }.getOrNull()

    private fun start() {
        if (job?.isActive == true) return
        logFile?.start()
        last.clear()
        job = scope.launch(Dispatchers.IO) {
            settings.writesAllowed = true
            settings.connect()
            dumpSnapshot("start")
            _status.value = "Watching"
            while (isActive && _enabled.value && !pausedForBackground) {
                try { pollChanges() } catch (t: Throwable) { Log.e(TAG, "poll failed: $t") }
                delay(1_000)
            }
        }
    }

    private fun stop(reason: String) {
        job?.cancel()
        job = null
        emit("watcher stopped ($reason)")
        logFile?.stop()
        if (reason != "backgrounded") _status.value = "Off"
        _live.value = emptyList()
    }

    private fun dumpSnapshot(reason: String) {
        emit("snapshot $reason")
        emit(dms.pathNote())
        emit(lane.pathNote())
        val values = readAll()
        _live.value = values.map { Live(it.first, it.second, it.third) }
        for ((name, value, source) in values) {
            val key = "$name|$source"
            val prev = last[key]
            last[key] = value
            emit("$name ${prev ?: "—"}->$value  ($source)")
        }
        for (s in dms.samples()) {
            emit("dms.${s.sw.name.lowercase()} combined-read ${s.raw ?: "—"} on=${s.on} (${s.source ?: "none"})")
        }
    }

    private fun pollChanges() {
        settings.query()
        val values = readAll()
        _live.value = values.map { Live(it.first, it.second, it.third) }
        for ((name, value, source) in values) {
            val key = "$name|$source"
            val prev = last.put(key, value)
            if (prev != null && prev != value) emit("$name $prev->$value  ($source)")
            else if (prev == null) emit("$name —->$value  ($source)")
        }
    }

    private fun readAll(): List<Triple<String, String, String>> {
        val out = ArrayList<Triple<String, String, String>>()
        settings.connect(800)
        if (settings.connected) {
            settings.snapshot().forEach { (sw, raw) ->
                out.add(Triple("settings.${sw.name.lowercase()}", raw?.toString() ?: "—", "settings.IDmsSettingsService"))
            }
        } else {
            out.add(Triple("settings.service", "unreachable", settings.lastError ?: "not bound"))
        }
        for (g in AdasSignals.ALL) {
            val target = target(g) ?: continue
            for (m in g.methods) {
                if (Reflect.method(target, m, 0) == null) continue
                val value = try {
                    val v = Reflect.invoke(target, m, emptyList())
                    Reflect.toNumber(v)?.let { n -> if (n == n.toLong().toDouble()) n.toLong().toString() else n.toString() }
                        ?: (v?.toString() ?: "null")
                } catch (t: Throwable) {
                    "err:${t.javaClass.simpleName}"
                }
                out.add(Triple(g.name, value, "${g.backend}.${g.target}.$m"))
                break
            }
        }
        bydAuto.target("dms.BYDAutoDmsDevice")?.let { dmsDev ->
            val numeric = Reflect.methodsOf(dmsDev).filter {
                it.parameterTypes.isEmpty() && it.name.startsWith("get") &&
                    (it.returnType == Int::class.javaPrimitiveType || it.returnType == Integer::class.java)
            }
            if (numeric.isEmpty()) {
                out.add(Triple("dms.device", "no numeric getters", "bydauto.dms.BYDAutoDmsDevice"))
            }
        } ?: out.add(Triple("dms.device", "unavailable", bydAuto.failed()["dms.BYDAutoDmsDevice"] ?: "not loaded"))
        if (prefs.adasWatchAll) {
            pollAllGetters(out, "dipilot", bydAuto.target("dipilot.BYDAutoDiPilotDevice"), "bydauto.dipilot.BYDAutoDiPilotDevice")
            pollAllGetters(out, "adas", bydAuto.target("adas.BYDAutoADASDevice"), "bydauto.adas.BYDAutoADASDevice")
        }
        return out
    }

    /** Reflective dump of every zero-arg int/boolean getter. Throws are skipped, not logged. */
    private fun pollAllGetters(
        out: MutableList<Triple<String, String, String>>,
        device: String,
        target: Any?,
        sourcePrefix: String,
    ) {
        if (target == null) return
        for (m in Reflect.methodsOf(target)) {
            if (!AdasWatchAll.isPollable(m)) continue
            val value = try {
                val v = Reflect.invoke(target, m.name, emptyList())
                Reflect.toNumber(v)?.let { n -> if (n == n.toLong().toDouble()) n.toLong().toString() else n.toString() }
                    ?: (v?.toString() ?: "null")
            } catch (_: Throwable) {
                continue
            }
            out.add(Triple(AdasWatchAll.label(device, m.name), value, "$sourcePrefix.${m.name}"))
        }
    }

    private fun target(g: AdasSignals.Getter): Any? = when (g.backend) {
        "caradapter" -> carAdapter.target(g.target)
        else -> bydAuto.target(g.target)
    }

    private fun emit(line: String) {
        Log.e(TAG, line)
        if (_enabled.value) logFile?.append(line)
    }

    companion object {
        const val TAG = "SharkAdas"
        const val LANE_KEY = "advanced.laneAssist"
        const val BACKGROUND_STOP_MS = 60_000L
    }
}
