package app.x3pro.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import app.x3pro.accessibility.HeadUnitServerAccessibilityService
import app.x3pro.link.CarSession
import app.x3pro.link.SocketTransport
import app.x3pro.connection.CarLink
import app.x3pro.connection.WirelessPhase
import app.x3pro.diagnostics.DiagnosticLogger
import app.x3pro.settings.AppSettings
import app.x3pro.wireless.CarHello
import app.x3pro.wireless.CarMatch
import app.x3pro.wireless.NearbyDevice
import app.x3pro.wireless.RememberedCar
import app.x3pro.wireless.WirelessLink
import app.x3pro.wireless.findCar
import java.net.InetAddress
import java.util.concurrent.Executors
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import app.x3pro.MainActivity
import app.x3pro.R
import app.x3pro.connection.ConnectionPhase
import app.x3pro.connection.ConnectionSnapshot
import app.x3pro.connection.ConnectionStateHolder
import app.x3pro.diagnostics.AdbHandshakeProbe
import app.x3pro.diagnostics.UsbSnifferDiagnostic

/**
 * Keeps the USB link alive while the app is backgrounded (screen off is
 * expected and fine — see claude/roadmap.md; this does NOT force the screen
 * on, only holds a partial wake lock so the CPU doesn't doze mid-read).
 * Currently only drives [UsbSnifferDiagnostic]; swap in the real protocol
 * once Phase 3 lands.
 */
class UsbLinkForegroundService : Service() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(app.x3pro.i18n.AppLanguage.wrap(newBase))
    }


    private val handler = Handler(Looper.getMainLooper())

    // Caps the wireless hello threads (see sendHello); one per service.
    private val helloExecutor by lazy {
        Executors.newFixedThreadPool(2) { r -> Thread(r, "car-hello").apply { isDaemon = true } }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var sniffer: UsbSnifferDiagnostic? = null
    private var adbProbe: AdbHandshakeProbe? = null
    private var session: CarSession? = null
    private var pendingProjection: Pair<Int, Intent>? = null
    private var pendingAccessory: UsbAccessory? = null
    private var resumeActiveMode: ((UsbAccessory) -> Unit)? = null
    private var detachStopRunnable: Runnable? = null
    // Confirmed from real logs (chatgpt-status.md "EIO" findings): the
    // Mirror transport dies with "read failed: EIO" after sustained use,
    // at a different request count every time -- not a fixed timeout or
    // counter, looks like CarbitLink itself dropping the link. Previously
    // this always fell straight to stopSelfCleanly(), which is the actual
    // mechanism behind the long-standing "have to manually toggle head
    // unit server" complaint. The accessory is usually still physically
    // attached when this happens (unlike a real unplug, which the
    // detachReceiver below already handles separately with its own grace
    // period) -- reusing the already-granted [pendingAccessory] avoids
    // re-triggering Android's accessory chooser (see maybeScheduleReconnect's
    // comment for why a *fresh* openAccessory() retry loop was avoided
    // before). Capped and backed off so a permanently-dead link still gives
    // up instead of retrying forever.
    private var transportReconnectAttempts = 0
    // Per-profile reconnect policy (car profile snapshot keys); see
    // CarProfiles.reconnectPolicy(). Zero means "use the default".
    private var profileReconnectMax = 0
    private var profileReconnectBaseMs = 0L
    // Notification throttle state; see updateNotification()'s coalescing.
    // Written from the read thread (under ConnectionStateHolder's lock) and the
    // main thread (deferred notify) -- volatile so both see each other's writes.
    @Volatile private var lastNotifiedPhase: ConnectionPhase? = null
    @Volatile private var lastNotifiedAt = 0L
    private var transportReconnectRunnable: Runnable? = null
    private var stopping = false

    // --- wireless (Wi-Fi Direct) ---
    private val wirelessLog by lazy { DiagnosticLogger(this, "wireless") }
    private var wirelessLink: WirelessLink? = null
    private var wirelessTarget: RememberedCar? = null
    private var connectingTo: String? = null
    private var carHost: Pair<String, InetAddress?>? = null
    private var reconnectUntil = 0L
    // Mid-session reconnect backoff (v1.5.9): attempts so far; the next-scan
    // delay is derived from it. See SESSION_RECONNECT_* constants.
    private var reconnectAttempt = 0
    private var wirelessSessionFailures = 0
    private var wirelessStreamed = false
    private var wirelessAutoReconnect = false
    private var wirelessLaunchAutostart = false
    private var wirelessTimeout: Runnable? = null
    private var wirelessRetry: Runnable? = null

    private val stateListener: (ConnectionSnapshot) -> Unit = { updateNotification(it) }

    // Shouldn't keep running (and showing a notification) indefinitely once
    // actually unplugged from the car -- 30s grace in case it's a brief
    // reseat, then quietly stop: no lingering service, no lingering AA
    // reconnect loop, notification gone.
    private val detachReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Log.i(TAG, "USB_ACCESSORY_DETACHED -- stopping in 30s unless reattached")
            detachStopRunnable?.let { handler.removeCallbacks(it) }
            val runnable = Runnable {
                Log.i(TAG, "detachStopRunnable: still unplugged after 30s, stopping")
                stopping = true
                stopSelfCleanly()
            }
            detachStopRunnable = runnable
            handler.postDelayed(runnable, 30_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        ConnectionStateHolder.addListener(stateListener)
        val filter = IntentFilter(UsbManager.ACTION_USB_ACCESSORY_DETACHED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(detachReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(detachReceiver, filter)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "onStartCommand: action=${intent?.action}")
        when (intent?.action) {
            ACTION_START_SNIFFER -> handleStart(intent) { accessory -> beginSniffing(accessory) }
            ACTION_START_ADB_PROBE -> handleStart(intent) { accessory -> beginAdbProbe(accessory) }
            ACTION_START_SESSION -> handleStart(intent) { accessory -> beginSession(accessory) }
            ACTION_START_WIRELESS -> {
                val address = intent.getStringExtra(EXTRA_CAR_ADDRESS)
                val name = intent.getStringExtra(EXTRA_CAR_NAME) ?: address
                // The saved-car path always sets this explicitly; a null address is
                // only accepted as a legacy service restart fallback.
                wirelessAutoReconnect = intent.getBooleanExtra(EXTRA_AUTO_RECONNECT, address == null && AppSettings.wirelessCar(this) != null)
                wirelessLaunchAutostart = intent.getBooleanExtra(EXTRA_LAUNCH_AUTOSTART, false)
                // The USB detach timer is USB-only: leaving it armed here let
                // it fire ~30s into a wireless session and stop the service.
                detachStopRunnable?.let { handler.removeCallbacks(it) }
                detachStopRunnable = null
                beginWireless(if (address != null) RememberedCar(name ?: address, address) else AppSettings.wirelessCar(this))
            }
            ACTION_PROJECTION_GRANTED -> onProjectionGranted(intent)
            ACTION_STOP -> {
                Log.i(TAG, "onStartCommand: ACTION_STOP")
                stopping = true
                stopSelfCleanly()
            }
        }
        return START_NOT_STICKY
    }

    private fun handleStart(intent: Intent, begin: (UsbAccessory) -> Unit) {
        val accessory = intent.getParcelableExtra<UsbAccessory>(UsbManager.EXTRA_ACCESSORY)
        if (accessory == null) {
            Log.w(TAG, "handleStart: ${intent.action} with no EXTRA_ACCESSORY")
            return
        }
        Log.i(TAG, "handleStart: ${intent.action} with accessory=${accessory.manufacturer}/${accessory.model}")
        pendingAccessory = accessory
        detachStopRunnable?.let { handler.removeCallbacks(it) }
        detachStopRunnable = null
        // A fresh connect request from outside (user action, accessory
        // attach) -- not an internal transport-failure retry -- so the
        // backoff/stop state from any earlier reconnect attempt no longer
        // applies.
        transportReconnectRunnable?.let { handler.removeCallbacks(it) }
        transportReconnectRunnable = null
        transportReconnectAttempts = 0
        stopping = false
        // CRASH SEEN ON REAL HARDWARE (claude/roadmap.md): starting a
        // connectedDevice-typed foreground service throws SecurityException
        // once the accessory's permission grant has lapsed (e.g. it was
        // unplugged between the intent being sent and this running). Don't
        // let that take the whole app down.
        val started = try {
            // Explicit type: the manifest also lists mediaProjection, which needs consent first.
            startForeground(NOTIFICATION_ID, buildNotification(ConnectionStateHolder.snapshot),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "startForeground(connectedDevice) refused -- accessory permission likely lapsed", e)
            ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ERROR, lastError = getString(R.string.ui_svc_no_usb_permission)) }
            stopSelf()
            false
        }
        if (started) {
            acquireWakeLock()
            begin(accessory)
        }
    }

    private fun beginSniffing(accessory: UsbAccessory) {
        Log.i(TAG, "beginSniffing: ${accessory.manufacturer}/${accessory.model}")
        adbProbe?.stop()
        sniffer?.stop()
        val s = UsbSnifferDiagnostic(this)
        sniffer = s
        resumeActiveMode = ::beginSniffing
        s.start(accessory)
    }

    /** Loads the saved car profile that matches this car's identity, if any (see CarProfiles). */
    private fun autoLoadProfileFor(identity: String?) {
        runCatching { app.x3pro.settings.CarProfiles.autoLoadFor(this, identity) }
            .onSuccess { name ->
                if (name != null) {
                    Log.i(TAG, "profile '$name' auto-loaded for '$identity'")
                    app.x3pro.settings.CarProfiles.reconnectPolicy(this, name)?.let { (max, baseMs) ->
                        profileReconnectMax = max
                        profileReconnectBaseMs = baseMs
                    }
                }
            }
    }

    private fun beginAdbProbe(accessory: UsbAccessory) {
        Log.i(TAG, "beginAdbProbe: ${accessory.manufacturer}/${accessory.model}")
        sniffer?.stop()
        adbProbe?.stop()
        val p = AdbHandshakeProbe(this)
        adbProbe = p
        resumeActiveMode = ::beginAdbProbe
        p.start(accessory)
    }

    private fun beginSession(accessory: UsbAccessory) {
        Log.i(TAG, "beginSession: ${accessory.manufacturer}/${accessory.model}")
        sniffer?.stop()
        adbProbe?.stop()
        session?.stop()
        // CarbitLink head units don't identify themselves beyond the
        // manufacturer/model pair -- matching a saved profile's identity
        // (see CarProfiles.saveProfile) is all we can key on.
        autoLoadProfileFor("${accessory.manufacturer}/${accessory.model}")
        lateinit var s: CarSession
        s = CarSession(this, accessory, phoneActions) { reason ->
            handler.post {
                if (session !== s) return@post
                Log.i(TAG, "session ended: $reason")
                session = null
                if (!stopping && isTransportIoFailure(reason) && pendingAccessory != null) {
                    scheduleTransportReconnect()
                } else {
                    stopSelfCleanly()
                }
            }
        }
        session = s
        if (!s.start()) {
            session = null
            // openAccessory() can fail this way for a beat right after a
            // physical USB-C reconnect (uevent port0-partner "add" lands a
            // few hundred ms before the accessory is actually openable) --
            // confirmed live: a reconnect attempt landed here mid-retry
            // sequence and this unconditionally called stopSelfCleanly(),
            // throwing away the remaining retry budget even though the
            // accessory physically came back ~4s later. Route through the
            // same retry path as a transport read/write failure instead of
            // giving up on the first miss.
            if (!stopping && pendingAccessory != null) {
                scheduleTransportReconnect()
            } else {
                stopSelfCleanly()
            }
            ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ERROR, lastError = "openAccessory() returned null") }
            return
        }
        pendingProjection?.let { (code, data) ->
            pendingProjection = null
            applyProjection(code, data)
        }
    }

    private fun onProjectionGranted(intent: Intent) {
        val code = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        @Suppress("DEPRECATION")
        val data = intent.getParcelableExtra<Intent>(EXTRA_RESULT_DATA) ?: return
        if (session == null) {
            // Consent can arrive before the session's foreground start; hold it until then.
            pendingProjection = code to data
            if (pendingAccessory == null) {
                // Started only for this; nothing to attach to yet.
                runCatching {
                    startForeground(NOTIFICATION_ID, buildNotification(ConnectionStateHolder.snapshot),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
                }
                stopSelfCleanly()
            }
            return
        }
        applyProjection(code, data)
    }

    private fun applyProjection(code: Int, data: Intent) {
        try {
            // Android 14+: the foreground service must carry the mediaProjection type before getMediaProjection().
            startForeground(
                NOTIFICATION_ID,
                buildNotification(ConnectionStateHolder.snapshot),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
            val projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
            if (projection != null) session?.setProjection(projection)
        } catch (e: Exception) {
            Log.w(TAG, "applyProjection failed", e)
        }
    }

    private val phoneActions = object : CarSession.PhoneActions {
        override fun back() {
            HeadUnitServerAccessibilityService.instance?.backOnPhone()
                ?: Log.w(TAG, "back ignored: accessibility service off")
        }

        override fun requestScreenCapture() {
            val ctx = this@UsbLinkForegroundService
            val intent = Intent(ctx, ProjectionRequestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(intent) }.onFailure { Log.w(TAG, "requestScreenCapture failed", it) }
            // Android may silently block activity starts from the background; the notification always works.
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(NOTIFICATION_ID_CAPTURE, NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_slideshow)
                .setContentTitle(getString(R.string.ui_svc_capture_title))
                .setContentText(getString(R.string.ui_svc_capture_text))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(PendingIntent.getActivity(ctx, 1, intent, PendingIntent.FLAG_IMMUTABLE))
                .build())
        }
    }

    override fun onDestroy() {
        stopping = true
        transportReconnectRunnable?.let { handler.removeCallbacks(it) }
        transportReconnectRunnable = null
        // A destroyed service must not leave a live P2P group / pending
        // wireless retry or timeout behind (wireless teardown only used to
        // run on the explicit wireless paths).
        cancelWirelessTimeout()
        cancelWirelessRetry()
        closeWireless(disconnect = true)
        session?.stop()
        session = null
        ConnectionStateHolder.removeListener(stateListener)
        handler.removeCallbacks(notifyRunnable)
        detachStopRunnable?.let { handler.removeCallbacks(it) }
        detachStopRunnable = null
        runCatching { unregisterReceiver(detachReceiver) }
        sniffer?.stop()
        adbProbe?.stop()
        // Each short-lived service instance used to leak its 2 hello threads
        // plus any in-flight retry task on a dead link.
        runCatching { helloExecutor.shutdownNow() }
        releaseWakeLock()
        super.onDestroy()
    }

    /**
     * There was never a "Disconnect"/"Exit" control anywhere in the app --
     * the only user-facing way to end a session was unplugging the USB
     * cable (which the detach receiver above deliberately waits 30s on, in
     * case it's a brief reseat). Swiping X3Pro away from recents does
     * NOT call onDestroy() on its own -- without overriding this, the
     * foreground service (and the whole USB/AA session underneath it) just
     * keeps running invisibly in the background. That's "X3Pro won't
     * close cleanly": swiping it away looks like closing it, but the stale
     * session stays alive and wedged, which is exactly the kind of state
     * that then needs the head-unit-server toggle to actually break.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.i(TAG, "onTaskRemoved: app swiped away -- stopping session")
        stopping = true
        stopSelfCleanly()
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Called by the sniffer/transport layer (via ConnectionStateHolder) on
     * link loss. No auto-retry here (holding/retrying the accessory blocked
     * Android's app chooser on the next plug-in) -- just release everything;
     * [detachReceiver] handles the real "give it 30s in case it's a brief
     * reseat" grace period off the actual USB detach event instead.
     */
    private fun maybeScheduleReconnect(snapshot: ConnectionSnapshot) {
        if (!shouldStopServiceOnError(snapshot)) return
        // State listeners fire on the transport read thread; stopSelfCleanly()
        // does session/stopForeground/stopSelf lifecycle work and used to run
        // unsynchronized there, racing the main-thread teardown.
        handler.post {
            // A live session owns its own error path (onEnded decides retry vs
            // stop); only stop here when nothing is running or about to retry
            // -- including a scheduled transport reconnect or wireless session
            // retry, which the ERROR snapshot may arrive ahead of (BUG-030).
            if (!stopping && session == null && transportReconnectRunnable == null && wirelessRetry == null) stopSelfCleanly()
        }
    }

    /** Transport-level read/write failure, as opposed to a clean close or a real unplug. */
    private fun isTransportIoFailure(reason: String): Boolean =
        reason.contains("read failed", ignoreCase = true) || reason.contains("write failed", ignoreCase = true)

    private fun scheduleTransportReconnect() {
        if (!AppSettings.autoReconnectUsb(this)) {
            Log.i(TAG, "scheduleTransportReconnect: auto-reconnect USB disabled -- stopping")
            stopSelfCleanly()
            return
        }
        val accessory = pendingAccessory ?: return
        val max = if (profileReconnectMax > 0) profileReconnectMax else MAX_TRANSPORT_RECONNECT_ATTEMPTS
        if (transportReconnectAttempts >= max) {
            Log.w(TAG, "scheduleTransportReconnect: giving up after $transportReconnectAttempts attempts")
            stopSelfCleanly()
            return
        }
        transportReconnectAttempts++
        val base = if (profileReconnectBaseMs > 0) profileReconnectBaseMs else TRANSPORT_RECONNECT_BASE_DELAY_MS
        val delayMs = base * (1L shl (transportReconnectAttempts - 1))
        Log.i(TAG, "scheduleTransportReconnect: attempt $transportReconnectAttempts/$max in ${delayMs}ms")
        val runnable = Runnable {
            transportReconnectRunnable = null
            if (!stopping) beginSession(accessory)
        }
        transportReconnectRunnable = runnable
        handler.postDelayed(runnable, delayMs)
    }

    private fun stopSelfCleanly() {
        stopping = true
        transportReconnectRunnable?.let { handler.removeCallbacks(it) }
        transportReconnectRunnable = null
        closeWireless(disconnect = true)
        session?.stop()
        session = null
        sniffer?.stop()
        adbProbe?.stop()
        adbProbe = null
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "x3pro:usb-link").apply {
            setReferenceCounted(false)
            acquire(/* no timeout — released explicitly on stop/destroy */)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.ui_svc_channel_usb_link), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun updateNotification(snapshot: ConnectionSnapshot) {
        maybeScheduleReconnect(snapshot)
        // Coalesce: the hot read loop calls this per USB read (every ~16 KB of
        // video), and rebuilding + notifying every time is pure waste. Rebuild
        // at most every NOTIFICATION_THROTTLE_MS; a final one always runs after
        // the quiet window so the last state is never left stale.
        val now = SystemClock.elapsedRealtime()
        if (snapshot.phase == lastNotifiedPhase && now - lastNotifiedAt < NOTIFICATION_THROTTLE_MS) {
            handler.removeCallbacks(notifyRunnable)
            handler.postDelayed(notifyRunnable, NOTIFICATION_THROTTLE_MS)
            lastNotifiedAt = now
            return
        }
        notifyNow(snapshot)
    }

    private val notifyRunnable = Runnable { notifyNow(ConnectionStateHolder.snapshot) }

    private fun notifyNow(snapshot: ConnectionSnapshot) {
        lastNotifiedPhase = snapshot.phase
        lastNotifiedAt = SystemClock.elapsedRealtime()
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(snapshot))
    }

    private fun buildNotification(snapshot: ConnectionSnapshot): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, UsbLinkForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )

        val statusText = when (snapshot.phase) {
            ConnectionPhase.DISCONNECTED -> getString(R.string.ui_svc_status_disconnected)
            ConnectionPhase.ATTACHED -> getString(R.string.ui_svc_status_attached)
            ConnectionPhase.SNIFFING -> getString(R.string.ui_svc_status_sniffing, snapshot.bytesRead)
            ConnectionPhase.STREAMING -> getString(R.string.ui_svc_status_streaming)
            ConnectionPhase.ERROR -> getString(R.string.ui_svc_status_error, snapshot.lastError ?: getString(R.string.ui_svc_status_error_unknown))
        }

        // Live battery % so a drive isn't interrupted by a dead phone.
        val battery = getSystemService(android.os.BatteryManager::class.java)
            ?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }
        val text = if (battery != null) "$statusText · ${getString(R.string.ui_svc_battery, battery)}" else statusText

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("X3Pro")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.ui_svc_stop), stopIntent)
            .build()
    }

    // --- wireless orchestration (ported/adapted from AA-Bridge) ---

    private fun beginWireless(target: RememberedCar?) {
        startWirelessForeground()
        if (target == null) {
            wirelessLog.log("start wireless ignored: no car")
            if (session == null) stopSelfCleanly()
            return
        }
        wirelessLog.log("start wireless: looking for '${target.name}' ${target.address}")
        stopping = false
        autoLoadProfileFor(target.name)
        acquireWakeLock()
        closeWireless(disconnect = false)
        wirelessTarget = target
        wirelessStreamed = false
        reconnectAttempt = 0
        wirelessSessionFailures = 0
        ConnectionStateHolder.update {
            it.copy(link = CarLink.WIRELESS, wireless = WirelessPhase.SEARCHING, phase = ConnectionPhase.DISCONNECTED,
                carName = target.name, lastError = null)
        }
        startWirelessSession()
        wirelessLink = WirelessLink(this, wirelessLog, wirelessListener).also { it.scan() }
        // Launch auto-starts get the full reconnect window: the car often
        // isn't paired yet in the first 30 s, and expiring early deleted the
        // saved car. Manual picks keep the short timeout so a bad tap fails fast.
        armWirelessTimeout(if (wirelessLaunchAutostart) RECONNECT_WINDOW_MS else SEARCH_TIMEOUT_MS) {
            endWireless(WirelessPhase.NOT_FOUND)
        }
    }

    private fun startWirelessForeground() {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        runCatching {
            startForeground(NOTIFICATION_ID, buildNotification(ConnectionStateHolder.snapshot), type)
        }.onFailure { Log.w(TAG, "wireless startForeground failed", it) }
    }

    private fun startWirelessSession() {
        cancelWirelessRetry()
        session?.stop()
        session = null
        SocketTransport.resetAccepted()
        lateinit var s: CarSession
        s = CarSession(this, null, phoneActions) { reason -> handler.post { if (session === s) onWirelessSessionEnded(reason) } }
        session = s
        s.startWireless()
    }

    private val wirelessListener = object : WirelessLink.Listener {
        override fun onPeers(peers: List<NearbyDevice>) {
            val target = wirelessTarget ?: return
            if (connectingTo != null || carHost != null) return
            when (val match = findCar(peers, target)) {
                is CarMatch.Found -> {
                    connectingTo = match.device.address
                    ConnectionStateHolder.update { it.copy(wireless = WirelessPhase.CONNECTING) }
                    wirelessLink?.connect(match.device.address)
                    armWirelessTimeout(CONNECT_TIMEOUT_MS) { onAttemptFailed() }
                }
                is CarMatch.SameName -> {
                    connectingTo = match.device.address
                    ConnectionStateHolder.update { it.copy(wireless = WirelessPhase.CONNECTING) }
                    wirelessLink?.connect(match.device.address)
                    armWirelessTimeout(CONNECT_TIMEOUT_MS) { onAttemptFailed() }
                }
                CarMatch.None -> {}
            }
        }

        override fun onCarReachable(host: String, local: InetAddress?) {
            carHost = host to local
            ConnectionStateHolder.update { it.copy(wireless = WirelessPhase.CONNECTING) }
            armWirelessTimeout(CONNECT_TIMEOUT_MS) { onAttemptFailed() }
            sendHello(host, local)
        }

        override fun onGroupLost() {
            carHost = null
            connectingTo = null
            if (stopping || wirelessTarget == null) return
            if (!wirelessStreamed) { wirelessLink?.scan(); return }
            // Keep the current long backoff window, but start from the sister
            // repo's immediate session restart so flaky cars recover faster.
            reconnectAttempt = 0
            reconnectUntil = android.os.SystemClock.elapsedRealtime() + SESSION_RECONNECT_WINDOW_MS
            wirelessLog.log("link lost -- retrying with backoff for up to ${SESSION_RECONNECT_WINDOW_MS / 60_000}min")
            ConnectionStateHolder.update { it.copy(wireless = WirelessPhase.RECONNECTING) }
            startWirelessSession()
            wirelessLink?.scan()
            armWirelessTimeout(SESSION_RECONNECT_BASE_DELAY_MS) { scheduleReconnectScan() }
        }

        override fun onWifiOff() = endWireless(WirelessPhase.WIFI_OFF)
    }

    /** CarbitLink first like the sister repo; our package stays as fallback. */
    private fun sendHello(host: String, local: InetAddress?, preferCarbitLink: Boolean = true) {
        // A raw thread per attempt used to pile up when the link flapped
        // (each cycle respawned one). One shared executor caps it; a busy
        // executor is fine because each run ends when its wait window ends.
        helloExecutor.execute {
            val before = SocketTransport.accepted
            val order = if (preferCarbitLink) {
                listOf("carbitlink" to CarHello.CARBITLINK_PACKAGE, "own" to packageName)
            } else {
                listOf("own" to packageName, "carbitlink" to CarHello.CARBITLINK_PACKAGE)
            }
            for ((label, pkg) in order) {
                val answered = CarHello.send(host, local, pkg)
                val until = android.os.SystemClock.elapsedRealtime() + HELLO_WAIT_MS
                while (SocketTransport.accepted == before && android.os.SystemClock.elapsedRealtime() < until) Thread.sleep(100)
                if (SocketTransport.accepted > before) {
                    wirelessLog.log("hello answered: $label (reply=$answered)")
                    handler.post { onWirelessStreaming() }
                    return@execute
                }
                wirelessLog.log("hello as $label: no connect-back (reply=$answered)")
            }
            handler.post { if (carHost?.first == host) onAttemptFailed() }
        }
    }

    private fun onAttemptFailed() {
        val now = android.os.SystemClock.elapsedRealtime()
        val phase = afterFailedAttempt(reconnectUntil, now)
        if (phase != null) { endWireless(phase); return }
        // A fresh (non-backoff) attempt failed: fall back to the old flat
        // window behaviour only when no session window is armed.
        if (reconnectUntil == 0L) {
            wirelessLog.log("attempt failed -- scanning again")
            connectingTo = null
            carHost = null
            wirelessLink?.disconnect()
            wirelessLink?.scan()
            return
        }
        scheduleReconnectScan()
    }

    /**
     * Backoff reconnect scan (v1.5.9): waits 10s, 20s, 40s, then caps at 60s
     * between scans, for up to 30 minutes after a mid-session link loss.
     * [onWirelessStreaming] cancels the chain; Wi-Fi off / user stop ends it.
     */
    private fun scheduleReconnectScan() {
        if (!AppSettings.autoReconnectWireless(this)) {
            wirelessLog.log("reconnect scan skipped -- wireless auto-reconnect disabled")
            endWireless(WirelessPhase.FAILED)
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (stopping || wirelessTarget == null) return
        if (now >= reconnectUntil) {
            wirelessLog.log("reconnect window expired -- giving up")
            endWireless(WirelessPhase.FAILED)
            return
        }
        reconnectAttempt++
        val delay = reconnectDelayMs(reconnectAttempt)
        wirelessLog.log("reconnect attempt $reconnectAttempt -- next scan in ${delay / 1000}s")
        ConnectionStateHolder.update { it.copy(wireless = WirelessPhase.RECONNECTING) }
        armWirelessTimeout(delay) {
            if (stopping || wirelessTarget == null) return@armWirelessTimeout
            if (android.os.SystemClock.elapsedRealtime() >= reconnectUntil) {
                endWireless(WirelessPhase.FAILED)
                return@armWirelessTimeout
            }
            connectingTo = null
            carHost = null
            wirelessLink?.disconnect()
            wirelessLink?.scan()
        }
    }

    private fun onWirelessStreaming() {
        val target = wirelessTarget ?: return
        cancelWirelessTimeout()
        reconnectUntil = 0L
        reconnectAttempt = 0
        wirelessSessionFailures = 0
        wirelessStreamed = true
        AppSettings.setWirelessCar(this, target)
        ConnectionStateHolder.update { it.copy(wireless = WirelessPhase.IDLE, phase = ConnectionPhase.STREAMING) }
        wirelessLog.log("streaming to '${target.name}' -- remembered")
    }

    private fun onWirelessSessionEnded(reason: String) {
        session = null
        if (stopping || wirelessLink == null) return
        wirelessSessionFailures++
        // A car-closed close (the head unit dropping all its TCP sockets, e.g.
        // its own reconnect cycle) is NOT a failure on our side -- retry at the
        // fixed 1.5s interval instead of the backoff/reset path, which is
        // reserved for real connect failures (timeout, refused, ...).
        val carClosed = isCarClosedReason(reason)
        wirelessLog.log("wireless session ended (#$wirelessSessionFailures): $reason")
        if (reason.equals("stopped by user", ignoreCase = true)) {
            wirelessLog.log("wireless session ended with a generic stop reason while the link was still active")
        }
        if (reconnectUntil == 0L) {
            reconnectUntil = android.os.SystemClock.elapsedRealtime() + SESSION_RECONNECT_WINDOW_MS
        }
        val host = carHost ?: return
        if (!AppSettings.autoReconnectWireless(this)) {
            wirelessLog.log("wireless session ended -- auto-reconnect disabled, giving up")
            endWireless(WirelessPhase.FAILED)
            return
        }
        if (!carClosed && wirelessSessionFailures >= WIRELESS_SESSION_FAILURE_RESET_COUNT) {
            wirelessLog.log("too many session drops -- resetting Wi-Fi Direct group")
            wirelessSessionFailures = 0
            reconnectAttempt = 0
            onAttemptFailed()
            return
        }
        val retry = Runnable {
            wirelessRetry = null
            if (stopping || wirelessLink == null) return@Runnable
            startWirelessSession()
            sendHello(host.first, host.second, preferCarbitLink = true)
        }
        wirelessRetry = retry
        handler.postDelayed(retry, WIRELESS_SESSION_RETRY_DELAY_MS)
    }

    private fun cancelWirelessRetry() {
        wirelessRetry?.let { handler.removeCallbacks(it) }
        wirelessRetry = null
    }

    private fun endWireless(phase: WirelessPhase) {
        wirelessLog.log("wireless ended: $phase")
        if (wirelessAutoReconnect && phase == WirelessPhase.NOT_FOUND && !wirelessLaunchAutostart) {
            // Only a manual saved-car attempt (started from the picker, not a
            // fresh app launch) drops the entry and opens the picker. A launch
            // auto-start keeps the saved car so the next launch can try again.
            wirelessAutoReconnect = false
            AppSettings.setWirelessCar(this, null)
            startActivity(Intent(this, app.x3pro.NearbyCarsActivity::class.java)
                .putExtra(EXTRA_MANUAL_PICKER, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        ConnectionStateHolder.update { it.copy(wireless = phase) }
        stopping = true
        stopSelfCleanly()
    }

    private fun closeWireless(disconnect: Boolean) {
        cancelWirelessTimeout()
        cancelWirelessRetry()
        wirelessLink?.let { if (disconnect) it.disconnect(); it.close() }
        wirelessLink = null
        wirelessTarget = null
        connectingTo = null
        carHost = null
        reconnectUntil = 0L
        reconnectAttempt = 0
        wirelessSessionFailures = 0
        // Clear the wireless latch: without this, link stayed WIRELESS forever
        // after the first session, so every later launch in the same process
        // hit the "already linked" guard and silently skipped auto-start.
        ConnectionStateHolder.update { it.copy(link = CarLink.NONE) }
    }

    private fun armWirelessTimeout(ms: Long, onTimeout: () -> Unit) {
        cancelWirelessTimeout()
        val r = Runnable { wirelessTimeout = null; onTimeout() }
        wirelessTimeout = r
        handler.postDelayed(r, ms)
    }

    private fun cancelWirelessTimeout() {
        wirelessTimeout?.let { handler.removeCallbacks(it) }
        wirelessTimeout = null
    }

    companion object {
        private const val TAG = "UsbLinkForegroundService"
        private const val CHANNEL_ID = "usb_link"
        private const val NOTIFICATION_ID = 1
        private const val NOTIFICATION_ID_CAPTURE = 2
        private const val MAX_TRANSPORT_RECONNECT_ATTEMPTS = 4
        private const val TRANSPORT_RECONNECT_BASE_DELAY_MS = 2_000L
        // Max notification rebuild rate on the hot read path (see updateNotification()).
        private const val NOTIFICATION_THROTTLE_MS = 250L

        const val ACTION_START_SNIFFER = "app.x3pro.service.action.START_SNIFFER"
        const val ACTION_START_ADB_PROBE = "app.x3pro.service.action.START_ADB_PROBE"
        const val ACTION_STOP = "app.x3pro.service.action.STOP"
        const val ACTION_START_SESSION = "app.x3pro.service.action.START_SESSION"
        const val ACTION_PROJECTION_GRANTED = "app.x3pro.service.action.PROJECTION_GRANTED"
        private const val SEARCH_TIMEOUT_MS = 30_000L
        private const val CONNECT_TIMEOUT_MS = 30_000L
        private const val RECONNECT_WINDOW_MS = 120_000L
        // Mid-session link loss retries for up to 30 minutes with backoff
        // (v1.5.9): a drop usually means Wi-Fi interference or a brief group
        // loss with the car still nearby, so keep trying instead of giving up
        // after 2 minutes. Wi-Fi off / BT drop still stop it immediately.
        const val SESSION_RECONNECT_WINDOW_MS = 1_800_000L
        private const val SESSION_RECONNECT_BASE_DELAY_MS = 10_000L
        private const val SESSION_RECONNECT_MAX_DELAY_MS = 60_000L
        private const val WIRELESS_SESSION_RETRY_DELAY_MS = 1_500L
        private const val WIRELESS_SESSION_FAILURE_RESET_COUNT = 4
        private const val HELLO_WAIT_MS = 3_000L
        const val ACTION_START_WIRELESS = "app.x3pro.service.action.START_WIRELESS"
        const val EXTRA_CAR_ADDRESS = "car_address"
        const val EXTRA_CAR_NAME = "car_name"
        const val EXTRA_AUTO_RECONNECT = "auto_reconnect"
        const val EXTRA_LAUNCH_AUTOSTART = "launch_autostart"
        const val EXTRA_MANUAL_PICKER = "manual_picker"

        internal fun shouldStopServiceOnError(snapshot: ConnectionSnapshot): Boolean =
            snapshot.phase == ConnectionPhase.ERROR && snapshot.link != CarLink.WIRELESS

        /** Inside the reconnect window a failed attempt retries; otherwise it ends as FAILED. */
        internal fun afterFailedAttempt(reconnectUntil: Long, now: Long): WirelessPhase? =
            if (now < reconnectUntil) null else WirelessPhase.FAILED

        /**
         * A "car closed" session close is the head unit cycling its own sockets
         * (seen repeatedly in car logs while the link is otherwise healthy):
         * retry immediately at the fixed 1.5s interval instead of counting a
         * failure -- WIRELESS_SESSION_FAILURE_RESET_COUNT is only about our own
         * connect failures.
         */
        internal fun isCarClosedReason(reason: String): Boolean =
            reason.contains("car closed", ignoreCase = true)

        /**
         * Backoff delay before reconnect scan [attempt] (1-based): 10s, 20s,
         * 40s, then capped at 60s. Pure so it is unit-testable.
         */
        internal fun reconnectDelayMs(attempt: Int): Long =
            (SESSION_RECONNECT_BASE_DELAY_MS shl (attempt - 1).coerceAtMost(3))
                .coerceAtMost(SESSION_RECONNECT_MAX_DELAY_MS)

        internal fun wirelessSessionFailureResetCount(): Int = WIRELESS_SESSION_FAILURE_RESET_COUNT

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
    }
}
