package com.sharkhome.launcher.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.lang.reflect.Proxy

/**
 * Exists so Android lets us read media sessions. Notifications are counted for the bell in the status bar and, only
 * while the pull-down panel is open, listed there so they can be opened or dismissed. Nothing is stored or logged.
 */
class MediaListenerService : NotificationListenerService() {
    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { if (instance === this) instance = null }
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    companion object {
        @Volatile private var instance: MediaListenerService? = null

        /** Notifications the driver could dismiss (not ongoing ones like "music playing"); null without access. */
        fun count(): Int? = runCatching { instance?.activeNotifications?.count { !it.isOngoing && it.isClearable } }.getOrNull()

        /** What the notification panel shows. Read on demand and only drawn on screen; never stored or logged. */
        data class Item(val key: String, val app: String, val title: String, val text: String, val open: android.app.PendingIntent?)

        /** Dismissable notifications, newest first; null without notification access. */
        fun items(ctx: Context): List<Item>? {
            val svc = instance ?: return null
            return runCatching {
                val pm = ctx.packageManager
                svc.activeNotifications.filter { !it.isOngoing && it.isClearable }.sortedByDescending { it.postTime }.map { sbn ->
                    val ex = sbn.notification.extras
                    val app = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName)
                    Item(
                        sbn.key, app,
                        ex.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty(),
                        (ex.getCharSequence(android.app.Notification.EXTRA_TEXT) ?: ex.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT))?.toString().orEmpty(),
                        sbn.notification.contentIntent,
                    )
                }
            }.getOrNull()
        }

        fun dismiss(key: String) { runCatching { instance?.cancelNotification(key) } }

        fun dismissAll() {
            runCatching { instance?.let { s -> s.activeNotifications.filter { !it.isOngoing && it.isClearable }.forEach { s.cancelNotification(it.key) } } }
        }
    }
}

data class NowPlaying(
    val title: String,
    val artist: String,
    val art: Bitmap?,
    val durationMs: Long,
    val positionMs: Long,
    val playing: Boolean,
    val pkg: String,
)

data class AaNavInfo(
    val status: Int = 0, // 0=UNAVAILABLE, 1=ACTIVE, 2=INACTIVE, 3=REROUTING
    val maneuverIcon: Bitmap? = null,
    val nextRoad: String = "",
    val currentRoad: String = "",
    val distanceText: String = "",
    val etaText: String = "",
    val destination: String = "",
)

class MediaRepository(private val ctx: Context, private val scope: CoroutineScope) {

    companion object {
        private const val TAG = "SharkMedia"
        const val AA_PKG = "com.ts.androidauto.app"
        const val CP_PKG = "com.ts.carplay.app"
    }

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying

    private val _hasAccess = MutableStateFlow(false)
    val hasAccess: StateFlow<Boolean> = _hasAccess

    private val main = Handler(Looper.getMainLooper())

    // CarPlay / Android Auto live in ThunderSoft's own apps, and every call into them is a blocking binder call. While a
    // phone is projecting, that app is busy decoding video, so a call can take a long time. These calls must never run on
    // the main thread, or the whole launcher (map, taps, animations) freezes and then replays what it missed.
    /** One worker for touch events, so they stay in order and never block the UI thread. */
    private val touchWorker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "proj-touch").apply { isDaemon = true } }
    /** One worker for CarPlay / Android Auto transport keys, so press+release pairs stay sequential. */
    private val mediaWorker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "proj-media").apply { isDaemon = true } }
    /** Touch events queued but not yet delivered; when it builds up, stale MOVE events are dropped instead of replayed. */
    private val touchBacklog = java.util.concurrent.atomic.AtomicInteger(0)
    private val touchMethods = java.util.concurrent.ConcurrentHashMap<Class<*>, java.lang.reflect.Method>()
    private val projPolling = java.util.concurrent.atomic.AtomicBoolean(false)
    private val cpParseLock = Any()
    private val cpSyncLock = Any()
    /** Set by [stop]; reconnect timers must not bind ThunderSoft services after shutdown. */
    @Volatile private var projectionReleased = false

    private fun sendTouchAsync(tag: String, mgr: Any, iface: Class<*>, event: MotionEvent, viewWidth: Int, viewHeight: Int, fitInside: Boolean) {
        // Moves are only ever the latest finger position, so skipping some when the car side is slow costs nothing; down, up
        // and cancel are always kept so a tap or swipe still starts and ends.
        if (event.actionMasked == MotionEvent.ACTION_MOVE && touchBacklog.get() >= 3) return
        val copy = MotionEvent.obtain(event)
        touchBacklog.incrementAndGet()
        touchWorker.execute {
            var scaled: MotionEvent? = null
            try {
                scaled = if (viewWidth > 0 && viewHeight > 0 && (viewWidth != 1920 || viewHeight != 1080)) {
                    scaleMotionEvent(copy, viewWidth, viewHeight, fitInside)
                } else null
                val m = touchMethods.getOrPut(iface) { iface.getMethod("screenTouchEvent", MotionEvent::class.java) }
                m.invoke(mgr, scaled ?: copy)
            } catch (t: Throwable) {
                Log.w(TAG, "$tag failed: ${unwrapError(t)}")
            } finally {
                scaled?.recycle()
                copy.recycle()
                touchBacklog.decrementAndGet()
            }
        }
    }

    private val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val component = ComponentName(ctx, MediaListenerService::class.java)
    private var controller: MediaController? = null
    private var listening = false
    private var ticker: Job? = null
    /** True while the app's screen is showing (set by MainActivity). Coming back to the foreground refreshes projection state. */
    @Volatile var uiVisible = true
        set(v) {
            val becameVisible = v && !field
            field = v
            if (becameVisible) refreshOnForeground()
        }
    // Last metadata / state handed to the controller callback, so the 1 s ticker makes no binder calls (each
    // controller.metadata call copies the album art across processes).
    private var ctrlMeta: MediaMetadata? = null
    private var ctrlState: PlaybackState? = null
    private var ppCheck: Runnable? = null

    // ---- ThunderSoft Android Auto (ts.car.service.androidauto.IAndroidAutoAppManager & IAndroidAutoServiceManager) state ----
    private var aaInitAttempted = false
    private var aaManager: Any? = null
    private var aaMgrIface: Class<*>? = null
    private var aaServiceConnected = false
        set(v) {
            field = v
            _aaAppServiceReady.value = v
        }
    private val _aaAppServiceReady = MutableStateFlow(false)
    val aaAppServiceReady: StateFlow<Boolean> = _aaAppServiceReady

    private var aaServiceInitAttempted = false
    private var aaServiceMgr: Any? = null
    private var aaServiceIface: Class<*>? = null
    private var aaServiceMgrConnected = false
        set(v) {
            field = v
            _aaServiceReady.value = v
        }
    private val _aaServiceReady = MutableStateFlow(false)
    /** True while IAndroidAutoServiceManager (projection video surface & touch) is connected. */
    val aaServiceReady: StateFlow<Boolean> = _aaServiceReady

    private val _aaProjectionError = MutableStateFlow<String?>(null)
    val aaProjectionError: StateFlow<String?> = _aaProjectionError

    private var attachedSurface: Surface? = null
    private var attachedCluster = false
    private var attachedWidth = 0
    private var attachedHeight = 0

    private val _androidAutoConnected = MutableStateFlow(false)
    /** True while an Android Auto phone is projecting (ThunderSoft session status 4). Used by the map card. */
    val androidAutoConnected: StateFlow<Boolean> = _androidAutoConnected

    private val _aaNavAppActive = MutableStateFlow(false)
    /** True when Android Auto's route-guidance app (e.g. Google Maps or Waze) is active. */
    val aaNavAppActive: StateFlow<Boolean> = _aaNavAppActive

    private val _aaNavStatus = MutableStateFlow(0)
    /** AndroidAutoConst.NavigationStatus: 0=UNAVAILABLE, 1=ACTIVE, 2=INACTIVE, 3=REROUTING. */
    val aaNavStatus: StateFlow<Int> = _aaNavStatus

    private val _aaNavInfo = MutableStateFlow<AaNavInfo?>(null)
    val aaNavInfo: StateFlow<AaNavInfo?> = _aaNavInfo

    private val _aaVideoFocus = MutableStateFlow(0)
    val aaVideoFocus: StateFlow<Int> = _aaVideoFocus

    @Volatile private var aaConnected = false
        set(v) {
            field = v
            _androidAutoConnected.value = v
        }
    private var aaUseNativeNav = true // ThunderSoft NavigationFocusManager defaults mUseNativeNavigation = true
    private var aaTbtActive = false
    @Volatile private var aaPlaying = false
    private var aaTitle = ""
    private var aaArtist = ""
    private var aaArt: Bitmap? = null
    private var aaArtKey = ""
    /** When the main Android Auto source (IAndroidAutoAppManager) last gave a song title; the second source fills in when it goes quiet. */
    private var aaMainMetaAt = 0L
    private var aaLink: AaMediaLink? = null
    private var aaLinkLogged = false
    private var aaDurationMs = 0L
    private var aaPositionMs = 0L
    private var aaPositionRealtime = 0L

    private val _carPlayConnected = MutableStateFlow(false)
    /** True while an iPhone is projecting over CarPlay. */
    val carPlayConnected: StateFlow<Boolean> = _carPlayConnected

    private val _cpServiceReady = MutableStateFlow(false)
    /** True while ICarPlayServiceManager (projection video surface & touch) is connected. */
    val cpServiceReady: StateFlow<Boolean> = _cpServiceReady

    private val _cpProjectionError = MutableStateFlow<String?>(null)
    val cpProjectionError: StateFlow<String?> = _cpProjectionError

    private val _cpVideoFocus = MutableStateFlow(0)
    val cpVideoFocus: StateFlow<Int> = _cpVideoFocus

    private val _cpNavInfo = MutableStateFlow<AaNavInfo?>(null)
    val cpNavInfo: StateFlow<AaNavInfo?> = _cpNavInfo

    private fun recomputeAaNavActive() {
        _aaNavAppActive.value = aaConnected && (!aaUseNativeNav || _aaNavStatus.value == 1 || _aaNavStatus.value == 3 || aaTbtActive)
    }

    // ---- ThunderSoft Apple CarPlay (ICarPlayAppManager & ICarPlayServiceManager) state ----
    private var cpManager: Any? = null
    private var cpMgrIface: Class<*>? = null
    private var cpNowPlayingProxy: Any? = null
    private var cpNowPlayingListenerClass: Class<*>? = null
    private var cpStateProxy: Any? = null
    private var cpStateListenerClass: Class<*>? = null
    private var cpRouteProxy: Any? = null
    private var cpRouteListenerClass: Class<*>? = null
    private var cpNowPlayingRegistered = false
    private var cpStateRegistered = false
    private var cpRouteRegistered = false
    private var cpInitRetryAt = 0L
    private var cpInitBackoffMs = CarPlayNowPlayingLogic.INIT_BACKOFF_START_MS
    private val cpInitLock = Any()
    private var cpDisconnectMisses = 0
    private var cpStateCleared = false
    private var cpServiceConnected = false
    private var cpServiceMgr: Any? = null
    private var cpServiceIface: Class<*>? = null
    private var cpSvcListenerProxy: Any? = null
    private var cpSvcListenerClass: Class<*>? = null
    private var cpSvcListenerRegistered = false
    private var cpSvcInitRetryAt = 0L
    private var cpSvcInitBackoffMs = CarPlayNowPlayingLogic.INIT_BACKOFF_START_MS
    private val cpSvcInitLock = Any()
    private var cpServiceMgrConnected = false
        set(v) {
            field = v
            _cpServiceReady.value = v
        }
    private var cpAttachedSurface: Surface? = null
    private var cpAttachedCluster = false
    private var cpAttachedWidth = 0
    private var cpAttachedHeight = 0
    /** Last Map widget surface the UI asked for, so a reconnect or session start can attach again. */
    private var cpWantedSurface: Surface? = null
    private var cpWantedCluster = false
    private var cpWantedWidth = 0
    private var cpWantedHeight = 0
    /** After Map Only (cluster) yields no frames, attach the main CarPlay surface instead. */
    @Volatile private var cpClusterFallbackMain = false
    @Volatile private var cpConnected = false
    @Volatile private var cpPlaying = false
    @Volatile private var cpMediaFocus = false
    @Volatile private var cpTitle = ""
    @Volatile private var cpArtist = ""
    @Volatile private var cpAlbum = ""
    @Volatile private var cpArt: Bitmap? = null
    private var cpArtKey = ""
    private var cpDurationMs = 0L
    private var cpPositionMs = 0L
    private var cpPositionRealtime = 0L

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list) }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) { ctrlState = state; update() }
        override fun onMetadataChanged(metadata: MediaMetadata?) { ctrlMeta = metadata; update() }
        override fun onSessionDestroyed() {
            pick(runCatching { msm.getActiveSessions(component) }.getOrNull())
        }
    }

    private var autoAdbGrantTried = false

    /** Safe to call repeatedly (e.g. on every resume) — picks up access granted in Settings or directly. */
    fun start() {
        projectionReleased = false
        initProjectionServices()
        if (aaLink == null) aaLink = runCatching { AaMediaLink(ctx) { mergeAaLink(it) } }.getOrNull()

        var has = canReadMediaSessions()
        if (!has) {
            has = tryEnableDirectly()
        }
        _hasAccess.value = has

        if (has && !listening) {
            try {
                msm.addOnActiveSessionsChangedListener(sessionsListener, component, main)
                listening = true
                pick(msm.getActiveSessions(component))
            } catch (e: SecurityException) {
                _hasAccess.value = false
                listening = false
            }
        }

        if (!_hasAccess.value && !autoAdbGrantTried && adb?.state?.value == com.sharkhome.launcher.system.LocalAdb.State.CONNECTED) {
            autoAdbGrantTried = true
            scope.launch { grantAccessViaAdb() }
        }

        if (ticker == null) {
            ticker = scope.launch(Dispatchers.Main) {
                var ticks = 0
                while (isActive) {
                    // Nothing to draw while another app is in front: skip the binder calls until we're back.
                    if (!uiVisible) { delay(1000); continue }
                    if (ticks % 2 == 0 && projPolling.compareAndSet(false, true)) {
                        // Binder calls into the CarPlay / Android Auto apps: off the main thread, and never two at once.
                        scope.launch(Dispatchers.IO) {
                            try { pollProjectionState() } finally { projPolling.set(false) }
                        }
                    }
                    try { update() } catch (t: Throwable) { Log.e(TAG, "media tick failed: ${t.message}") }
                    ticks++
                    delay(1000)
                }
            }
        }
    }

    /**
     * Connects to ThunderSoft's IAndroidAutoAppManager and ICarPlayAppManager via
     * com.ts.car.core.ServiceProvider (exact same mechanism used by BYD's BydLocalMedia.apk).
     */
    private fun initProjectionServices() {
        if (!aaInitAttempted) {
            aaInitAttempted = true
            runCatching { initAndroidAuto() }
                .onFailure { Log.w(TAG, "initAndroidAuto failed: ${unwrapError(it)}") }
        }
        if (!aaServiceInitAttempted) {
            aaServiceInitAttempted = true
            runCatching { initAndroidAutoService() }
                .onFailure { Log.w(TAG, "initAndroidAutoService failed: ${unwrapError(it)}") }
        }
        maybeInitCarPlay(force = true)
        maybeInitCarPlayService(force = true)
    }

    /** Drop ThunderSoft reconnects when the launcher process is shutting down. */
    fun stop() {
        projectionReleased = true
        Log.i(TAG, "CarPlay/AA projection bridges released")
    }

    private fun unwrapError(t: Throwable): String {
        val cause = (t as? java.lang.reflect.InvocationTargetException)?.targetException ?: t.cause ?: t
        return "${cause.javaClass.simpleName}: ${cause.message}"
    }

    private fun getTsClassLoader(fallbackPkg: String): ClassLoader? {
        val fwJars = listOf(
            "/system/framework/ts-platform-library.jar",
            "/system/framework/ts-dm-foundation-lib.jar",
            "/system/framework/ts-dcm-foundation-lib.jar",
        ).filter { java.io.File(it).exists() }
        if (fwJars.isNotEmpty()) {
            val cl = runCatching {
                dalvik.system.PathClassLoader(fwJars.joinToString(java.io.File.pathSeparator), ctx.classLoader)
            }.getOrNull()
            if (cl != null && runCatching { cl.loadClass("com.ts.car.core.ServiceProvider") }.isSuccess) {
                return cl
            }
        }

        val candidates = listOf("com.byd.localmusic", fallbackPkg, "com.byd.Launcher")
        for (pkg in candidates) {
            val cl = runCatching {
                ctx.createPackageContext(
                    pkg,
                    Context.CONTEXT_INCLUDE_CODE or Context.CONTEXT_IGNORE_SECURITY
                ).classLoader
            }.getOrNull()
            if (cl != null) {
                val hasProvider = runCatching { cl.loadClass("com.ts.car.core.ServiceProvider") }.isSuccess
                if (hasProvider) return cl
            }
        }
        return null
    }

    // Each bridge is set up again after its service drops. The generation counters make the listeners from an
    // earlier set-up do nothing, so events are never handled twice and old listeners can't schedule more set-ups.
    @Volatile private var aaGen = 0
    @Volatile private var aaSvcGen = 0
    @Volatile private var cpGen = 0
    @Volatile private var cpSvcGen = 0
    private var aaConnProxy: Any? = null
    private var aaSvcConnProxy: Any? = null
    private var cpConnProxy: Any? = null
    private var cpSvcConnProxy: Any? = null

    /** Registers [next] as the connection listener and removes the previous one (if the service allows it). */
    private fun swapConnListener(mgrClass: Class<*>, listenerClass: Class<*>, mgr: Any, previous: Any?, next: Any) {
        if (previous != null) {
            runCatching { mgrClass.getMethod("unregisterConnectionListener", listenerClass).invoke(mgr, previous) }
        }
        mgrClass.getMethod("registerConnectionListener", listenerClass).invoke(mgr, next)
    }

    private fun safeProxy(
        cl: ClassLoader,
        iface: Class<*>,
        alive: () -> Boolean = { true },
        onInvoke: (methodName: String, args: Array<out Any?>?) -> Unit
    ): Any {
        return Proxy.newProxyInstance(cl, arrayOf(iface)) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.getOrNull(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "SharkProxy(${iface.simpleName})"
                else -> {
                    if (alive()) runCatching { onInvoke(method.name, args) }
                        .onFailure { Log.w(TAG, "Proxy ${iface.simpleName}.${method.name} error: ${unwrapError(it)}") }
                    when (method.returnType) {
                        Boolean::class.javaPrimitiveType, Boolean::class.javaObjectType -> false
                        Int::class.javaPrimitiveType, Int::class.javaObjectType -> 0
                        Long::class.javaPrimitiveType, Long::class.javaObjectType -> 0L
                        else -> null
                    }
                }
            }
        }
    }

    private fun initAndroidAuto() {
        val cl = getTsClassLoader("com.ts.androidauto.projectionservice") ?: return
        val providerClass = cl.loadClass("com.ts.car.core.ServiceProvider")
        val connListenerClass = cl.loadClass("ts.car.service.IServiceConnectionListener")
        val aaMgrClass = cl.loadClass("ts.car.service.androidauto.IAndroidAutoAppManager")
        val sessionListenerClass = cl.loadClass("ts.car.service.androidauto.IAndroidAutoSessionStatusListener")
        val mediaListenerClass = cl.loadClass("ts.car.service.androidauto.IMediaDataListener")
        val appListenerClass = runCatching { cl.loadClass("ts.car.service.androidauto.IAndroidAutoAppListener") }.getOrNull()
        val navListenerClass = runCatching { cl.loadClass("ts.car.service.androidauto.INavigationDataListener") }.getOrNull()

        val mgr = providerClass.getMethod("get", Class::class.java, Context::class.java)
            .invoke(null, aaMgrClass, ctx.applicationContext) ?: return
        aaManager = mgr
        aaMgrIface = aaMgrClass
        val gen = ++aaGen // listeners from an earlier init go quiet

        val sessionProxy = safeProxy(cl, sessionListenerClass, { gen == aaGen }) { methodName, args ->
            when (methodName) {
                "onSessionStatusChanged", "onSessionConnectStatusChanged" -> {
                    val linkStatus = (args?.getOrNull(0) as? Number)?.toInt() ?: 0
                    main.post {
                        val prev = aaConnected
                        aaConnected = (linkStatus == 4)
                        if (prev != aaConnected) {
                            Log.w(TAG, "AA session status changed: linkStatus=$linkStatus aaConnected=$aaConnected")
                        }
                        if (!aaConnected) {
                            aaPlaying = false
                            clearAaMediaState()
                            resetAaNavState()
                        } else {
                            syncAndroidAutoState()
                        }
                        update()
                    }
                }
                "onProjectionAppStatesChanged" -> {
                    val appType = (args?.getOrNull(0) as? Number)?.toInt() ?: -1
                    val enabled = args?.getOrNull(1) as? Boolean ?: false
                    main.post {
                        if (appType == 0) {
                            // ThunderSoft APP_TYPE_ROUTE_GUIDANCE passes mIsUseNativeNavigation:
                            // true = BYD native navigation has focus, false = Android Auto navigation has focus.
                            aaUseNativeNav = enabled
                            recomputeAaNavActive()
                            Log.w(TAG, "AA onProjectionAppStatesChanged(type=0, useNativeNav=$enabled) -> aaConnected=$aaConnected, aaNavAppActive=${_aaNavAppActive.value}")
                        }
                    }
                }
            }
        }

        val mediaProxy = safeProxy(cl, mediaListenerClass, { gen == aaGen }) { methodName, args ->
            when (methodName) {
                "onMediaMetadataChanged" -> {
                    val md = args?.getOrNull(0)
                    main.post {
                        parseAaMetadata(md)
                        update()
                    }
                }
                "onMediaProgressChanged" -> {
                    val progressSec = (args?.getOrNull(0) as? Number)?.toLong() ?: 0L
                    main.post {
                        aaPositionMs = (progressSec * 1000L).coerceAtLeast(0L)
                        aaPositionRealtime = SystemClock.elapsedRealtime()
                        update()
                    }
                }
                "onMusicStatusChanged" -> {
                    val status = (args?.getOrNull(0) as? Number)?.toInt() ?: 0
                    main.post {
                        aaPlaying = (status == 1)
                        if (aaPlaying) aaConnected = true
                        update()
                    }
                }
            }
        }

        val appProxy = appListenerClass?.let { cls ->
            safeProxy(cl, cls, { gen == aaGen }) { methodName, args ->
                if (methodName == "onVideoFocusStatusChanged") {
                    val focus = (args?.getOrNull(0) as? Number)?.toInt() ?: 0
                    main.post { _aaVideoFocus.value = focus }
                }
            }
        }

        val navProxy = navListenerClass?.let { cls ->
            safeProxy(cl, cls, { gen == aaGen }) { methodName, args ->
                when (methodName) {
                    "onNavigationStatusChanged" -> {
                        val status = (args?.getOrNull(0) as? Number)?.toInt() ?: 0
                        main.post {
                            if (!aaConnected && (status == 1 || status == 3)) {
                                syncAndroidAutoState()
                            }
                            _aaNavStatus.value = status
                            if (aaConnected && (status == 1 || status == 3)) {
                                _aaNavInfo.value = (_aaNavInfo.value ?: AaNavInfo()).copy(status = status)
                            } else {
                                _aaNavInfo.value = null
                            }
                            recomputeAaNavActive()
                        }
                    }
                    "onNextTurnChanged" -> {
                        val data = args?.getOrNull(0)
                        main.post { parseAaNextTurn(data) }
                    }
                    "onNextTurnDistanceChanged" -> {
                        val meters = (args?.getOrNull(0) as? Number)?.toInt() ?: -1
                        val displayE3 = (args?.getOrNull(2) as? Number)?.toInt() ?: -1
                        val unit = (args?.getOrNull(3) as? Number)?.toInt() ?: 0
                        main.post {
                            val formatted = formatAaDistance(meters, displayE3, unit)
                            if (formatted.isNotEmpty()) {
                                val cur = _aaNavInfo.value ?: AaNavInfo(status = _aaNavStatus.value.takeIf { it != 0 } ?: 1)
                                _aaNavInfo.value = cur.copy(distanceText = formatted)
                            }
                        }
                    }
                    "onNavigationCurrentPositionChanged" -> {
                        val posData = args?.getOrNull(0)
                        main.post { parseAaNavPosition(posData) }
                    }
                    "onNavigationStateChanged" -> {
                        val stateData = args?.getOrNull(0)
                        main.post { parseAaNavState(stateData) }
                    }
                }
            }
        }

        fun registerAaCallbacks() {
            val activeMgr = aaManager ?: return
            runCatching {
                aaMgrClass.getMethod("registerAndroidAutoSessionStatusListener", sessionListenerClass)
                    .invoke(activeMgr, sessionProxy)
                aaMgrClass.getMethod("registerMediaDataListener", mediaListenerClass)
                    .invoke(activeMgr, mediaProxy)
                if (appListenerClass != null && appProxy != null) {
                    runCatching {
                        aaMgrClass.getMethod("registerAndroidAutoAppListener", appListenerClass)
                            .invoke(activeMgr, appProxy)
                    }
                }
                if (navListenerClass != null && navProxy != null) {
                    runCatching {
                        aaMgrClass.getMethod("registerNavigationDataListener", navListenerClass)
                            .invoke(activeMgr, navProxy)
                    }.onFailure { Log.w(TAG, "registerNavigationDataListener failed: ${unwrapError(it)}") }
                }
                syncAndroidAutoState()
            }.onFailure { Log.w(TAG, "registerAaCallbacks failed: ${unwrapError(it)}") }
        }

        val connProxy = safeProxy(cl, connListenerClass, { gen == aaGen }) { methodName, args ->
            when (methodName) {
                "onServiceConnected" -> {
                    val connectedService = args?.getOrNull(0)
                    if (connectedService != null && aaMgrClass.isInstance(connectedService)) {
                        aaManager = connectedService
                    }
                    aaServiceConnected = true
                    main.post {
                        registerAaCallbacks()
                        update()
                    }
                }
                "onServiceDisconnected" -> {
                    aaServiceConnected = false
                    main.post {
                        aaConnected = false
                        aaPlaying = false
                        resetAaNavState()
                        update()
                    }
                    main.postDelayed({
                        if (!aaServiceConnected) {
                            runCatching { initAndroidAuto() }
                        }
                    }, 2000L)
                }
            }
        }

        swapConnListener(aaMgrClass, connListenerClass, mgr, aaConnProxy, connProxy)
        aaConnProxy = connProxy
    }

    private fun initAndroidAutoService() {
        val cl = getTsClassLoader("com.ts.androidauto.projectionservice") ?: return
        val providerClass = cl.loadClass("com.ts.car.core.ServiceProvider")
        val connListenerClass = cl.loadClass("ts.car.service.IServiceConnectionListener")
        val svcMgrClass = cl.loadClass("ts.car.service.androidauto.IAndroidAutoServiceManager")
        val svcListenerClass = runCatching { cl.loadClass("ts.car.service.androidauto.IAndroidAutoServiceListener") }.getOrNull()

        val mgr = providerClass.getMethod("get", Class::class.java, Context::class.java)
            .invoke(null, svcMgrClass, ctx.applicationContext) ?: return
        aaServiceMgr = mgr
        aaServiceIface = svcMgrClass
        val gen = ++aaSvcGen // listeners from an earlier init go quiet

        val svcListenerProxy = svcListenerClass?.let { cls ->
            safeProxy(cl, cls, { gen == aaSvcGen }) { methodName, args ->
                when (methodName) {
                    "onAppStatesChanged" -> {
                        val appState = (args?.getOrNull(0) as? Number)?.toInt() ?: -1
                        val enabled = args?.getOrNull(1) as? Boolean ?: false
                        Log.w(TAG, "AA service onAppStatesChanged($appState, $enabled)")
                        main.post {
                            aaTbtActive = enabled
                            recomputeAaNavActive()
                        }
                    }
                    "onVideoFocusStatusChanged" -> {
                        val focus = (args?.getOrNull(0) as? Number)?.toInt() ?: 0
                        main.post { _aaVideoFocus.value = focus }
                    }
                }
            }
        }

        val connProxy = safeProxy(cl, connListenerClass, { gen == aaSvcGen }) { methodName, args ->
            when (methodName) {
                "onServiceConnected" -> {
                    val connectedService = args?.getOrNull(0)
                    if (connectedService != null && svcMgrClass.isInstance(connectedService)) {
                        aaServiceMgr = connectedService
                    }
                    aaServiceMgrConnected = true
                    _aaProjectionError.value = null
                    Log.w(TAG, "IAndroidAutoServiceManager connected")
                    val activeMgr = aaServiceMgr
                    if (activeMgr != null && svcListenerClass != null && svcListenerProxy != null) {
                        runCatching {
                            svcMgrClass.getMethod("registerAndroidAutoServiceListener", svcListenerClass)
                                .invoke(activeMgr, svcListenerProxy)
                        }.onFailure { Log.w(TAG, "registerAndroidAutoServiceListener failed: ${unwrapError(it)}") }
                    }
                }
                "onServiceDisconnected" -> {
                    aaServiceMgrConnected = false
                    clearAttachedSurfaceState()
                    main.postDelayed({
                        if (!aaServiceMgrConnected) {
                            runCatching { initAndroidAutoService() }
                        }
                    }, 2000L)
                }
            }
        }

        swapConnListener(svcMgrClass, connListenerClass, mgr, aaSvcConnProxy, connProxy)
        aaSvcConnProxy = connProxy
    }

    /**
     * Fills Android Auto now-playing from the second source (AaMediaLink): the title and times when the main source has
     * none or has been quiet for 15 s, the art whenever the main source has none for the same song.
     */
    private fun mergeAaLink(f: AaMediaLink.Frame) {
        if (f.title.isEmpty() && !f.playing) return
        if (!aaConnected && !f.playing) return   // phone gone: don't bring back the last song
        val now = SystemClock.elapsedRealtime()
        val mainQuiet = aaTitle.isBlank() || now - aaMainMetaAt > 15_000
        var changed = false
        if (mainQuiet && f.title.isNotEmpty()) {
            if (aaTitle != f.title || aaArtist != f.artist) { aaTitle = f.title; aaArtist = f.artist; changed = true }
            if (f.durationMs > 0) aaDurationMs = f.durationMs
            aaPositionMs = f.positionMs; aaPositionRealtime = now
            if (aaPlaying != f.playing) { aaPlaying = f.playing; changed = true }
            if (f.playing) aaConnected = true
            if (aaArtKey != "link|" + f.artKey) { aaArtKey = "link|" + f.artKey; aaArt = f.art; changed = true }
        } else if (aaArt == null && f.art != null && (f.title.isEmpty() || f.title == aaTitle)) {
            aaArt = f.art; changed = true
        }
        if (changed) {
            if (!aaLinkLogged) { aaLinkLogged = true; Log.e("SharkCar", "AA media link: filled now-playing (title=${f.title.isNotEmpty()} art=${f.art != null})") }
            update()
        }
    }

    private fun clearAaMediaState() {
        aaTitle = ""
        aaArtist = ""
        aaArt = null
        aaArtKey = ""
        aaDurationMs = 0L
        aaPositionMs = 0L
        aaPositionRealtime = 0L
    }

    private fun resetAaNavState() {
        aaUseNativeNav = true
        aaTbtActive = false
        _aaNavAppActive.value = false
        _aaNavStatus.value = 0
        _aaNavInfo.value = null
        _aaVideoFocus.value = 0
        _aaProjectionError.value = null
    }

    fun clearProjectionError() {
        _aaProjectionError.value = null
        _cpProjectionError.value = null
        cpClusterFallbackMain = false
    }

    private fun formatAaDistance(distanceMeters: Int, displayDistanceE3: Int, unit: Int): String {
        if (displayDistanceE3 > 0) {
            return when (unit) {
                1 -> "${(displayDistanceE3 / 1000.0).toInt()} m"
                2 -> "${(displayDistanceE3 / 1000.0).toInt()} km"
                3 -> "${"%.1f".format(displayDistanceE3 / 1000.0)} km"
                4 -> "${(displayDistanceE3 / 1000.0).toInt()} mi"
                5 -> "${"%.1f".format(displayDistanceE3 / 1000.0)} mi"
                6 -> "${(displayDistanceE3 / 1000.0).toInt()} ft"
                7 -> "${(displayDistanceE3 / 1000.0).toInt()} yd"
                else -> ""
            }
        }
        return when {
            distanceMeters < 0 -> ""
            distanceMeters < 1000 -> "$distanceMeters m"
            else -> "${"%.1f".format(distanceMeters / 1000.0)} km"
        }
    }

    private fun unitSuffix(unit: Int): String = when (unit) {
        1 -> "m"
        2, 3 -> "km"
        4, 5 -> "mi"
        6 -> "ft"
        7 -> "yd"
        else -> ""
    }

    private fun parseAaNextTurn(data: Any?) {
        if (data == null) return
        runCatching {
            val cls = data.javaClass
            val road = (cls.getMethod("getRoad").invoke(data) as? String)?.trim().orEmpty()
            val imgBytes = cls.getMethod("getImage").invoke(data) as? ByteArray
            val icon = if (imgBytes != null && imgBytes.isNotEmpty()) {
                runCatching { BitmapFactory.decodeByteArray(imgBytes, 0, imgBytes.size) }.getOrNull()
            } else null
            if (!aaConnected) return@runCatching
            val cur = _aaNavInfo.value ?: AaNavInfo(status = _aaNavStatus.value.takeIf { it != 0 } ?: 1)
            _aaNavInfo.value = cur.copy(
                nextRoad = road.ifEmpty { cur.nextRoad },
                maneuverIcon = icon ?: cur.maneuverIcon,
            )
            recomputeAaNavActive()
        }.onFailure { Log.w(TAG, "parseAaNextTurn error: ${unwrapError(it)}") }
    }

    private fun parseAaNavPosition(posData: Any?) {
        if (posData == null) return
        runCatching {
            val cls = posData.javaClass
            val currentRoad = (cls.getMethod("getCurrentRoad").invoke(posData) as? String)?.trim().orEmpty()
            val dispVal = (cls.getMethod("getDisplayValue").invoke(posData) as? String)?.trim().orEmpty()
            val dispUnits = (cls.getMethod("getDisplayUnits").invoke(posData) as? Number)?.toInt() ?: 0
            val meters = (cls.getMethod("getMeters").invoke(posData) as? Number)?.toInt() ?: -1
            val distText = when {
                dispVal.isNotEmpty() -> listOfNotNull(dispVal, unitSuffix(dispUnits).ifEmpty { null }).joinToString(" ")
                meters >= 0 -> formatAaDistance(meters, -1, 0)
                else -> ""
            }
            val destList = cls.getMethod("getNavigationDestDistanceData").invoke(posData) as? List<*>
            val firstDest = destList?.firstOrNull()
            val eta = if (firstDest != null) {
                runCatching {
                    val dCls = firstDest.javaClass
                    val est = (dCls.getMethod("getEstimatedTime").invoke(firstDest) as? String)?.trim().orEmpty()
                    val remVal = (dCls.getMethod("getDisplayValue").invoke(firstDest) as? String)?.trim().orEmpty()
                    val remUnit = unitSuffix((dCls.getMethod("getDisplayUnits").invoke(firstDest) as? Number)?.toInt() ?: 0)
                    val remText = if (remVal.isNotEmpty()) listOfNotNull(remVal, remUnit.ifEmpty { null }).joinToString(" ") else ""
                    listOfNotNull(est.ifEmpty { null }, remText.ifEmpty { null }).joinToString(" · ")
                }.getOrDefault("")
            } else ""

            val cur = _aaNavInfo.value ?: AaNavInfo(status = _aaNavStatus.value.takeIf { it != 0 } ?: 1)
            _aaNavInfo.value = cur.copy(
                currentRoad = currentRoad.ifEmpty { cur.currentRoad },
                distanceText = distText.ifEmpty { cur.distanceText },
                etaText = eta.ifEmpty { cur.etaText },
            )
        }.onFailure { Log.w(TAG, "parseAaNavPosition error: ${unwrapError(it)}") }
    }

    private fun parseAaNavState(stateData: Any?) {
        if (stateData == null) return
        runCatching {
            val dests = stateData.javaClass.getMethod("getNavigationDestinations").invoke(stateData) as? List<*>
            val destName = dests?.firstNotNullOfOrNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
            if (destName.isNotEmpty()) {
                val cur = _aaNavInfo.value ?: AaNavInfo(status = _aaNavStatus.value.takeIf { it != 0 } ?: 1)
                _aaNavInfo.value = cur.copy(destination = destName)
            }
        }.onFailure { Log.w(TAG, "parseAaNavState error: ${unwrapError(it)}") }
    }

    @Synchronized
    private fun clearAttachedSurfaceState() {
        attachedSurface = null
        attachedWidth = 0
        attachedHeight = 0
    }

    /**
     * Attaches a [Surface] to ThunderSoft's IAndroidAutoServiceManager so Android Auto's map video
     * renders inside the launcher's Map widget. Returns true if the IPC call succeeded.
     */
    @Synchronized
    fun attachProjectionSurface(
        surface: Surface,
        width: Int,
        height: Int,
        useCluster: Boolean = false,
        requestNaviUi: Boolean = false,
        force: Boolean = false,
    ): Boolean {
        if (!aaServiceMgrConnected) return false
        val mgr = aaServiceMgr ?: return false
        val iface = aaServiceIface ?: mgr.javaClass
        if (!surface.isValid || width <= 0 || height <= 0) return false
        if (!force && attachedSurface === surface && attachedCluster == useCluster && attachedWidth == width && attachedHeight == height) {
            return true
        }
        return runCatching {
            if (attachedSurface != null && (attachedCluster != useCluster || force)) {
                detachProjectionSurface(useCluster = attachedCluster)
            }
            val methodName = if (useCluster) "setClusterSurface" else "setSurface"
            Log.e(TAG, "AA $methodName(${width}x$height, requestNaviUi=$requestNaviUi, force=$force)")
            iface.getMethod(methodName, Surface::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .invoke(mgr, surface, width, height)
            attachedSurface = surface
            attachedCluster = useCluster
            attachedWidth = width
            attachedHeight = height
            _aaProjectionError.value = null
            if (!useCluster && requestNaviUi) {
                requestNaviUi()
            }
            true
        }.getOrElse {
            val err = unwrapError(it)
            Log.e(TAG, "attachProjectionSurface(cluster=$useCluster, ${width}x$height) failed: $err")
            _aaProjectionError.value = err
            false
        }
    }

    /** Releases the Map widget's [Surface] so full-screen Android Auto (AapActivity) can reclaim it cleanly. */
    @Synchronized
    fun detachProjectionSurface(surface: Surface? = null, useCluster: Boolean? = null) {
        val current = attachedSurface ?: return
        if (surface != null && current !== surface) return
        val mgr = aaServiceMgr
        val iface = aaServiceIface ?: mgr?.javaClass
        val cluster = useCluster ?: attachedCluster
        if (aaServiceMgrConnected && mgr != null && iface != null) {
            runCatching {
                val methodName = if (cluster) "setClusterSurface" else "setSurface"
                Log.e(TAG, "AA $methodName(null, 0x0)")
                iface.getMethod(methodName, Surface::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                    .invoke(mgr, null, 0, 0)
            }.onFailure { Log.e(TAG, "detachProjectionSurface(cluster=$cluster) failed: ${unwrapError(it)}") }
        }
        attachedSurface = null
        attachedWidth = 0
        attachedHeight = 0
    }

    /** Forwards touch gestures on the Map widget's AA projection surface into Android Auto. */
    fun sendProjectionTouch(event: MotionEvent, viewWidth: Int = 0, viewHeight: Int = 0, fitInside: Boolean = false) {
        if (!aaServiceMgrConnected) return
        val mgr = aaServiceMgr ?: return
        val iface = aaServiceIface ?: mgr.javaClass
        sendTouchAsync("sendProjectionTouch", mgr, iface, event, viewWidth, viewHeight, fitInside)
    }

    private fun scaleMotionEvent(src: MotionEvent, viewWidth: Int, viewHeight: Int, fitInside: Boolean): MotionEvent {
        val videoW = 1920f
        val videoH = 1080f
        val vw = viewWidth.toFloat()
        val vh = viewHeight.toFloat()
        val viewAspect = vw / vh
        val videoAspect = videoW / videoH
        val count = src.pointerCount
        val props = Array(count) { i ->
            MotionEvent.PointerProperties().also { src.getPointerProperties(i, it) }
        }
        val coords = if (fitInside) {
            // Fit (letterbox/pillarbox): map only the displayed video rectangle inside the view to 1920x1080.
            val (dispX, dispW, dispY, dispH) = if (viewAspect < videoAspect) {
                val h = vw / videoAspect
                floatArrayOf(0f, vw, (vh - h) * 0.5f, h)
            } else {
                val w = vh * videoAspect
                floatArrayOf((vw - w) * 0.5f, w, 0f, vh)
            }
            Array(count) { i ->
                MotionEvent.PointerCoords().also { c ->
                    src.getPointerCoords(i, c)
                    c.x = (((c.x - dispX) / dispW).coerceIn(0f, 1f)) * videoW
                    c.y = (((c.y - dispY) / dispH).coerceIn(0f, 1f)) * videoH
                }
            }
        } else {
            // Fill (center-crop): map the visible cropped region of the 1920x1080 AA stream.
            val (offsetX, visibleW, offsetY, visibleH) = if (viewAspect > videoAspect) {
                val h = videoW / viewAspect
                floatArrayOf(0f, videoW, (videoH - h) * 0.5f, h)
            } else {
                val w = videoH * viewAspect
                floatArrayOf((videoW - w) * 0.5f, w, 0f, videoH)
            }
            Array(count) { i ->
                MotionEvent.PointerCoords().also { c ->
                    src.getPointerCoords(i, c)
                    c.x = offsetX + (c.x / vw) * visibleW
                    c.y = offsetY + (c.y / vh) * visibleH
                }
            }
        }
        return MotionEvent.obtain(
            src.downTime,
            src.eventTime,
            src.action,
            count,
            props,
            coords,
            src.metaState,
            src.buttonState,
            src.xPrecision,
            src.yPrecision,
            src.deviceId,
            src.edgeFlags,
            src.source,
            src.flags,
        )
    }

    /** Asks Android Auto to show the Navigation/Maps screen (LAUNCH_MODE_NAVI = 4). */
    fun requestNaviUi() {
        val svc = aaServiceMgr
        if (aaServiceMgrConnected && svc != null) {
            val ok = runCatching {
                (aaServiceIface ?: svc.javaClass).getMethod("requestUi", Int::class.javaPrimitiveType).invoke(svc, 4)
            }.isSuccess
            if (ok) return
        }
        val app = aaManager
        if (aaServiceConnected && app != null) {
            runCatching {
                (aaMgrIface ?: app.javaClass).getMethod("requestUi", Int::class.javaPrimitiveType).invoke(app, 4)
            }.onFailure { Log.w(TAG, "requestNaviUi failed: ${unwrapError(it)}") }
        }
    }

    private fun syncAndroidAutoState() {
        if (!aaServiceConnected) return
        val mgr = aaManager ?: return
        val iface = aaMgrIface ?: mgr.javaClass
        runCatching {
            val sessionStatus = (iface.getMethod("getAndroidAutoSessionStatus").invoke(mgr) as? Number)?.toInt() ?: 0
            val musicStatus = (iface.getMethod("getMusicStatus").invoke(mgr) as? Number)?.toInt() ?: 0
            val progressSec = (iface.getMethod("getMediaProgress").invoke(mgr) as? Number)?.toLong() ?: 0L
            val metadata = iface.getMethod("getMediaMetadata").invoke(mgr)
            // ThunderSoft getAndroidAutoAppStatus(0) returns mIsUseNativeNavigation:
            // true = BYD native navigation has focus, false = Android Auto navigation has focus.
            val useNativeNav = runCatching {
                iface.getMethod("getAndroidAutoAppStatus", Int::class.javaPrimitiveType).invoke(mgr, 0) as? Boolean ?: true
            }.getOrDefault(true)
            val videoFocus = runCatching {
                (iface.getMethod("getVideoFocusStatus").invoke(mgr) as? Number)?.toInt() ?: 0
            }.getOrDefault(0)

            val prevConnected = aaConnected
            aaConnected = (sessionStatus == 4) || (musicStatus == 1)
            if (prevConnected != aaConnected) {
                Log.w(TAG, "AA sync: sessionStatus=$sessionStatus musicStatus=$musicStatus useNativeNav=$useNativeNav -> aaConnected=$aaConnected")
            }
            aaPlaying = (musicStatus == 1)
            aaUseNativeNav = useNativeNav
            _aaVideoFocus.value = videoFocus
            if (!aaConnected) {
                clearAaMediaState()
                resetAaNavState()
            } else {
                recomputeAaNavActive()
                if (progressSec >= 0L) {
                    aaPositionMs = progressSec * 1000L
                    aaPositionRealtime = SystemClock.elapsedRealtime()
                }
                if (metadata != null) {
                    parseAaMetadata(metadata)
                }
            }
        }
    }

    private fun parseAaMetadata(md: Any?) {
        if (md == null) return
        runCatching {
            val cls = md.javaClass
            val song = (runCatching { cls.getMethod("getSong").invoke(md) as? String }.getOrNull()
                ?: runCatching { cls.getDeclaredField("mSong").apply { isAccessible = true }.get(md) as? String }.getOrNull())
                ?.trim().orEmpty()
            val artist = (runCatching { cls.getMethod("getArtist").invoke(md) as? String }.getOrNull()
                ?: runCatching { cls.getDeclaredField("mArtist").apply { isAccessible = true }.get(md) as? String }.getOrNull())
                ?.trim().orEmpty()
            val album = (runCatching { cls.getMethod("getAlbum").invoke(md) as? String }.getOrNull()
                ?: runCatching { cls.getDeclaredField("mAlbum").apply { isAccessible = true }.get(md) as? String }.getOrNull())
                ?.trim().orEmpty()
            val durationSec = (runCatching { cls.getMethod("getDurationSeconds").invoke(md) as? Number }.getOrNull()
                ?: runCatching { cls.getDeclaredField("mDurationSeconds").apply { isAccessible = true }.get(md) as? Number }.getOrNull())
                ?.toLong() ?: 0L
            val artBytes = runCatching { cls.getMethod("getAlbumArt").invoke(md) as? ByteArray }.getOrNull()
                ?: runCatching { cls.getDeclaredField("mAlbumArt").apply { isAccessible = true }.get(md) as? ByteArray }.getOrNull()
            val artPath = runCatching { cls.getMethod("getArtworkPath").invoke(md) as? String }.getOrNull()
                ?: runCatching { cls.getDeclaredField("mArtworkPath").apply { isAccessible = true }.get(md) as? String }.getOrNull()

            if (song.isNotEmpty()) {
                aaTitle = song
                aaMainMetaAt = SystemClock.elapsedRealtime()
            }
            aaArtist = when {
                artist.isNotEmpty() -> artist
                album.isNotEmpty() -> album
                else -> aaArtist
            }
            if (durationSec > 0L) {
                aaDurationMs = durationSec * 1000L
            }

            val newArtKey = "$song|$artist|${artBytes?.size ?: 0}|${artPath.orEmpty()}"
            if (newArtKey != aaArtKey) {
                aaArtKey = newArtKey
                aaArt = when {
                    artBytes != null && artBytes.isNotEmpty() ->
                        runCatching { BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size) }.getOrNull()
                    !artPath.isNullOrBlank() ->
                        runCatching { BitmapFactory.decodeFile(artPath) }.getOrNull()
                    else -> null
                }
            }
        }.onFailure { Log.w(TAG, "parseAaMetadata error: ${unwrapError(it)}") }
    }

    private fun initCarPlay() {
        if (projectionReleased) return
        val cl = getTsClassLoader("com.ts.carplay") ?: return
        val providerClass = cl.loadClass("com.ts.car.core.ServiceProvider")
        val connListenerClass = cl.loadClass("ts.car.service.IServiceConnectionListener")
        val cpMgrClass = cl.loadClass("ts.car.service.carplay.ICarPlayAppManager")
        val stateListenerClass = cl.loadClass("ts.car.service.carplay.ICarPlayStateListener")
        val nowPlayingListenerClass = cl.loadClass("ts.car.service.carplay.INowPlayingListener")
        cpNowPlayingListenerClass = nowPlayingListenerClass
        cpStateListenerClass = stateListenerClass
        val routeGuidanceListenerClass = runCatching { cl.loadClass("ts.car.service.carplay.IRouteGuidanceListener") }.getOrNull()
        cpRouteListenerClass = routeGuidanceListenerClass

        val mgr = providerClass.getMethod("get", Class::class.java, Context::class.java)
            .invoke(null, cpMgrClass, ctx.applicationContext) ?: return
        cpManager = mgr
        cpMgrIface = cpMgrClass
        val gen = ++cpGen // listeners from an earlier init go quiet
        cpNowPlayingRegistered = false
        cpStateRegistered = false
        cpRouteRegistered = false

        val npProxy = safeProxy(cl, nowPlayingListenerClass, { gen == cpGen }) { methodName, args ->
            if (methodName == "onNowPlayingInfoChanged" || methodName == "onArtworkUpdate") {
                val info = args?.getOrNull(0)
                // This callback already arrives on a binder thread: do the reflection and artwork decode here, not on main.
                synchronized(cpParseLock) { parseCpNowPlaying(methodName, info) }
                main.post { update() }
            }
        }
        cpNowPlayingProxy = npProxy

        // ICarPlayStateListener on this firmware (ts-platform-library.jar): onSessionStateChanged(int),
        // onSessionConnectStateChanged(int, boolean, String), onCarPlaySessionConnectStateChanged(int, boolean,
        // String, boolean), onCarPlayMediaFocusStateChanged(boolean), onAppStateChanged(int, boolean, int).
        // SessionStatus: 1 = activating, 2 = activated, 3 = deactivating, 4 = deactivated, 5 = connect failed.
        val stateProxy = safeProxy(cl, stateListenerClass, { gen == cpGen }) { methodName, args ->
            when (methodName) {
                "onSessionStateChanged", "onSessionConnectStateChanged", "onCarPlaySessionConnectStateChanged" -> {
                    // Already on a binder thread: the follow-up binder calls happen here, only the UI update goes to main.
                    // Connection is decided by syncCarPlayState (debounced), so a single status dip cannot blank the card.
                    val was = cpConnected
                    syncCarPlayState()
                    Log.i(TAG, "CarPlay $methodName(${args?.joinToString()}) -> cpConnected=$cpConnected")
                    if (cpConnected && !was) {
                        registerCpNowPlayingListener(force = true)
                        reattachWantedCarPlaySurface("session-connected")
                    }
                    main.post { update() }
                }
                "onCarPlayMediaFocusStateChanged" -> {
                    val focus = args?.getOrNull(0) as? Boolean ?: false
                    main.post {
                        cpMediaFocus = focus
                        Log.i(TAG, "CarPlay media focus=$focus")
                        update()
                    }
                }
            }
        }
        cpStateProxy = stateProxy

        val routeProxy = routeGuidanceListenerClass?.let { cls ->
            safeProxy(cl, cls, { gen == cpGen }) { methodName, args ->
                if (methodName == "onRouteGuidanceInfoChanged") {
                    val info = args?.getOrNull(0)
                    main.post { parseCpRouteGuidance(info) }
                }
            }
        }
        cpRouteProxy = routeProxy

        fun registerCpCallbacks() {
            registerCpStateListener(force = true)
            registerCpRouteListener(force = true)
            // Always listen for now-playing: the session usually starts long after this service connects.
            registerCpNowPlayingListener(force = true)
            syncCarPlayState()
            Log.i(TAG, "CarPlay bridge connected, cpConnected=$cpConnected")
        }

        val connProxy = safeProxy(cl, connListenerClass, { gen == cpGen }) { methodName, args ->
            when (methodName) {
                "onServiceConnected" -> {
                    val connectedService = args?.getOrNull(0)
                    if (connectedService != null && cpMgrClass.isInstance(connectedService)) {
                        cpManager = connectedService
                    }
                    cpServiceConnected = true
                    cpInitBackoffMs = CarPlayNowPlayingLogic.resetBackoffMs()
                    Log.i(TAG, "ICarPlayAppManager connected")
                    registerCpCallbacks()
                    main.post { update() }
                }
                "onServiceDisconnected" -> {
                    Log.w(TAG, "ICarPlayAppManager disconnected")
                    dropCarPlayAppBridge()
                    main.post { update() }
                    scheduleCarPlayAppReconnect()
                }
            }
        }

        swapConnListener(cpMgrClass, connListenerClass, mgr, cpConnProxy, connProxy)
        cpConnProxy = connProxy
        Log.i(TAG, "ICarPlayAppManager bind requested")
    }

    /**
     * Connects to ThunderSoft's ICarPlayServiceManager (verified from ts-platform-library.jar & ts-carplay-app.apk):
     * setSurface(Surface, int screenType) [0 = main, 1 = cluster], screenTouchEvent(MotionEvent),
     * and ICarPlayServiceListener.onRequestVideoFocusChanged(int).
     */
    private fun initCarPlayService() {
        if (projectionReleased) return
        val cl = getTsClassLoader("com.ts.carplay") ?: return
        val providerClass = cl.loadClass("com.ts.car.core.ServiceProvider")
        val connListenerClass = cl.loadClass("ts.car.service.IServiceConnectionListener")
        val svcMgrClass = cl.loadClass("ts.car.service.carplay.ICarPlayServiceManager")
        val svcListenerClass = runCatching { cl.loadClass("ts.car.service.carplay.ICarPlayServiceListener") }.getOrNull()
        cpSvcListenerClass = svcListenerClass

        val mgr = providerClass.getMethod("get", Class::class.java, Context::class.java)
            .invoke(null, svcMgrClass, ctx.applicationContext) ?: return
        cpServiceMgr = mgr
        cpServiceIface = svcMgrClass
        val gen = ++cpSvcGen
        cpSvcListenerRegistered = false

        val svcListenerProxy = svcListenerClass?.let { cls ->
            safeProxy(cl, cls, { gen == cpSvcGen }) { methodName, args ->
                if (methodName == "onRequestVideoFocusChanged") {
                    val focus = (args?.getOrNull(0) as? Number)?.toInt() ?: 0
                    Log.i(TAG, "CarPlay video focus=$focus (0=CarPlay, 1=native, 2=native home)")
                    main.post {
                        _cpVideoFocus.value = focus
                        reattachWantedCarPlaySurface("video-focus-$focus")
                    }
                }
            }
        }
        cpSvcListenerProxy = svcListenerProxy

        val connProxy = safeProxy(cl, connListenerClass, { gen == cpSvcGen }) { methodName, args ->
            when (methodName) {
                "onServiceConnected" -> {
                    val connectedService = args?.getOrNull(0)
                    if (connectedService != null && svcMgrClass.isInstance(connectedService)) {
                        cpServiceMgr = connectedService
                    }
                    cpServiceMgrConnected = true
                    cpSvcInitBackoffMs = CarPlayNowPlayingLogic.resetBackoffMs()
                    _cpProjectionError.value = null
                    Log.i(TAG, "ICarPlayServiceManager connected")
                    registerCpServiceListener(force = true)
                    reattachWantedCarPlaySurface("service-connected")
                }
                "onServiceDisconnected" -> {
                    Log.w(TAG, "ICarPlayServiceManager disconnected")
                    dropCarPlayServiceBridge()
                    scheduleCarPlayServiceReconnect()
                }
            }
        }

        swapConnListener(svcMgrClass, connListenerClass, mgr, cpSvcConnProxy, connProxy)
        cpSvcConnProxy = connProxy
        Log.i(TAG, "ICarPlayServiceManager bind requested")
    }

    @Synchronized
    private fun clearCpAttachedSurfaceState() {
        cpAttachedSurface = null
        cpAttachedWidth = 0
        cpAttachedHeight = 0
    }

    /**
     * Attaches a [Surface] to ThunderSoft's ICarPlayServiceManager so Apple CarPlay video renders
     * inside the Map widget. screenType: 0 = main CarPlay display, 1 = cluster map display
     * (verified from ts-carplay-app.apk LinkStatusModel.show & NavigationProxy.setSurface).
     */
    @Synchronized
    fun attachCarPlaySurface(
        surface: Surface,
        width: Int,
        height: Int,
        useCluster: Boolean = false,
        force: Boolean = false,
    ): Boolean {
        cpWantedSurface = surface
        cpWantedCluster = useCluster
        cpWantedWidth = width
        cpWantedHeight = height
        if (!cpServiceMgrConnected) {
            val err = "CarPlay video service not connected"
            Log.w(TAG, "attachCarPlaySurface skipped: $err")
            _cpProjectionError.value = err
            return false
        }
        val mgr = cpServiceMgr
        if (mgr == null) {
            val err = "CarPlay video service missing"
            Log.w(TAG, "attachCarPlaySurface skipped: $err")
            _cpProjectionError.value = err
            return false
        }
        val iface = cpServiceIface ?: mgr.javaClass
        if (!surface.isValid || width <= 0 || height <= 0) {
            val err = "CarPlay surface invalid (${width}x$height valid=${surface.isValid})"
            Log.w(TAG, "attachCarPlaySurface skipped: $err")
            _cpProjectionError.value = err
            return false
        }
        val cluster = useCluster && !cpClusterFallbackMain
        if (!force && cpAttachedSurface === surface && cpAttachedCluster == cluster && cpAttachedWidth == width && cpAttachedHeight == height) {
            return true
        }
        return runCatching {
            if (cpAttachedSurface != null && (cpAttachedCluster != cluster || force)) {
                detachCarPlaySurface(useCluster = cpAttachedCluster)
            }
            val screenType = if (cluster) 1 else 0
            Log.i(TAG, "CP setSurface(screenType=$screenType, ${width}x$height, force=$force, clusterWanted=$useCluster, fallbackMain=$cpClusterFallbackMain, videoFocus=${_cpVideoFocus.value})")
            val twoArg = runCatching {
                iface.getMethod("setSurface", Surface::class.java, Int::class.javaPrimitiveType)
            }.getOrNull()
            if (twoArg != null) {
                twoArg.invoke(mgr, surface, screenType)
            } else {
                Log.w(TAG, "ICarPlayServiceManager.setSurface(Surface, int) missing; trying setSurface(Surface)")
                iface.getMethod("setSurface", Surface::class.java).invoke(mgr, surface)
            }
            cpAttachedSurface = surface
            cpAttachedCluster = cluster
            cpAttachedWidth = width
            cpAttachedHeight = height
            _cpProjectionError.value = null
            // Ask CarPlay to show maps (1) or the normal UI (0). Documented on this firmware; logged if the call is absent.
            requestCarPlayUi(if (cluster) 1 else 0)
            Log.i(TAG, "attachCarPlaySurface ok screenType=$screenType ${width}x$height")
            true
        }.getOrElse {
            val err = unwrapError(it)
            Log.w(TAG, "attachCarPlaySurface(cluster=$useCluster, ${width}x$height) failed: $err")
            _cpProjectionError.value = err
            false
        }
    }

    /**
     * Map Only uses CarPlay screenType 1. If that stream never produces frames, retry the main
     * surface so the widget is not left blank behind a green CP badge.
     */
    @Synchronized
    fun fallbackCarPlayClusterToMain(reason: String) {
        if (cpClusterFallbackMain) return
        cpClusterFallbackMain = true
        Log.w(TAG, "CarPlay cluster surface produced no frames ($reason); retrying main screenType=0")
        reattachWantedCarPlaySurface("cluster-fallback")
    }

    /** Called by the Map widget when CarPlay frames never arrive after attach retries. */
    fun reportCarPlayVideoStall(reason: String) {
        val err = "CarPlay video blank ($reason, focus=${_cpVideoFocus.value}, attached=${cpAttachedSurface != null})"
        Log.w(TAG, err)
        if (_cpProjectionError.value == null) _cpProjectionError.value = err
    }

    /** Releases the Map widget's CarPlay [Surface] so full-screen CarPlayDisplayActivity can reclaim it cleanly. */
    @Synchronized
    fun detachCarPlaySurface(surface: Surface? = null, useCluster: Boolean? = null) {
        val current = cpAttachedSurface
        if (surface != null && current != null && current !== surface) return
        if (current == null) {
            if (surface == null || cpWantedSurface === surface) cpWantedSurface = null
            return
        }
        val mgr = cpServiceMgr
        val iface = cpServiceIface ?: mgr?.javaClass
        val cluster = useCluster ?: cpAttachedCluster
        if (cpServiceMgrConnected && mgr != null && iface != null) {
            runCatching {
                val screenType = if (cluster) 1 else 0
                Log.i(TAG, "CP setSurface(null, screenType=$screenType)")
                val twoArg = runCatching {
                    iface.getMethod("setSurface", Surface::class.java, Int::class.javaPrimitiveType)
                }.getOrNull()
                if (twoArg != null) {
                    twoArg.invoke(mgr, null, screenType)
                } else {
                    iface.getMethod("setSurface", Surface::class.java).invoke(mgr, null)
                }
            }.onFailure { Log.w(TAG, "detachCarPlaySurface(cluster=$cluster) failed: ${unwrapError(it)}") }
        } else {
            Log.i(TAG, "detachCarPlaySurface skipped IPC (connected=$cpServiceMgrConnected)")
        }
        cpAttachedSurface = null
        cpAttachedWidth = 0
        cpAttachedHeight = 0
        if (surface == null || cpWantedSurface === surface) {
            cpWantedSurface = null
        }
    }

    /** Forwards touch gestures on the Map widget's CarPlay projection surface into CarPlay. */
    fun sendCarPlayTouch(event: MotionEvent, viewWidth: Int = 0, viewHeight: Int = 0, fitInside: Boolean = false) {
        if (!cpServiceMgrConnected) return
        val mgr = cpServiceMgr ?: return
        val iface = cpServiceIface ?: mgr.javaClass
        sendTouchAsync("sendCarPlayTouch", mgr, iface, event, viewWidth, viewHeight, fitInside)
    }

    private fun parseCpRouteGuidance(info: Any?) {
        if (info == null) return
        runCatching {
            val cls = info.javaClass
            val state = (runCatching { cls.getMethod("getRouteGuidanceState").invoke(info) as? Number }.getOrNull())?.toInt() ?: 0
            if (!cpConnected || state <= 0) {
                _cpNavInfo.value = null
                return@runCatching
            }
            val road = (runCatching { cls.getMethod("getAfterManeuverRoadName").invoke(info) as? String }.getOrNull())?.trim().orEmpty()
            val dist = (runCatching { cls.getMethod("getDistanceToNextManeuverDisplayStr").invoke(info) as? String }.getOrNull())?.trim().orEmpty()
            val rem = (runCatching { cls.getMethod("getDistanceRemainingDisplayStr").invoke(info) as? String }.getOrNull())?.trim().orEmpty()
            val cur = _cpNavInfo.value ?: AaNavInfo(status = 1)
            _cpNavInfo.value = cur.copy(
                status = 1,
                nextRoad = road.ifEmpty { cur.nextRoad },
                distanceText = dist.ifEmpty { cur.distanceText },
                etaText = rem.ifEmpty { cur.etaText },
            )
        }.onFailure { Log.w(TAG, "parseCpRouteGuidance error: ${unwrapError(it)}") }
    }

    private fun maybeInitCarPlay(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        val waitingForConnect = cpManager != null && !cpServiceConnected
        if (waitingForConnect && now < cpInitRetryAt && !force) return
        if (!CarPlayNowPlayingLogic.shouldAttemptReconnect(
                released = projectionReleased,
                bridgeConnected = cpServiceConnected,
                nowMs = now,
                retryAtMs = if (waitingForConnect) 0L else cpInitRetryAt,
                force = force || waitingForConnect && now >= cpInitRetryAt,
            )
        ) {
            return
        }
        synchronized(cpInitLock) {
            val lockedNow = SystemClock.elapsedRealtime()
            if (projectionReleased || cpServiceConnected) return
            if (cpManager != null && lockedNow < cpInitRetryAt && !force) return
            if (cpManager != null && !cpServiceConnected && lockedNow >= cpInitRetryAt) {
                Log.w(TAG, "ICarPlayAppManager bind timed out; dropping stale manager")
                dropCarPlayAppBridge()
            }
            if (!CarPlayNowPlayingLogic.shouldAttemptReconnect(
                    released = projectionReleased,
                    bridgeConnected = cpServiceConnected || cpManager != null,
                    nowMs = lockedNow,
                    retryAtMs = cpInitRetryAt,
                    force = force,
                )
            ) {
                return
            }
            cpInitRetryAt = lockedNow + cpInitBackoffMs
            runCatching { initCarPlay() }
                .onFailure { Log.w(TAG, "initCarPlay failed: ${unwrapError(it)}") }
            if (cpManager != null) {
                cpInitBackoffMs = CarPlayNowPlayingLogic.resetBackoffMs()
            } else {
                Log.w(TAG, "CarPlay bridge not ready; retrying in ${cpInitBackoffMs}ms")
                cpInitBackoffMs = CarPlayNowPlayingLogic.nextBackoffMs(cpInitBackoffMs)
            }
        }
    }

    private fun maybeInitCarPlayService(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        val waitingForConnect = cpServiceMgr != null && !cpServiceMgrConnected
        if (waitingForConnect && now < cpSvcInitRetryAt && !force) return
        if (!CarPlayNowPlayingLogic.shouldAttemptReconnect(
                released = projectionReleased,
                bridgeConnected = cpServiceMgrConnected,
                nowMs = now,
                retryAtMs = if (waitingForConnect) 0L else cpSvcInitRetryAt,
                force = force || waitingForConnect && now >= cpSvcInitRetryAt,
            )
        ) {
            return
        }
        synchronized(cpSvcInitLock) {
            val lockedNow = SystemClock.elapsedRealtime()
            if (projectionReleased || cpServiceMgrConnected) return
            if (cpServiceMgr != null && lockedNow < cpSvcInitRetryAt && !force) return
            if (cpServiceMgr != null && !cpServiceMgrConnected && lockedNow >= cpSvcInitRetryAt) {
                Log.w(TAG, "ICarPlayServiceManager bind timed out; dropping stale manager")
                dropCarPlayServiceBridge()
            }
            if (!CarPlayNowPlayingLogic.shouldAttemptReconnect(
                    released = projectionReleased,
                    bridgeConnected = cpServiceMgrConnected || cpServiceMgr != null,
                    nowMs = lockedNow,
                    retryAtMs = cpSvcInitRetryAt,
                    force = force,
                )
            ) {
                return
            }
            cpSvcInitRetryAt = lockedNow + cpSvcInitBackoffMs
            runCatching { initCarPlayService() }
                .onFailure { Log.w(TAG, "initCarPlayService failed: ${unwrapError(it)}") }
            if (cpServiceMgr != null) {
                cpSvcInitBackoffMs = CarPlayNowPlayingLogic.resetBackoffMs()
            } else {
                Log.w(TAG, "CarPlay video bridge not ready; retrying in ${cpSvcInitBackoffMs}ms")
                cpSvcInitBackoffMs = CarPlayNowPlayingLogic.nextBackoffMs(cpSvcInitBackoffMs)
            }
        }
    }

    private fun dropCarPlayAppBridge() {
        cpServiceConnected = false
        unregisterCpAppListeners()
        cpManager = null
        cpNowPlayingRegistered = false
        cpStateRegistered = false
        cpRouteRegistered = false
        synchronized(cpParseLock) {
            cpConnected = false
            cpDisconnectMisses = 0
            clearCpState()
        }
    }

    private fun dropCarPlayServiceBridge() {
        cpServiceMgrConnected = false
        unregisterCpServiceListener()
        cpServiceMgr = null
        cpSvcListenerRegistered = false
        clearCpAttachedSurfaceState()
        _cpProjectionError.value = "CarPlay video service disconnected"
    }

    private fun scheduleCarPlayAppReconnect() {
        if (projectionReleased) return
        val delayMs = cpInitBackoffMs
        cpInitBackoffMs = CarPlayNowPlayingLogic.nextBackoffMs(cpInitBackoffMs)
        Log.i(TAG, "CarPlay app bridge reconnect in ${delayMs}ms")
        main.postDelayed({
            if (!projectionReleased && !cpServiceConnected) maybeInitCarPlay(force = true)
        }, delayMs)
    }

    private fun scheduleCarPlayServiceReconnect() {
        if (projectionReleased) return
        val delayMs = cpSvcInitBackoffMs
        cpSvcInitBackoffMs = CarPlayNowPlayingLogic.nextBackoffMs(cpSvcInitBackoffMs)
        Log.i(TAG, "CarPlay video bridge reconnect in ${delayMs}ms")
        main.postDelayed({
            if (!projectionReleased && !cpServiceMgrConnected) maybeInitCarPlayService(force = true)
        }, delayMs)
    }

    private fun unregisterListener(mgr: Any?, iface: Class<*>?, method: String, listenerClass: Class<*>?, proxy: Any?) {
        if (mgr == null || iface == null || listenerClass == null || proxy == null) return
        runCatching { iface.getMethod(method, listenerClass).invoke(mgr, proxy) }
            .onFailure { Log.i(TAG, "$method unavailable or failed: ${unwrapError(it)}") }
    }

    private fun unregisterCpAppListeners() {
        val mgr = cpManager
        val iface = cpMgrIface ?: mgr?.javaClass
        unregisterListener(mgr, iface, "unregisterNowPlayingListener", cpNowPlayingListenerClass, cpNowPlayingProxy)
        unregisterListener(mgr, iface, "unregisterCarPlayStateListener", cpStateListenerClass, cpStateProxy)
        unregisterListener(mgr, iface, "unregisterRouteGuidanceListener", cpRouteListenerClass, cpRouteProxy)
    }

    private fun unregisterCpServiceListener() {
        val mgr = cpServiceMgr
        val iface = cpServiceIface ?: mgr?.javaClass
        unregisterListener(mgr, iface, "unregisterCarPlayServiceListener", cpSvcListenerClass, cpSvcListenerProxy)
    }

    private fun registerCpNowPlayingListener(force: Boolean = false) {
        if (cpNowPlayingRegistered && !force) return
        val activeMgr = cpManager ?: return
        val proxy = cpNowPlayingProxy ?: return
        val listenerClass = cpNowPlayingListenerClass ?: return
        val iface = cpMgrIface ?: activeMgr.javaClass
        if (force && cpNowPlayingRegistered) {
            unregisterListener(activeMgr, iface, "unregisterNowPlayingListener", listenerClass, proxy)
            cpNowPlayingRegistered = false
        }
        val ok = runCatching {
            iface.getMethod("registerNowPlayingListener", listenerClass).invoke(activeMgr, proxy)
        }.onFailure { Log.w(TAG, "registerNowPlayingListener failed: ${unwrapError(it)}") }.isSuccess
        cpNowPlayingRegistered = ok
        if (ok) Log.i(TAG, "registerNowPlayingListener ok")
    }

    private fun registerCpStateListener(force: Boolean = false) {
        if (cpStateRegistered && !force) return
        val activeMgr = cpManager ?: return
        val proxy = cpStateProxy ?: return
        val listenerClass = cpStateListenerClass ?: return
        val iface = cpMgrIface ?: activeMgr.javaClass
        if (force && cpStateRegistered) {
            unregisterListener(activeMgr, iface, "unregisterCarPlayStateListener", listenerClass, proxy)
            cpStateRegistered = false
        }
        val ok = runCatching {
            iface.getMethod("registerCarPlayStateListener", listenerClass).invoke(activeMgr, proxy)
        }.onFailure { Log.w(TAG, "registerCarPlayStateListener failed: ${unwrapError(it)}") }.isSuccess
        cpStateRegistered = ok
        if (ok) Log.i(TAG, "registerCarPlayStateListener ok")
    }

    private fun registerCpRouteListener(force: Boolean = false) {
        if (cpRouteRegistered && !force) return
        val activeMgr = cpManager ?: return
        val proxy = cpRouteProxy ?: return
        val listenerClass = cpRouteListenerClass ?: return
        val iface = cpMgrIface ?: activeMgr.javaClass
        if (force && cpRouteRegistered) {
            unregisterListener(activeMgr, iface, "unregisterRouteGuidanceListener", listenerClass, proxy)
            cpRouteRegistered = false
        }
        val ok = runCatching {
            iface.getMethod("registerRouteGuidanceListener", listenerClass).invoke(activeMgr, proxy)
        }.onFailure { Log.w(TAG, "registerRouteGuidanceListener failed: ${unwrapError(it)}") }.isSuccess
        cpRouteRegistered = ok
        if (ok) Log.i(TAG, "registerRouteGuidanceListener ok")
    }

    private fun registerCpServiceListener(force: Boolean = false) {
        if (cpSvcListenerRegistered && !force) return
        val activeMgr = cpServiceMgr ?: return
        val proxy = cpSvcListenerProxy ?: return
        val listenerClass = cpSvcListenerClass ?: return
        val iface = cpServiceIface ?: activeMgr.javaClass
        if (force && cpSvcListenerRegistered) {
            unregisterListener(activeMgr, iface, "unregisterCarPlayServiceListener", listenerClass, proxy)
            cpSvcListenerRegistered = false
        }
        val ok = runCatching {
            iface.getMethod("registerCarPlayServiceListener", listenerClass).invoke(activeMgr, proxy)
        }.onFailure { Log.w(TAG, "registerCarPlayServiceListener failed: ${unwrapError(it)}") }.isSuccess
        cpSvcListenerRegistered = ok
        if (ok) Log.i(TAG, "registerCarPlayServiceListener ok")
    }

    private fun retryCpListenerRegistration() {
        if (cpServiceConnected) {
            registerCpStateListener()
            registerCpRouteListener()
            registerCpNowPlayingListener()
        }
        if (cpServiceMgrConnected) registerCpServiceListener()
    }

    @Synchronized
    private fun reattachWantedCarPlaySurface(reason: String) {
        val surface = cpWantedSurface ?: return
        if (!surface.isValid || cpWantedWidth <= 0 || cpWantedHeight <= 0) return
        Log.i(TAG, "CarPlay reattach ($reason) ${cpWantedWidth}x${cpWantedHeight} cluster=$cpWantedCluster")
        attachCarPlaySurface(surface, cpWantedWidth, cpWantedHeight, useCluster = cpWantedCluster, force = true)
    }

    /**
     * Documented CarPlay UI request: 0 normal, 1 map. Tried on the video service first, then the app manager.
     * Failure is logged; a missing method is not treated as an attach error.
     */
    private fun requestCarPlayUi(launchMode: Int) {
        val svc = cpServiceMgr
        if (cpServiceMgrConnected && svc != null) {
            val ok = runCatching {
                (cpServiceIface ?: svc.javaClass).getMethod("requestUi", Int::class.javaPrimitiveType).invoke(svc, launchMode)
            }.onFailure { Log.i(TAG, "ICarPlayServiceManager.requestUi($launchMode) unavailable: ${unwrapError(it)}") }.isSuccess
            if (ok) {
                Log.i(TAG, "ICarPlayServiceManager.requestUi($launchMode) ok")
                return
            }
        }
        val app = cpManager
        if (cpServiceConnected && app != null) {
            runCatching {
                (cpMgrIface ?: app.javaClass).getMethod("requestUi", Int::class.javaPrimitiveType).invoke(app, launchMode)
            }.onSuccess { Log.i(TAG, "ICarPlayAppManager.requestUi($launchMode) ok") }
                .onFailure { Log.i(TAG, "ICarPlayAppManager.requestUi($launchMode) unavailable: ${unwrapError(it)}") }
        }
    }

    private fun refreshOnForeground() {
        if (!projPolling.compareAndSet(false, true)) {
            Log.i(TAG, "foreground media refresh skipped; projection poll already running")
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                pollProjectionState()
            } catch (t: Throwable) {
                Log.w(TAG, "foreground media refresh failed: ${unwrapError(t)}")
            } finally {
                projPolling.set(false)
            }
            main.post { update() }
        }
    }

    private fun syncCarPlayState() {
        maybeInitCarPlay()
        maybeInitCarPlayService()
        retryCpListenerRegistration()
        if (!cpServiceConnected) return
        val mgr = cpManager ?: return
        val iface = cpMgrIface ?: mgr.javaClass
        synchronized(cpSyncLock) {
            runCatching {
                val status = (iface.getMethod("getCarPlaySessionStatus").invoke(mgr) as? Number)?.toInt() ?: 0
                val reportedConnected = (status == 1 || status == 2)
                val was = cpConnected
                if (reportedConnected) {
                    cpDisconnectMisses = 0
                    cpStateCleared = false
                    cpConnected = true
                    if (!was) {
                        Log.i(TAG, "CarPlay session status=$status cpConnected=true")
                        // ICarPlayAppManager has no getter for current now-playing metadata to seed on connect.
                        registerCpNowPlayingListener(force = true)
                        reattachWantedCarPlaySurface("session-sync")
                    }
                } else {
                    cpDisconnectMisses = CarPlayNowPlayingLogic.nextDisconnectMisses(false, cpDisconnectMisses)
                    if (CarPlayNowPlayingLogic.shouldClearOnDisconnectPoll(
                            reportedConnected = false,
                            consecutiveMisses = cpDisconnectMisses,
                            alreadyCleared = cpStateCleared,
                        )
                    ) {
                        if (was) Log.i(TAG, "CarPlay session status=$status cpConnected=false")
                        cpConnected = false
                        synchronized(cpParseLock) { clearCpState() }
                    }
                }
            }.onFailure { Log.w(TAG, "getCarPlaySessionStatus failed: ${unwrapError(it)}") }
        }
    }

    /** Forgets the last CarPlay track, so a stale title can't keep the CarPlay card up after the phone leaves. */
    private fun clearCpState() {
        cpPlaying = false
        cpMediaFocus = false
        cpTitle = ""
        cpArtist = ""
        cpAlbum = ""
        cpArt = null
        cpArtKey = ""
        cpStateCleared = true
        cpDurationMs = 0L
        cpPositionMs = 0L
        cpPositionRealtime = 0L
        _cpNavInfo.value = null
        _cpVideoFocus.value = 0
        _cpProjectionError.value = null
        cpClusterFallbackMain = false
    }

    private fun parseCpNowPlaying(callback: String, info: Any?) {
        if (info == null) {
            Log.w(TAG, "CarPlay $callback with null payload")
            return
        }
        runCatching {
            val cls = info.javaClass
            val title = (runCatching { cls.getMethod("getMediaItemTitle").invoke(info) as? String }.getOrNull())
                ?.trim().orEmpty()
            val artist = (runCatching { cls.getMethod("getMediaItemArtist").invoke(info) as? String }.getOrNull())
                ?.trim().orEmpty()
            val album = (runCatching { cls.getMethod("getAlbumTitle").invoke(info) as? String }.getOrNull())
                ?.trim().orEmpty()
            val durationMs = (runCatching { cls.getMethod("getMediaItemPlaybackDurationMs").invoke(info) as? Number }.getOrNull())
                ?.toLong() ?: 0L
            val elapsedResult = runCatching { cls.getMethod("getPlaybackElapsedTimeMs").invoke(info) as? Number }
            val elapsedMs = elapsedResult.getOrNull()?.toLong() ?: 0L
            val statusResult = runCatching { cls.getMethod("getPlaybackStatus").invoke(info) as? Number }
            val statusValue = statusResult.getOrNull()?.toInt()
            val artBytes = runCatching { cls.getMethod("getArtworkData").invoke(info) as? ByteArray }.getOrNull()
            val artPath = runCatching { cls.getMethod("getArtworkPath").invoke(info) as? String }.getOrNull()
            val identityChanged = CarPlayNowPlayingLogic.trackIdentityChanged(
                cpTitle, cpArtist, cpAlbum, title, artist, album,
            )
            val hasArtwork = (artBytes != null && artBytes.isNotEmpty()) || !artPath.isNullOrBlank()
            val statusPresent = CarPlayNowPlayingLogic.playbackStatusPresent(
                getterSucceeded = statusResult.isSuccess,
                status = statusValue,
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                elapsedMs = elapsedMs,
                hasArtwork = hasArtwork,
            )
            val previousElapsed = cpPositionMs
            val positionAdvanced = elapsedResult.isSuccess &&
                CarPlayNowPlayingLogic.positionAdvanced(previousElapsed, elapsedMs)

            if (title.isNotEmpty()) cpTitle = title
            cpArtist = when {
                artist.isNotEmpty() -> artist
                album.isNotEmpty() -> album
                else -> cpArtist
            }
            if (album.isNotEmpty()) cpAlbum = album
            if (durationMs > 0L) cpDurationMs = durationMs
            if (elapsedMs >= 0L && elapsedResult.isSuccess) {
                cpPositionMs = elapsedMs
                cpPositionRealtime = SystemClock.elapsedRealtime()
            }
            cpPlaying = CarPlayNowPlayingLogic.playingAfterUpdate(
                statusPresent = statusPresent,
                status = statusValue ?: 0,
                previousPlaying = cpPlaying,
                trackChanged = identityChanged && title.isNotEmpty(),
                positionAdvanced = positionAdvanced,
            )
            if (cpPlaying || title.isNotEmpty()) cpConnected = true

            val newArtKey = "$title|$artist|$album|${artBytes?.size ?: 0}|${artPath.orEmpty()}"
            if (newArtKey != cpArtKey || (identityChanged && !hasArtwork)) {
                cpArtKey = newArtKey
                val decoded = when {
                    artBytes != null && artBytes.isNotEmpty() ->
                        runCatching { BitmapFactory.decodeByteArray(artBytes, 0, artBytes.size) }.getOrNull()
                    !artPath.isNullOrBlank() ->
                        runCatching { BitmapFactory.decodeFile(artPath) }.getOrNull()
                    else -> null
                }
                val previousArt = cpArt
                cpArt = CarPlayNowPlayingLogic.artworkAfterUpdate(identityChanged, hasArtwork, decoded, cpArt)
                if (cpArt !== previousArt) {
                    val reason = when {
                        cpArt != null && previousArt == null -> "set"
                        cpArt != null -> "replaced"
                        identityChanged -> "cleared-track-change"
                        hasArtwork -> "cleared-decode-failed"
                        else -> "cleared"
                    }
                    Log.i(TAG, "art source: $reason callback=$callback title=${title.ifEmpty { cpTitle }} hasArtwork=$hasArtwork identityChanged=$identityChanged")
                } else if (!hasArtwork && previousArt != null) {
                    Log.i(TAG, "art source: kept callback=$callback title=${title.ifEmpty { cpTitle }} identityChanged=$identityChanged")
                }
            }
            Log.i(
                TAG,
                "CarPlay $callback title=${title.ifEmpty { cpTitle }} statusPresent=$statusPresent status=$statusValue playing=$cpPlaying pos=$elapsedMs art=$hasArtwork",
            )
        }.onFailure { Log.w(TAG, "parseCpNowPlaying error: ${it.message}") }
    }

    private fun pollProjectionState() {
        syncAndroidAutoState()
        syncCarPlayState()
    }

    private fun canReadMediaSessions(): Boolean {
        if (!NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)) return false
        return try {
            msm.getActiveSessions(component)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    /**
     * Tries to write enabled_notification_listeners directly if WRITE_SECURE_SETTINGS is granted.
     */
    private fun tryEnableDirectly(): Boolean {
        return try {
            val flat = component.flattenToString()
            val cr = ctx.contentResolver
            val current = Settings.Secure.getString(cr, "enabled_notification_listeners") ?: ""
            if (!current.split(":").contains(flat)) {
                val updated = if (current.isEmpty()) flat else "$current:$flat"
                Settings.Secure.putString(cr, "enabled_notification_listeners", updated)
            }
            canReadMediaSessions()
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Grants notification listener access through LocalAdb (`cmd notification allow_listener`), which is
     * required on Android 11+ because editing Settings.Secure alone does not bind the listener service.
     */
    suspend fun grantAccessViaAdb(): Boolean {
        val a = adb ?: return false
        val listener = com.sharkhome.launcher.system.LocalAdb.q(component.flattenToString())
        val pkg = com.sharkhome.launcher.system.LocalAdb.q(ctx.packageName)
        val ok = kotlinx.coroutines.withTimeoutOrNull(5000L) {
            runCatching {
                if (a.state.value != com.sharkhome.launcher.system.LocalAdb.State.CONNECTED && !a.connect()) {
                    return@runCatching false
                }
                a.shell("cmd notification allow_listener $listener")
                a.shell("pm grant $pkg android.permission.WRITE_SECURE_SETTINGS")
                delay(250L)
                true
            }.getOrDefault(false)
        } ?: false
        if (!ok) return false
        tryEnableDirectly()
        val granted = canReadMediaSessions()
        if (granted) {
            kotlinx.coroutines.withContext(Dispatchers.Main) { start() }
        }
        return granted
    }

    /**
     * Enables media-session access in-app: tries direct write first, then Local ADB (`cmd notification allow_listener`),
     * then falls back to Settings if Local ADB is unavailable.
     */
    suspend fun enableAccessWithAdb(): Boolean {
        if (tryEnableDirectly()) {
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                start()
                android.widget.Toast.makeText(ctx, "Media access enabled", android.widget.Toast.LENGTH_SHORT).show()
            }
            return true
        }
        if (grantAccessViaAdb()) {
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(ctx, "Media access enabled via Local ADB", android.widget.Toast.LENGTH_SHORT).show()
            }
            return true
        }
        return kotlinx.coroutines.withContext(Dispatchers.Main) {
            openAccessSettings()
        }
    }

    /**
     * Opens the screen where media access is granted. BYD head units have no notification-access
     * settings page, so this first tries direct activation (if WRITE_SECURE_SETTINGS is held),
     * then the usual Android settings screens, and finally falls back to the adb explanation.
     */
    fun openAccessSettings(): Boolean {
        if (tryEnableDirectly()) {
            start()
            android.widget.Toast.makeText(ctx, "Media access enabled", android.widget.Toast.LENGTH_SHORT).show()
            return true
        }
        val pm = ctx.packageManager
        val candidates = listOf(
            Intent("android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS")
                .putExtra("android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME", component.flattenToString()),
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}")),
        )
        for (i in candidates) {
            if (i.resolveActivity(pm) == null) continue
            val ok = runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
            if (ok) return true
        }
        android.widget.Toast.makeText(
            ctx,
            "Turn on USB Debugging in Quick Settings (or accept the ADB prompt), then tap Allow media access again.",
            android.widget.Toast.LENGTH_LONG,
        ).show()
        return false
    }

    private fun pick(list: List<MediaController>?) {
        val next = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list?.firstOrNull { !it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank() }
            ?: list?.firstOrNull()
        if (next?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = next
            next?.registerCallback(callback, main)
            ctrlMeta = runCatching { next?.metadata }.getOrNull()
            ctrlState = runCatching { next?.playbackState }.getOrNull()
        }
        update()
    }

    private fun buildAaNowPlaying(): NowPlaying? {
        if (!aaConnected && !aaPlaying && aaTitle.isBlank()) return null
        val pos = if (aaPlaying && aaPositionRealtime > 0L) {
            aaPositionMs + (SystemClock.elapsedRealtime() - aaPositionRealtime).coerceAtLeast(0L)
        } else {
            aaPositionMs
        }
        return NowPlaying(
            title = aaTitle.ifBlank { "Android Auto" },
            artist = aaArtist.ifBlank { if (aaPlaying) "Playing via Android Auto" else "Android Auto connected" },
            art = aaArt,
            durationMs = aaDurationMs.coerceAtLeast(0L),
            positionMs = if (aaDurationMs > 0L) pos.coerceIn(0L, aaDurationMs) else pos.coerceAtLeast(0L),
            playing = aaPlaying,
            pkg = AA_PKG,
        )
    }

    private fun buildCpNowPlaying(): NowPlaying? {
        if (!cpConnected && !cpPlaying) return null
        val pos = if (cpPlaying && cpPositionRealtime > 0L) {
            cpPositionMs + (SystemClock.elapsedRealtime() - cpPositionRealtime).coerceAtLeast(0L)
        } else {
            cpPositionMs
        }
        return NowPlaying(
            title = cpTitle.ifBlank { "Apple CarPlay" },
            artist = cpArtist.ifBlank { if (cpPlaying) "Playing via CarPlay" else "CarPlay connected" },
            art = cpArt,
            durationMs = cpDurationMs.coerceAtLeast(0L),
            positionMs = if (cpDurationMs > 0L) pos.coerceIn(0L, cpDurationMs) else pos.coerceAtLeast(0L),
            playing = cpPlaying,
            pkg = CP_PKG,
        )
    }

    private fun buildControllerNowPlaying(): NowPlaying? {
        val c = controller ?: return null
        val md = ctrlMeta
        val st = ctrlState
        val playing = st?.state == PlaybackState.STATE_PLAYING
        val position = when {
            st == null -> 0L
            playing -> st.position + ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
            else -> st.position
        }
        return NowPlaying(
            title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Nothing playing",
            artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: "",
            art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART),
            durationMs = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            positionMs = position.coerceAtLeast(0L),
            playing = playing,
            pkg = c.packageName,
        )
    }

    private fun update() {
        _carPlayConnected.value = cpConnected
        val aa = buildAaNowPlaying()
        val cp = buildCpNowPlaying()
        val mc = buildControllerNowPlaying()

        val chosen = when {
            // 1. Any source actively playing takes priority
            aa?.playing == true -> aa
            cp?.playing == true -> cp
            mc?.playing == true -> mc
            // 1b. CarPlay holds the car's media focus (e.g. paused on the phone): show it, not an idle head-unit app
            cp != null && cpMediaFocus -> cp
            // 2. Connected projection session with track metadata
            aa != null && aaTitle.isNotBlank() -> aa
            cp != null && cpTitle.isNotBlank() -> cp
            // 3. Standard MediaSession with real metadata
            mc != null && mc.title != "Nothing playing" -> mc
            // 4. Connected projection session even before first track metadata arrives
            aa != null -> aa
            cp != null -> cp
            // 5. Fallback to idle MediaController or null
            else -> mc
        }
        _nowPlaying.value = keepArtForSameTrack(_nowPlaying.value, chosen)
    }

    /** A later MediaSession or CarPlay update for the same track must not drop a cover we already showed. */
    private fun keepArtForSameTrack(prev: NowPlaying?, next: NowPlaying?): NowPlaying? {
        if (next == null) return null
        val kept = CarPlayNowPlayingLogic.publishedArtAfterUpdate(
            prevTitle = prev?.title,
            prevArtist = prev?.artist,
            prevArt = prev?.art,
            title = next.title,
            artist = next.artist,
            art = next.art,
            stopped = next.title == "Nothing playing",
        )
        if (kept !== next.art) {
            Log.i(TAG, "art source: ${if (kept != null) "kept-published" else "cleared-published"} pkg=${next.pkg} title=${next.title} playing=${next.playing}")
        }
        return if (kept === next.art) next else next.copy(art = kept)
    }

    fun playPause() {
        val currentPkg = _nowPlaying.value?.pkg
        when (currentPkg) {
            AA_PKG -> {
                val wantPlay = !aaPlaying
                aaPlaying = wantPlay
                update()
                mediaWorker.execute {
                    val mgr = aaManager
                    val iface = mgr?.let { aaMgrIface ?: it.javaClass }
                    val ok = mgr != null && iface != null && runCatching {
                        iface.getMethod(if (wantPlay) "play" else "pause").invoke(mgr)
                    }.onFailure { Log.w(TAG, "AA playPause failed: ${unwrapError(it)}") }.isSuccess
                    if (!ok) {
                        main.post {
                            if (aaPlaying == wantPlay) {
                                aaPlaying = !wantPlay
                                update()
                            }
                        }
                    }
                }
            }
            CP_PKG -> {
                // HID 64 is a toggle. Keep the icon on the last known state until the next now-playing callback,
                // so a missed callback cannot leave play/pause inverted.
                val previous = CarPlayNowPlayingLogic.playingAfterToggleCommand(cpPlaying)
                Log.i(TAG, "CarPlay play/pause toggle requested, icon stays playing=$previous until callback")
                mediaWorker.execute {
                    val ok = sendCarPlayKey(64)
                    if (ok) {
                        registerCpNowPlayingListener(force = true)
                    } else {
                        Log.w(TAG, "CarPlay play/pause toggle failed; icon remains playing=$previous")
                    }
                }
            }
            else -> {
                val c = controller ?: return
                val wasPlaying = c.playbackState?.state == PlaybackState.STATE_PLAYING
                val key = if (wasPlaying) android.view.KeyEvent.KEYCODE_MEDIA_PAUSE else android.view.KeyEvent.KEYCODE_MEDIA_PLAY
                if (c.packageName in buttonOnlyPkgs && sendMediaButton(c.packageName, key)) return
                if (wasPlaying) c.transportControls.pause() else c.transportControls.play()
                // Some apps (Spotify on this head unit) ignore controllers they don't recognise. If nothing
                // changed, press the app's own media button instead and remember that for next time.
                // A second tap inside the 700 ms window toggles back, which would look like "ignored": in that case
                // drop the check instead of pressing the button a third time.
                val pending = ppCheck
                if (pending != null) {
                    main.removeCallbacks(pending)
                    ppCheck = null
                    return
                }
                val check = Runnable {
                    ppCheck = null
                    val now = controller
                    if (now?.packageName == c.packageName &&
                        (now.playbackState?.state == PlaybackState.STATE_PLAYING) == wasPlaying &&
                        sendMediaButton(c.packageName, key)
                    ) {
                        Log.w(TAG, "${c.packageName} ignored the transport command; used its media button")
                        buttonOnlyPkgs.add(c.packageName)
                    }
                }
                ppCheck = check
                main.postDelayed(check, 700L)
            }
        }
    }

    /** Apps that refuse commands from a controller they don't recognise (found at run time; Spotify is known). */
    private val buttonOnlyPkgs = mutableSetOf("com.spotify.music")

    /** Set by the app container: the head unit's own adb, used to press media keys the way the steering wheel does. */
    @Volatile var adb: com.sharkhome.launcher.system.LocalAdb? = null

    /**
     * Presses a media key through the head unit's own adb shell (`input keyevent`). Android then delivers it as a
     * system key, which Spotify accepts (verified 13 Nov: keyevent 126 started playback where
     * transportControls.play() logged "Failed to validate package"). Returns false when adb isn't available.
     */
    private fun sendMediaButton(pkg: String, keyCode: Int): Boolean {
        // Needs no adb: AudioManager hands the key to the current media-button session, the same place the steering
        // wheel buttons go. The adb route (input keyevent) is the fallback.
        val viaAudio = runCatching {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val t0 = SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(android.view.KeyEvent(t0, t0, android.view.KeyEvent.ACTION_DOWN, keyCode, 0))
            am.dispatchMediaKeyEvent(android.view.KeyEvent(t0, SystemClock.uptimeMillis(), android.view.KeyEvent.ACTION_UP, keyCode, 0))
            true
        }.getOrDefault(false)
        if (viaAudio) return true
        val a = adb ?: return false
        scope.launch {
            runCatching { a.shell("input keyevent $keyCode") }
                .onFailure { Log.w(TAG, "media key $keyCode for $pkg failed: ${unwrapError(it)}") }
        }
        return true
    }

    private fun skip(next: Boolean) {
        val c = controller ?: return
        val key = if (next) android.view.KeyEvent.KEYCODE_MEDIA_NEXT else android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS
        if (c.packageName in buttonOnlyPkgs && sendMediaButton(c.packageName, key)) return
        if (next) c.transportControls.skipToNext() else c.transportControls.skipToPrevious()
    }

    fun next() {
        when (_nowPlaying.value?.pkg) {
            AA_PKG -> mediaWorker.execute {
                val mgr = aaManager ?: return@execute
                val iface = aaMgrIface ?: mgr.javaClass
                runCatching { iface.getMethod("next").invoke(mgr) }
                    .onFailure { Log.w(TAG, "AA next failed: ${unwrapError(it)}") }
            }
            CP_PKG -> mediaWorker.execute { sendCarPlayKey(4) }
            else -> skip(next = true)
        }
    }

    fun previous() {
        when (_nowPlaying.value?.pkg) {
            AA_PKG -> mediaWorker.execute {
                val mgr = aaManager ?: return@execute
                val iface = aaMgrIface ?: mgr.javaClass
                runCatching { iface.getMethod("previous").invoke(mgr) }
                    .onFailure { Log.w(TAG, "AA previous failed: ${unwrapError(it)}") }
            }
            CP_PKG -> mediaWorker.execute { sendCarPlayKey(8) }
            else -> skip(next = false)
        }
    }

    /** Sends a CarPlay media key as a down+up pair. Must run on [mediaWorker] so the pair cannot interleave. */
    private fun sendCarPlayKey(cmd: Int): Boolean {
        val mgr = cpManager ?: return false
        val iface = cpMgrIface ?: mgr.javaClass
        return runCatching {
            val m = iface.getMethod("sendRemoteMediaPlayback", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            m.invoke(mgr, cmd, 0)
            m.invoke(mgr, cmd, 1)
            true
        }.onFailure { Log.w(TAG, "CarPlay sendRemoteMediaPlayback($cmd) failed: ${unwrapError(it)}") }.getOrDefault(false)
    }
}
