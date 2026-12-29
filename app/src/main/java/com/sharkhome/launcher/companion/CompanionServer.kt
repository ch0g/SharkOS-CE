package com.sharkhome.launcher.companion

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Environment
import android.os.StatFs
import android.util.Log
import com.sharkhome.launcher.dashcam.Cam
import com.sharkhome.launcher.dashcam.DashCamEngine
import com.sharkhome.launcher.dashcam.Trip
import com.sharkhome.launcher.settings.AppTab
import com.sharkhome.launcher.settings.Prefs
import com.sharkhome.launcher.settings.SettingsBackup
import com.sharkhome.launcher.system.AppInstaller
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Collections
import java.util.concurrent.Semaphore
import javax.net.ssl.SSLSocket

/** A byte range asked for with an HTTP Range header, both ends included. */
data class ByteRange(val start: Long, val end: Long) { val length get() = end - start + 1 }

/** Parses "bytes=a-b", "bytes=a-" and "bytes=-n" for a file of [size] bytes. Null = send it all; throws when it can't be met. */
fun parseRange(header: String?, size: Long): ByteRange? {
    val m = Regex("""bytes=(\d*)-(\d*)""").matchEntire(header?.trim() ?: return null) ?: return null
    val (a, b) = m.destructured
    if (a.isEmpty() && b.isEmpty()) return null
    val r = if (a.isEmpty()) ByteRange((size - b.toLong()).coerceAtLeast(0), size - 1)
    else ByteRange(a.toLong(), (b.toLongOrNull() ?: (size - 1)).coerceAtMost(size - 1))
    require(r.start in 0 until size && r.end >= r.start) { "range" }
    return r
}

/** A file name that is safe to create in Download: no folders, no control or reserved characters, never hidden or empty. */
fun safeFileName(raw: String): String {
    val base = raw.substringAfterLast('/').substringAfterLast('\\')
        .map { if (it.code < 32 || it in "<>:\"|?*\u007f") '_' else it }.joinToString("").trim().trimStart('.').trim()
    if (base.length <= 120) return base.ifEmpty { "file" }
    val ext = base.substringAfterLast('.', "").take(10)
    return base.take(120 - ext.length - 1) + if (ext.isEmpty()) "" else ".$ext"
}

/** Splits "loop/<trip>/<camera>/<file>.mp4" and refuses anything else, so a request can only ever name a recording. */
fun clipPath(id: String): List<String>? {
    val p = id.split('/')
    if (p.size != 4 || p[0] !in setOf("loop", "saved")) return null
    if (!Regex("[A-Za-z0-9_-]{1,64}").matches(p[1]) || Cam.fromFolder(p[2]) == null) return null
    return p.takeIf { Regex("[A-Za-z0-9_-]{1,64}\\.mp4").matches(p[3]) }
}

/** A geo: link for an exact spot, a place by name, or both. */
fun placeUri(place: String, lat: Double, lon: Double): android.net.Uri = android.net.Uri.parse(placeLink(place, lat, lon))

fun placeLink(place: String, lat: Double, lon: Double): String {
    val name = java.net.URLEncoder.encode(place.trim().take(300), "UTF-8").replace("+", "%20")
    if (lat.isNaN() || lon.isNaN()) { require(name.isNotEmpty()) { "Which place?" }; return "geo:0,0?q=$name" }
    require(lat in -90.0..90.0 && lon in -180.0..180.0) { "That spot isn't on the map" }
    val at = String.format(java.util.Locale.US, "%.6f,%.6f", lat, lon)
    return "geo:$at?q=$at" + if (name.isEmpty()) "" else "($name)"
}

data class CompanionState(
    val running: Boolean = false,
    val address: String? = null,
    val code: String? = null,
    val codeSecondsLeft: Int = 0,
    val lastEvent: String? = null,
    val error: String? = null,
)

/**
 * The car's side of the SharkOS phone app: recordings to watch, files and places to receive, BYD's wallpaper, Home Assistant's
 * details, and a copy of the settings.
 *
 * Runs only while Settings › Phone app is switched on. Everything is TLS with a certificate the phone pins when it pairs, and
 * every request needs the token handed out at pairing. Only phones on the same local network are answered.
 */
class CompanionServer(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val prefs: Prefs,
    private val dashcam: DashCamEngine,
    adb: com.sharkhome.launcher.system.LocalAdb,
    private val nav: com.sharkhome.launcher.NavLauncher,
    private val ha: com.sharkhome.launcher.homeassistant.HaSetupServer,
    private val installer: () -> AppInstaller,
) {
    val phones = PairedPhones(ctx)
    val wallpaper = BydWallpaper(ctx, adb)
    private val identity by lazy { CompanionIdentity() }
    private val _state = MutableStateFlow(CompanionState())
    val state: StateFlow<CompanionState> = _state

    private val sp = ctx.getSharedPreferences("companion", Context.MODE_PRIVATE)
    private val slots = Semaphore(MAX_CONNECTIONS)
    private val open = Collections.synchronizedSet(HashSet<Socket>())

    @Volatile private var code: String? = null
    @Volatile private var codeTries = 0
    private var codeJob: kotlinx.coroutines.Job? = null

    /** Called once at start-up. */
    fun begin() {
        // Updating SharkOS-CE itself ends the app before it can tidy up after the phone's store.
        scope.launch(Dispatchers.IO) { sp.getString(KEY_TIDY, null)?.let { File(it).delete(); sp.edit().remove(KEY_TIDY).apply() } }
        scope.launch(Dispatchers.IO) {
            prefs.changes.map { prefs.companionOn }.distinctUntilChanged().collectLatest { on ->
                if (!on) { _state.value = CompanionState(); return@collectLatest }
                while (true) {
                    try { serve() } catch (e: IOException) { failed(e) } catch (e: java.security.GeneralSecurityException) { failed(e) }
                    delay(15_000)
                }
            }
        }
        // BYD's launcher sets its own wallpaper as it starts; ours goes back on after that.
        scope.launch(Dispatchers.IO) {
            for (wait in longArrayOf(2_000, 5_000, 13_000, 25_000)) {
                delay(wait)
                try { wallpaper.reapplyAfterStart() } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; Log.e(TAG, "wallpaper: $e") }
            }
        }
        @Suppress("DEPRECATION")
        ctx.registerReceiver(object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: android.content.Intent) { scope.launch { delay(1_500); runCatching { wallpaper.changedOutside() } } }
        }, android.content.IntentFilter(android.content.Intent.ACTION_WALLPAPER_CHANGED))
    }

    private fun failed(e: Exception) {
        Log.e(TAG, "server: $e")
        _state.value = CompanionState(error = "Couldn't start. Trying again shortly.")
    }

    private suspend fun serve() = coroutineScope {
        val ssl = identity.sslContext().socketFactory
        val server = bind()
        val ad = advertise(server.localPort)
        val addressJob = launch { while (true) { _state.value = _state.value.copy(running = true, error = null, address = lanIp()?.let { "$it:${server.localPort}" }); delay(5_000) } }
        // accept() can't be cancelled, only closed.
        val closer = launch { try { awaitCancellation() } finally { withContext(NonCancellable) { server.close(); synchronized(open) { open.toList() }.forEach { runCatching { it.close() } } } } }
        try {
            Log.e(TAG, "listening on ${server.localPort}")
            withContext(Dispatchers.IO) {
                while (!server.isClosed) {
                    val raw = server.accept()
                    val from = raw.inetAddress
                    if (!(from.isSiteLocalAddress || from.isLinkLocalAddress || from.isLoopbackAddress) || !slots.tryAcquire()) { raw.close(); continue }
                    open += raw
                    scope.launch(Dispatchers.IO) {
                        try {
                            raw.soTimeout = 30_000
                            (ssl.createSocket(raw, from.hostAddress, raw.port, true) as SSLSocket).use { s ->
                                s.useClientMode = false
                                s.enabledProtocols = s.supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
                                handle(s)
                            }
                        } catch (e: IOException) {
                            // The phone went away or stopped a video part way: normal.
                        } catch (t: Throwable) {
                            Log.e(TAG, "request failed", t)
                        } finally {
                            open -= raw; runCatching { raw.close() }; slots.release()
                        }
                    }
                }
            }
        } finally {
            runCatching { server.close() }
            ad(); addressJob.cancel(); closer.cancel()
            _state.value = _state.value.copy(running = false, address = null)
        }
    }

    private fun bind(): ServerSocket {
        var last: IOException? = null
        for (port in PORT until PORT + 6) try {
            return ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
        } catch (e: IOException) { last = e }
        throw last ?: IOException("no port")
    }

    /** Announces the car on the Wi-Fi so the phone finds it without an address. Returns the way to stop. */
    private fun advertise(port: Int): () -> Unit {
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return {}
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) { Log.e(TAG, "announced as ${i.serviceName}") }
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) { Log.e(TAG, "announce failed: $e") }
            override fun onServiceUnregistered(i: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) = Unit
        }
        val info = NsdServiceInfo().apply { serviceName = "Shark 6"; serviceType = SERVICE; this.port = port; setAttribute("id", identity.fingerprint.take(16)) }
        return if (runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }.isSuccess) ({ runCatching { nsd.unregisterService(l) } }) else ({})
    }

    private fun lanIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { i -> i.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.map { i.name to it.hostAddress } }
            // wlan0 is the Wi-Fi the car joined, wlan1 its own Android Auto hotspot.
            .minByOrNull { (n, _) -> when { n == "wlan0" -> 0; n.startsWith("wlan") -> 1; n.startsWith("eth") -> 2; else -> 3 } }?.second
    }.getOrNull()

    // Pairing

    fun startPairing() {
        codeJob?.cancel()
        codeTries = 0
        val c = CompanionCrypto.newCode()
        code = c
        codeJob = scope.launch {
            for (left in CODE_SECONDS downTo 1) { _state.value = _state.value.copy(code = c, codeSecondsLeft = left); delay(1_000) }
            endPairing()
        }
    }

    fun endPairing() {
        code = null
        _state.value = _state.value.copy(code = null, codeSecondsLeft = 0)
        codeJob?.cancel()
    }

    @Synchronized private fun pair(body: JSONObject): Pair<Int, JSONObject> {
        val c = code ?: return 403 to err("On the car, open Settings › Phone app and tap Pair a phone")
        val nonce = body.optString("nonce")
        val good = nonce.length in 16..128 && CompanionCrypto.same(body.optString("proof"), CompanionCrypto.phoneProof(c, identity.fingerprint, nonce))
        if (!good) {
            if (++codeTries >= MAX_TRIES) endPairing()
            return 403 to err(if (code == null) "Too many wrong codes. Tap Pair a phone on the car for a new one." else "That code doesn't match")
        }
        val name = body.optString("name").filter { it.code >= 32 }.trim().take(40).ifEmpty { "Phone" }
        val token = CompanionCrypto.newToken()
        phones.add(name, token)
        endPairing()
        event("$name paired")
        return 200 to JSONObject().put("token", token).put("proof", CompanionCrypto.carProof(c, identity.fingerprint, token))
    }

    private fun event(s: String) { Log.e(TAG, s); _state.value = _state.value.copy(lastEvent = s) }

    // Requests

    private class Request(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: InputStream, private val out: OutputStream) {
        /** Tells the phone its upload is wanted. Until then it holds the file back, so a refusal reaches it straight away. */
        fun goAhead() { if (headers["expect"].equals("100-continue", true)) { out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray()); out.flush() } }
        val length: Long? get() = headers["content-length"]?.toLongOrNull()?.takeIf { it >= 0 }
        fun bytes(max: Int): ByteArray {
            val n = length ?: throw IllegalArgumentException("length missing")
            require(n <= max) { "That picture is too big" }
            goAhead()
            val out = ByteArray(n.toInt()); var at = 0
            while (at < out.size) { val r = body.read(out, at, out.size - at); if (r < 0) throw IOException("cut off"); at += r }
            return out
        }
    }

    private fun readRequest(input: InputStream, out: OutputStream): Request? {
        val head = ByteArrayOutputStream(); var end = 0
        while (end < 4) {
            val b = input.read()
            if (b < 0 || head.size() > 16_384) return null
            head.write(b)
            end = when { b == '\r'.code && end % 2 == 0 -> end + 1; b == '\n'.code && end % 2 == 1 -> end + 1; b == '\r'.code -> 1; else -> 0 }
        }
        val lines = head.toString("UTF-8").split("\r\n")
        val first = lines[0].split(' ')
        if (first.size < 2) return null
        val dec = { s: String -> URLDecoder.decode(s, "UTF-8") }
        val query = first[1].substringAfter('?', "").split('&').filter { '=' in it }.associate { dec(it.substringBefore('=')) to dec(it.substringAfter('=')) }
        val headers = lines.drop(1).filter { ':' in it }.associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        return Request(first[0], first[1].substringBefore('?'), query, headers, input, out)
    }

    private suspend fun handle(s: SSLSocket) {
        val out = s.outputStream
        val r = readRequest(BufferedInputStream(s.inputStream, 64 * 1024), out) ?: return
        try {
            if (r.method == "POST" && r.path == "/pair") {
                val (status, reply) = pair(JSONObject(String(r.bytes(4096))))
                return json(out, status, reply)
            }
            val phone = phones.find(r.headers["authorization"].orEmpty().removePrefix("Bearer "))
                ?: return json(out, 401, err("This phone isn't paired with the car any more"))
            when (r.method + " " + r.path) {
                "GET /info" -> json(out, 200, info())
                "GET /trips" -> json(out, 200, trips())
                "GET /clip" -> clip(r)?.let { sendFile(out, r, it) } ?: json(out, 404, err("That recording isn't on the car any more"))
                "GET /thumb" -> clip(r)?.let { thumb(it) }?.let { send(out, 200, "image/jpeg", it) } ?: json(out, 404, err("No picture"))
                "GET /apps" -> json(out, 200, apps(r))
                "POST /aurora" -> {
                    val pkg = r.query["pkg"].orEmpty()
                    require(Regex("[A-Za-z0-9_.]{1,200}").matches(pkg)) { "The car didn't understand that" }
                    withContext(Dispatchers.Main) { installer().openInAurora(pkg) }
                    event("${phone.name} opened an app in Aurora Store"); json(out, 200, JSONObject())
                }
                "POST /open" -> json(out, 200, open(JSONObject(String(r.bytes(16_384))), phone))
                "GET /backup" -> { event("${phone.name} backed up the settings"); json(out, 200, SettingsBackup.read(ctx, com.sharkhome.launcher.system.ProblemReport.version(ctx))) }
                "PUT /backup" -> restore(out, r, phone)
                "GET /ha" -> json(out, 200, homeAssistant())
                "POST /ha" -> json(out, 200, setUpHomeAssistant(JSONObject(String(r.bytes(16_384))), phone))
                "PUT /ha" -> json(out, 200, JSONObject().put("count", ha.pick(JSONObject(String(r.bytes(262_144))).getJSONArray("selected"))))
                "GET /report" -> json(out, 200, JSONObject().put("facts", com.sharkhome.launcher.system.ProblemReport.facts(ctx)))
                "PUT /files" -> json(out, 200, receive(r, phone))
                "POST /install" -> json(out, 200, install(r, phone))
                "PUT /wallpaper" -> { wallpaper.set(r.bytes(MAX_PICTURE)); event("${phone.name} changed the wallpaper"); json(out, 200, info()) }
                "DELETE /wallpaper" -> { wallpaper.restore(); event("${phone.name} put BYD's wallpaper back"); json(out, 200, info()) }
                else -> json(out, 404, err("The car's SharkOS-CE is older than this app. Update it in Settings › Updates."))
            }
        } catch (e: IOException) {
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            json(out, 400, err(e.message ?: "The car didn't understand that"))
        } catch (e: org.json.JSONException) {
            json(out, 400, err("The car didn't understand that"))
        } catch (e: IllegalStateException) {
            json(out, 409, err(e.message ?: "That didn't work"))
        } catch (e: Exception) {
            Log.e(TAG, "${r.method} ${r.path}", e)
            json(out, 500, err("Something went wrong on the car"))
        }
    }

    private fun err(m: String) = JSONObject().put("error", m)

    private fun json(out: OutputStream, status: Int, o: JSONObject) = send(out, status, "application/json; charset=utf-8", o.toString().toByteArray())

    private fun head(out: OutputStream, status: Int, type: String, length: Long, extra: String = "") =
        out.write("HTTP/1.1 $status ${if (status < 300) "OK" else "Error"}\r\nContent-Type: $type\r\nContent-Length: $length\r\n${extra}Cache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())

    private fun send(out: OutputStream, status: Int, type: String, body: ByteArray) { head(out, status, type, body.size.toLong()); out.write(body); out.flush() }

    private fun info(): JSONObject {
        val m = android.graphics.Point().also { @Suppress("DEPRECATION") (ctx.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealSize(it) }
        return JSONObject().put("name", "Shark 6").put("version", com.sharkhome.launcher.system.ProblemReport.version(ctx))
            .put("dashcam", prefs.tabOn(AppTab.DASHCAM)).put("recording", dashcam.status.value.running)
            .put("free", (downloads().let { StatFs(it.path).availableBytes } - RESERVE).coerceAtLeast(0))
            .put("screenW", maxOf(m.x, m.y)).put("screenH", minOf(m.x, m.y)).put("customWallpaper", wallpaper.isCustom)
    }

    // Recordings

    private val scanLock = Mutex()
    @Volatile private var scanned: Pair<Long, List<Trip>> = 0L to emptyList()

    /** Reading 25 GB of clips takes the car a few seconds, so one answer is shared for a short while. */
    private suspend fun scan(): List<Trip> = scanLock.withLock {
        val now = android.os.SystemClock.elapsedRealtime()
        if (scanned.first > 0 && now - scanned.first < 15_000) scanned.second
        else dashcam.scan().also { scanned = android.os.SystemClock.elapsedRealtime() to it }
    }

    private suspend fun trips(): JSONObject {
        if (!prefs.tabOn(AppTab.DASHCAM)) return JSONObject().put("trips", JSONArray()).put("off", true)
        val out = JSONArray()
        for (t in scan()) {
            // The clip still being written has no index yet, so nothing could play it.
            val done = if (!t.active) t.clips else t.cams.flatMap { t.clipsFor(it).dropLast(1) }
            if (done.isEmpty()) continue
            out.put(
                JSONObject().put("id", t.id).put("start", t.startMs).put("end", done.maxOf { it.endMs }).put("saved", t.moment || t.kept)
                    .put("recording", t.active).put("km", t.distanceKm ?: JSONObject.NULL)
                    .put("clips", JSONArray(done.sortedBy { it.startMs }.map { c ->
                        JSONObject().put("id", "${if (t.moment) "saved" else "loop"}/${t.id}/${c.cam.folder}/${c.file.name}").put("cam", c.cam.folder)
                            .put("label", c.cam.label).put("start", c.startMs).put("ms", c.durationMs).put("size", c.file.length())
                    })),
            )
        }
        return JSONObject().put("trips", out).put("off", false)
    }

    private fun clip(r: Request): File? {
        if (!prefs.tabOn(AppTab.DASHCAM)) return null
        val p = clipPath(r.query["id"].orEmpty()) ?: return null
        return File(dashcam.root, p.joinToString("/")).takeIf { it.isFile }
    }

    private fun sendFile(out: OutputStream, r: Request, f: File) {
        val size = f.length()
        val range = try { parseRange(r.headers["range"], size) } catch (_: IllegalArgumentException) { return head(out, 416, "text/plain", 0, "Content-Range: bytes */$size\r\n") }
        val part = range ?: ByteRange(0, size - 1)
        head(out, if (range == null) 200 else 206, "video/mp4", part.length, "Accept-Ranges: bytes\r\n" + if (range == null) "" else "Content-Range: bytes ${part.start}-${part.end}/$size\r\n")
        RandomAccessFile(f, "r").use { file ->
            file.seek(part.start)
            val buf = ByteArray(64 * 1024); var left = part.length
            while (left > 0) { val n = file.read(buf, 0, minOf(left, buf.size.toLong()).toInt()); if (n < 0) break; out.write(buf, 0, n); left -= n }
        }
        out.flush()
    }

    private val thumbLock = Mutex()

    /** One frame of a clip, made once and kept. One at a time, so opening the list doesn't load the head unit. */
    private suspend fun thumb(f: File): ByteArray? {
        val dir = File(ctx.cacheDir, "companion").apply { mkdirs() }
        val cached = File(dir, CompanionCrypto.sha256("${f.path}|${f.length()}".toByteArray()).take(24) + ".jpg")
        if (cached.isFile) return cached.readBytes()
        return thumbLock.withLock {
            val mr = MediaMetadataRetriever()
            try {
                mr.setDataSource(f.path)
                val bmp = mr.getScaledFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 324) ?: return@withLock null
                val b = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
                dir.listFiles()?.takeIf { it.size > 400 }?.sortedBy { it.lastModified() }?.take(100)?.forEach { it.delete() }
                cached.writeBytes(b); b
            } catch (e: RuntimeException) { Log.e(TAG, "thumb ${f.name}: $e"); null } finally { runCatching { mr.release() } }
        }
    }

    // Files

    private fun downloads(): File {
        val shared = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (Environment.isExternalStorageManager() && (shared.isDirectory || shared.mkdirs())) return shared
        return File(installer().downloadsPath()).apply { mkdirs() }
    }

    private suspend fun receive(r: Request, phone: PairedPhone): JSONObject {
        val size = requireNotNull(r.length) { "The phone didn't say how big the file is" }
        val dir = downloads()
        check(size <= StatFs(dir.path).availableBytes - RESERVE) { "The car doesn't have enough free space" }
        val name = safeFileName(r.query["name"].orEmpty())
        val part = File.createTempFile("phone", ".part", dir)
        try {
            r.goAhead()
            part.outputStream().use { o ->
                val buf = ByteArray(64 * 1024); var left = size
                while (left > 0) { val n = r.body.read(buf, 0, minOf(left, buf.size.toLong()).toInt()); if (n < 0) throw IOException("cut off"); o.write(buf, 0, n); left -= n }
            }
            val target = claimName(dir, name)
            check(part.renameTo(target)) { "The car couldn't save the file" }
            event("${phone.name} sent ${target.name}")
            toast("${target.name} received from ${phone.name}")
            val apk = if (target.name.endsWith(".apk", true)) installer().peek(target.path) else null
            return JSONObject().put("name", target.name).put("apk", apk?.let { JSONObject().put("pkg", it.first).put("version", it.second).put("installed", installer().installedVersion(it.first) ?: JSONObject.NULL) } ?: JSONObject.NULL)
        } finally { part.delete() }
    }

    /** "map.pdf", then "map (2).pdf": a file already on the car is never replaced. */
    private fun claimName(dir: File, name: String): File {
        val ext = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        val base = name.removeSuffix(ext)
        return generateSequence(1) { it + 1 }.map { File(dir, if (it == 1) name else "$base ($it)$ext") }.first { !it.exists() }
    }

    /** Which version of each named app the car has, for the phone's store. */
    private fun apps(r: Request): JSONObject {
        val o = JSONObject()
        r.query["pkgs"].orEmpty().split(',').filter { Regex("[A-Za-z0-9_.]{1,200}").matches(it) }.take(50).forEach { p -> (installer().installedVersion(p) ?: installer().removedBuiltIn(p))?.let { o.put(p, it) } }
        return JSONObject().put("apps", o)
    }

    // Places, links, settings and Home Assistant

    /** Shows a place in the car's navigation, or a web page in its browser. */
    private suspend fun open(o: JSONObject, phone: PairedPhone): JSONObject {
        val web = o.optString("web")
        val shown = withContext(Dispatchers.Main) {
            if (web.isNotEmpty()) { require(Regex("https?://\\S{1,8000}", RegexOption.IGNORE_CASE).matches(web)) { "That isn't a web address" }; if (nav.openWeb(web)) "the browser" else null }
            else nav.openPlace(placeUri(o.optString("place"), o.optDouble("lat"), o.optDouble("lon")))
        }
        checkNotNull(shown) { if (web.isNotEmpty()) "The car has no browser. Install Firefox first." else "The car has no app that opens an address" }
        event("${phone.name} opened a ${if (web.isNotEmpty()) "page" else "place"} in $shown")
        return JSONObject().put("app", shown)
    }

    private suspend fun restore(out: OutputStream, r: Request, phone: PairedPhone) {
        check(!dashcam.status.value.running) { "The dash cam is recording. Stop it first, because SharkOS-CE has to restart." }
        check(com.sharkhome.launcher.car.CampMode.state.value == com.sharkhome.launcher.car.CampMode.State.OFF) { "Camp is on. Stop it first, because SharkOS-CE has to restart." }
        SettingsBackup.write(ctx, JSONObject(String(r.bytes(4 * 1024 * 1024))))
        event("${phone.name} restored the settings")
        try { json(out, 200, JSONObject()) } finally {
            // Straight away, so nothing still running can write its old settings over the restored ones.
            delay(400)
            SettingsBackup.restart(ctx)
        }
    }

    private suspend fun homeAssistant(): JSONObject {
        if (prefs.haConfigured && !ha.config().getBoolean("connected")) ha.test()
        return ha.config().put("tab", prefs.tabOn(AppTab.HOME_ASSISTANT))
    }

    private suspend fun setUpHomeAssistant(o: JSONObject, phone: PairedPhone): JSONObject {
        require(listOf("localUrl", "remoteUrl").any { o.optString(it).isNotBlank() }) { "Type Home Assistant's address" }
        check(o.optString("token").isNotBlank() || prefs.haToken.isNotBlank()) { "Paste an access token" }
        prefs.setTab(AppTab.HOME_ASSISTANT, true)
        val res = ha.save(o)
        event("${phone.name} set up Home Assistant")
        return homeAssistantReply(res)
    }

    private fun homeAssistantReply(res: JSONObject) = ha.config().put("ok", res.getBoolean("ok")).put("error", res.opt("error"))

    private suspend fun install(r: Request, phone: PairedPhone): JSONObject {
        val name = r.query["name"].orEmpty()
        val f = File(downloads(), safeFileName(name))
        require(name.endsWith(".apk", true) && f.isFile) { "That file isn't on the car any more" }
        event("${phone.name} is installing ${f.name}")
        // The phone's store asks for this: its download is of no use once installed. Files someone sent are kept.
        val tidy = r.query["tidy"] == "1"
        if (tidy) sp.edit().putString(KEY_TIDY, f.path).commit()
        // Finishes even if the phone drops off half way.
        val res = withContext(NonCancellable) {
            try { installer().install(f.path) } finally { if (tidy) { f.delete(); sp.edit().remove(KEY_TIDY).commit() } }
        }
        event(if (res.ok) "${f.name} installed" else "${f.name}: ${res.message}")
        toast(if (res.ok) "${f.name} installed" else res.message)
        return JSONObject().put("ok", res.ok).put("message", if (res.ok) "Installed" + (res.version?.let { " (version $it)" } ?: "") else res.message)
    }

    private suspend fun toast(s: String) = withContext(Dispatchers.Main) { android.widget.Toast.makeText(ctx, s, android.widget.Toast.LENGTH_LONG).show() }

    private companion object {
        const val TAG = "SharkPhone"
        const val PORT = 8790
        const val KEY_TIDY = "tidyApk"
        const val SERVICE = "_sharkos._tcp"
        const val MAX_CONNECTIONS = 12
        const val MAX_TRIES = 5
        const val CODE_SECONDS = 180
        const val MAX_PICTURE = 30 * 1024 * 1024
        const val RESERVE = 1024L * 1024 * 1024
    }
}
