package design.ix.imudisplaypro

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.service.quicksettings.TileService
import android.view.Display
import android.view.WindowManager

/**
 * Usługa w tle — iX AI Software:
 * • trzyma połączenie USB z goglami i co 3 s budzi ekran (także przy wygaszonym telefonie),
 * • wyświetla obraz na DK2 w oknie nakładki (działa, gdy aplikacja jest w tle),
 * • prowadzi lustro ekranu (MediaProjection) i kamerę.
 */
class Dk2Service : Service() {

    companion object {
        const val ACTION_START = "design.ix.imudisplaypro.START"
        const val ACTION_STOP = "design.ix.imudisplaypro.STOP"
        const val ACTION_QUIT = "design.ix.imudisplaypro.QUIT"
        const val ACTION_WAKE_NOW = "design.ix.imudisplaypro.WAKE_NOW"
        const val ACTION_DUMP = "design.ix.imudisplaypro.DUMP"
        const val ACTION_REFRESH = "design.ix.imudisplaypro.REFRESH"
        const val ACTION_MIRROR = "design.ix.imudisplaypro.MIRROR"
        const val ACTION_MIRROR_STOP = "design.ix.imudisplaypro.MIRROR_STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val CHANNEL = "dk2"
        private const val NOTIF_ID = 21

        @Volatile var isRunning = false
            private set

        fun start(ctx: Context, action: String = ACTION_START, extras: Intent? = null) {
            val i = Intent(ctx, Dk2Service::class.java).setAction(action)
            if (extras != null) i.putExtras(extras)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            if (!isRunning) return
            ctx.startService(Intent(ctx, Dk2Service::class.java).setAction(ACTION_STOP))
        }

        /** Odświeżenie okna obrazu (zmiana trybu, zgody nakładki itp.). */
        fun refresh(ctx: Context) {
            if (isRunning) ctx.startService(Intent(ctx, Dk2Service::class.java).setAction(ACTION_REFRESH))
        }
    }

    private lateinit var hmd: Dk2Hmd
    private lateinit var prefs: Prefs
    private lateinit var dm: DisplayManager
    private val main = Handler(Looper.getMainLooper())
    private var wake: PowerManager.WakeLock? = null

    /** Tryb robota przy zablokowanym telefonie: po wygaszeniu ekranu od razu go budzimy i pokazujemy brzuch nad blokadą. */
    private val screenReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val s = RobotBus.s
            if (!s.robotMode || !s.keepOnLock || !HmdBus.state.opened) return
            try {
                @Suppress("DEPRECATION")
                (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE, "iX:robot-wake").acquire(3000)
                startActivity(Intent(c, BellyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                HmdBus.log("Ekran zablokowany — robot dalej działa")
            } catch (e: Exception) { HmdBus.log("Blokada: ${e.message}") }
        }
    }
    private var lastNotifText = ""
    private val listener: (HmdBus.State) -> Unit = { s -> updateNotification(s) }

    private var stageView: StageView? = null
    private var stageWm: WindowManager? = null
    private var stageDisplayId = -1
    private var stageModeId = 0
    private val stageListener: () -> Unit = { onStageChanged() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        hmd = Dk2Hmd(this)
        prefs = Prefs(this)
        dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        StageBus.init(this)
        RobotBus.init(this)
        Dk2Ctl.brightness = prefs.dk2Bri; Dk2Ctl.persistence = prefs.dk2Pers
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { shutdown(); return START_NOT_STICKY }
            ACTION_QUIT -> { shutdown(); AppQuit.quit(this); return START_NOT_STICKY }
            ACTION_REFRESH -> { updateStageWindow(); updateForegroundType(); return START_STICKY }
            ACTION_MIRROR_STOP -> { Mirror.stop(); updateForegroundType(); return START_STICKY }
        }
        goForeground("Uruchamiam…", false)
        if (!isRunning) {
            isRunning = true
            wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "iX:DK2").apply { setReferenceCounted(false); acquire() }
            HmdBus.addStateListener(listener)
            dm.registerDisplayListener(displayListener, main)
            StageBus.addListener(stageListener)
            hmd.start()
            RobotBus.start(this)
            val pf = android.content.IntentFilter(Intent.ACTION_POWER_CONNECTED)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(powerReceiver, pf, Context.RECEIVER_EXPORTED) else registerReceiver(powerReceiver, pf)
            val sf = android.content.IntentFilter(Intent.ACTION_SCREEN_OFF)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, sf, Context.RECEIVER_EXPORTED) else registerReceiver(screenReceiver, sf)
            refreshTile()
        }
        when (intent?.action) {
            ACTION_WAKE_NOW -> hmd.wakeNow()
            ACTION_DUMP -> hmd.dumpReports()
            ACTION_MIRROR -> startMirror(intent)
        }
        updateStageWindow()
        updateForegroundType()
        return START_STICKY
    }

    private fun shutdown() {
        if (isRunning) cleanup()
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE)
        else @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
        refreshTile()
    }

    private fun cleanup() {
        HmdBus.removeStateListener(listener)
        StageBus.removeListener(stageListener)
        try { dm.unregisterDisplayListener(displayListener) } catch (_: Exception) {}
        removeStageWindow()
        RobotBus.stop()
        try { unregisterReceiver(powerReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        Mirror.stop()
        hmd.stop()
        try { wake?.release() } catch (_: Exception) {}
        wake = null
        isRunning = false
    }

    /** v0.37: zamknięcie aplikacji z listy ostatnich = wyłącz wszystko (koniec dźwięków w tle) */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (prefs.flag("quitOnSwipe", true)) AppQuit.quit(this)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (isRunning) { cleanup(); refreshTile() }
        super.onDestroy()
    }

    private fun refreshTile() {
        try { TileService.requestListeningState(this, ComponentName(this, WakeTileService::class.java)) } catch (_: Exception) {}
    }

    // ------------------------------------------------------------------ okno obrazu na DK2

    private val powerReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { RobotBus.onPowerConnected() }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = updateStageWindow()
        override fun onDisplayRemoved(displayId: Int) = updateStageWindow()
        override fun onDisplayChanged(displayId: Int) {
            // obrót telefonu → lustro poziomo / pionowo
            if (displayId == Display.DEFAULT_DISPLAY && Mirror.projection != null)
                mirrorSize()?.let { (w, h, d) -> Mirror.resize(w, h, d) }
        }
    }

    private fun externalDisplay(): Display? = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull()

    private fun canOverlay() = Build.VERSION.SDK_INT >= 26 && Settings.canDrawOverlays(this)

    private fun updateStageWindow() {
        val d = externalDisplay()
        val want = isRunning && d != null && prefs.mode == 0 && canOverlay()
        if (stageView != null && (!want || d?.displayId != stageDisplayId)) removeStageWindow()
        if (want && stageView == null && d != null) {
            try {
                val dctx = createDisplayContext(d)
                val wctx = if (Build.VERSION.SDK_INT >= 30)
                    dctx.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null) else dctx
                val wm = wctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val v = StageView(wctx, false)
                @Suppress("DEPRECATION")
                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.OPAQUE)
                stageModeId = StageBus.s.modeId
                if (stageModeId > 0) lp.preferredDisplayModeId = stageModeId
                wm.addView(v, lp)
                stageView = v; stageWm = wm; stageDisplayId = d.displayId
                StageBus.shownByService = true
                HmdBus.log("Obraz na DK2: okno usługi (${d.mode.physicalWidth}×${d.mode.physicalHeight})")
            } catch (e: Exception) {
                HmdBus.log("Okno na DK2: błąd ${e.message}")
                StageBus.shownByService = false
            }
        }
        if (stageView == null) StageBus.shownByService = false
    }

    private fun removeStageWindow() {
        val v = stageView ?: return
        try { stageWm?.removeView(v) } catch (_: Exception) {}
        stageView = null; stageWm = null; stageDisplayId = -1
        StageBus.shownByService = false
    }

    private fun onStageChanged() {
        // zmiana trybu HDMI wymaga nowego okna
        if (stageView != null && StageBus.s.modeId != stageModeId) { removeStageWindow(); updateStageWindow() }
        updateForegroundType()
    }

    // ------------------------------------------------------------------ lustro ekranu

    private fun startMirror(i: Intent) {
        val code = i.getIntExtra(EXTRA_CODE, Activity.RESULT_CANCELED)
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(EXTRA_DATA, Intent::class.java)
            else @Suppress("DEPRECATION") i.getParcelableExtra(EXTRA_DATA)
        if (code != Activity.RESULT_OK || data == null) { HmdBus.log("Lustro: brak zgody"); return }
        // Android 14+: usługa musi mieć typ mediaProjection PRZED pobraniem projekcji
        goForeground(lastNotifText.ifEmpty { "Lustro ekranu" }, true)
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val p = mpm.getMediaProjection(code, data)
            p.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { HmdBus.log("Lustro: zatrzymane"); Mirror.useProjection(null); main.post { updateForegroundType() } }
            }, main)
            mirrorSize()?.let { (w, h, d) -> Mirror.width = w; Mirror.height = h; Mirror.dpi = d }
            Mirror.useProjection(p)
            HmdBus.log("Lustro: start ${Mirror.width}×${Mirror.height}")
        } catch (e: Exception) { HmdBus.log("Lustro: błąd ${e.message}") }
    }

    /** Rozmiar lustra wg bieżącej orientacji ekranu telefonu (krótszy bok = 720 px). */
    private fun mirrorSize(): Triple<Int, Int, Int>? {
        val d = dm.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
        val m = android.util.DisplayMetrics()
        @Suppress("DEPRECATION") d.getRealMetrics(m)
        if (m.widthPixels <= 0 || m.heightPixels <= 0) return null
        val scale = 720f / minOf(m.widthPixels, m.heightPixels)
        return Triple((m.widthPixels * scale).toInt() and 0x7FFFFFFE, (m.heightPixels * scale).toInt() and 0x7FFFFFFE,
            (m.densityDpi * scale).toInt().coerceAtLeast(120))
    }

    // ------------------------------------------------------------------ powiadomienie i typ usługi

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Budzenie gogli DK2", NotificationManager.IMPORTANCE_LOW))
    }

    private fun build(text: String): Notification {
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), piFlags)
        val stop = PendingIntent.getService(this, 1, Intent(this, Dk2Service::class.java).setAction(ACTION_STOP), piFlags)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL)
                else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setSmallIcon(R.drawable.ic_tile)
            .setContentTitle("IX IMU Display Pro · ekran DK2")
            .setContentText(text)
            .setSubText("iX AI Software")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .addAction(Notification.Action.Builder(null, "Zamknij wszystko",
                PendingIntent.getService(this, 2, Intent(this, Dk2Service::class.java).setAction(ACTION_QUIT), piFlags)).build())
            .build()
    }

    private var fgTypes = -1

    private fun currentTypes(withProjection: Boolean): Int {
        if (Build.VERSION.SDK_INT < 29) return 0
        var t = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (withProjection || Mirror.projection != null) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (Build.VERSION.SDK_INT >= 30 && StageBus.s.source == 5 && stageView != null &&
            checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        return t
    }

    private fun goForeground(text: String, withProjection: Boolean) {
        val n = build(text)
        if (Build.VERSION.SDK_INT >= 29) {
            val t = currentTypes(withProjection)
            try { startForeground(NOTIF_ID, n, t); fgTypes = t }
            catch (e: Exception) {
                HmdBus.log("startForeground($t): ${e.message}")
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
                fgTypes = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            }
        } else startForeground(NOTIF_ID, n)
    }

    private fun updateForegroundType() {
        if (!isRunning || Build.VERSION.SDK_INT < 29) return
        if (currentTypes(false) != fgTypes) goForeground(lastNotifText.ifEmpty { "Budzenie DK2" }, false)
    }

    private fun updateNotification(s: HmdBus.State) {
        val t = if (s.imuHz > 0) "${s.text} · IMU ${s.imuHz}/s" else s.text
        if (t == lastNotifText || !isRunning) return
        lastNotifText = t
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, build(t))
    }
}
