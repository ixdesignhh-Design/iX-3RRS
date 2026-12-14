package design.ix.imudisplaypro

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.usb.UsbManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

/**
 * IX IMU Display Pro v0.3 — iX AI Software
 * Ekran gogli Oculus Rift DK2: budzenie, źródła obrazu, obrót i kolory, profile, IMU, UDP.
 */
class MainActivity : Activity() {

    companion object {
        const val ACTION_WAKE = "design.ix.imudisplaypro.ACTION_WAKE"
        const val VERSION = "v0.41"
        private const val REQ_NOTIF = 5
        private const val REQ_PHOTO = 10
        private const val REQ_VIDEO = 11
        private const val REQ_PANO = 12
        private const val REQ_MIRROR = 13
        private const val REQ_CAMERA = 14
        private val MODES = listOf("Telefon → DK2", "Tylko budzenie")
        private val TABS = listOf("Robot", "Ekran", "IMU", "Diagnostyka")
        private const val REQ_FACE = 15
        private const val REQ_LOC = 16
        private const val REQ_LOC_STOPS = 17
        private const val REQ_MIC = 18
        private const val REQ_AUDIO = 19
        private const val REQ_MEM_IMPORT = 20   // v0.28
    }

    private lateinit var prefs: Prefs
    private lateinit var displayManager: DisplayManager
    private var presentation: StagePresentation? = null
    private val loggedDisplays = mutableSetOf<Int>()

    private lateinit var root: FrameLayout
    private lateinit var screenPage: LinearLayout
    private lateinit var imuPage: LinearLayout
    private lateinit var robotPage: LinearLayout
    private var faceTracker: FaceTracker? = null
    private var faceInfo: TextView? = null
    private var hwInfo: TextView? = null
    private var aiInfo: TextView? = null
    private var voiceInfo: TextView? = null   // v0.27
    private var rgbInfo: TextView? = null
    private var musicInfo: TextView? = null
    private val selTracks = HashSet<Int>()
    private var trackFilter = ""
    private var radioResults: List<Music.Station> = emptyList()
    private lateinit var statusDot: View
    private lateinit var statusTitle: TextView
    private lateinit var statusDetail: TextView
    private lateinit var hintText: TextView
    private lateinit var mainButton: TextView
    private lateinit var imuInfo: TextView
    private var recButton: TextView? = null
    private var udpInfo: TextView? = null

    private val accent = Color.rgb(64, 156, 255)
    private val stateListener: (HmdBus.State) -> Unit = { s -> render(s) }

    // ------------------------------------------------------------------ cykl życia

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        prefs = Prefs(this)
        StageBus.init(this)
        HmdBus.pattern = prefs.pattern.coerceIn(0, HmdBus.patterns.size - 1)
        Imu.udpHost = prefs.udpHost; Imu.udpPort = prefs.udpPort; Imu.udpRate = prefs.udpRate
        Imu.deadzone = prefs.deadzone10 / 10f
        RobotBus.init(this)
        RobotX.init(this)
        if (RobotX.ftdiPresent()) window.decorView.post { startRobotX() }   // v0.20: kabel robota podłączony → łącz od razu
        Dk2Ctl.brightness = prefs.dk2Bri; Dk2Ctl.persistence = prefs.dk2Pers
        prefs.axes.let { Imu.setAxes(it[0], it[1], it[2]) }
        displayManager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        setContentView(buildUi())
        WebUi.builder = { webSettings() }   // v0.40: strona WWW widzi wszystkie ustawienia
        if (prefs.splash && savedInstanceState == null) {
            lateinit var sv: SplashView
            sv = SplashView(this) { root.post { root.removeView(sv) } }
            root.addView(sv, FrameLayout.LayoutParams(-1, -1))
        }
        HmdBus.log("Start aplikacji $VERSION · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}")
        handleIntent(intent, true)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleIntent(intent, false)
    }

    override fun onStart() {
        super.onStart()
        HmdBus.addStateListener(stateListener)
        displayManager.registerDisplayListener(displayListener, null)
        updatePresentation()
        root.post(imuTicker)
        updateFaceTracker()
    }

    override fun onResume() {
        super.onResume()
        Dk2Service.refresh(this)   // np. po nadaniu zgody na nakładkę
        root.postDelayed({ updatePresentation() }, 400)
        NfcHelp.enable(this)   // v0.26
        VoskEar.apply(this)    // v0.27: ucho (komendy offline)
    }

    override fun onPause() { NfcHelp.disable(this); super.onPause() }

    override fun onDestroy() { WebUi.builder = null; super.onDestroy() }

    // v0.24: pilot Bluetooth → emocje robota
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        RobotRemote.onKey(event, Prefs(this)) || super.dispatchKeyEvent(event)

    override fun onStop() {
        HmdBus.removeStateListener(stateListener)
        displayManager.unregisterDisplayListener(displayListener)
        presentation?.dismiss(); presentation = null
        root.removeCallbacks(imuTicker)
        faceTracker?.stop(); faceTracker = null
        RobotX.onConnectionChanged = null
        RobotX.onStatusChanged = null
        RobotX.onEvent = null
        super.onStop()
    }

    private fun handleIntent(i: Intent?, first: Boolean) {
        val a = i?.action
        val cat = i?.getIntExtra("cat", -1) ?: -1
        if (cat >= 0) root.post { showCat(cat) }
        when {
            a == ACTION_WAKE -> startWake()
            a == UsbManager.ACTION_USB_DEVICE_ATTACHED -> { HmdBus.log("Autostart: podłączono gogle"); if (prefs.autoWake) startWake(); robotAutostart() }
            first && prefs.autoWake && dk2Connected() -> { startWake(); robotAutostart() }
        }
    }

    /** Tryb robota na biurku: po zadokowaniu od razu oczy na DK2 i panel sterowania. */
    private fun robotAutostart() {
        if (!RobotBus.s.robotMode) return
        HmdBus.log("Tryb robota: start")
        if (prefs.mode != 0) { prefs.mode = 0; Dk2Service.refresh(this) }
        StageBus.s.source = 8; StageBus.changed()
        if (::catView.isInitialized) showCat(0)
        root.postDelayed({ openBelly() }, 600)
        // v0.20: połącz sam z płytą robota, jeśli kabel jest podłączony
        if (RobotX.onStatusChanged == null) startRobotX() else RobotX.autoConnect(this)
    }

    private fun openBelly() { startActivity(Intent(this, BellyActivity::class.java)) }

    /** Kamera do śledzenia twarzy działa, gdy aplikacja jest na ekranie i wybrano „Twarz”. */
    private fun updateFaceTracker() {
        val want = (RobotBus.s.gaze == 2 || prefs.listenLook || VisionCfg.on) && checkSelfPermission(android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED   // v0.28: tryb „Gdy patrzysz”
        if (want && faceTracker == null) { faceTracker = FaceTracker(this).also { it.start() } }
        else if (!want && faceTracker != null) { faceTracker?.stop(); faceTracker = null }
    }

    private fun dk2Connected() = (getSystemService(Context.USB_SERVICE) as UsbManager)
        .deviceList.values.any { Dk2Hmd.isHmd(it) }

    // ------------------------------------------------------------------ budzenie

    private fun startWake() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
        }
        try { Dk2Service.start(this) } catch (e: Exception) {
            HmdBus.log("Nie można uruchomić usługi: ${e.javaClass.simpleName}: ${e.message}")
            Toast.makeText(this, "Błąd usługi: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun toggleWake() {
        if (Dk2Service.isRunning) Dk2Service.stop(this) else startWake()
        root.postDelayed({ render(HmdBus.state) }, 300)
    }

    private fun canOverlay() = Build.VERSION.SDK_INT >= 26 && Settings.canDrawOverlays(this)

    // ------------------------------------------------------------------ drugi ekran (HDMI)

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) { root.postDelayed({ updatePresentation() }, 500) }
        override fun onDisplayRemoved(displayId: Int) { HmdBus.log("Ekran HDMI odłączony (id $displayId)"); updatePresentation() }
        override fun onDisplayChanged(displayId: Int) {}
    }

    private fun externalDisplay(): Display? =
        displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull()

    private fun describe(d: Display): String {
        val m = d.mode
        val modes = d.supportedModes.joinToString(", ") { "${it.physicalWidth}×${it.physicalHeight}@%.0f".format(it.refreshRate) }
        return "„${d.name}” id ${d.displayId}: ${m.physicalWidth}×${m.physicalHeight} @ %.1f Hz; tryby: $modes".format(m.refreshRate)
    }

    /** Presentation tylko wtedy, gdy obrazu nie wyświetla usługa (brak zgody na nakładkę). */
    private fun updatePresentation() {
        val d = externalDisplay()
        if (d != null && loggedDisplays.add(d.displayId)) HmdBus.log("Ekran HDMI: ${describe(d)}")
        val serviceDoes = StageBus.shownByService || (canOverlay() && Dk2Service.isRunning)
        val want = d != null && prefs.mode == 0 && !serviceDoes
        if (presentation != null && (!want || presentation?.display?.displayId != d?.displayId)) {
            presentation?.dismiss(); presentation = null
        }
        if (want && presentation == null) {
            val p = StagePresentation(this, d!!)
            try { p.show(); presentation = p; HmdBus.log("Obraz na DK2: Presentation (tylko z otwartą aplikacją)") }
            catch (e: Exception) { HmdBus.log("Presentation: ${e.message}") }
        }
        render(HmdBus.state)
    }

    // ------------------------------------------------------------------ stan

    private fun render(s: HmdBus.State) {
        if (!::statusDot.isInitialized) return
        val d = externalDisplay()
        val dotColor = when {
            s.awake && s.imuHz > 0 -> Color.rgb(52, 199, 89)
            s.awake -> Color.rgb(255, 214, 10)
            s.found -> Color.rgb(255, 149, 0)
            s.running -> Color.rgb(142, 142, 147)
            else -> Color.rgb(90, 90, 95)
        }
        (statusDot.background as GradientDrawable).setColor(dotColor)
        statusTitle.text = when { s.awake -> "Gogle budzone"; s.running -> "Budzenie włączone"; else -> "Budzenie wyłączone" }
        val hdmi = d?.let { "${it.mode.physicalWidth}×${it.mode.physicalHeight} @ %.0f Hz ✓".format(it.mode.refreshRate) }
            ?: if (prefs.mode == 1) "nieużywane (tryb „Tylko budzenie”)" else "brak drugiego ekranu"
        val where = when {
            prefs.mode == 1 -> ""
            StageBus.shownByService -> "\nObraz: okno w tle ✓ (działa też poza aplikacją)"
            presentation != null -> "\nObraz: tylko przy otwartej aplikacji"
            else -> ""
        }
        statusDetail.text = buildString {
            append("Gogle USB: ").append(if (s.opened) "połączone ✓" else if (s.found) "wykryte" else "nie wykryte").append('\n')
            append("Komenda: ").append(s.text).append('\n')
            append("IMU: ").append(if (s.imuHz > 0) "${s.imuHz} pakietów/s ✓" else "brak danych").append('\n')
            append("HDMI: ").append(hdmi).append(where)
        }
        hintText.text = when {
            !s.running -> "Naciśnij „Obudź ekran DK2”."
            !s.found -> "Podłącz kabel USB do gniazda mini-USB na płytce DK2."
            !s.opened -> "Zezwól aplikacji na dostęp do gogli (okno Androida)."
            !s.awake -> "Płytka nie przyjmuje komendy. Odłącz i podłącz gogle, potem „Wyślij ponownie”."
            prefs.mode == 0 && d == null -> "Gogle budzone, ale telefon nie widzi ekranu HDMI. Sprawdź kabel HDMI. Jeśli włączył się DeX, wybierz „Dublowanie ekranu”."
            prefs.mode == 0 && !canOverlay() -> "Zezwól na „Wyświetlanie nad innymi aplikacjami”, żeby obraz na DK2 działał w tle."
            prefs.mode == 0 -> "Obraz idzie na DK2: ${StageBus.SOURCES.getOrNull(StageBus.s.source) ?: "—"}."
            else -> "Ekran DK2 budzony. Podłącz źródło HDMI (Pi, Mac, konsola) bezpośrednio do gogli."
        }
        mainButton.text = if (s.running) "Zatrzymaj budzenie" else "Obudź ekran DK2"
        mainButton.background = Glass.pill(this, 22f, 46, if (s.running) Color.rgb(200, 60, 60) else accent)
    }

    private val imuTicker = object : Runnable {
        private val e = FloatArray(3)
        override fun run() {
            faceInfo?.text = "Kamera: ${RobotBus.faceStatus}"
            hwInfo?.text = hwText()
            aiInfo?.text = aiText()
            voiceInfo?.text = voiceText()
            peopleInfo?.text = peopleText()
            musicInfo?.text = musicText()
            if (::imuInfo.isInitialized && currentCat == 5) {
                Imu.euler(e)
                imuInfo.text = "Odchylenie %+.1f°   Pochylenie %+.1f°   Przechył %+.1f°\nTemperatura %.1f °C · IMU %d/s · próbek %d%s".format(
                    e[0], e[1], e[2], Imu.temp, HmdBus.state.imuHz, Imu.samples,
                    if (Imu.hasMag) "" else " · magnetometr: brak danych")
                recButton?.text = if (Imu.recording) "■ Zatrzymaj zapis" else "● Zapis CSV"
                udpInfo?.text = when {
                    Imu.udpError != null && !Imu.udpOn -> "Błąd: ${Imu.udpError}"
                    Imu.udpOn -> "Wysyłanie ✓ ${Imu.udpSent} pakietów → ${Imu.udpHost}:${Imu.udpPort}" + if (Imu.locked) " · BLOKADA" else ""
                    else -> "Wyłączone"
                }
            }
            root.postDelayed(this, 150)
        }
    }

    // ------------------------------------------------------------------ wybór plików, lustro, kamera

    private fun pick(type: String, req: Int) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type)
        @Suppress("DEPRECATION") startActivityForResult(i, req)
    }

    private fun startMirror() {
        if (!Dk2Service.isRunning) startWake()
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION") startActivityForResult(mpm.createScreenCaptureIntent(), REQ_MIRROR)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_MEM_IMPORT) {   // v0.28: import pamięci
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) {
                AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Import pamięci")
                    .setMessage("Połączyć z obecną pamięcią czy zastąpić?")
                    .setPositiveButton("Połącz") { _, _ -> Toast.makeText(this, Pamiec.importFrom(this, uri, true), Toast.LENGTH_LONG).show(); rebuildRobotPage() }
                    .setNeutralButton("Zastąp") { _, _ -> Toast.makeText(this, Pamiec.importFrom(this, uri, false), Toast.LENGTH_LONG).show(); rebuildRobotPage() }
                    .setNegativeButton("Anuluj", null).show()
            }
            return
        }
        if (requestCode == REQ_MIRROR) {
            if (resultCode == RESULT_OK && data != null) {
                Dk2Service.start(this, Dk2Service.ACTION_MIRROR,
                    Intent().putExtra(Dk2Service.EXTRA_CODE, resultCode).putExtra(Dk2Service.EXTRA_DATA, data))
                StageBus.s.source = 1; StageBus.changed()
            } else Toast.makeText(this, "Brak zgody na lustro ekranu", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        val s = StageBus.s
        when (requestCode) {
            REQ_PHOTO -> { s.photoUri = uri.toString(); s.source = 2 }
            REQ_VIDEO -> { s.videoUri = uri.toString(); s.source = 3 }
            REQ_PANO -> { s.panoUri = uri.toString(); s.source = 7 }
            else -> return
        }
        StageBus.changed()
        rebuildScreenPage()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CAMERA) { StageBus.changed(); Dk2Service.refresh(this); forceRebuildStage() }
        if (requestCode == REQ_FACE) updateFaceTracker()
        if (requestCode == REQ_LOC) Sky.refresh(this, true)
        if (requestCode == REQ_LOC_STOPS) stopsNearby()
        if (requestCode == REQ_MIC) { VoskEar.apply(this); rebuildRobotPage() }
        if (requestCode == REQ_AUDIO) { Music.scan(this); rebuildRobotPage(); if (currentCat >= 0) showCat(currentCat, false) }
    }

    /** Wymusza ponowne utworzenie źródła (np. po nadaniu zgody na aparat). */
    private fun forceRebuildStage() {
        val src = StageBus.s.source
        StageBus.s.source = -1; StageBus.changed()
        root.postDelayed({ StageBus.s.source = src; StageBus.changed() }, 150)
    }

    private fun selectSource(i: Int) {
        val s = StageBus.s
        when (i) {
            1 -> {
                if (Build.VERSION.SDK_INT >= 26 && !canOverlay()) {
                    Toast.makeText(this, "Najpierw zezwól na „Wyświetlanie nad innymi aplikacjami” — inaczej obrót i dopasowanie nie zadziałają poza aplikacją", Toast.LENGTH_LONG).show()
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    return
                }
                if (Mirror.projection == null) { startMirror(); return }
            }
            2 -> if (s.photoUri == null) { pick("image/*", REQ_PHOTO); return }
            3 -> if (s.videoUri == null) { pick("video/*", REQ_VIDEO); return }
            5 -> if (checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(android.Manifest.permission.CAMERA), REQ_CAMERA)
            7 -> if (s.panoUri == null) { pick("image/*", REQ_PANO); return }
        }
        s.source = i; StageBus.changed()
        rebuildScreenPage()
    }

    // ------------------------------------------------------------------ diagnostyka

    private fun snapshot() {
        val usb = getSystemService(Context.USB_SERVICE) as UsbManager
        HmdBus.log("— Urządzenia USB: ${usb.deviceList.size}")
        for (d in usb.deviceList.values) {
            val name = try { d.productName } catch (_: Exception) { null } ?: "?"
            HmdBus.log("   %04X:%04X %s (%s) zgoda=%s".format(d.vendorId, d.productId, name, d.deviceName, usb.hasPermission(d)))
        }
        val ds = displayManager.displays
        HmdBus.log("— Ekrany: ${ds.size}")
        for (d in ds) HmdBus.log("   ${describe(d)}")
        HmdBus.log("— Stan: ${HmdBus.state}")
        HmdBus.log("— Obraz: źródło ${StageBus.SOURCES.getOrNull(StageBus.s.source)}, usługa=${StageBus.shownByService}, nakładka=${canOverlay()}")
        HmdBus.log("— IMU: próbek ${Imu.samples}, temp ${Imu.temp} °C, magnetometr=${Imu.hasMag}")
    }

    private fun shareLog() {
        snapshot()
        val body = "IX IMU Display Pro $VERSION — log diagnostyczny (iX AI Software)\n" +
            "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n\n" +
            HmdBus.logText()
        val i = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "IX IMU Display Pro — log")
            .putExtra(Intent.EXTRA_TEXT, body)
        startActivity(Intent.createChooser(i, "Udostępnij log"))
    }

    private fun showLog() {
        val tv = TextView(this).apply {
            text = HmdBus.logText().ifEmpty { "(log jest pusty)" }
            typeface = Typeface.MONOSPACE; textSize = 10.5f; setTextColor(Color.rgb(220, 224, 228))
            setPadding(dp(14), dp(10), dp(14), dp(10)); setTextIsSelectable(true)
        }
        val sv = ScrollView(this).apply { addView(tv); post { fullScroll(View.FOCUS_DOWN) } }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Log diagnostyczny").setView(sv)
            .setPositiveButton("Udostępnij") { _, _ -> shareLog() }
            .setNeutralButton("Wyczyść") { _, _ -> HmdBus.clearLog() }
            .setNegativeButton("Zamknij", null).show()
    }

    // ------------------------------------------------------------------ elementy interfejsu

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Glass.card(this@MainActivity, 14f, 150)
        setPadding(dp(16), dp(14), dp(16), dp(14))
    }

    private fun cardTitle(t: String) = TextView(this).apply {
        text = t; setTextColor(Color.argb(150, 255, 255, 255)); textSize = 12f
        typeface = Glass.font(true); letterSpacing = 0.08f; setPadding(0, 0, 0, dp(8))
    }

    private fun note(t: String) = TextView(this).apply {
        text = t; setTextColor(Color.argb(150, 255, 255, 255)); textSize = 12f; setPadding(0, dp(6), 0, 0)
    }

    private fun lp(top: Int = 12) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }

    private fun switchRow(label: String, init: Boolean, f: (Boolean) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(3), 0, dp(3))
        addView(TextView(this@MainActivity).apply { text = label; setTextColor(Color.WHITE); textSize = 14.5f }, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = Switch(this@MainActivity).apply { isChecked = init; Glass.tintSwitch(this, accent); setOnCheckedChangeListener { _, b -> f(b) } }
        addView(sw)
        WebUi.reg[this] = WebUi.Ctl("bool", { label }, { sw.isChecked }, { v -> sw.isChecked = v == "true" || v == "1" })   // v0.40: strona WWW
    }

    private fun sliderRow(label: (Int) -> String, min: Int, max: Int, value: Int, f: (Int) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, dp(2))
        val tv = TextView(this@MainActivity).apply { text = label(value); setTextColor(Color.WHITE); textSize = 13.5f }
        addView(tv)
        val bar = SeekBar(this@MainActivity).apply {
            this.max = max - min; progress = (value - min).coerceIn(0, max - min); Glass.tintSeek(this, accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) { if (fromUser) { tv.text = label(p + min); f(p + min) } }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }
        addView(bar, LinearLayout.LayoutParams(-1, -2))
        WebUi.reg[this] = WebUi.Ctl("int", { label(bar.progress + min) }, { bar.progress + min }, { v ->
            val x = (v.toFloatOrNull()?.toInt() ?: return@Ctl).coerceIn(min, max); bar.progress = x - min; tv.text = label(x); f(x)
        }, min, max)
    }

    private fun segRow(items: List<String>, sel: Int, f: (Int) -> Unit) =
        GlassSegmented(this, items, accent) { f(it) }.also { g -> g.select(sel, false)
            WebUi.reg[g] = WebUi.Ctl("seg", { "" }, { g.selected }, { v -> val i = v.toIntOrNull() ?: return@Ctl; g.select(i, true) }, opts = items) }

    /** Para (napis, akcja) — lambda ma jawnie typ () -> Unit. */
    private fun act(t: String, f: () -> Unit): Pair<String, () -> Unit> = Pair(t, f)

    private fun buttonRow(vararg items: Pair<String, () -> Unit>, tintFirst: Boolean = false) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(4), 0, 0)
        items.forEachIndexed { i, (t, f) ->
            addView(Glass.textButton(this@MainActivity, t, if (tintFirst && i == 0) accent else null) { f() }.apply { textSize = 13f },
                LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        }
        WebUi.reg[this] = WebUi.Ctl("btns", { "" }, set = { v -> items.getOrNull(v.toIntOrNull() ?: -1)?.second?.invoke() }, opts = items.map { it.first })
    }

    private fun chipGrid(items: List<String>, selected: Int, cols: Int, f: (Int) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        var row: LinearLayout? = null
        val btns = ArrayList<TextView>()
        var cur = selected
        fun pick(i: Int) {
            if (selected >= 0) { cur = i; btns.forEachIndexed { k, b -> b.background = Glass.pill(this@MainActivity, 11f, 46, if (k == i) accent else null) } }
            f(i)
        }
        WebUi.reg[this] = WebUi.Ctl(if (selected >= 0) "choice" else "acts", { "" }, { if (selected >= 0) cur else null },
            { v -> v.toIntOrNull()?.takeIf { it in items.indices }?.let { pick(it) } }, opts = items)
        items.forEachIndexed { i, t ->
            if (i % cols == 0) { row = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }; addView(row) }
            row!!.addView(Glass.textButton(this@MainActivity, t, if (i == selected) accent else null) {
                // v0.33: siatka wyboru (selected >= 0) od razu podświetla kliknięty element – także gdy strona się nie przebudowuje
                pick(i)
            }.also { btns += it }.apply {
                textSize = 12.5f; setPadding(dp(4), dp(9), dp(4), dp(9))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        }
        val rest = (cols - items.size % cols) % cols
        repeat(rest) { row!!.addView(View(this@MainActivity), LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins(dp(3), 0, dp(3), 0) }) }
    }

    /** Ramka o stałych proporcjach (podgląd obrazu DK2). */
    private inner class AspectFrame(private val ratio: Float) : FrameLayout(this@MainActivity) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = View.MeasureSpec.getSize(widthMeasureSpec)
            val h = (w * ratio).toInt()
            super.onMeasure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        }
    }

    // ------------------------------------------------------------------ budowa ekranu

    private fun buildUi(): View {
        root = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(18, 22, 30), Color.rgb(6, 7, 9)))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(36), dp(16), dp(28)) }
        // żywe, rozmyte tło (twarz robota) pod płynnym szkłem
        if (Build.VERSION.SDK_INT >= 31) {
            root.addView(EyesView(this, true).apply {
                setRenderEffect(android.graphics.RenderEffect.createBlurEffect(70f, 70f, android.graphics.Shader.TileMode.CLAMP)); alpha = 0.55f
            }, FrameLayout.LayoutParams(-1, -1))
            root.addView(View(this).apply { setBackgroundColor(Color.argb(110, 6, 8, 12)) }, FrameLayout.LayoutParams(-1, -1))
        }
        scroll = ScrollView(this).apply { addView(col); isFillViewport = true }
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        // nagłówek z brandingiem
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = Glass.pill(this@MainActivity, 26f, 26); setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        header.addView(ImageView(this).apply { setImageResource(R.drawable.ix_logo_metal); adjustViewBounds = true }, LinearLayout.LayoutParams(dp(46), dp(30)))
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        titles.addView(TextView(this).apply { text = "IX IMU Display Pro"; setTextColor(Color.WHITE); textSize = 18f; typeface = Glass.font(true) })
        titles.addView(TextView(this).apply { text = "iX AI Software · $VERSION"; setTextColor(Color.argb(150, 255, 255, 255)); textSize = 11.5f })
        header.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(header)

        // status (zawsze widoczny)
        val st = card()
        st.addView(cardTitle("STAN GOGLI DK2"))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        statusDot = View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.GRAY) } }
        row.addView(statusDot, LinearLayout.LayoutParams(dp(14), dp(14)))
        statusTitle = TextView(this).apply { setTextColor(Color.WHITE); textSize = 20f; typeface = Glass.font(true); setPadding(dp(10), 0, 0, 0) }
        row.addView(statusTitle)
        st.addView(row)
        statusDetail = TextView(this).apply { setTextColor(Color.argb(210, 255, 255, 255)); textSize = 13.5f; setPadding(0, dp(10), 0, 0); setLineSpacing(0f, 1.15f) }
        st.addView(statusDetail)
        hintText = TextView(this).apply { setTextColor(Color.rgb(120, 190, 255)); textSize = 13.5f; setPadding(0, dp(10), 0, 0) }
        st.addView(hintText)
        col.addView(st, lp(14)); statusCard = st

        mainButton = Glass.textButton(this, "Obudź ekran DK2", accent) { toggleWake() }.apply { textSize = 17f; setPadding(dp(16), dp(15), dp(16), dp(15)) }
        col.addView(mainButton, lp(12))

        // menu: szybkie przełączniki + kafelki kategorii; kategoria otwiera krótką podstronę
        homeView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(homeView, lp(0))
        catView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        col.addView(catView, lp(0))

        screenPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val imuPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        diagPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        robotPage = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        this.imuPage = imuPage
        buildRobotPage(robotPage); distribute(robotPage, 0)
        buildScreenPage(screenPage); distribute(screenPage, 6)
        buildImuPage(imuPage); distribute(imuPage, 5)
        buildDiagPage(diagPage); distribute(diagPage, 9)
        buildHome()

        col.addView(TextView(this).apply {
            text = "© iX AI Software · IX IMU Display Pro $VERSION"
            setTextColor(Color.argb(100, 255, 255, 255)); textSize = 11.5f; gravity = Gravity.CENTER; setPadding(0, dp(18), 0, 0)
        })
        return root
    }

    // ------------------------------------------------------------------ menu: kategorie

    private class Cat(val title: String, val sub: String, val icon: Int)
    private val CATS = listOf(
        Cat("Twarz", "styl, emocje, patrzenie, usta", 0), Cat("Brzuch", "wygląd, reaktor", 1),
        Cat("Asystent X", "głos, AI, pamięć, osoby", 2), Cat("Powiadomienia", "pasek, czytanie", 3),
        Cat("Mini-X", "mały robot", 4), Cat("Ruch i IMU", "reakcje, sen, czujniki", 5),
        Cat("Ekran DK2", "źródło, obraz, HDMI, sprzęt", 6), Cat("Pogoda i odjazdy", "przystanki, lokalizacja", 7),
        Cat("Dźwięk", "efekty, głośność", 8), Cat("System", "diagnostyka, ustawienia", 9),
        Cat("Muzyka i radio", "pliki, radio, magnetofon", 10), Cat("Sen i budzik", "wyłącznik, zegar, budzik", 11),
        Cat("Face ID i aparat", "właściciel, blokada, zdjęcia", 12),
        Cat("Robot X", "ruch, światło, USB, GT2560", 5),
        Cat("Wzrok robota", "skaner, ciało, ręce, przedmioty", 14),
        Cat("Najważniejsze", "śledzenie, Myśliwiec, głowa – wszystko w jednym", 15))
    private val TILE_ORDER = intArrayOf(15, 13, 14, 0, 1, 2, 10, 11, 12, 3, 4, 5, 6, 7, 8, 9)
    /** Karta → kategoria (po tytule karty), kolejność wewnątrz kategorii jak na liście. */
    private val CAT_MAP = listOf(
        "PODGLĄD" to 0, "WYGLĄD" to 0, "TWARZ 3D" to 0, "EMOCJE" to 0, "PATRZENIE" to 0, "USTA" to 0,
        "BRZUCH" to 1, "GŁOS" to 2, "AI" to 2, "PAMIĘĆ" to 2, "OSOBY" to 2,   // v0.28: Asystent X = głos, AI, pamięć, osoby
        "PASEK POWIADOMIEŃ" to 3, "MINI-ROBOT" to 4,
        "REAKCJE" to 5, "ORIENTACJA" to 5, "OSIE" to 5, "WYKRESY" to 5, "POZIOMICA" to 5, "WYSYŁANIE" to 5,
        "ŹRÓDŁO" to 6, "TREŚĆ" to 6, "OBRAZ" to 6, "KOLOR" to 6, "NAKŁADKI" to 6, "TRYB HDMI" to 6, "PROFILE" to 6, "EKRAN DK2" to 6,
        "STEROWNIK" to 13, "ŚWIATŁO" to 13,   // v0.28: Robot X = ruch + światło
        "POGODA" to 7, "DŹWIĘKI" to 8, "DIAGNOSTYKA" to 9, "USTAWIENIA" to 9,
        "ODTWARZACZ" to 10, "UTWORY" to 10, "RADIO" to 10, "SEN I BUDZIK" to 11, "FACE ID" to 12, "ZDJĘCIA" to 12, "WZROK" to 14)
    private lateinit var homeView: LinearLayout
    private lateinit var scroll: ScrollView
    private var statusCard: View? = null
    private lateinit var catView: LinearLayout
    private lateinit var diagPage: LinearLayout
    private val catViews = Array(16) { ArrayList<View>() }
    private val viewSrc = HashMap<View, LinearLayout>()
    private val viewOrder = HashMap<View, Int>()
    private var currentCat = -1

    private fun titleOf(v: View): String {
        val g = v as? android.view.ViewGroup ?: return ""
        val tv = (0 until g.childCount).map { g.getChildAt(it) }.firstOrNull { it is TextView } as? TextView
        return tv?.text?.toString() ?: ""
    }

    /** Rozdziela karty z „strony-źródła” do kategorii menu. */
    private fun distribute(src: LinearLayout, fallback: Int) {
        for (l in catViews) {
            val old = l.filter { viewSrc[it] === src }
            for (v in old) { (v.parent as? android.view.ViewGroup)?.removeView(v); viewSrc.remove(v); viewOrder.remove(v) }
            l.removeAll(old.toSet())
        }
        val kids = (0 until src.childCount).map { src.getChildAt(it) }
        src.removeAllViews()
        kids.forEachIndexed { i, v ->
            val t = titleOf(v)
            val idx = CAT_MAP.indexOfFirst { t.startsWith(it.first) }
            val cat = if (idx >= 0) CAT_MAP[idx].second else fallback
            viewSrc[v] = src; viewOrder[v] = (if (idx >= 0) idx else 99) * 100 + i
            catViews[cat].add(v)
        }
        for (l in catViews) l.sortBy { viewOrder[it] ?: 0 }
        if (currentCat >= 0 && ::catView.isInitialized) showCat(currentCat, false)
    }

    private fun showHome() {
        currentCat = -1
        if (!::catView.isInitialized) return
        for (l in catViews) for (v in l) (v.parent as? android.view.ViewGroup)?.removeView(v)
        catView.removeAllViews(); catView.visibility = View.GONE
        buildHome(); homeView.visibility = View.VISIBLE
        statusCard?.visibility = View.VISIBLE; mainButton.visibility = View.VISIBLE
    }

    private fun openPlayer() {
        SoundFx.play(SoundFx.CLICK)
        startActivity(Intent(this, PlayerActivity::class.java))
    }

    private fun showCat(i: Int, scrollTop: Boolean = true) {
        currentCat = i
        if (i == 15) { catViews[15].clear(); catViews[15].add(quickCard()) }   // v0.37: budowana na świeżo – zawsze aktualne wartości
        for (l in catViews) for (v in l) (v.parent as? android.view.ViewGroup)?.removeView(v)
        catView.removeAllViews()
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Glass.textButton(this, "‹  Menu") { showHome() }.apply { textSize = 14f })
        head.addView(TextView(this).apply {
            text = CATS[i].title; setTextColor(Color.WHITE); textSize = 22f; typeface = Glass.font(true); setPadding(dp(14), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(CatIcon(this, CATS[i].icon, accent), LinearLayout.LayoutParams(dp(34), dp(34)))
        catView.addView(head, lp(10))
        catView.addView(catRibbon(i), lp(14))   // v0.36: wstążka – szybkie przełączanie kategorii
        for (v in catViews[i]) catView.addView(v, lp())
        homeView.visibility = View.GONE; catView.visibility = View.VISIBLE
        statusCard?.visibility = View.GONE; mainButton.visibility = View.GONE
        if (scrollTop) scroll.scrollTo(0, 0)
    }

    /** v0.36: wstążka wszystkich kategorii (przewijana w bok), bieżąca podświetlona i widoczna. */
    private fun catRibbon(cur: Int): View {
        val hs = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(2), dp(2), dp(2), dp(2)) }
        var curView: View? = null
        TILE_ORDER.forEach { i ->
            val on = i == cur
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = if (on) android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat(); setColor(Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent)))
                    setStroke(dp(1), Color.argb(200, 255, 255, 255))
                } else Glass.card(this@MainActivity, 18f, 110)
                setPadding(dp(8), dp(6), dp(12), dp(6)); isClickable = true
                Glass.press(this)
                setOnClickListener { if (!on) { SoundFx.play(SoundFx.CLICK); Haptic.tick(); showCat(i) } }
            }
            chip.addView(CatIcon(this, CATS[i].icon, accent), LinearLayout.LayoutParams(dp(22), dp(22)))
            chip.addView(TextView(this).apply {
                text = CATS[i].title; textSize = 13f; typeface = Glass.font(on)
                setTextColor(if (on) Color.WHITE else Color.argb(200, 255, 255, 255)); setPadding(dp(7), 0, 0, 0); maxLines = 1
            })
            row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(3), 0, dp(3), 0) })
            if (on) curView = chip
        }
        hs.addView(row)
        hs.post { curView?.let { v -> hs.scrollTo((v.left - (hs.width - v.width) / 2).coerceAtLeast(0), 0) } }
        return hs
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() { if (currentCat >= 0) showHome() else super.onBackPressed() }

    private fun buildHome() {
        homeView.removeAllViews()
        // szybkie przełączniki
        val q = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun quick(t: String, on: Boolean, f: () -> Unit) {
            q.addView(Glass.textButton(this, t, if (on) accent else null) { f(); root.postDelayed({ buildHome() }, 150) }.apply {
                textSize = 12f; setPadding(dp(4), dp(11), dp(4), dp(11))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        val sleeping = RobotBus.s.state == RobotBus.ST_SLEEP
        quick("Asystent X", AiConfig.enabled) { AiConfig.enabled = !AiConfig.enabled; AiConfig.save(); if (!AiConfig.enabled) Ai.stop() }
        quick("Pasek", Notif.enabled) { Notif.enabled = !Notif.enabled; Notif.save(); if (Notif.enabled) Notif.showBar(4000) }
        quick(if (sleeping) "Obudź" else "Uśpij", sleeping) { RobotBus.s.state = if (sleeping) RobotBus.ST_NONE else RobotBus.ST_SLEEP; RobotBus.changed() }
        quick("Mini-X", MiniBus.active()) { if (MiniBus.active()) MiniBus.dismiss() else MiniBus.summon() }
        quick("Brzuch", false) { openBelly() }
        homeView.addView(q, lp(14))
        // kafelki 2 × N
        var row: LinearLayout? = null
        TILE_ORDER.forEachIndexed { n, i -> val c = CATS[i]
            if (n % 2 == 0) { row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }; homeView.addView(row, lp(10)) }
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; background = Glass.card(this@MainActivity, 14f, 150)
                setPadding(dp(14), dp(14), dp(14), dp(14)); isClickable = true
                Glass.press(this); setOnClickListener { if (i == 10) openPlayer() else showCat(i) }
                if (i == 10) setOnLongClickListener { showCat(10); true }
            }
            tile.addView(CatIcon(this, c.icon, accent), LinearLayout.LayoutParams(dp(38), dp(38)))
            tile.addView(TextView(this).apply { text = c.title; setTextColor(Color.WHITE); textSize = 16f; typeface = Glass.font(true); setPadding(0, dp(10), 0, 0) })
            tile.addView(TextView(this).apply { text = catStatus(i) ?: c.sub; setTextColor(Color.argb(150, 255, 255, 255)); textSize = 11.5f; maxLines = 2 })
            row!!.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        }
    }

    private fun catStatus(i: Int): String? = when (i) {
        15 -> listOf("Myśliwiec", "Żywe", "Kulki", "IMU wył.").let { m -> (if (RobotBus.s.imuMode == 3) m[0] else if (RobotBus.s.imuMode == 1) m[1] else if (RobotBus.s.imuMode == 2) m[2] else m[3]) } +
              (if (RobotBus.s.gaze == 2) " · śledzi" else " · nie śledzi")
        0 -> RobotBus.STYLES.getOrNull(RobotBus.s.style)
        1 -> RobotBus.BELLY_STYLES.getOrNull(RobotBus.s.bellyStyle)
        2 -> if (AiConfig.enabled) "włączony · ${AiConfig.BACKENDS[AiConfig.backend]}" else "wyłączony"
        3 -> if (Notif.enabled) "włączony" else "wyłączony"
        4 -> if (RobotBus.s.miniNotify) "przynosi powiadomienia" else null
        10 -> if (Music.active()) "♪ ${Music.title()}" else null
        11 -> if (SleepBus.alarmOn) "budzik %02d:%02d".format(SleepBus.alarmH, SleepBus.alarmM) else null
        12 -> if (FaceId.enrolled()) "twarz zapamiętana" else "naucz twarz"
        else -> null
    }

    /** Ikony kategorii rysowane wektorowo (styl linii jak w iOS). */
    private class CatIcon(ctx: Context, private val kind: Int, private val accent: Int) : View(ctx) {
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
        }
        private val bg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: android.graphics.Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val s = minOf(w, h)
            bg.shader = android.graphics.LinearGradient(0f, 0f, 0f, h, Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent)),
                Color.argb(50, Color.red(accent), Color.green(accent), Color.blue(accent)), android.graphics.Shader.TileMode.CLAMP)
            c.drawRoundRect(0f, 0f, w, h, s * 0.28f, s * 0.28f, bg)
            p.color = Color.WHITE; p.strokeWidth = s * 0.07f
            val cx = w / 2; val cy = h / 2; val r = s * 0.3f
            when (kind) {
                0 -> { c.drawCircle(cx - r * 0.55f, cy, r * 0.38f, p); c.drawCircle(cx + r * 0.55f, cy, r * 0.38f, p) }
                1 -> { for (k in 0 until 6) { val a = Math.toRadians(k * 60.0 + 30).toFloat(); val b = Math.toRadians(k * 60.0 + 90).toFloat()
                        c.drawLine(cx + r * kotlin.math.cos(a), cy + r * kotlin.math.sin(a), cx + r * kotlin.math.cos(b), cy + r * kotlin.math.sin(b), p) }
                       c.drawCircle(cx, cy, r * 0.35f, p) }
                2 -> { val path = android.graphics.Path(); path.moveTo(cx, cy - r); path.quadTo(cx, cy, cx + r, cy); path.quadTo(cx, cy, cx, cy + r)
                       path.quadTo(cx, cy, cx - r, cy); path.quadTo(cx, cy, cx, cy - r); c.drawPath(path, p) }
                3 -> { c.drawRoundRect(cx - r * 0.7f, cy - r * 0.8f, cx + r * 0.7f, cy + r * 0.5f, r * 0.6f, r * 0.6f, p); c.drawLine(cx - r, cy + r * 0.5f, cx + r, cy + r * 0.5f, p); c.drawCircle(cx, cy + r * 0.85f, r * 0.12f, p) }
                4 -> { c.drawRoundRect(cx - r * 0.6f, cy - r, cx + r * 0.6f, cy - r * 0.2f, r * 0.2f, r * 0.2f, p); c.drawRoundRect(cx - r * 0.45f, cy - r * 0.1f, cx + r * 0.45f, cy + r * 0.6f, r * 0.15f, r * 0.15f, p)
                       c.drawLine(cx - r * 0.25f, cy + r * 0.6f, cx - r * 0.3f, cy + r, p); c.drawLine(cx + r * 0.25f, cy + r * 0.6f, cx + r * 0.3f, cy + r, p) }
                5 -> { c.drawCircle(cx, cy, r, p); c.drawOval(cx - r, cy - r * 0.35f, cx + r, cy + r * 0.35f, p); c.drawLine(cx, cy - r, cx, cy + r, p) }
                6 -> { c.drawRoundRect(cx - r, cy - r * 0.65f, cx + r, cy + r * 0.45f, r * 0.15f, r * 0.15f, p); c.drawLine(cx - r * 0.4f, cy + r * 0.85f, cx + r * 0.4f, cy + r * 0.85f, p) }
                7 -> { c.drawCircle(cx - r * 0.25f, cy - r * 0.1f, r * 0.45f, p); c.drawLine(cx + r * 0.1f, cy + r * 0.55f, cx + r, cy + r * 0.55f, p); c.drawLine(cx + r * 0.3f, cy + r * 0.85f, cx + r * 0.8f, cy + r * 0.85f, p) }
                8 -> { val path = android.graphics.Path(); path.moveTo(cx - r, cy - r * 0.3f); path.lineTo(cx - r * 0.45f, cy - r * 0.3f); path.lineTo(cx, cy - r * 0.8f)
                       path.lineTo(cx, cy + r * 0.8f); path.lineTo(cx - r * 0.45f, cy + r * 0.3f); path.lineTo(cx - r, cy + r * 0.3f); path.close(); c.drawPath(path, p)
                       c.drawArc(cx - r * 0.2f, cy - r * 0.6f, cx + r * 0.8f, cy + r * 0.6f, -50f, 100f, false, p) }
                10 -> { c.drawRoundRect(cx - r, cy - r * 0.6f, cx + r, cy + r * 0.6f, r * 0.12f, r * 0.12f, p); c.drawCircle(cx - r * 0.45f, cy, r * 0.22f, p); c.drawCircle(cx + r * 0.45f, cy, r * 0.22f, p) }
                11 -> { c.drawCircle(cx, cy + r * 0.1f, r * 0.75f, p); c.drawLine(cx, cy + r * 0.1f, cx, cy - r * 0.35f, p); c.drawLine(cx, cy + r * 0.1f, cx + r * 0.3f, cy + r * 0.25f, p)
                        c.drawCircle(cx - r * 0.7f, cy - r * 0.65f, r * 0.2f, p); c.drawCircle(cx + r * 0.7f, cy - r * 0.65f, r * 0.2f, p) }
                15 -> { val path = android.graphics.Path()
                        for (k in 0 until 10) { val a = Math.toRadians(k * 36.0 - 90).toFloat(); val rr = if (k % 2 == 0) r else r * 0.45f
                            val x = cx + rr * kotlin.math.cos(a); val y = cy + rr * kotlin.math.sin(a); if (k == 0) path.moveTo(x, y) else path.lineTo(x, y) }
                        path.close(); c.drawPath(path, p) }
                14 -> { c.drawOval(cx - r, cy - r * 0.55f, cx + r, cy + r * 0.55f, p); c.drawCircle(cx, cy, r * 0.3f, p)
                        c.drawLine(cx - r * 1.05f, cy - r * 0.05f, cx + r * 1.05f, cy - r * 0.05f, p.apply { strokeWidth = s * 0.045f }) }
                12 -> { c.drawOval(cx - r * 0.55f, cy - r * 0.75f, cx + r * 0.55f, cy + r * 0.75f, p); c.drawLine(cx - r, cy - r * 0.6f, cx - r, cy - r, p); c.drawLine(cx - r, cy - r, cx - r * 0.6f, cy - r, p)
                        c.drawLine(cx + r, cy + r * 0.6f, cx + r, cy + r, p); c.drawLine(cx + r, cy + r, cx + r * 0.6f, cy + r, p) }
                else -> { c.drawCircle(cx, cy, r * 0.35f, p); for (k in 0 until 8) { val a = Math.toRadians(k * 45.0).toFloat()
                        c.drawLine(cx + r * 0.6f * kotlin.math.cos(a), cy + r * 0.6f * kotlin.math.sin(a), cx + r * kotlin.math.cos(a), cy + r * kotlin.math.sin(a), p) } }
            }
        }
    }

    private fun rebuildScreenPage() {
        if (!::screenPage.isInitialized) return
        screenPage.removeAllViews()
        buildScreenPage(screenPage); distribute(screenPage, 6)
        render(HmdBus.state)
    }

    private fun changed() { StageBus.changed() }

    private fun rebuildImuPage() {
        if (!::imuPage.isInitialized) return
        imuPage.removeAllViews(); buildImuPage(imuPage); distribute(imuPage, 5)
    }

    /** Kalibracja osi w 2 krokach: pion z grawitacji, potem pochylenie od siebie. */
    private fun calibrateAxes() {
        if (Imu.samples == 0L) { Toast.makeText(this, "Brak danych IMU — najpierw obudź gogle", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Krok 1 z 2")
            .setMessage("Trzymaj ekran DK2 przed sobą tak, jak będziesz go używać (prosto, nieruchomo). Naciśnij „Dalej”.")
            .setPositiveButton("Dalej") { _, _ ->
                val up = Imu.calibCaptureUp()
                Imu.calibStartTilt()
                AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("Krok 2 z 2")
                    .setMessage("Góra wykryta: ${Imu.AXIS_NAMES[up]}.\n\nTeraz pochyl ekran GÓRNĄ krawędzią od siebie o ok. 45° i naciśnij „Gotowe”.")
                    .setPositiveButton("Gotowe") { _, _ ->
                        val r = Imu.calibFinish()
                        if (r == null) Toast.makeText(this, "Za mały ruch — spróbuj jeszcze raz (pochyl mocniej)", Toast.LENGTH_LONG).show()
                        else {
                            prefs.axes = Imu.axes()
                            HmdBus.log("Osie IMU: $r")
                            Toast.makeText(this, "Osie ustawione: $r", Toast.LENGTH_LONG).show()
                            rebuildImuPage()
                        }
                    }
                    .setNegativeButton("Anuluj") { _, _ -> Imu.calibCancel() }
                    .setCancelable(false).show()
            }
            .setNegativeButton("Anuluj", null).show()
    }

    // ---------------------------------------------------------------- zakładka EKRAN

    private fun buildScreenPage(page: LinearLayout) {
        val s = StageBus.s

        // tryb pracy
        val mc = card()
        mc.addView(cardTitle("ŹRÓDŁO SYGNAŁU HDMI"))
        mc.addView(segRow(MODES, prefs.mode) { i -> prefs.mode = i; Dk2Service.refresh(this); updatePresentation(); rebuildScreenPage() })
        mc.addView(note(if (prefs.mode == 0)
            "Telefon → hub USB-C: HDMI → płytka DK2, USB-A → mini-USB płytki, PD → ładowarka, 5 V → płytka. Przy DeX wybierz „Dublowanie ekranu”."
        else
            "HDMI z Pi / Maca / konsoli → płytka DK2, telefon (OTG) → mini-USB płytki. Telefon tylko budzi ekran, także przy wygaszonym ekranie."))
        if (prefs.mode == 0 && Build.VERSION.SDK_INT >= 26 && !canOverlay()) {
            mc.addView(Glass.textButton(this, "Zezwól na obraz w tle (nakładka)", accent) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }.apply { textSize = 13.5f }, lp(10))
            mc.addView(note("Bez tej zgody obraz na DK2 działa tylko przy otwartej aplikacji (lustro ekranu nie będzie miało sensu)."))
        }
        page.addView(mc, lp())
        if (prefs.mode == 1) return

        // treść
        val cc = card()
        cc.addView(cardTitle("TREŚĆ NA DK2"))
        cc.addView(chipGrid(StageBus.SOURCES_SHORT, s.source, 4) { i -> selectSource(i) })
        val opts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, 0) }
        when (s.source) {
            0 -> opts.addView(chipGrid(HmdBus.patterns, HmdBus.pattern, 4) { i -> HmdBus.pattern = i; prefs.pattern = i; rebuildScreenPage() })
            1 -> {
                opts.addView(note(if (Mirror.projection != null) "Lustro działa ✓ — wyjdź z aplikacji, a DK2 pokaże ekran telefonu." else "Lustro wyłączone."))
                opts.addView(buttonRow(
                    act(if (Mirror.projection == null) "Start lustra" else "Uruchom ponownie") { startMirror() },
                    act("Zatrzymaj") { Dk2Service.start(this, Dk2Service.ACTION_MIRROR_STOP); root.postDelayed({ rebuildScreenPage() }, 300) },
                    tintFirst = true))
            }
            2 -> opts.addView(buttonRow(act("Wybierz zdjęcie") { pick("image/*", REQ_PHOTO) }, tintFirst = true))
            3 -> {
                opts.addView(buttonRow(act("Wybierz wideo") { pick("video/*", REQ_VIDEO) }, tintFirst = true))
                opts.addView(switchRow("Dźwięk", s.videoSound) { s.videoSound = it; changed() })
            }
            4 -> {
                opts.addView(buttonRow(act("Edytuj tekst") { editText() },
                    act(StageBus.TEXT_COLOR_NAMES[s.textColor.coerceIn(0, StageBus.TEXT_COLOR_NAMES.size - 1)]) {
                        s.textColor = (s.textColor + 1) % StageBus.TEXT_COLORS.size; changed(); rebuildScreenPage()
                    }, tintFirst = true))
                opts.addView(sliderRow({ "Rozmiar tekstu: $it%" }, 10, 100, s.textSize) { s.textSize = it; changed() })
            }
            5 -> opts.addView(buttonRow(act(if (s.camFront) "Kamera: przednia" else "Kamera: tylna") {
                s.camFront = !s.camFront; changed(); rebuildScreenPage() }))
            6 -> opts.addView(note("Myśliwiec obraca się razem z goglami (IMU). „Wyśrodkuj” jest w zakładce IMU."))
            7 -> {
                opts.addView(buttonRow(act("Wybierz zdjęcie 360°") { pick("image/*", REQ_PANO) }, tintFirst = true))
                opts.addView(note("Zdjęcie panoramiczne 2:1 (equirectangular). Obracaj goglami, żeby się rozglądać."))
            }
        }
        cc.addView(opts)
        // podgląd
        val d = externalDisplay()
        val ratio = if (d != null && d.mode.physicalWidth > 0) d.mode.physicalHeight / d.mode.physicalWidth.toFloat() else 948f / 1080f
        val prev = AspectFrame(ratio).apply { background = Glass.card(this@MainActivity, 8f, 255) }
        prev.addView(StageView(this, true), FrameLayout.LayoutParams(-1, -1))
        cc.addView(TextView(this).apply { text = "Podgląd (proporcje ekranu DK2)"; setTextColor(Color.argb(130, 255, 255, 255)); textSize = 11.5f; setPadding(0, dp(10), 0, dp(4)) })
        cc.addView(prev, LinearLayout.LayoutParams(-1, -2))
        page.addView(cc, lp())

        // obraz
        val ic = card()
        ic.addView(cardTitle("OBRAZ"))
        ic.addView(TextView(this).apply { text = "Obrót"; setTextColor(Color.WHITE); textSize = 13.5f; setPadding(0, 0, 0, dp(4)) })
        ic.addView(segRow(listOf("0°", "90°", "180°", "270°"), s.rotation) { s.rotation = it; changed() })
        ic.addView(TextView(this).apply { text = "Auto-obrót (IMU)"; setTextColor(Color.WHITE); textSize = 13.5f; setPadding(0, dp(10), 0, dp(4)) })
        ic.addView(segRow(listOf("Wył.", "Skokowo", "Płynnie"), s.autoRotate) { s.autoRotate = it; changed() })
        ic.addView(TextView(this).apply { text = "Dopasowanie"; setTextColor(Color.WHITE); textSize = 13.5f; setPadding(0, dp(10), 0, dp(4)) })
        ic.addView(segRow(listOf("Dopasuj", "Wypełnij", "Rozciągnij"), s.fit) { s.fit = it; changed() })
        ic.addView(switchRow("Odbicie poziome", s.flipH) { s.flipH = it; changed() }, lp(8))
        ic.addView(switchRow("Odbicie pionowe", s.flipV) { s.flipV = it; changed() })
        ic.addView(sliderRow({ "Skala: $it%" }, 25, 300, s.scale) { s.scale = it; changed() })
        ic.addView(sliderRow({ "Przesunięcie poziome: $it%" }, -50, 50, s.offX) { s.offX = it; changed() })
        ic.addView(sliderRow({ "Przesunięcie pionowe: $it%" }, -50, 50, s.offY) { s.offY = it; changed() })
        ic.addView(sliderRow({ "Margines: $it%" }, 0, 30, s.margin) { s.margin = it; changed() })
        ic.addView(buttonRow(act("Resetuj obraz") { s.resetImage(); changed(); rebuildScreenPage() }))
        page.addView(ic, lp())

        // kolory
        val kc = card()
        kc.addView(cardTitle("KOLOR I JASNOŚĆ"))
        kc.addView(sliderRow({ "Jasność: %+d".format(it) }, -100, 100, s.brightness) { s.brightness = it; changed() })
        kc.addView(sliderRow({ "Kontrast: $it%" }, 0, 200, s.contrast) { s.contrast = it; changed() })
        kc.addView(sliderRow({ "Gamma: %.2f".format(it / 100f) }, 20, 300, s.gamma) { s.gamma = it; changed() })
        kc.addView(sliderRow({ "Nasycenie: $it%" }, 0, 200, s.saturation) { s.saturation = it; changed() })
        kc.addView(sliderRow({ "Temperatura barw: %+d".format(it) + (if (it < 0) " (zimniej)" else if (it > 0) " (cieplej)" else "") }, -100, 100, s.temperature) { s.temperature = it; changed() })
        kc.addView(buttonRow(act("Resetuj kolory") { s.resetColors(); changed(); rebuildScreenPage() }))
        if (Build.VERSION.SDK_INT < 33) kc.addView(note("Gamma działa od Androida 13."))
        page.addView(kc, lp())

        // nakładki
        val oc = card()
        oc.addView(cardTitle("NAKŁADKI"))
        oc.addView(switchRow("Celownik", s.ovCrosshair) { s.ovCrosshair = it; changed() })
        oc.addView(switchRow("Siatka 3×3", s.ovGrid) { s.ovGrid = it; changed() })
        oc.addView(switchRow("Zegar", s.ovClock) { s.ovClock = it; changed() })
        oc.addView(switchRow("Bateria telefonu", s.ovBattery) { s.ovBattery = it; changed() })
        oc.addView(switchRow("Menu sterowane przechyleniem", s.tiltMenu) { s.tiltMenu = it; changed() })
        oc.addView(note("Menu: przechyl gogle w lewo/prawo, żeby wybrać treść; kiwnij w dół i z powrotem, żeby zatwierdzić."))
        page.addView(oc, lp())

        page.addView(hardwareCard(), lp())

        // tryb HDMI
        val hc = card()
        hc.addView(cardTitle("TRYB HDMI"))
        if (d == null) hc.addView(note("Brak ekranu HDMI. Obudź gogle i podłącz HDMI."))
        else {
            val modes = d.supportedModes.toList()
            val names = listOf("Auto") + modes.map { "${it.physicalWidth}×${it.physicalHeight} @ %.0f Hz".format(it.refreshRate) }
            val sel = if (s.modeId == 0) 0 else (modes.indexOfFirst { it.modeId == s.modeId } + 1).coerceAtLeast(0)
            hc.addView(chipGrid(names, sel, 2) { i -> s.modeId = if (i == 0) 0 else modes[i - 1].modeId; changed(); rebuildScreenPage() })
            hc.addView(note("Gogle zgłaszają ${modes.size} tryb(y). Płytka DK2 pokazuje ten obraz na oba oczy."))
        }
        page.addView(hc, lp())

        // profile
        val pc = card()
        pc.addView(cardTitle("PROFILE"))
        val names = StageBus.profileNames()
        if (names.isEmpty()) pc.addView(note("Brak profili."))
        else {
            val grid = chipGrid(names, -1, 3) { i ->
                if (StageBus.loadProfile(names[i])) { Toast.makeText(this, "Wczytano profil „${names[i]}”", Toast.LENGTH_SHORT).show(); rebuildScreenPage() }
            }
            // długie przytrzymanie = usuń
            var k = 0
            for (r in 0 until grid.childCount) {
                val rowV = grid.getChildAt(r) as LinearLayout
                for (c in 0 until rowV.childCount) {
                    val idx = k++
                    if (idx >= names.size) break
                    rowV.getChildAt(c).setOnLongClickListener { confirmDelete(names[idx]); true }
                }
            }
            pc.addView(grid)
        }
        pc.addView(buttonRow(act("Zapisz jako…") { saveProfileDialog() }, tintFirst = true))
        pc.addView(note("Dotknij = wczytaj, przytrzymaj = usuń."))
        page.addView(pc, lp())
    }

    private fun editText() {
        val et = EditText(this).apply {
            setText(StageBus.s.text); setTextColor(Color.WHITE); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2; setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Tekst na DK2").setView(et)
            .setPositiveButton("OK") { _, _ -> StageBus.s.text = et.text.toString(); changed() }
            .setNegativeButton("Anuluj", null).show()
    }

    private fun saveProfileDialog() {
        val et = EditText(this).apply { hint = "Nazwa profilu"; setTextColor(Color.WHITE); setPadding(dp(16), dp(12), dp(16), dp(12)) }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Zapisz profil").setView(et)
            .setPositiveButton("Zapisz") { _, _ ->
                val n = et.text.toString().trim()
                if (n.isNotEmpty()) { StageBus.saveProfile(n); rebuildScreenPage() }
            }
            .setNegativeButton("Anuluj", null).show()
    }

    private fun confirmDelete(name: String) {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Usunąć profil „$name”?")
            .setPositiveButton("Usuń") { _, _ -> StageBus.deleteProfile(name); rebuildScreenPage() }
            .setNegativeButton("Anuluj", null).show()
    }

    // ---------------------------------------------------------------- zakładka IMU

    // ---------------------------------------------------------------- zakładka ROBOT
    // Ustawienia kalibracji Robot X (ładowane lazy z prefs)
    private val rxDzOffset get() = prefs.rxDzOffset
    private val rxScale    get() = prefs.rxScale
    private val rxNodScale get() = prefs.rxNodScale
    private val rxTiltScale get()= prefs.rxTiltScale

    private var rxStatusTv: TextView? = null
    private var rxLvlTv: TextView? = null
    private var rxLastHomed: Boolean? = null

    private fun rxStatusText(): String = RobotCtl.statusText()

    private fun findScroll(v: View?): android.widget.ScrollView? {
        var p = v?.parent
        while (p != null) { if (p is android.widget.ScrollView) return p; p = (p as? View)?.parent }
        return null
    }

    private fun rebuildRobotPage() {
        if (!::robotPage.isInitialized) return
        val sv = findScroll(robotPage); val y = sv?.scrollY ?: 0   // nie skacz na górę po przebudowie
        robotPage.removeAllViews(); buildRobotPage(robotPage); distribute(robotPage, 0)
        sv?.post { sv.scrollTo(0, y) }
    }

    // ---------------------------------------------------------------- Sterownik ruchu (RobotX USB)

    private fun startRobotX() {
        RobotX.init(this)
        RobotLevel.init(prefs)
        Imu.faceTau = if (prefs.rxAutoCenter) 4f else 0f
        RobotLevel.onInfo = { rxLvlTv?.text = "Stan: ${RobotLevel.info}"; rxPrepTv?.text = rxPrepText() }
        RobotConfig.onLoaded = { runOnUiThread { rebuildRobotPage() } }   // v0.21: pokaż ustawienia odczytane z robota
        RobotX.onConnectionChanged = {
            rebuildRobotPage()
            // Po połączeniu: oczy robota na DK2 (source 8), tryb Telefon→DK2
            if (RobotX.state == RobotX.ConnState.CONNECTED) {
                if (prefs.mode != 0) { prefs.mode = 0; Dk2Service.refresh(this) }
                StageBus.s.source = 8; StageBus.changed()
                // v0.21: ustawienia aplikacja czyta z robota (GET) – robot jest jedynym źródłem
            }
        }
        RobotX.onStatusChanged = {
            // status leci 10x/s – przebudowa strony tylko przy zmianie bazowania, resztę odświeżamy w miejscu
            val h = RobotX.status.homed
            if (rxLastHomed != h) { rxLastHomed = h; rebuildRobotPage() } else { rxStatusTv?.text = rxStatusText(); rxImuTv?.text = rxImuText() }
        }
        RobotX.onEvent = { ev ->
            when {
                ev == "HOMED" -> { if (RobotX.status.emotion < 0) { RobotBus.flashState(RobotBus.ST_NONE, 0); RobotBus.say("Bazowanie gotowe", 2000) } }
                ev.startsWith("ERR") -> { RobotBus.flashState(RobotBus.ST_ERROR, 3000); RobotBus.say("Błąd: $ev", 3000) }
            }
        }
        RobotX.connect(this)
    }

    // ---------------------------------------------------------------- v0.28: ŚWIATŁO jako osobna karta w „Robot X”
    private fun lightCard(): LinearLayout {
        val c = card()
        c.addView(cardTitle("ŚWIATŁO — TAŚMA RGB"))
        if (RobotX.state != RobotX.ConnState.CONNECTED) { c.addView(note("Taśma jest podłączona do płyty robota – połącz robota kablem USB (STEROWNIK RUCHU).")); return c }
        // v0.27 – taśma RGB 12 V (firmware 0.17): R = HE0, G = HE1, B = BED
        c.addView(note("R = HEATER1, G = HEATER2, B = HOT_BED (wspólny +12 V)."))
        rgbInfo = TextView(this).apply { setTextColor(Color.rgb(140, 200, 255)); textSize = 13f; text = if (RobotLight.at > 0) RobotLight.describe(fetchNow = false) else "Kolor: naciśnij „Odczytaj kolor”" }
        c.addView(rgbInfo)
        c.addView(switchRow("Taśma RGB (wyłączone = 2 strefy jednokolorowe HE0/HE1)", RobotConfig.ci("rgbm", 1) != 0) { v ->
            RobotConfig.cfg["rgbm"] = if (v) 1f else 0f; RobotX.cmdRgbMode(v) })
        c.addView(switchRow("Robot steruje światłem (oddech, emocje, mowa)", RobotConfig.ci("lit", 1) != 0) { v ->
            RobotConfig.cfg["lit"] = if (v) 1f else 0f; RobotX.send("LIGHT ${if (v) 1 else 0} ${RobotConfig.ci("lpct", 70)}") })
        c.addView(sliderRow({ "Jasność: $it%" }, 0, 100, RobotConfig.ci("lpct", 70)) { v ->
            RobotConfig.cfg["lpct"] = v.toFloat(); RobotX.sendLatest("light", "LIGHT ${RobotConfig.ci("lit", 1)} $v") })
        c.addView(label("Kolor spokoju (oddech „Życia”)"))
        val calmIdx = RobotLight.COLORS.indexOfFirst { it.r == RobotConfig.ci("cr", 0) && it.g == RobotConfig.ci("cg", 200) && it.b == RobotConfig.ci("cb", 255) }
        c.addView(chipGrid(RobotLight.COLORS.map { it.pl }, calmIdx, 3) { i ->
            val k = RobotLight.COLORS[i]; RobotConfig.cfg["cr"] = k.r.toFloat(); RobotConfig.cfg["cg"] = k.g.toFloat(); RobotConfig.cfg["cb"] = k.b.toFloat()
            RobotX.cmdCalm(k.r, k.g, k.b); rebuildRobotPage() })
        c.addView(sliderRow({ if (it == 0) "Kolor ustawiony głosem: trzyma do odwołania" else "Kolor ustawiony głosem wraca do emocji po $it s" }, 0, 240, prefs.rgbSec.coerceIn(0, 240)) { v ->
            prefs.rgbSec = v; RobotConfig.cfg["rgbs"] = v.toFloat(); RobotX.sendLatest("rgbs", "RGBSEC $v") })
        c.addView(label("Test kanałów (5 s)"))
        c.addView(buttonRow(act("R") { RobotX.cmdRgb(255, 0, 0, 0, 5) }, act("G") { RobotX.cmdRgb(0, 255, 0, 0, 5) }, act("B") { RobotX.cmdRgb(0, 0, 255, 0, 5) }, act("Biały") { RobotX.cmdRgb(255, 255, 255, 0, 5) }))
        c.addView(buttonRow(act("Tęcza 10 s") { RobotX.cmdRgb(255, 0, 200, 4, 10) }, act("Emocje (auto)") { RobotX.cmdRgbAuto() },
            act("Odczytaj kolor") { Thread { val t = RobotLight.describe(); rgbInfo?.post { rgbInfo?.text = t } }.start() }))
        c.addView(note("Spokój: wybrany kolor oddycha · Radość żółto-pomarańczowa pulsuje · Złość czerwona migocze · Smutek przygaszony niebieski · Zdziwienie biały błysk · Ciekawość turkusowa fala · Taniec tęcza · Mowa: puls z głosem · Słuchanie: delikatna zieleń · Sen: granatowy oddech · Pobudka: granat → świt. Bez podłączonego zielonego kanału cyjan wygląda na niebieski."))
        return c
    }

    private fun buildMotionCard(page: LinearLayout) {
        val c = card()
        c.addView(cardTitle("STEROWNIK RUCHU — ROBOT X"))

        val st = RobotX.state
        val status = RobotX.status

        // ---- połączenie
        val connColor = when (st) {
            RobotX.ConnState.CONNECTED -> android.graphics.Color.rgb(52, 199, 89)
            RobotX.ConnState.CONNECTING -> android.graphics.Color.rgb(255, 214, 10)
            RobotX.ConnState.ERROR -> android.graphics.Color.rgb(255, 69, 58)
            else -> android.graphics.Color.rgb(120, 120, 128)
        }
        val connLabel = when (st) {
            RobotX.ConnState.CONNECTED -> "✓ GT2560 połączone · FT232R"
            RobotX.ConnState.CONNECTING -> "⏳ Łączenie…"
            RobotX.ConnState.ERROR -> "✗ ${RobotX.errorMsg}"
            else -> "Nie podłączone"
        }
        val connRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
        val dot = View(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(connColor) }
        }
        connRow.addView(dot, LinearLayout.LayoutParams(dp(10), dp(10)))
        connRow.addView(TextView(this).apply { text = connLabel; setTextColor(android.graphics.Color.WHITE); textSize = 13f; setPadding(dp(8), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(connRow)

        // przyciski połączenia
        c.addView(buttonRow(
            act(if (st == RobotX.ConnState.CONNECTED) "Rozłącz" else "Połącz OTG") {
                if (RobotX.state == RobotX.ConnState.CONNECTED) RobotX.disconnect()
                else startRobotX()
            },
            tintFirst = st != RobotX.ConnState.CONNECTED
        ), lp(6))

        if (st != RobotX.ConnState.CONNECTED) {
            c.addView(note("Podłącz kabel USB OTG (telefon ↔ FT232R na GT2560). Baud: 115200."))
            page.addView(c, lp())
            return
        }

        // ---- NAGŁÓWEK: STOP + BAZOWANIE (zawsze na górze)
        c.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            fun big(t: String, tint: Int?, w: Float, f: () -> Unit) = addView(Glass.textButton(this@MainActivity, t, tint) { f() }.apply {
                textSize = 14.5f; setPadding(dp(6), dp(14), dp(6), dp(14))
            }, LinearLayout.LayoutParams(0, -2, w).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            big("⏹ STOP", Color.rgb(255, 59, 48), 1f) { RobotCtl.stop() }
            big("⚡ Szybkie bazowanie", accent, 1.4f) { RobotCtl.quickHome() }
            big("⌂ Bazuj", null, 1f) { RobotCtl.home() }
        }, lp(8))
        c.addView(note("Szybkie bazowanie: ~1 s, gdy robot był już zbazowany. Bazuj: pełne szukanie krańcówek."))

        // ---- stan robota zwykłymi słowami (odświeżany 10×/s)
        c.addView(TextView(this).apply {
            text = rxStatusText()
            setTextColor(Color.rgb(140, 200, 255)); textSize = 13f; setPadding(0, dp(6), 0, dp(4))
        }.also { rxStatusTv = it })

        // ---- zakładki
        val tabs = listOf("Sterowanie", "Emocje", "Kalibracja", "Ustawienia")
        c.addView(GlassSegmented(this, tabs, accent) { i -> if (i != rxTab) { rxTab = i; rebuildRobotPage() } }.also { it.select(rxTab, false) }, lp(10))

        when (rxTab) {
            0 -> buildRxControl(c)
            1 -> buildRxEmotions(c)
            2 -> buildRxCalibration(c)
            else -> buildRxSettings(c)
        }
        page.addView(c, lp())
    }

    // ================================================================ Robot X – zakładki (v0.20)
    private var rxTab = 0
    private var flapPosL = 12; private var flapPosR = 12   // v0.34: ręczna pozycja płetw (12 = zamknięta … 120 = otwarta)
    private var rxStep = 5f
    private var rxImuTv: TextView? = null

    /** Przycisk „trzymaj = powtarzaj” (jog). Pierwszy krok od razu, potem co 140 ms. */
    private fun holdButton(t: String, tint: Int? = null, step: () -> Unit): TextView {
        val b = Glass.textButton(this, t, tint) { }.apply { textSize = 14f; setPadding(dp(6), dp(13), dp(6), dp(13)) }
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        val rep = object : Runnable { override fun run() { step(); h.postDelayed(this, 140) } }
        b.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { v.alpha = 0.7f; v.scaleX = 0.95f; v.scaleY = 0.95f; rxJogStart(); step(); h.postDelayed(rep, 350) }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> { v.alpha = 1f; v.scaleX = 1f; v.scaleY = 1f; h.removeCallbacks(rep) }
            }
            true
        }
        return b
    }
    private fun pairRow(a: View, b: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(a, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
    }

    // pozycja zadana jogiem (start od tego, co robot potwierdził)
    private var jN = 0f; private var jT = 0f; private var jZ = 0f; private var jY = 0f
    private fun rxJogStart() { val s = RobotX.status; jN = s.nod; jT = s.tilt; jZ = s.dz; jY = s.yaw }
    private fun rxJogSend() {
        jN = jN.coerceIn(-25f, 25f); jT = jT.coerceIn(-25f, 25f)
        jZ = jZ.coerceIn(prefs.rxDzLo.toFloat(), prefs.rxDzHi.toFloat()); jY = jY.coerceIn(-170f, 170f)
        RobotX.cmdPose(jN, jT, jZ, jY)
    }
    private fun yawSign() = if (prefs.rxYawInvUi) -1f else 1f


    // ---------------------------------------------------------------- 1. STEROWANIE (jog)
    private fun buildRxControl(c: LinearLayout) {
        c.addView(note("Przytrzymaj przycisk, żeby ruch trwał. Krok = o ile przesuwa się głowa przy jednym kliknięciu."))
        val steps = listOf(1f, 5f, 10f)
        c.addView(segRow(listOf("Krok mały (1)", "Średni (5)", "Duży (10)"), steps.indexOf(rxStep).coerceAtLeast(0)) { i -> rxStep = steps[i] }, lp(6))

        c.addView(label("Wysokość głowy"))
        c.addView(pairRow(holdButton("▼  Niżej") { jZ -= rxStep; rxJogSend() }, holdButton("▲  Wyżej") { jZ += rxStep; rxJogSend() }))
        c.addView(label("Pochylenie (patrzenie w górę / w dół)"))
        c.addView(pairRow(holdButton("Patrz w górę") { jN -= rxStep; rxJogSend() }, holdButton("Patrz w dół") { jN += rxStep; rxJogSend() }))
        c.addView(label("Przechył głowy na bok"))
        c.addView(pairRow(holdButton("↶  W lewo") { jT -= rxStep; rxJogSend() }, holdButton("W prawo  ↷") { jT += rxStep; rxJogSend() }))
        c.addView(label("Obrót całego robota"))
        c.addView(pairRow(holdButton("⟲  W lewo") { jY += rxStep * yawSign(); rxJogSend() }, holdButton("W prawo  ⟳") { jY -= rxStep * yawSign(); rxJogSend() }))

        c.addView(label("Szybkie pozycje"))
        c.addView(buttonRow(
            act("Wyprostuj") { RobotX.cmdPose(0f, 0f, prefs.rxDzBase.toFloat(), RobotX.status.yaw) },
            act("Na wprost") { RobotX.cmdPose(0f, 0f, prefs.rxDzBase.toFloat(), 0f) },
            tintFirst = true
        ))
        c.addView(buttonRow(
            act("Schowaj się") { RobotX.cmdEmo(10) },
            act("Wyjdź") { RobotX.cmdEmo(11) }
        ))
        c.addView(label("Ręce"))
        c.addView(buttonRow(
            act("Otwórz") { flapPosL = 120; flapPosR = 120; RobotX.cmdFlap(120, 120, 400) },
            act("Zamknij") { flapPosL = 12; flapPosR = 12; RobotX.cmdFlap(12, 12, 400) },
            act("Pomachaj") { if (RobotX.status.homed) RobotX.cmdEmo(8) else RobotActs.flaps("flap") }   // v0.34: bez bazowania też
        ))
    }

    // ---------------------------------------------------------------- 2. EMOCJE (v0.21: prosto)
    // kolejność wyboru „przed emocją” w aplikacji → wartość w robocie (0 nic, 1 baza, 2 szybkie, 3 auto)
    private val PREP_UI = intArrayOf(3, 0, 1, 2)

    private fun buildRxEmotions(c: LinearLayout) {
        val names = RobotCtl.EMO_NAMES + "Pokaz WOW"
        val cur = RobotX.status.emotion.let { if (it == 100) 12 else it }
        c.addView(chipGrid(names, cur, 3) { i -> RobotCtl.playEmo(if (i == 12) 100 else i) }, lp(8))
        c.addView(buttonRow(act("Zatrzymaj emocję") { RobotX.cmdEmoStop() }))

        c.addView(label("Ruch robota"))
        c.addView(sliderRow({ "Szybkość robota: $it%" }, 20, 200, prefs.rxSpeedPct.coerceIn(20, 200)) { v ->
            prefs.rxSpeedPct = v; RobotX.cmdSpeed(v)
        })
        c.addView(sliderRow({ "Wielkość ruchów: $it%" }, 20, 150, prefs.rxEmoScale.coerceIn(20, 150)) { v ->
            prefs.rxEmoScale = v; RobotX.cmdEmoScale(v)
        })
        c.addView(sliderRow({ "Maks. wychylenie głowy: $it°" }, 6, 30, prefs.rxTiltMax.coerceIn(6, 30)) { v ->
            prefs.rxTiltMax = v; RobotX.cmdTiltMax(v)
        })
        c.addView(note("Wychylenie jest dociskane miękko – ruch nigdy nie uderza w granicę, więc rama nie jest szarpana. Wszystko zapisuje się w robocie (działa też bez telefonu i w menu LCD)."))

        c.addView(label("Życie (robot nie stoi jak posąg)"))
        c.addView(switchRow("Oddech, kołysanie i spojrzenia", prefs.rxLifeOn) { v -> prefs.rxLifeOn = v; RobotX.cmdLife(v) })
        c.addView(sliderRow({ "Żywość: $it%" }, 0, 200, prefs.rxLifeAmp.coerceIn(0, 200)) { v -> prefs.rxLifeAmp = v; RobotX.cmdLifeAmp(v) })

        c.addView(label("Rozmowa i kamera"))
        c.addView(switchRow("Ruch przy rozmowie z asystentem", prefs.rxTalkMove) { v -> prefs.rxTalkMove = v })
        c.addView(note("Mówi → głowa chodzi w rytm głosu. Słucha → przechyla głowę. Emocja asystenta → robot ją pokazuje."))
        c.addView(switchRow("Patrzy i wychyla się za twarzą (kamera)", prefs.rxFollowFace) { v -> prefs.rxFollowFace = v })
        c.addView(sliderRow({ "Siła obrotu głowy za człowiekiem: $it%" }, 50, 400, prefs.int("rxHeadGain", 250)) { prefs.setInt("rxHeadGain", it); Vision.headGain = it })
        c.addView(switchRow("Odwróć kierunek patrzenia", prefs.rxGazeInv) { v -> prefs.rxGazeInv = v })
        c.addView(note("Kamera działa, gdy w „Oczy na ekranie” wybrane jest patrzenie na „Twarz”."))
        c.addView(switchRow("Twarz na ekranie sama wraca na środek", prefs.rxAutoCenter) { v -> prefs.rxAutoCenter = v; Imu.faceTau = if (v) 4f else 0f })

        c.addView(label("Przed każdą emocją"))
        val sel = PREP_UI.indexOf(prefs.rxEmoPrepMode).coerceAtLeast(0)
        c.addView(segRow(listOf("Auto", "Nic", "Do środka", "Szybkie bazow."), sel) { i ->
            prefs.rxEmoPrepMode = PREP_UI[i]; RobotX.cmdEmoPrep(PREP_UI[i]); rxPrepTv?.text = rxPrepText()
        })
        c.addView(note(rxPrepText()).also { rxPrepTv = it })
        c.addView(switchRow("Po emocji wyprostuj głowę (czujnik IMU)", prefs.rxLvlAfterEmo) { v ->
            prefs.rxLvlAfterEmo = v; RobotX.send(if (RobotConfig.imuOn(prefs)) "IMU 1" else "IMU 0"); rxPrepTv?.text = rxPrepText()
        })
    }

    private var rxPrepTv: TextView? = null
    private fun rxPrepText(): String = when (prefs.rxEmoPrepMode) {
        0 -> "Emocja startuje od razu z miejsca, w którym jest głowa."
        1 -> "Głowa najpierw spokojnie wraca na środek, potem emocja."
        2 -> "Przed każdą emocją szybkie bazowanie (~2 s) – robot odzyskuje zgubione kroki."
        else -> if (RobotConfig.imuOn(prefs)) "Auto: czujnik IMU działa → głowa wraca na środek, a po emocji sama się prostuje."
                else "Auto: czujnik IMU nieskalibrowany → przed emocją szybkie bazowanie (~2 s), tak samo jak bez telefonu."
    }

    // ---------------------------------------------------------------- 3. KALIBRACJA (krok po kroku)
    private fun stepTitle(n: Int, t: String) = TextView(this).apply {
        text = "Krok $n.  $t"; setTextColor(accent); textSize = 15f; typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(0, dp(16), 0, dp(4))
    }

    private fun buildRxCalibration(c: LinearLayout) {
        c.addView(note("Rób kroki po kolei. Każdy krok możesz powtórzyć osobno."))

        // 1 – bazowanie
        c.addView(stepTitle(1, "Bazowanie"))
        c.addView(note("Robot szuka krańcówek i ustawia zero. Stan krańcówek widać na górze (● = wciśnięta). Jeśli talerz obrotowy nie jest zamontowany, wyłącz go w Ustawieniach."))
        c.addView(buttonRow(act("Bazuj teraz") { RobotX.cmdHome() }, tintFirst = true))

        // 2 – przód
        c.addView(stepTitle(2, "Gdzie jest przód robota"))
        c.addView(note("Kręć kółkiem – talerz obraca się razem z nim. Gdy ekran patrzy tam, gdzie ma być przód, kliknij „To jest przód”."))
        val yawInfo = TextView(this).apply { setTextColor(Color.rgb(140, 200, 255)); textSize = 12.5f; text = "Zapisany przód: %+.0f°".format(prefs.rxYawOfs) }
        c.addView(RotaryDial(this, accent, "OBRÓT") { _, d -> RobotX.cmdJog(3, d) },
            LinearLayout.LayoutParams(-1, dp(210)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(6) })
        c.addView(yawInfo)
        c.addView(buttonRow(
            act("To jest przód") {
                val j = RobotX.status.yawJoint; prefs.rxYawOfs = j; RobotX.cmdYawOfs(j)
                yawInfo.text = "Zapisany przód: %+.0f°".format(j)
            },
            act("Obróć o 180°") { RobotX.cmdJog(3, if (RobotX.status.yawJoint > 0) -180f else 180f) },
            tintFirst = true
        ))
        c.addView(switchRow("Odwróć strony obrotu w przyciskach", prefs.rxYawInvUi) { v -> prefs.rxYawInvUi = v })

        // 3 – kierunek kiwania
        c.addView(stepTitle(3, "Kierunek pochylenia"))
        c.addView(note("Kliknij „Pochyl do przodu”. Jeśli głowa pochyla się w inną stronę – kręć kółkiem, aż pochyla się do przodu (ekranem w dół). Potem sprawdź „Przechyl w prawo”."))
        lateinit var mountDial: RotaryDial
        mountDial = RotaryDial(this, accent, "KIERUNEK", prefs.rxMountDeg) { a, _ ->
            var n = a % 360f; if (n > 180f) n -= 360f; if (n < -180f) n += 360f
            prefs.rxMountDeg = n; RobotX.cmdMount(n); RobotX.cmdLook(12f, 0f)
        }
        c.addView(mountDial, LinearLayout.LayoutParams(-1, dp(210)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(6) })
        c.addView(buttonRow(
            act("Pochyl do przodu") { RobotX.cmdLook(12f, 0f) },
            act("Przechyl w prawo") { RobotX.cmdLook(0f, 12f) },
            act("Prosto") { RobotX.cmdLook(0f, 0f) }
        ))
        c.addView(switchRow("Pochyla się odwrotnie → odwróć", prefs.rxInvNod) { v -> prefs.rxInvNod = v; RobotX.cmdInv(v, prefs.rxInvTilt) })
        c.addView(switchRow("Przechyla się odwrotnie → odwróć", prefs.rxInvTilt) { v -> prefs.rxInvTilt = v; RobotX.cmdInv(prefs.rxInvNod, v) })
        c.addView(buttonRow(act("Wyzeruj kierunek") {
            prefs.rxMountDeg = 0f; prefs.rxInvNod = false; prefs.rxInvTilt = false
            RobotX.cmdMount(0f); RobotX.cmdInv(false, false); mountDial.setAngleSilently(0f); rebuildRobotPage()
        }))

        // 4 – zakres góra / dół
        c.addView(stepTitle(4, "Zakres góra / dół"))
        c.addView(note("Przyciskami ustaw głowę najniżej, jak może bezpiecznie zejść → „Zapisz najniżej”. Potem najwyżej → „Zapisz najwyżej”. Na koniec wysokość do pracy → „Zapisz pozycję bezpieczną”."))
        val lim = TextView(this).apply {
            setTextColor(Color.rgb(140, 200, 255)); textSize = 13f
            fun f(v: Int, e: Int) = if (v == e) "bez limitu" else "$v mm"
            text = "Najniżej: ${f(prefs.rxDzLo, -100)}   ·   Najwyżej: ${f(prefs.rxDzHi, 100)}   ·   Bezpieczna: ${prefs.rxDzBase} mm"
        }
        c.addView(lim)
        fun dzMove(d: Float) { val s = RobotX.status; RobotX.cmdPose(s.nod, s.tilt, s.dz + d, s.yaw) }
        c.addView(pairRow(holdButton("▼  Niżej") { dzMove(-1f) }, holdButton("▲  Wyżej") { dzMove(1f) }))
        fun dzNow() = RobotX.status.dz.roundToInt().coerceIn(-100, 100)
        fun applyDz(lo: Int, hi: Int, base: Int) {
            var l = lo; val h = hi; if (l >= h) l = h - 1
            val b = base.coerceIn(l, h)
            prefs.rxDzLo = l; prefs.rxDzHi = h; prefs.rxDzBase = b
            RobotX.cmdDzLim(l, h); RobotX.cmdDzBase(b); rebuildRobotPage()
        }
        c.addView(buttonRow(
            act("Zapisz najniżej") { applyDz(dzNow(), prefs.rxDzHi, prefs.rxDzBase) },
            act("Zapisz najwyżej") { applyDz(prefs.rxDzLo, dzNow(), prefs.rxDzBase) }
        ))
        c.addView(buttonRow(
            act("Zapisz pozycję bezpieczną") { applyDz(prefs.rxDzLo, prefs.rxDzHi, dzNow()) },
            act("Usuń limity") { applyDz(-100, 100, prefs.rxDzBase) }
        ))

        // 5 – poziom (IMU)
        c.addView(stepTitle(5, "Poziom ekranu (czujnik IMU w goglach)"))
        c.addView(note("Na żywo z czujnika. Kiwnij głową robota – liczby muszą się zmieniać. Jeśli stoją, czujnik nie jest przymocowany do głowy."))
        c.addView(TextView(this).apply { setTextColor(Color.rgb(140, 200, 255)); textSize = 14f; text = rxImuText() }.also { rxImuTv = it })
        c.addView(TextView(this).apply {
            text = "Stan: ${RobotLevel.info}"; setTextColor(Color.WHITE); textSize = 13f; setPadding(0, dp(4), 0, dp(4))
        }.also { rxLvlTv = it })
        c.addView(note("Robot uczy się sam: po bazowaniu robi 4 małe ruchy testowe (raz). „Prosto” = prawdziwy pion z grawitacji. Przyciski są tylko do ręcznej poprawki. Gogle DK2 muszą być przykręcone na sztywno."))
        c.addView(buttonRow(act("a) Naucz czujnik") { RobotLevel.calibrate() }, tintFirst = true))
        c.addView(buttonRow(act("b) Ekran jest teraz prosto") { RobotLevel.setLevelHere() }, act("c) Wyprostuj teraz") { RobotLevel.correct(true) }))
        c.addView(switchRow("Sam prostuj głowę (po każdym ruchu i co 30 s)", prefs.rxLvlAuto) { v -> prefs.rxLvlAuto = v })

        // 6 – zapis
        c.addView(stepTitle(6, "Zapisz w robocie"))
        c.addView(note("Zapisuje kalibrację w pamięci płyty – robot pamięta ją także bez telefonu."))
        c.addView(buttonRow(act("Zapisz w robocie") {
            RobotX.cmdSave(); android.widget.Toast.makeText(this, "Zapisano w robocie", android.widget.Toast.LENGTH_SHORT).show()
        }, tintFirst = true))

        c.addView(label("Zaawansowane"))
        c.addView(sliderRow({ "Zęby dużego koła obrotu: $it  (po zmianie zbazuj)" }, 40, 120, prefs.rxYawZ.coerceIn(40, 120)) { v ->
            prefs.rxYawZ = v; RobotX.cmdYawZ(v)
        })
    }

    private fun rxImuText(): String {
        if (Imu.samples == 0L) return "Czujnik: brak danych – włącz gogle (DK2)"
        val a = Imu.rawAccel()
        val p = Math.toDegrees(kotlin.math.atan2(a[0].toDouble(), kotlin.math.hypot(a[1].toDouble(), a[2].toDouble())))
        val r = Math.toDegrees(kotlin.math.atan2(a[1].toDouble(), a[2].toDouble()))
        return "Czujnik: pochylenie %+.1f°   przechył %+.1f°".format(p, r)
    }

    // ---------------------------------------------------------------- 4. USTAWIENIA
    private fun fwText(): String {
        val v = RobotX.firmwareVer.ifEmpty { "—" }
        return "W robocie: $v · w aplikacji: ${RobotFlash.BUNDLED}" + if (RobotFlash.needsUpdate()) "  → jest nowsza wersja" else ""
    }

    /** v0.23: aktualizacja firmware z telefonu */
    private fun askFlash(fwTv: TextView) {
        if (RobotX.state != RobotX.ConnState.CONNECTED) { Toast.makeText(this, "Najpierw połącz robota kablem USB", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Aktualizacja robota")
            .setMessage("Wgrać program ${RobotFlash.BUNDLED} do robota (teraz: ${RobotX.firmwareVer.ifEmpty { "nieznany" }})?\n\nRobot zatrzyma się na ok. minutę, potem trzeba go zbazować. Nie odłączaj kabla.")
            .setNegativeButton("Anuluj", null)
            .setPositiveButton("Wgraj") { _, _ -> runFlash(fwTv) }
            .show()
    }

    private fun runFlash(fwTv: TextView) {
        val tv = TextView(this).apply { setTextColor(Color.WHITE); textSize = 15f; text = "Start…" }
        val pb = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), dp(4)); addView(tv); addView(pb) }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val d = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Aktualizacja robota").setView(box).setCancelable(false).create()
        d.show()
        RobotFlash.run(this, { p, t -> pb.progress = p; tv.text = t }) { err ->
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            d.dismiss()
            AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(if (err == null) "Gotowe ✓" else "Nie udało się")
                .setMessage(err ?: "Robot ma nowy program ${RobotFlash.BUNDLED}. Zbazuj go (przycisk Bazuj).")
                .setPositiveButton("OK", null).show()
            fwTv.postDelayed({ fwTv.text = fwText() }, 3000)
        }
    }

    private fun buildRxSettings(c: LinearLayout) {
        c.addView(label("Silniki"))
        c.addView(switchRow("Trzymaj głowę po ruchu (silniki zasilone)", prefs.rxMotorHold) { v -> prefs.rxMotorHold = v; RobotX.cmdMotorHold(v) })
        c.addView(sliderRow({ "Szybkość bazowania: $it%" }, 20, 200, prefs.rxHomeSpd.coerceIn(20, 200)) { v ->
            prefs.rxHomeSpd = v; RobotX.cmdHomeSpeed(v)
        })
        c.addView(label("Program robota (firmware)"))
        val fwTv = TextView(this).apply { setTextColor(Color.rgb(140, 200, 255)); textSize = 14f; text = fwText() }
        c.addView(fwTv)
        c.addView(note("Telefon wgrywa program przez ten sam kabel USB – bez komputera (ok. 1 min). Nie odłączaj kabla w trakcie. Ustawienia zapisane w robocie zostają."))
        c.addView(buttonRow(act("Aktualizuj robota") { askFlash(fwTv) }, tintFirst = true))
        c.addView(label("Budowa robota"))
        c.addView(switchRow("Obrót kopuły zamontowany", prefs.rxYawOn) { v -> prefs.rxYawOn = v; RobotX.cmdYawOn(v) })
        c.addView(switchRow("Odwróć kierunek obrotu (koło zewnętrzne)", RobotConfig.ci("yinv", 1) != 0) { v -> RobotX.send("YAWINV ${if (v) 1 else 0}"); RobotConfig.cfg["yinv"] = if (v) 1f else 0f })
        c.addView(sliderRow({ "Limit obrotu: ±$it° od przodu" }, 30, 118, RobotConfig.ci("ylim", 110)) { v -> RobotConfig.cfg["ylim"] = v.toFloat(); RobotX.sendLatest("ylim", "YAWLIM $v") })
        c.addView(switchRow("Obudowa założona (ogranicza ruch głowy)", prefs.rxShellOn) { v -> prefs.rxShellOn = v; RobotX.cmdShell(v) })
        c.addView(note("Przed pierwszym bazowaniem sprawdź kierunek: przycisk „Obrót −10°” musi obracać kopułę tak, żeby krzywka na kole zbliżała się do krańcówki bazowania (z tyłu, ok. −118°). Jeśli się oddala – przełącz „Odwróć kierunek”. Bez krańcówki robot sam wyłączy obrót do następnego bazowania."))
        if (RobotConfig.ci("yok", 1) == 0) c.addView(note("⚠ Ostatnie bazowanie nie znalazło krańcówki obrotu – obrót jest wyłączony."))
        c.addView(buttonRow(act("Obrót −10°") { RobotX.cmdJog(3, -10f) }, act("Obrót +10°") { RobotX.cmdJog(3, 10f) }))
        c.addView(buttonRow(act("Włącz silniki") { RobotX.cmdMotors(true) }, act("Wyłącz silniki") { RobotX.cmdMotors(false) }))
        c.addView(note("Wyłączone silniki = głowa opada. Potem trzeba zbazować."))

        c.addView(label("Wentylator sterowników (FAN)"))
        c.addView(sliderRow({ if (it == 0) "Wentylator: ręcznie (wyłączony)" else "Wentylator przy pracy silników: $it%" }, 0, 100, RobotConfig.ci("fan", 60)) { v ->
            RobotConfig.cfg["fan"] = v.toFloat(); RobotX.sendLatest("fan", "FAN $v") })
        c.addView(note("Włącza się z silnikami (krótko pełną mocą na rozruch), chodzi jeszcze 30 s po ich wyłączeniu."))

        // v0.24 – płetwy
        c.addView(label("Płetwy (serwa)"))
        c.addView(switchRow("Płetwy żyją (ruch za głową, mowa, zaskoczenie)", RobotConfig.ci("fll", 1) != 0) { v -> RobotConfig.cfg["fll"] = if (v) 1f else 0f; RobotX.send("FLAPLIFE ${if (v) 1 else 0}") })
        c.addView(switchRow("Cisza w spoczynku (serwo nie buczy)", RobotConfig.ci("sid", 1) != 0) { v -> RobotConfig.cfg["sid"] = if (v) 1f else 0f; RobotX.send("SERVOIDLE ${if (v) 1 else 0}") })
        // v0.34: pełna regulacja – dla każdej płetwy kąt serwa „zamknięta” i „otwarta” (0–180°, dowolny kierunek).
        // Wcześniej był tylko „środek” ±30° i odwracanie – płetwy dało się przesunąć tylko o kawałek.
        if (!RobotConfig.cfg.containsKey("fcl")) {
            c.addView(note("⚠ Regulacja krańców płetw wymaga programu robota 0.18 – wgraj go: Ustawienia → Aktualizuj robota."))
        } else {
            fun fend() = "FEND ${RobotConfig.ci("fcl", 12)} ${RobotConfig.ci("fol", 120)} ${RobotConfig.ci("fcr", 168)} ${RobotConfig.ci("for", 60)}"
            fun endRow(t: String, key: String, def: Int, previewL: Int?, previewR: Int?) =
                sliderRow({ "$t: $it°" }, 0, 180, RobotConfig.ci(key, def)) { v ->
                    RobotConfig.cfg[key] = v.toFloat()
                    RobotX.sendLatest("fend", fend())
                    // płetwa od razu staje w ustawianym miejscu – widać, dokąd będzie się otwierać / zamykać
                    RobotX.sendLatest("fprev", "FLAP ${previewL ?: flapPosL} ${previewR ?: flapPosR} 200")
                }
            c.addView(note("Ustaw, dokąd każda płetwa ma się zamykać i otwierać (kąt serwa 0–180°). Płetwa jedzie do ustawianego miejsca, więc od razu widać efekt. Jeśli płetwa rusza w złą stronę – zamień wartości „zamknięta” i „otwarta”."))
            c.addView(endRow("Lewa – zamknięta", "fcl", 12, 12, null))
            c.addView(endRow("Lewa – otwarta", "fol", 120, 120, null))
            c.addView(endRow("Prawa – zamknięta", "fcr", 168, null, 12))
            c.addView(endRow("Prawa – otwarta", "for", 60, null, 120))
            c.addView(label("Sterowanie płetwami"))
            fun pct(v: Int) = ((v - 12) * 100 / 108).coerceIn(0, 100)
            c.addView(sliderRow({ "Lewa: $it% otwarcia" }, 0, 100, pct(flapPosL)) { v -> flapPosL = 12 + v * 108 / 100; RobotX.sendLatest("fprev", "FLAP $flapPosL $flapPosR 150") })
            c.addView(sliderRow({ "Prawa: $it% otwarcia" }, 0, 100, pct(flapPosR)) { v -> flapPosR = 12 + v * 108 / 100; RobotX.sendLatest("fprev", "FLAP $flapPosL $flapPosR 150") })
        }
        c.addView(buttonRow(act("Zamknij") { flapPosL = 12; flapPosR = 12; RobotX.cmdFlap(12, 12, 400) }, act("Otwórz") { flapPosL = 120; flapPosR = 120; RobotX.cmdFlap(120, 120, 600) }, act("Machnij") { RobotActs.flaps("flap") }))
        c.addView(buttonRow(act("Oddaj płetwy „Życiu”") { RobotX.send("FLAP FREE") }))
        c.addView(note("Ręcznie ustawione płetwy stoją tyle, ile „Powrót do Życia” (niżej), potem znów żyją. Serwa zasilaj z osobnej przetwornicy 5–6 V (masa wspólna z płytą)."))

        // v0.24 – życie
        c.addView(label("Życie jak u Disneya"))
        c.addView(sliderRow({ if (it == 0) "Oczy prowadzą: wyłączone" else "Oczy prowadzą: głowa rusza $it ms po oczach" }, 0, 40, RobotConfig.ci("eyel", 150) / 10) { v ->
            RobotConfig.cfg["eyel"] = v * 10f; RobotX.sendLatest("eyel", "EYELEAD ${v * 10}") })
        c.addView(sliderRow({ if (it == 0) "Powrót do „Życia”: wyłączony (trzyma pozycję i minę)" else "Powrót do „Życia” po $it s (pozycja, mina, stan)" }, 0, 120, prefs.rxBackSec.coerceIn(0, 120)) { v ->
            prefs.rxBackSec = v; RobotConfig.cfg["holdt"] = v.toFloat(); RobotX.sendLatest("holdt", "HOLDT $v") })   // v0.27
        c.addView(note("Pozycja głowy z aplikacji lub głosu, mina i stan same wracają do spokojnego „Życia”. Wyjątek: „${VoiceCmd.wakeName()}, zostań tak” – trzyma, aż powiesz „wróć”."))
        c.addView(switchRow("Sen robota razem z aplikacją", prefs.rxSleepSync) { v -> prefs.rxSleepSync = v })
        c.addView(buttonRow(act("Uśnij") { RobotX.cmdSleep() }, act("Obudź") { RobotX.cmdWake() }, act("Zaskocz") { RobotX.cmdStartle() }))
        c.addView(note("Spojrzenie: oczy skaczą pierwsze, potem głowa, na końcu kopuła. Przy dużym obrocie oczy mrugają."))

        // v0.26 – ruchy w oczekiwaniu (firmware 0.16)
        c.addView(label("Ruchy w oczekiwaniu"))
        val lfK = listOf("lfb", "lfs", "lgf", "lgr", "lfy", "lff", "lft")
        val lfN = listOf("Oddech", "Kołysanie", "Spojrzenia – jak często", "Spojrzenia – jak daleko", "Obrót kopuły przy rozglądaniu", "Płetwy", "Tempo (spokojny ↔ energiczny)")
        fun lifeSend() = RobotX.sendLatest("lifecfg", "LIFECFG " + lfK.joinToString(" ") { RobotConfig.ci(it, 100).toString() })
        for (i in lfK.indices) c.addView(sliderRow({ "${lfN[i]}: $it%" }, 0, 200, RobotConfig.ci(lfK[i], 100)) { v -> RobotConfig.cfg[lfK[i]] = v.toFloat(); lifeSend() })
        c.addView(buttonRow(act("Domyślne") { lfK.forEach { RobotConfig.cfg[it] = 100f }; lifeSend(); rebuildRobotPage() }))
        c.addView(note("Nastrój zmienia to samo w locie: rano i wieczorem spokojniej, po rozmowie żywiej, znudzony rozgląda się częściej."))

        // v0.26 – śledzenie twarzy
        c.addView(label("Śledzenie twarzy (kamera telefonu)"))
        fun gzSend() = RobotX.sendLatest("gzcfg", "GZCFG ${RobotConfig.ci("gzn", 15)} ${RobotConfig.ci("gzr", 10)} ${RobotConfig.ci("gzd", 8)} ${RobotConfig.ci("gzl", 1)}")
        c.addView(sliderRow({ "Góra/dół – kiwnięcie: ±$it°" }, 0, 30, RobotConfig.ci("gzn", 15)) { v -> RobotConfig.cfg["gzn"] = v.toFloat(); gzSend() })
        c.addView(sliderRow({ "Góra/dół – unoszenie głowy: ±$it mm" }, 0, 20, RobotConfig.ci("gzd", 8)) { v -> RobotConfig.cfg["gzd"] = v.toFloat(); gzSend() })
        c.addView(sliderRow({ "Na boki – przechył (bez kopuły): ±$it°" }, 0, 25, RobotConfig.ci("gzr", 10)) { v -> RobotConfig.cfg["gzr"] = v.toFloat(); gzSend() })
        c.addView(switchRow("Wychyla się do człowieka (blisko – nachyla, za blisko – cofa)", RobotConfig.ci("gzl", 1) != 0) { v -> RobotConfig.cfg["gzl"] = if (v) 1f else 0f; gzSend() })
        c.addView(note("Kierunek góra/dół odwraca „Odwróć kierunek twarzy” w ustawieniach oczu. Na boki naprawdę obróci się dopiero kopuła (talerz)."))

        // v0.26 – zachowanie
        c.addView(label("Zachowanie"))
        fun fl(t: String, k: String) = c.addView(switchRow(t, prefs.flag(k)) { v -> prefs.setFlag(k, v) })
        fl("Rozmowa: przytakuje przy słuchaniu, odwraca wzrok przy myśleniu, wdech przed mową", "rxConvo")
        fl("Nastrój (energia, nuda, pora dnia)", "rxMood")
        fl("Własne zachowania: ziewanie, westchnienie, mucha, płetwa, przeciąganie po pobudce", "rxBehave")
        fl("Dźwięki bez słów (piknięcia, pomruki)", "rxChirps")
        fl("Powitanie po nieobecności (10 min / 2 h)", "rxGreet")
        c.addView(note("Szturchanie brzucha i stukanie: każda kolejna reakcja słabsza, po kilku szybkich robot się złości."))

        // v0.26 – czujniki telefonu
        c.addView(label("Czujniki telefonu (ciało robota)"))
        fl("IMU: stuknięcie, podniesienie, potrząśnięcie, przechylenie", "rxPhImu")
        fl("Zbliżeniowy: ręka przy brzuchu → zaciekawienie", "rxPhProx")
        fl("Światło: zmrok 1 min → sen, jasno → pobudka, cień → zaciekawienie", "rxPhLight")
        fl("Ruch w kadrze aparatu → zerknięcie (gdy śledzenie twarzy włączone)", "rxCamMotion")
        fl("NFC: karta / brelok przy brzuchu", "rxPhNfc")
        val phTv = TextView(this).apply { setTextColor(Color.rgb(140, 200, 255)); textSize = 13f; typeface = android.graphics.Typeface.MONOSPACE }
        fun phText() = "Przechył ciała: ${"%.1f".format(PhoneSense.bodyTiltDeg())}°  ${if (PhoneSense.bodyStill()) "stoi" else "ruch"}\nŚwiatło: ${if (PhoneSense.lux < 0) "–" else "%.0f lx".format(PhoneSense.lux)}  Zbliżeniowy: ${if (PhoneSense.near) "blisko" else "daleko"}"
        phTv.text = phText(); c.addView(phTv)
        c.addView(buttonRow(act("Odśwież") { phTv.text = phText() }, act("Pozycja prosto") { PhoneSense.recenter(); phTv.text = phText(); Toast.makeText(this, "Obecna pozycja robota = prosto", Toast.LENGTH_SHORT).show() }))
        val nfcName = EditText(this).apply { hint = "Imię dla nowej karty (albo „taniec”, „sen”)"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); textSize = 14f }
        c.addView(nfcName)
        val cards = try { org.json.JSONObject(prefs.str("rxNfcMap", "{}")).length() } catch (_: Exception) { 0 }
        c.addView(buttonRow(act("Naucz kartę") {
            val n = nfcName.text.toString().trim()
            if (n.isEmpty()) Toast.makeText(this, "Wpisz imię", Toast.LENGTH_SHORT).show()
            else { RobotLife.nfcLearnName = n; Toast.makeText(this, "Przyłóż kartę do telefonu", Toast.LENGTH_LONG).show() }
        }, act("Usuń karty ($cards)") { prefs.setStr("rxNfcMap", "{}"); Toast.makeText(this, "Karty usunięte", Toast.LENGTH_SHORT).show() }))
        c.addView(note("Nieznana karta = „karmienie” (radość). Karta z imieniem = powitanie po imieniu. „taniec” = taniec, „sen” = zaśnij. „Pozycja prosto”: ustaw robota prosto i naciśnij – wtedy poziomowanie głowy nie myli przechylenia całego robota."))

        // v0.24 – czujniki
        c.addView(label("Czujniki w podstawie"))
        fun sensBit(b: Int) = RobotConfig.ci("sens", 0) and b != 0
        fun sensSet(b: Int, on: Boolean) {
            var m = RobotConfig.ci("sens", 0); m = if (on) m or b else m and b.inv()
            RobotConfig.cfg["sens"] = m.toFloat(); RobotX.send("SENSON $m ${RobotConfig.ci("ldk", 200)} ${RobotConfig.ci("ldl", 160)}")
        }
        c.addView(switchRow("Stuknięcie – KY-031 na T0 (A8)", sensBit(1)) { sensSet(1, it) })
        c.addView(switchRow("Światło – fotorezystor na T1 (A9)", sensBit(2)) { sensSet(2, it) })
        c.addView(switchRow("Magnes „karmienie” – KY-025 na TB (A10)", sensBit(4)) { sensSet(4, it) })
        c.addView(switchRow("Po zmroku zasypia sam (po 1 min)", RobotConfig.ci("asl", 1) != 0) { v -> RobotConfig.cfg["asl"] = if (v) 1f else 0f; RobotX.send("AUTOSLEEP ${if (v) 1 else 0}") })
        c.addView(sliderRow({ "Próg „ciemno”: odczyt > ${it * 4}" }, 2, 255, RobotConfig.ci("ldk", 200)) { v ->
            RobotConfig.cfg["ldk"] = v.toFloat(); val l = minOf(RobotConfig.ci("ldl", 160), v - 1); RobotConfig.cfg["ldl"] = l.toFloat()
            RobotX.sendLatest("sens", "SENSON ${RobotConfig.ci("sens", 0)} $v $l") })
        c.addView(sliderRow({ "Próg „jasno”: odczyt < ${it * 4}" }, 1, 254, RobotConfig.ci("ldl", 160)) { v ->
            val d = maxOf(RobotConfig.ci("ldk", 200), v + 1); RobotConfig.cfg["ldk"] = d.toFloat(); RobotConfig.cfg["ldl"] = v.toFloat()
            RobotX.sendLatest("sens", "SENSON ${RobotConfig.ci("sens", 0)} $d $v") })
        val sensTv = TextView(this).apply { setTextColor(Color.rgb(140, 200, 255)); textSize = 13f; typeface = android.graphics.Typeface.MONOSPACE; text = sensText() }
        c.addView(sensTv)
        RobotConfig.onSens = { sensTv.post { sensTv.text = sensText() } }
        c.addView(buttonRow(act("Odczytaj czujniki") { RobotX.cmdSens() }))
        c.addView(note("Podłączenie: KY-031 i KY-025 – sygnał do gniazda termistora, masa do masy, „+” na 5 V. Fotorezystor (KY-018) – tylko S i −. Odczyt światła: większy = ciemniej; zakryj czujnik ręką i ustaw progi."))

        // v0.24 – pilot
        c.addView(label("Pilot Bluetooth"))
        c.addView(switchRow("Pilot BT steruje robotem", prefs.rxBtRemote) { v -> prefs.rxBtRemote = v })
        c.addView(note("Sparuj pilot z telefonem (Ustawienia → Bluetooth). OK/aparat = Cześć, ↑ Tak, ↓ Nie, ←/→ spójrz w bok, ciszej = Taniec. Głośność z przycisków telefonu działa normalnie. Kody przycisków widać w logu."))

        c.addView(label("Diagnostyka"))
        val s = RobotX.status
        c.addView(TextView(this).apply {
            setTextColor(Color.argb(200, 255, 255, 255)); textSize = 12.5f; typeface = android.graphics.Typeface.MONOSPACE
            text = "Silniki szyi: 1 = %+.1f°   2 = %+.1f°   3 = %+.1f°\nObrót (staw): %+.1f°\nFirmware: %s".format(s.k1, s.k2, s.k3, s.yawJoint, RobotX.firmwareVer.ifEmpty { "?" })
        })
        c.addView(buttonRow(act("Test połączenia (ping)") { RobotX.cmdPing() }, act("Zapisz w robocie") { RobotX.cmdSave() }))
    }

    private fun fmt1(f: Float) = "%+.1f".format(f)

    /** v0.24: „SENS stuk światło magnes ciemno śpi” → tekst */
    private fun sensText(): String {
        val t = RobotConfig.sens.split(' ')
        if (t.size < 6) return "Czujniki: naciśnij „Odczytaj czujniki”"
        return "Stuk: ${t[1]}  Światło: ${t[2]}  Magnes: ${t[3]}\n${if (t[4] == "1") "ciemno" else "jasno"} · ${if (t[5] == "1") "robot śpi" else "robot czuwa"}"
    }

    /** v0.37: „Najważniejsze” – to, czego szuka się najczęściej, na jednej stronie (bez skakania po kategoriach). */
    private fun quickCard(): View {
        val r = RobotBus.s
        val c = card()
        c.addView(cardTitle("NAJWAŻNIEJSZE"))
        c.addView(label("Oczy przy ruchu głowy (IMU) – we wszystkich rodzajach oczu"))
        c.addView(segRow(listOf("Wyłączone", "Żywe", "Kulki", "Myśliwiec"), r.imuMode.coerceIn(0, 3)) { i -> r.imuMode = i; robotChanged(false) })
        c.addView(label("Myśliwiec – charakter"))
        c.addView(buttonRow(act("Ostro") { r.imuMode = 3; r.jetInert = 10; r.jetSpring = 25; r.jetLead = 60; r.jetReturn = 15; r.jetBank = 40; robotChanged(false); showCat(15, false) },
            act("Płynnie") { r.imuMode = 3; r.jetInert = 45; r.jetSpring = 45; r.jetLead = 40; r.jetReturn = 25; r.jetBank = 70; robotChanged(false); showCat(15, false) },
            act("Szalenie") { r.imuMode = 3; r.jetInert = 60; r.jetSpring = 85; r.jetLead = 30; r.jetReturn = 35; r.jetBank = 160; r.jetG = 90; r.jetTrail = 90; robotChanged(false); showCat(15, false) }))
        c.addView(sliderRow({ "Myśliwiec – obrót w poziomie: $it%" }, 0, 250, r.jetYaw) { r.jetYaw = it; robotChanged(false) })
        c.addView(sliderRow({ "Myśliwiec – kiwanie w pionie: $it%" }, 0, 250, r.jetPitch) { r.jetPitch = it; robotChanged(false) })
        c.addView(buttonRow(act("Wyśrodkuj IMU (teraz = prosto)") { Imu.center(); Toast.makeText(this, "Wyśrodkowano", Toast.LENGTH_SHORT).show() }))

        c.addView(label("Śledzenie ludzi"))
        c.addView(switchRow("Oczy śledzą ludzi (kamera)", r.gaze == 2) { on ->
            r.gaze = if (on) 2 else 0; robotChanged(false)
            if (on && checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(android.Manifest.permission.CAMERA), REQ_FACE)
            updateFaceTracker()
        })
        c.addView(switchRow("Głowa robota obraca się za człowiekiem", prefs.rxFollowFace) { v -> prefs.rxFollowFace = v })
        c.addView(sliderRow({ "Siła obrotu głowy za człowiekiem: $it%" }, 50, 400, prefs.int("rxHeadGain", 250)) { prefs.setInt("rxHeadGain", it); Vision.headGain = it })
        c.addView(switchRow("Wzrok robota (ciało, ręce, przedmioty)", VisionCfg.on) { VisionCfg.on = it; VisionCfg.save(); updateFaceTracker() })
        c.addView(sliderRow({ "Siła śledzenia oczami: $it%" }, 50, 500, r.faceGain) { r.faceGain = it; robotChanged(false) })
        c.addView(switchRow("Odwróć oczy lewo/prawo", r.faceMirror) { r.faceMirror = it; robotChanged(false) })
        c.addView(switchRow("Odwróć głowę lewo/prawo", prefs.rxGazeInv) { v -> prefs.rxGazeInv = v })
        c.addView(switchRow("Cofa się, gdy ręka się zbliża", VisionCfg.recoil) { VisionCfg.recoil = it; VisionCfg.save() })

        c.addView(label("Strona WWW robota (MacBook, tablet – ta sama sieć Wi-Fi)"))
        c.addView(switchRow("Strona WWW włączona", prefs.flag("webOn")) { v -> prefs.setFlag("webOn", v); if (v) WebServer.start(this) else WebServer.stop() })
        c.addView(note(if (WebServer.running) "Otwórz w przeglądarce:  ${WebServer.address().ifEmpty { "(połącz telefon z Wi-Fi)" }}" else if (WebServer.error.isNotEmpty()) "Błąd strony: ${WebServer.error}" else "Strona wyłączona").apply {
            setTextColor(Color.rgb(120, 210, 255)); textSize = 15f; setTextIsSelectable(true) })

        c.addView(label("Głowa robota"))
        c.addView(switchRow("Sam prostuj głowę z czujnika (może zbierać błąd – lepiej wyłączone)", prefs.rxLvlAuto) { v -> prefs.rxLvlAuto = v })
        c.addView(buttonRow(act("Wyprostuj głowę (bazowanie)") { RobotX.cmdHome(); Toast.makeText(this, "Robot bazuje – głowa wraca do zera", Toast.LENGTH_SHORT).show() }))
        c.addView(switchRow("Usta na oczach (DK2)", r.mouthDk2) { r.mouthDk2 = it; robotChanged(false) })

        c.addView(label("Charakter"))
        c.addView(sliderRow({ "Wyrazistość emocji: $it%" }, 0, 160, r.emoStrength) { r.emoStrength = it; robotChanged(false) })
        c.addView(switchRow("Własne zachowania (rozgląda się, ziewa…)", prefs.flag("rxBehave")) { prefs.setFlag("rxBehave", it) })
        c.addView(switchRow("Piknięcia i pomruki robota", prefs.flag("rxChirps")) { prefs.setFlag("rxChirps", it) })
        c.addView(switchRow("Zamknięcie aplikacji z listy = wyłącz wszystko", prefs.flag("quitOnSwipe", true)) { prefs.setFlag("quitOnSwipe", it) })
        c.addView(buttonRow(act("Wyłącz wszystko i zamknij") { AppQuit.quit(this, this) }))
        c.addView(note("Pełne ustawienia: Twarz → Oczy na ekranie, Robot X, Wzrok robota."))
        return c
    }

    private fun robotChanged(rebuild: Boolean = true) {
        RobotBus.applyAudio()
        RobotBus.changed()
        if (rebuild) rebuildRobotPage()
    }

    private fun label(t: String) = TextView(this).apply {
        text = t; setTextColor(Color.WHITE); textSize = 13.5f; setPadding(0, dp(10), 0, dp(4))
        WebUi.reg[this] = WebUi.Ctl("sub", { t })
    }

    /** v0.40: wszystkie ustawienia menu dla strony WWW – kategorie → karty → wiersze (te same kontrolki co w telefonie) */
    private fun webSettings(): org.json.JSONObject {
        val ids = HashMap<String, WebUi.Ctl>()
        val cats = org.json.JSONArray()
        for (ci in TILE_ORDER) {
            val list: List<View> = if (ci == 15) listOf(quickCard()) else catViews[ci].toList()
            val cards = org.json.JSONArray()
            list.forEachIndexed { k, card ->
                val rows = org.json.JSONArray()
                fun walk(v: View) {
                    if (v.visibility == View.GONE) return
                    WebUi.reg[v]?.let { c -> val id = "$ci.$k.${rows.length()}"; ids[id] = c; rows.put(c.json(id)); return }
                    (v as? android.view.ViewGroup)?.let { g -> for (i in 0 until g.childCount) walk(g.getChildAt(i)) }
                }
                walk(card)
                if (rows.length() > 0) cards.put(org.json.JSONObject().put("title", titleOf(card).ifEmpty { CATS[ci].title }).put("rows", rows))
            }
            cats.put(org.json.JSONObject().put("id", ci).put("title", CATS[ci].title).put("sub", CATS[ci].sub).put("cards", cards))
        }
        WebUi.ids = ids
        return org.json.JSONObject().put("cats", cats)
    }

    private fun buildRobotPage(page: LinearLayout) {
        val r = RobotBus.s

        // v0.36: WZROK ROBOTA – podgląd jak ze skanera + ustawienia
        run {
            val vc = card()
            vc.addView(cardTitle("WZROK ROBOTA"))
            val camOk = checkSelfPermission(android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            if (!camOk) vc.addView(buttonRow(act("Daj robotowi dostęp do aparatu") { requestPermissions(arrayOf(android.Manifest.permission.CAMERA), REQ_FACE) }, tintFirst = true))
            val sv = AspectFrame(4f / 3f).apply { background = Glass.card(this@MainActivity, 8f, 255) }
            sv.addView(ScanView(this), FrameLayout.LayoutParams(-1, -1))
            vc.addView(sv, LinearLayout.LayoutParams(-1, -2))
            vc.addView(liveText(Color.rgb(120, 190, 255)) {
                "Wzrok: ${Vision.status}" + (if (Vision.error.isNotEmpty()) " · ${Vision.error.take(80)}" else "") +
                    "\nPatrzy na: ${RobotBus.faceStatus}"
            })
            vc.addView(buttonRow(act("Co widzisz?") { val t = Vision.describe(); RobotBus.say(t, 4000); Tts.speak(this, t) {} },
                act("Pokaż na oczach") { RobotBus.showOnDk2(11, VisionCfg.dk2Sec * 1000L) }, tintFirst = true))
            vc.addView(buttonRow(act("Patrz na przedmiot") { Vision.lockOn("obj") }, act("Patrz na osobę") { Vision.lockOn("person") }, act("Puść cel") { Vision.unlock() }))
            vc.addView(switchRow("Wzrok włączony (przedni aparat telefonu)", VisionCfg.on) { VisionCfg.on = it; VisionCfg.save(); updateFaceTracker() })
            vc.addView(switchRow("Całe ciało (szkielet)", VisionCfg.body) { VisionCfg.body = it; VisionCfg.save() })
            vc.addView(switchRow("Dłonie i gesty", VisionCfg.hands) { VisionCfg.hands = it; VisionCfg.save() })
            vc.addView(switchRow("Przedmioty (80 rodzajów)", VisionCfg.objects) { VisionCfg.objects = it; VisionCfg.save() })
            vc.addView(switchRow("Reaguje na gesty (kciuk, V, dłoń…)", VisionCfg.gestures) { VisionCfg.gestures = it; VisionCfg.save() })
            vc.addView(switchRow("Cofa się, gdy ręka się zbliża", VisionCfg.recoil) { VisionCfg.recoil = it; VisionCfg.save() })
            vc.addView(sliderRow({ "Czułość cofania: $it%" }, 0, 100, VisionCfg.recoilSens) { VisionCfg.recoilSens = it; VisionCfg.save() })
            vc.addView(switchRow("Sam mówi, gdy zobaczy nowy przedmiot", VisionCfg.comment) { VisionCfg.comment = it; VisionCfg.save() })
            vc.addView(sliderRow({ "Oczy wyżej niż aparat: $it cm" }, 0, 80, VisionCfg.headCm) { VisionCfg.headCm = it; VisionCfg.save() })
            vc.addView(sliderRow({ "Pole widzenia aparatu: $it°" }, 50, 110, VisionCfg.fovDeg) { VisionCfg.fovDeg = it; VisionCfg.save() })
            vc.addView(sliderRow({ "Skaner na oczach po „co widzisz”: $it s" }, 5, 60, VisionCfg.dk2Sec) { VisionCfg.dk2Sec = it; VisionCfg.save() })
            vc.addView(sliderRow({ "Zgubiony cel – puść po: $it s" }, 1, 15, VisionCfg.lockSec) { VisionCfg.lockSec = it; VisionCfg.save() })
            vc.addView(note("Wszystko liczy się w telefonie, bez internetu. Aparat jest na brzuchu, a oczy wyżej – ustaw „Oczy wyżej niż aparat”, a robot przeliczy, gdzie patrzeć. Głosem: „${VoiceCmd.wakeName()}, co widzisz”, „patrz na to”, „przestań patrzeć”. Na brzuchu klawisz WZROK. Żeby oczy chodziły za ludźmi, w Twarz → Patrzenie wybierz „Kamera”."))
            page.addView(vc, lp())
        }

        // podgląd i start
        val pc = card()
        pc.addView(cardTitle("PODGLĄD I START"))
        val d = externalDisplay()
        val ratio = if (d != null && d.mode.physicalWidth > 0) d.mode.physicalHeight / d.mode.physicalWidth.toFloat() else 948f / 1080f
        val prev = AspectFrame(ratio).apply { background = Glass.card(this@MainActivity, 8f, 255) }
        prev.addView(EyesView(this, true), FrameLayout.LayoutParams(-1, -1))
        pc.addView(prev, LinearLayout.LayoutParams(-1, -2))
        pc.addView(buttonRow(act("Pokaż twarz na DK2") {
            if (prefs.mode != 0) { prefs.mode = 0; Dk2Service.refresh(this) }
            StageBus.s.source = 8; changed(); rebuildScreenPage()
            if (!Dk2Service.isRunning) startWake()
        }, tintFirst = true), lp(8))
        pc.addView(switchRow("Tryb robota na biurku", r.robotMode) { r.robotMode = it; robotChanged(false) })
        pc.addView(switchRow("Działaj przy zablokowanym telefonie", r.keepOnLock) { r.keepOnLock = it; robotChanged(false) })
        pc.addView(note("Po zadokowaniu telefonu (podłączeniu gogli) aplikacja sama budzi ekran, pokazuje oczy i brzuch robota na telefonie. Z brzucha wracasz tu, przytrzymując logo IX 2 s."))
        page.addView(pc, lp())

        // ---- STEROWNIK RUCHU (GT2560 / FT232R)
        buildMotionCard(page)
        page.addView(lightCard(), lp())   // v0.28

        val bc = card()
        bc.addView(cardTitle("BRZUCH ROBOTA"))
        bc.addView(buttonRow(act("Otwórz brzuch (pełny ekran)") { openBelly() }, tintFirst = true))
        bc.addView(label("Wygląd brzucha"))
        bc.addView(chipGrid(RobotBus.BELLY_STYLES, r.bellyStyle, 3) { i -> r.bellyStyle = i; robotChanged(); Skins.trim(r.style) })
        bc.addView(note("„Auto” dobiera brzuch do stylu twarzy. Możesz też wybrać dowolny brzuch niezależnie od twarzy."))
        bc.addView(label("Reaktor (brzuchy rysowane)"))
        bc.addView(chipGrid(RobotBus.CORE_STYLES, r.coreStyle, 4) { i -> r.coreStyle = i; robotChanged() })
        page.addView(bc, lp())

        // wygląd
        val lc = card()
        lc.addView(cardTitle("WYGLĄD"))
        lc.addView(label("Styl"))
        lc.addView(chipGrid(RobotBus.STYLES, r.style, 3) { i -> r.style = i; robotChanged() })
        if (!Face3D.supported()) lc.addView(note("Style 3D wymagają Androida 13+. Na tym telefonie pokażą Cyber iX."))
        if (Skins.isSkin(r.style)) lc.addView(note("Skórka obrazowa: twarz na DK2 i brzuch 1:1 z projektu, z ruchem na żywo (oczy, powieki, brwi, usta, rdzeń). Rozmiar i położenie suwakami poniżej; brzuch włącza „Brzuch dopasowany do stylu”."))
        if (Skins.isSkin(r.style)) lc.addView(switchRow("Brzuch dopasowany do stylu", r.bellyMatch) { r.bellyMatch = it; robotChanged(false) })
        lc.addView(label("Kolor"))
        lc.addView(chipGrid(RobotBus.COLOR_NAMES, r.color, 4) { i -> r.color = i; robotChanged() })
        lc.addView(label("Układ"))
        lc.addView(segRow(listOf("1 oko (na połówkę)", "2 oczy"), if (r.eyes == 2) 1 else 0) { i -> r.eyes = if (i == 1) 2 else 1; robotChanged(false) })
        lc.addView(note("Z telefonu obie połówki panelu pokazują ten sam obraz, więc „1 oko” daje dwoje oczu (zawsze synchronicznych). „2 oczy” z niezależnymi ruchami ma sens przy pełnym trybie (iPad, Mac, Pi, przyszły firmware)."))
        lc.addView(label("Położenie i rozmiar (pod otwory maski)"))
        lc.addView(sliderRow({ "Rozmiar oczu: $it%" }, 40, 160, r.eyeSize) { r.eyeSize = it; robotChanged(false) })
        lc.addView(sliderRow({ "Poziomo: %+d%%".format(it) }, -40, 40, r.eyeX) { r.eyeX = it; robotChanged(false) })
        lc.addView(sliderRow({ "Pionowo: %+d%%".format(it) }, -40, 40, r.eyeY) { r.eyeY = it; robotChanged(false) })
        lc.addView(sliderRow({ "Odstęp oczu (2 oczy): $it%" }, 20, 80, r.eyeGap) { r.eyeGap = it; robotChanged(false) })
        lc.addView(switchRow("Niezależne oczy (2 oczy)", r.independent) { r.independent = it; robotChanged(false) })
        lc.addView(buttonRow(act("Środek i rozmiar domyślny") { r.eyeSize = 100; r.eyeX = 0; r.eyeY = 0; r.eyeGap = 50; robotChanged() }))
        page.addView(lc, lp())

        // twarz 3D
        if (Face3D.is3D(r.style)) {
            val tc = card()
            tc.addView(cardTitle("TWARZ 3D — ${RobotBus.STYLES[r.style].uppercase()}"))
            if (Face3D.error.isNotEmpty()) tc.addView(note("⚠️ Błąd silnika 3D: ${Face3D.error.take(200)}"))
            tc.addView(sliderRow({ "Głębia okna 3D (śledzenie głowy): $it%" }, 0, 100, r.f3Depth) { r.f3Depth = it; robotChanged(false) })
            tc.addView(sliderRow({ "Paralaksa z IMU: $it%" }, 0, 100, r.f3Parallax) { r.f3Parallax = it; robotChanged(false) })
            tc.addView(sliderRow({ "Połysk i odbicia: $it%" }, 0, 100, r.f3Gloss) { r.f3Gloss = it; robotChanged(false) })
            if (r.style == Face3D.FIRST + 3) tc.addView(sliderRow({ "Realizm: $it%" }, 0, 100, r.f3Realism) { r.f3Realism = it; robotChanged(false) })
            if (r.style == Face3D.FIRST + 1 || r.style == Face3D.FIRST + 3) {
                tc.addView(label("Kolor tęczówki"))
                tc.addView(chipGrid(Face3D.IRIS, r.f3Iris, 3) { i -> r.f3Iris = i; robotChanged(false) })
            }
            tc.addView(switchRow("Światło otoczenia (czujnik telefonu)", r.f3Ambient) { r.f3Ambient = it; robotChanged(false); Face3D.updateLight() })
            tc.addView(switchRow("Brzuch dopasowany do stylu", r.bellyMatch) { r.bellyMatch = it; robotChanged(false) })
            tc.addView(buttonRow(act("▶ Pokaż start stylu") { Face3D.intro(); Face3D.startSound(r.style) }, tintFirst = true), lp(6))
            tc.addView(note("Okno 3D działa, gdy patrzenie jest ustawione na „Twarz” i brzuch jest otwarty — oczy wyglądają, jakby siedziały w głębi ekranu. Usta i brwi 3D pojawiają się same przy mowie i emocjach (usta na stałe: „Usta na DK2”)."))
            page.addView(tc, lp())
        }

        // emocje i stany
        val ec = card()
        ec.addView(cardTitle("TWARZ NA EKRANIE – EMOCJA I STAN"))
        if (RobotCtl.connected()) ec.addView(note("Robot połączony: emocje włączasz wyżej (STEROWNIK RUCHU → Emocje) – twarz zmienia się razem z ruchem."))
        else { ec.addView(label("Emocja (tylko twarz)")); ec.addView(chipGrid(RobotBus.EMOTIONS, r.emotion, 3) { i -> r.emotion = i; robotChanged() }) }
        ec.addView(sliderRow({ "Wyrazistość emocji: $it%" }, 0, 160, r.emoStrength) { r.emoStrength = it; robotChanged(false) })
        ec.addView(label("Stan"))
        ec.addView(chipGrid(RobotBus.STATES, r.state, 4) { i -> r.state = i; robotChanged() })
        ec.addView(note("„Czuwa” = stan automatyczny: sen w nocy, gorąco, zmęczenie przy słabej baterii, reakcje na ruch."))
        page.addView(ec, lp())

        // patrzenie
        val gc = card()
        gc.addView(cardTitle("OCZY NA EKRANIE – PATRZENIE"))
        gc.addView(note("Śledzenie, IMU i Myśliwiec działają tak samo we WSZYSTKICH rodzajach oczu. Osobno dla każdego rodzaju jest tylko wygląd. Szybki dostęp: Menu → Najważniejsze."))
        gc.addView(label("Oczy przy ruchu i przechyle (IMU)"))
        val jetBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun jetVis() { jetBox.visibility = if (r.imuMode == 3) View.VISIBLE else View.GONE }
        gc.addView(segRow(listOf("Wyłączone", "Żywe", "Kulki", "Myśliwiec"), r.imuMode.coerceIn(0, 3)) { i -> r.imuMode = i; robotChanged(false); jetVis() })
        gc.addView(note("Myśliwiec: cały obraz oczu stoi w świecie jak wyświetlacz w odrzutowcu – obracasz głowę, oczy zostają na miejscu, trzymają horyzont, przechylają się w zakręcie i dobijają. Żywe: oczy uciekają przeciwnie i trzymają spojrzenie. Kulki: źrenice zsuwają się w dół jak kulki."))
        // v0.36: pełne ustawienia Myśliwca
        jetBox.addView(label("MYŚLIWIEC – ustawienia"))
        jetBox.addView(sliderRow({ "Obrót w poziomie: $it%" }, 0, 250, r.jetYaw) { r.jetYaw = it; robotChanged(false) })
        jetBox.addView(sliderRow({ "Kiwanie w pionie: $it%" }, 0, 250, r.jetPitch) { r.jetPitch = it; robotChanged(false) })
        jetBox.addView(sliderRow({ "Trzymanie horyzontu: $it%" }, 0, 150, r.jetLevel) { r.jetLevel = it; robotChanged(false) })
        jetBox.addView(sliderRow({ "Przechył w zakręcie: $it%" }, 0, 200, r.jetBank) { r.jetBank = it; robotChanged(false) })
        jetBox.addView(sliderRow({ "Bezwładność: $it%" }, 0, 100, r.jetInert) { r.jetInert = it; robotChanged(false) })
        jetBox.addView(sliderRow({ "Dobicie (przelot i powrót): $it%" }, 0, 100, r.jetSpring) { r.jetSpring = it; robotChanged(false) })
        jetBox.addView(sliderRow({ if (it == 0) "Powrót do środka: wył. (trzyma pozycję)" else "Powrót do środka: $it%" }, 0, 100, r.jetReturn) { r.jetReturn = it; robotChanged(false) })
        jetBox.addView(sliderRow({ "Przewidywanie ruchu: $it ms" }, 0, 150, r.jetLead) { r.jetLead = it; robotChanged(false) })
        jetBox.addView(sliderRow({ "Martwa strefa: ${"%.1f".format(it / 10f)}°" }, 0, 50, r.jetDead) { r.jetDead = it; robotChanged(false) })
        jetBox.addView(sliderRow({ "Przeciążenie (spłaszczanie w ruchu): $it%" }, 0, 100, r.jetG) { r.jetG = it; robotChanged(false) })
        jetBox.addView(sliderRow({ "Zbliżenie przy pochyleniu: $it%" }, 0, 100, r.jetZoom) { r.jetZoom = it; robotChanged(false) })
        jetBox.addView(sliderRow({ "Smuga za oczami: $it%" }, 0, 100, r.jetTrail) { r.jetTrail = it; robotChanged(false) })
        jetBox.addView(switchRow("Do tego żywe źrenice", r.jetPupils) { r.jetPupils = it; robotChanged(false) })
        jetBox.addView(switchRow("Odwróć kierunek w pionie", r.jetInvY) { r.jetInvY = it; robotChanged(false) })
        jetBox.addView(buttonRow(act("Ostro") { r.jetInert = 10; r.jetSpring = 25; r.jetLead = 60; r.jetReturn = 15; r.jetBank = 40; robotChanged(false); rebuildRobotPage() },
            act("Płynnie") { r.jetInert = 45; r.jetSpring = 45; r.jetLead = 40; r.jetReturn = 25; r.jetBank = 70; robotChanged(false); rebuildRobotPage() },
            act("Szalenie") { r.jetInert = 60; r.jetSpring = 85; r.jetLead = 30; r.jetReturn = 35; r.jetBank = 160; r.jetG = 90; r.jetTrail = 90; robotChanged(false); rebuildRobotPage() }))
        jetVis()
        gc.addView(jetBox)
        gc.addView(label("Żywe / Kulki"))
        gc.addView(sliderRow({ "Siła: $it%" }, 0, 200, r.imuGain) { r.imuGain = it; robotChanged(false) })
        gc.addView(sliderRow({ "Sprężystość (dobicie, odbicie): $it%" }, 0, 100, r.imuSpring) { r.imuSpring = it; robotChanged(false) })
        gc.addView(sliderRow({ "Bezwładność: $it%" }, 0, 100, r.imuInert) { r.imuInert = it; robotChanged(false) })
        gc.addView(switchRow("Odwróć kierunek w poziomie", r.imuInv) { r.imuInv = it; robotChanged(false) })
        gc.addView(switchRow("Mikroruchy źrenic", r.microSacc) { r.microSacc = it; robotChanged(false) })
        gc.addView(switchRow("Powieka podąża za spojrzeniem", r.lidFollow) { r.lidFollow = it; robotChanged(false) })
        gc.addView(sliderRow({ "Częstość mrugania: $it%" }, 20, 300, r.blinkRate) { r.blinkRate = it; robotChanged(false) })
        gc.addView(sliderRow({ "Rozglądanie się oczami: $it%" }, 20, 300, r.sacRate) { r.sacRate = it; robotChanged(false) })
        gc.addView(buttonRow(act("Wyśrodkuj (obecna pozycja = prosto)") { Imu.center(); Toast.makeText(this, "Wyśrodkowano", Toast.LENGTH_SHORT).show() }))
        gc.addView(sliderRow({ "Siła śledzenia twarzy (kamera): $it%" }, 50, 500, r.faceGain) { r.faceGain = it; robotChanged(false) })
        gc.addView(label("Źrenice patrzą na"))
        gc.addView(segRow(listOf("Rozglądanie", "IMU", "Kamera"), r.gaze) { i ->
            r.gaze = i; robotChanged(false)
            if (i == 2 && checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(android.Manifest.permission.CAMERA), REQ_FACE)
            updateFaceTracker()
        })
        faceInfo = TextView(this).apply { setTextColor(Color.rgb(120, 190, 255)); textSize = 13f; setPadding(0, dp(8), 0, 0) }
        gc.addView(faceInfo)
        gc.addView(switchRow("Odwróć kierunek twarzy", r.faceMirror) { r.faceMirror = it; robotChanged(false) }, lp(6))
        gc.addView(switchRow("Automatyczne mruganie", r.autoBlink) { r.autoBlink = it; robotChanged(false) })
        gc.addView(note("Twarz: przedni aparat telefonu w stacji, bez internetu. Działa, gdy aplikacja jest na ekranie telefonu."))
        page.addView(gc, lp())

        // usta
        val mc = card()
        mc.addView(cardTitle("USTA LED"))
        mc.addView(chipGrid(Mouth.STYLES, r.mouthStyle, 4) { i -> r.mouthStyle = i; robotChanged() })
        mc.addView(switchRow("Usta na brzuchu (góra telefonu)", r.mouthBelly) { r.mouthBelly = it; robotChanged(false) }, lp(6))
        mc.addView(switchRow("Usta na DK2 pod oczami (wyłączone = nigdy, we wszystkich twarzach)", r.mouthDk2) { r.mouthDk2 = it; robotChanged(false) })
        mc.addView(buttonRow(act("Test mowy") { RobotBus.say("Cześć! Jestem X, twój robot na biurku. Miło cię poznać!", 2500) }))
        mc.addView(note("Na DK2 z telefonu usta pojawią się w obu połówkach. Podczas rozmowy z AI usta poruszają się w rytm prawdziwego głosu."))
        page.addView(mc, lp())

        // dźwięki
        val dc = card()
        dc.addView(cardTitle("DŹWIĘKI"))
        dc.addView(switchRow("Dźwięki robota (sci-fi)", r.sound) { r.sound = it; robotChanged(false) })
        dc.addView(sliderRow({ "Głośność: $it%" }, 0, 100, r.volume) { r.volume = it; robotChanged(false) })
        dc.addView(buttonRow(act("Start") { SoundFx.play(SoundFx.STARTUP) }, act("Boing") { SoundFx.play(SoundFx.BOING) }, act("Chichot") { SoundFx.play(SoundFx.GIGGLE) }))
        page.addView(dc, lp())

        // pogoda i odjazdy
        val ic = card()
        ic.addView(cardTitle("POGODA I ODJAZDY"))
        ic.addView(switchRow("Lokalizacja telefonu (inaczej stałe miejsce)", r.weatherGps) { on ->
            r.weatherGps = on; robotChanged(false)
            if (on && checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.ACCESS_FINE_LOCATION), REQ_LOC)
            else Sky.refresh(this, true)
        })
        // v0.34: napis odświeża się sam (wcześniej zostawał „ładowanie…”, także przy błędzie)
        ic.addView(liveText(Color.rgb(120, 190, 255)) {
            "Pogoda: ${Sky.place} " + when {
                Sky.status.startsWith("błąd") -> "– ${Sky.status}"
                Sky.temp.isNaN() -> "(ładowanie…)"
                else -> "%.0f°C, ${Sky.describe()}".format(Sky.temp)
            } + (if (Sky.locInfo.isNotEmpty() && Sky.locInfo != "telefon" && Sky.locInfo != "stałe miejsce") "\n⚠ ${Sky.locInfo}" else "")
        })
        if (!r.weatherGps) ic.addView(note("Stałe miejsce pogody: ${Sky.homePlace}. Włącz lokalizację telefonu albo wybierz inne miejsce."))
        ic.addView(buttonRow(act("Pogoda na DK2") { RobotBus.showOnDk2(10, 20_000) }, act("Odśwież") { Sky.refresh(this, true) }, act("Miejsce…") { weatherPlaceDialog() }))
        ic.addView(label("Przystanek: ${Transit.stop.name}"))
        ic.addView(liveText(Color.argb(190, 255, 255, 255)) {
            val now = System.currentTimeMillis()
            when {
                Transit.status.startsWith("błąd") -> "⚠ Odjazdy: ${Transit.lastError}"
                Transit.status == "ok" -> Transit.deps.firstOrNull { it.time > now - 30_000 }?.let { d ->
                    "Następny: ${d.line} → ${d.direction}, za ${((d.time - now) / 60_000).coerceAtLeast(0)} min · źródło: ${Transit.source}" } ?: "Brak odjazdów w ciągu 2 h · źródło: ${Transit.source}"
                else -> { Transit.refresh(); "Odjazdy: ładowanie…" }
            }
        })
        ic.addView(chipGrid(Transit.favorites().map { it.name }, Transit.favorites().indexOfFirst { it.id == Transit.stop.id }, 2) { i ->
            Transit.selectStop(Transit.favorites()[i]); rebuildRobotPage()
        })
        ic.addView(buttonRow(act("Szukaj…") { stopSearchDialog() }, act("W pobliżu") {
            if (checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.ACCESS_FINE_LOCATION), REQ_LOC_STOPS)
            else stopsNearby()
        }, act("Odjazdy na DK2") { RobotBus.showOnDk2(9, 30_000) }, tintFirst = true))
        ic.addView(label("Styl tablicy"))
        ic.addView(segRow(Transit.STYLES, Transit.boardStyle) { i -> Transit.setStyle(i) })
        ic.addView(note("Odjazdy: Deutsche Bahn, a gdy nie odpowiada – Transitous (otwarte dane). Pociągi, S-Bahn, U-Bahn, autobusy, tramwaje i promy w całych Niemczech. Pogoda: Open-Meteo. Głosem: „Robot, najbliższe odjazdy”, w trybie AI też „odjazdy z przystanku Jungfernstieg”."))
        page.addView(ic, lp())

        // reakcje i sen
        val sc = card()
        sc.addView(cardTitle("REAKCJE I SEN"))
        sc.addView(switchRow("Reakcje na stuknięcie i potrząśnięcie", r.reactions) { r.reactions = it; robotChanged(false) })
        sc.addView(sliderRow({ "Czułość dotyku: $it%" }, 0, 100, r.tapSens) { r.tapSens = it; robotChanged(false) })
        sc.addView(switchRow("Odbijanie oczu po mocnym uderzeniu", r.bounce) { r.bounce = it; robotChanged(false) })
        sc.addView(buttonRow(act("Test: lekko") { RobotBus.onHit(2f) }, act("Test: stuk") { RobotBus.onHit(8f) }, act("Test: mocno") { RobotBus.onHit(25f) }))
        sc.addView(switchRow("Sen w nocy", r.nightSleep) { r.nightSleep = it; robotChanged(false) }, lp(6))
        sc.addView(sliderRow({ "Zasypia o: $it:00" }, 0, 23, r.nightFrom) { r.nightFrom = it; robotChanged(false) })
        sc.addView(sliderRow({ "Budzi się o: $it:00" }, 0, 23, r.nightTo) { r.nightTo = it; robotChanged(false) })
        sc.addView(sliderRow({ "Jasność w nocy: $it%" }, 5, 100, r.nightDim) { r.nightDim = it; robotChanged(false) })
        sc.addView(sliderRow({ "Ostrzeżenie o temperaturze: $it °C" }, 30, 70, r.tempWarn) { r.tempWarn = it; robotChanged(false) })
        sc.addView(note("Siła uderzenia w płytkę: lekki dotyk = „Miło”, stuknięcie = „Hej!”, mocne uderzenie = „Ała! To boli!” + odbijanie oczu i zawroty. Stuknięcie budzi śpiącego robota. Gdy włączone „Stuknięcie = rozmowa”, lekkie stuknięcie uruchamia AI (mocne nadal boli 😉)."))
        page.addView(sc, lp())

        page.addView(playerCard(), lp())
        page.addView(tracksCard(), lp())
        page.addView(radioCard(), lp())
        page.addView(sleepCard(), lp())
        page.addView(faceIdCard(), lp())
        page.addView(photoCard(), lp())

        val mc2 = card()
        mc2.addView(cardTitle("MINI-ROBOT X"))
        mc2.addView(buttonRow(act("Wywołaj Mini-X") { MiniBus.summon() }, act("Odeślij") { MiniBus.dismiss() }, tintFirst = true), lp(6))
        mc2.addView(switchRow("Przynosi powiadomienia", r.miniNotify) { r.miniNotify = it; robotChanged(false) })
        mc2.addView(sliderRow({ "Czas wizyty: $it s" }, 10, 120, r.miniSec) { r.miniSec = it; robotChanged(false) })
        mc2.addView(note("Mini-X zastępuje twarz na DK2: chodzi, macha, przy przechyle gogli zsuwa się i przewraca (potem wstaje i się otrzepuje), stuknięcie = skok, potrząśnięcie = lot. Z powiadomieniem przynosi ikonkę aplikacji. Na koniec przebiega na brzuch. Wywołanie: ten przycisk, dotyk prawego ekranu LCD na brzuchu albo „${VoiceCmd.wakeName()}, pokaż Mini-X”."))
        page.addView(mc2, lp())
        page.addView(voiceCard(), lp())   // v0.27
        page.addView(robotVoiceCard(), lp())   // v0.29
        page.addView(aiCard(), lp())
        page.addView(memoryCard(), lp())  // v0.28
        page.addView(peopleCard(), lp())  // v0.28
        page.addView(notifCard(), lp())
    }

    // ---------------------------------------------------------------- muzyka i radio

    private fun musicText(): String {
        if (!Music.active()) return "Nic nie gra" + (if (Music.sleepAt > 0) " · wyłącznik za ${SleepBus.timerLeftMin()} min" else "")
        val p = Music.position() / 1000; val d = Music.duration() / 1000
        return "♪ ${Music.title()}" + (if (Music.artist().isNotBlank()) " — ${Music.artist()}" else "") +
            "\n${Music.status}" + (if (d > 0) " · %d:%02d / %d:%02d".format(p / 60, p % 60, d / 60, d % 60) else "") +
            (if (Music.sleepAt > 0) " · zasypiam za ${SleepBus.timerLeftMin()} min" else "")
    }

    private fun playerCard(): LinearLayout {
        val c = card()
        c.addView(cardTitle("ODTWARZACZ"))
        musicInfo = TextView(this).apply { setTextColor(Color.rgb(120, 190, 255)); textSize = 14f; text = musicText() }
        c.addView(musicInfo)
        c.addView(buttonRow(act("⏮") { Music.prev() }, act("⏯") { Music.toggle() }, act("⏭") { Music.next() }, act("⏹") { Music.stop() }), lp(6))
        c.addView(buttonRow(act("−15 s") { Music.skip(-15) }, act("+15 s") { Music.skip(15) }, act("Odtwarzacz") { openPlayer() }))
        c.addView(sliderRow({ "Głośność: $it%" }, 0, 100, (Music.volume() * 100).toInt()) { Music.setVolume(it / 100f) })
        val r = RobotBus.s
        c.addView(switchRow("Magnetofon zamiast twarzy przy muzyce (DK2)", r.tapeFace) { r.tapeFace = it; robotChanged(false) })
        c.addView(switchRow("Deck muzyczny na brzuchu przy muzyce", r.tapeBelly) { r.tapeBelly = it; robotChanged(false) })
        c.addView(switchRow("Losowo", Music.shuffle) { Music.shuffle = it; Music.saveFav() })
        c.addView(switchRow("Wibracje Taptic (przyciski, gałki, pierścienie)", Haptic.enabled) { Haptic.enabled = it; Haptic.save(this); if (it) Haptic.click() })
        c.addView(switchRow("Powtarzaj listę", Music.repeat) { Music.repeat = it; Music.saveFav() })
        c.addView(note("Na decku na brzuchu działają klawisze PLAY/STOP/FF/◀◀/REW/PAUSE, gałki (przeciągnij w górę/dół: głośność, soprany, basy), suwaki (głośność, bas, korektor), skala radia (wybór stacji / przewijanie), dotknięcie kasety = pauza. FLEE chowa deck, TAPE przełącza pliki/radio, ekran IX otwiera te ustawienia."))
        return c
    }

    private fun hasAudioPerm() = checkSelfPermission(if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO else android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun tracksCard(): LinearLayout {
        val c = card()
        c.addView(cardTitle("UTWORY NA TELEFONIE"))
        if (!hasAudioPerm()) {
            c.addView(buttonRow(act("Zezwól na dostęp do muzyki") {
                requestPermissions(arrayOf(if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO else android.Manifest.permission.READ_EXTERNAL_STORAGE), REQ_AUDIO)
            }, tintFirst = true))
            return c
        }
        if (Music.tracks.isEmpty()) Music.scan(this)
        c.addView(note("Znaleziono ${Music.tracks.size} utworów · zaznaczone: ${selTracks.size}"))
        val et = EditText(this).apply { hint = "Szukaj tytułu / wykonawcy"; setText(trackFilter); setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); setSingleLine() }
        c.addView(et)
        c.addView(buttonRow(act("Filtruj") { trackFilter = et.text.toString(); rebuildRobotPage(); showCat(10, false) }, act("Skanuj ponownie") { Music.scan(this); rebuildRobotPage(); showCat(10, false) }))
        c.addView(buttonRow(act("▶ Zaznaczone") { if (selTracks.isNotEmpty()) Music.playList(selTracks.sorted()) else Toast.makeText(this, "Nic nie zaznaczono", Toast.LENGTH_SHORT).show() },
            act("▶ Wszystkie") { Music.playAll() }, act("Wyczyść") { selTracks.clear(); rebuildRobotPage(); showCat(10, false) }, tintFirst = true))
        val q = trackFilter.lowercase()
        val list = Music.tracks.indices.filter { q.isBlank() || Music.tracks[it].title.lowercase().contains(q) || Music.tracks[it].artist.lowercase().contains(q) }
        for (i in list.take(120)) {
            val tr = Music.tracks[i]
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
            row.addView(android.widget.CheckBox(this).apply { isChecked = i in selTracks; setOnCheckedChangeListener { _, b -> if (b) selTracks.add(i) else selTracks.remove(i) } })
            row.addView(TextView(this).apply {
                text = tr.title + (if (tr.artist.isNotBlank()) "\n" + tr.artist else ""); setTextColor(Color.WHITE); textSize = 13.5f
                setOnClickListener { Music.playList(list, list.indexOf(i)) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(this).apply { text = "%d:%02d".format(tr.dur / 60000, tr.dur / 1000 % 60); setTextColor(Color.GRAY); textSize = 12f })
            c.addView(row)
        }
        if (list.size > 120) c.addView(note("…i ${list.size - 120} więcej — użyj wyszukiwania"))
        return c
    }

    private fun radioCard(): LinearLayout {
        val c = card()
        c.addView(cardTitle("RADIO INTERNETOWE"))
        c.addView(label("Ulubione (dotknij = graj, przytrzymaj = usuń)"))
        for (st in Music.favorites.toList()) {
            c.addView(Glass.textButton(this, (if (Music.station?.name == st.name && Music.mode == Music.RADIO) "♪ " else "") + st.name + (if (st.country.isNotBlank()) " · ${st.country}" else ""), null) { Music.playRadio(st) }.apply {
                textSize = 13.5f; setOnLongClickListener { Music.favorites.remove(st); Music.saveFav(); rebuildRobotPage(); showCat(10, false); true }
            }, lp(4))
        }
        c.addView(label("Szukaj stacji (katalog radio-browser.info)"))
        val et = EditText(this).apply { hint = "nazwa, np. Jazz, RMF, Antenne"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); setSingleLine() }
        c.addView(et)
        fun search(country: String) {
            val q = et.text.toString()
            Thread { val r = Music.search(q, country); runOnUiThread { radioResults = r; rebuildRobotPage(); showCat(10, false) } }.start()
        }
        c.addView(buttonRow(act("Szukaj") { search("") }, act("Polska") { search("PL") }, act("Niemcy") { search("DE") }, tintFirst = true))
        for (st in radioResults.take(30)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(Glass.textButton(this, "▶ ${st.name.take(40)} · ${st.country}", null) { Music.playRadio(st) }.apply { textSize = 12.5f }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(0, dp(3), dp(4), dp(3)) })
            row.addView(Glass.textButton(this, "＋", accent) { if (Music.favorites.none { it.url == st.url }) { Music.favorites.add(st); Music.saveFav(); rebuildRobotPage(); showCat(10, false) } }.apply { textSize = 14f })
            c.addView(row)
        }
        return c
    }

    private fun sleepCard(): LinearLayout {
        val c = card()
        c.addView(cardTitle("SEN I BUDZIK"))
        c.addView(label("Wyłącznik czasowy (muzyka cichnie, robot zasypia)" + (if (Music.sleepAt > 0) " — zostało ${SleepBus.timerLeftMin()} min" else "")))
        val opts = listOf(0, 15, 30, 45, 60, 90)
        c.addView(chipGrid(opts.map { if (it == 0) "Wył." else "$it min" }, -1, 6) { i -> SleepBus.setTimer(opts[i]); Toast.makeText(this, if (opts[i] == 0) "Wyłączono" else "Zasnę za ${opts[i]} min", Toast.LENGTH_SHORT).show(); rebuildRobotPage(); showCat(11, false) })
        c.addView(switchRow("Zegar z budzikiem w trybie snu (oczy i brzuch)", SleepBus.clockOn) { SleepBus.clockOn = it; SleepBus.save() })
        c.addView(switchRow("Budzik włączony", SleepBus.alarmOn) { SleepBus.alarmOn = it; SleepBus.save(); rebuildRobotPage(); showCat(11, false) })
        c.addView(buttonRow(act("Godzina budzika: %02d:%02d".format(SleepBus.alarmH, SleepBus.alarmM)) {
            android.app.TimePickerDialog(this, android.R.style.Theme_Material_Dialog_Alert, { _, h, m -> SleepBus.alarmH = h; SleepBus.alarmM = m; SleepBus.alarmOn = true; SleepBus.save(); rebuildRobotPage(); showCat(11, false) },
                SleepBus.alarmH, SleepBus.alarmM, true).show()
        }, tintFirst = true))
        c.addView(switchRow("Budź radiem (pierwsza ulubiona stacja)", SleepBus.alarmRadio) { SleepBus.alarmRadio = it; SleepBus.save() })
        c.addView(buttonRow(act("Uśpij teraz") { SleepBus.fallAsleep() }, act("Obudź") { SleepBus.wake() }))
        c.addView(note("Gdy robot śpi, na oczach DK2 i na brzuchu pojawia się graficzny budzik. Dotknięcie brzucha budzi robota albo wyłącza dzwoniący budzik."))
        return c
    }

    private fun faceIdCard(): LinearLayout {
        val c = card()
        c.addView(cardTitle("FACE ID I BLOKADA"))
        c.addView(note(if (FaceId.enrolled()) "Twarz właściciela zapamiętana (${FaceId.count()} próbek)." else "Robot nie zna jeszcze twarzy właściciela."))
        c.addView(buttonRow(act(if (FaceId.enrolled()) "Naucz ponownie" else "Naucz moją twarz") {
            if (checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(android.Manifest.permission.CAMERA), REQ_FACE); return@act }
            if (faceTracker == null) faceTracker = FaceTracker(this).also { it.start() }
            FaceId.startLearning()
            Toast.makeText(this, "Patrz w przedni aparat i lekko obracaj głowę…", Toast.LENGTH_LONG).show()
        }, act("Zapomnij") { FaceId.forget(); rebuildRobotPage(); showCat(12, false) }, tintFirst = true))
        c.addView(sliderRow({ "Tolerancja rozpoznawania: $it%" }, 100, 250, FaceId.strict) { FaceId.strict = it; FaceId.saveStrict() })
        c.addView(sliderRow({ if (it == 0) "Automatyczna blokada: wył." else "Automatyczna blokada po $it min bez dotyku" }, 0, 60, LockBus.autoMin) { LockBus.autoMin = it })
        c.addView(buttonRow(act("Zablokuj teraz") { LockBus.lock() }, act("Odblokuj") { LockBus.unlock() }, act("Kim jestem? (skan)") {
            if (faceTracker == null && checkSelfPermission(android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) faceTracker = FaceTracker(this).also { it.start() }
            LockBus.scan()
        }))
        c.addView(note("Blokada: ten przycisk, automatycznie po czasie albo „${VoiceCmd.wakeName()}, zablokuj się”. Odblokowanie: dotknij brzucha i spójrz w aparat — skan od dołu do góry, wynik WŁAŚCICIEL albo OBCY · NIEZNANY. Awaryjnie: przytrzymaj brzuch 3 s albo „Odblokuj” tutaj.\nUwaga: to rozpoznawanie offline jest wygodą, nie zabezpieczeniem — zdjęcie twarzy może je oszukać."))
        return c
    }

    private fun photoCard(): LinearLayout {
        val c = card()
        c.addView(cardTitle("ZDJĘCIA"))
        c.addView(buttonRow(act("📷 Zrób zdjęcie (przód)") { Photo.take(this, true) }, act("Tył") { Photo.take(this, false) }, tintFirst = true))
        c.addView(note("Odliczanie 3-2-1 na oczach i brzuchu, błysk, zapis w Obrazy/iX AI Software. Głosem: „${VoiceCmd.wakeName()}, zrób zdjęcie”."))
        return c
    }

    // ---------------------------------------------------------------- AI

    // ---------------------------------------------------------------- v0.27/0.28: GŁOS – tryb Robot / AI, słuchanie bez „X”, język
    private fun voiceText(): String {
        val pr = VoskEar.progress
        val ago = if (VoiceCmd.lastHeardAt > 0) " (${(System.currentTimeMillis() - VoiceCmd.lastHeardAt) / 1000} s temu)" else ""
        return "Ucho: ${VoskEar.status}" + (if (pr >= 0) " $pr%" else "") +
            "\nSłuchanie: ${VoiceCmd.listenState()}" +
            "\nMikrofon: " + "▮".repeat((VoskEar.level * 12).toInt().coerceIn(0, 12)).padEnd(12, '·') +
            (VoiceCmd.speakerName()?.let { "\nMówi: $it" } ?: "") +
            (if (VoiceCmd.lastHeard.isNotEmpty()) "\nUsłyszane: „${VoiceCmd.lastHeard}”$ago → ${VoiceCmd.lastDone.ifEmpty { "—" }}" else "") +
            (if (VoiceCmd.lastRaw.isNotEmpty()) "\nSłyszę: „${VoiceCmd.lastRaw}” (${(System.currentTimeMillis() - VoiceCmd.lastRawAt) / 1000} s temu)\n  → ${VoiceCmd.lastWhy}" else "\nSłyszę: — (nic jeszcze nie rozpoznano)")
    }

    private fun voiceCard(): LinearLayout {
        val c = card()
        c.addView(cardTitle("GŁOS — TRYB ROBOT / AI"))
        voiceInfo = TextView(this).apply { setTextColor(Color.rgb(120, 190, 255)); textSize = 13f; typeface = android.graphics.Typeface.MONOSPACE; text = voiceText() }
        c.addView(voiceInfo)
        val mic = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!mic) c.addView(buttonRow(act("Zezwól na mikrofon") { requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQ_MIC) }, tintFirst = true), lp(6))
        c.addView(label("Tryb"))
        c.addView(segRow(listOf("🤖 Robot (bez AI)", "💬 AI"), prefs.voiceMode.coerceIn(0, 1)) { i ->
            prefs.voiceMode = i; if (i == VoiceCmd.MODE_ROBOT) Ai.stop(); VoskEar.apply(this); rebuildRobotPage() })
        c.addView(note(if (prefs.voiceMode == VoiceCmd.MODE_ROBOT)
            "Robot bez AI i bez internetu: komendy, pamięć, przypomnienia, proste pytania (godzina, data, pogoda, kawał…). Odpowiada głosem, piknięciami, światłem i oczami."
            else "AI: rozmowa z asystentem. Szybkie komendy wykonują się od razu, zanim AI odpowie."))
        c.addView(label("Język"))
        c.addView(segRow(listOf("Polski", "Deutsch"), if (prefs.voiceLang == "de") 1 else 0) { i ->
            prefs.voiceLang = if (i == 1) "de" else "pl"; VoskEar.apply(this); rebuildRobotPage() })
        c.addView(switchRow("Komendy głosowe offline", prefs.voiceOn) { v -> prefs.voiceOn = v; VoskEar.apply(this) })

        c.addView(label("Słowo budzące"))
        c.addView(note("Zacznij zdanie od słowa budzącego, np. „${VoiceCmd.wakeName()}, która godzina?”, „${VoiceCmd.wakeName()}, spójrz w lewo”. Potem robot słucha dalej bez niego (patrz niżej). Przy „Robot” działa też „X”."))   // v0.31
        c.addView(segRow(listOf("„X”", "„Hej X”", "„Robot”"), prefs.voiceWake.coerceIn(0, 2)) { i -> prefs.voiceWake = i; VoskEar.apply(this); rebuildRobotPage() })
        c.addView(sliderRow({ "Czułość „${VoiceCmd.wakeName()}”: $it%" + if (it > 80) " (łatwo, możliwe pomyłki)" else if (it < 30) " (tylko wyraźnie)" else "" }, 0, 100, prefs.voiceSens) { prefs.voiceSens = it })

        c.addView(label("Słuchanie bez „${VoiceCmd.wakeName()}” (można łączyć)"))
        c.addView(switchRow("1 · Rozmowa po „${VoiceCmd.wakeName()}” – słucha, dopóki mówisz", prefs.listenConv) { prefs.listenConv = it; rebuildRobotPage() })
        if (prefs.listenConv) c.addView(sliderRow({ "   Kończy po $it s ciszy (albo „dziękuję” / „koniec”)" }, 10, 120, prefs.convSilenceSec) { prefs.convSilenceSec = it })
        else c.addView(sliderRow({ if (it == 0) "   Każda komenda z „${VoiceCmd.wakeName()}”" else "   Po komendzie kolejne bez „${VoiceCmd.wakeName()}” przez $it s" }, 0, 20, prefs.voiceFollowSec) { prefs.voiceFollowSec = it })
        c.addView(switchRow("2 · Gdy patrzysz na robota (kamera)", prefs.listenLook) { v ->
            prefs.listenLook = v
            if (v && checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(android.Manifest.permission.CAMERA), REQ_CAMERA)
            updateFaceTracker(); rebuildRobotPage() })
        if (prefs.listenLook) c.addView(sliderRow({ "   Słucha jeszcze $it s po odwróceniu wzroku" }, 1, 20, prefs.lookGraceSec) { prefs.lookGraceSec = it })
        c.addView(switchRow("3 · Zawsze słucha (bez „${VoiceCmd.wakeName()}”)", prefs.listenAlways) { prefs.listenAlways = it; rebuildRobotPage() })
        if (prefs.listenAlways) c.addView(switchRow("   „stop”, „tak”, „nie” tylko z „${VoiceCmd.wakeName()}” (telewizor nie steruje)", prefs.alwaysSafe) { prefs.alwaysSafe = it })

        c.addView(label("Odpowiedzi"))
        c.addView(segRow(listOf("Piknięcia", "Piknięcie + mowa", "Tylko mowa"), prefs.voiceReply.coerceIn(0, 2)) { i -> prefs.voiceReply = i })   // v0.29
        c.addView(switchRow("Pokazuj na brzuchu, co słyszę", prefs.showHeard) { prefs.showHeard = it })   // v0.30
        c.addView(buttonRow(act("Lista komend…") { commandsDialog() }, act("Test: „w lewo”") { VoiceCmd.onAiText(if (prefs.voiceLang == "de") "schau nach links" else "spójrz w lewo") },
            act("Restart ucha") { VoskEar.stop(); VoskEar.apply(this) }), lp(6))
        c.addView(note("Modele mowy są w aplikacji – pierwsze uruchomienie rozpakowuje je (10–20 s). Ucho działa, gdy aplikacja lub brzuch są na ekranie."))
        return c
    }

    // ---------------------------------------------------------------- v0.29: GŁOS ROBOTA
    private fun robotVoiceCard(): LinearLayout {
        val c = card()
        c.addView(cardTitle("GŁOS ROBOTA"))
        c.addView(note("Jeden głos dla wszystkiego: tryb Robot (bez internetu), AI Groq, przypomnienia i powiadomienia. Xiaozhi ma własny głos z serwera – efekt robota działa też na nim."))
        c.addView(label("Gotowe głosy"))
        c.addView(chipGrid(VoiceFx.PRESETS.map { it.name }, -1, 3) { i -> VoiceFx.apply(VoiceFx.PRESETS[i]); rebuildRobotPage(); voiceTest() }, lp(4))
        c.addView(label("Wysokość i tempo"))
        c.addView(sliderRow({ "Wysokość głosu: $it%" + if (it < 70) " (niski)" else if (it > 130) " (wysoki)" else "" }, 40, 200, AiConfig.voicePitch) { AiConfig.voicePitch = it; AiConfig.save() })
        c.addView(sliderRow({ "Tempo mowy: $it%" }, 50, 160, AiConfig.voiceRate) { AiConfig.voiceRate = it; AiConfig.save() })
        c.addView(label("Efekt robota"))
        c.addView(switchRow("Głos robotyczny", AiConfig.robotVoice) { AiConfig.robotVoice = it; AiConfig.save() })
        c.addView(sliderRow({ if (it == 0) "Brzęczenie: wył." else "Brzęczenie: $it Hz" + if (it < 40) " (niskie)" else if (it > 100) " (wysokie)" else "" }, 0, 200, VoiceFx.ring) { VoiceFx.ring = it; VoiceFx.save() })
        c.addView(sliderRow({ "Siła brzęczenia: $it%" }, 0, 100, VoiceFx.mix) { VoiceFx.mix = it; VoiceFx.save() })
        c.addView(sliderRow({ "Metal (puszka): $it%" }, 0, 100, VoiceFx.metal) { VoiceFx.metal = it; VoiceFx.save() })
        c.addView(sliderRow({ "Cyfrowość (8-bit): $it%" }, 0, 100, VoiceFx.crush) { VoiceFx.crush = it; VoiceFx.save() })
        c.addView(label("Głos Androida"))
        val de = prefs.voiceLang == "de"
        Tts.init(this)
        val cur = Tts.voices(de).firstOrNull { it.name == VoiceFx.voiceName }
        c.addView(note("Wybrany: " + (cur?.let { voiceLabel(it) } ?: "automatycznie – najlepszy bez internetu")))
        c.addView(buttonRow(act("▶ Posłuchaj") { voiceTest() }, act("Wybierz głos…") { voicePicker() }, act("Dane głosu…") {
            try { startActivity(Intent("com.android.settings.TTS_SETTINGS")) } catch (_: Exception) {
                try { startActivity(Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) } catch (_: Exception) {} }
        }, tintFirst = true), lp(6))
        c.addView(note("Mowa bez internetu: Ustawienia telefonu → Zamiana tekstu na mowę → Usługi Google → Zainstaluj dane głosowe → polski (i niemiecki). Głosy z 🌐 potrzebują internetu."))
        // v0.32: charakter
        c.addView(label("Charakter"))
        c.addView(sliderRow({ "Żartobliwość: $it%" + when { it == 0 -> " (poważny)"; it < 40 -> " (czasem żartuje)"; it < 80 -> " (wesołek)"; else -> " (błazen)" } }, 0, 100, prefs.humor) { prefs.humor = it })
        c.addView(sliderRow({ if (it == 0) "Gadatliwość: wył. (odzywa się tylko zapytany)" else "Gadatliwość: $it% (sam co ok. ${Math.round(3 + (100 - it) * 0.22f)} min)" }, 0, 100, prefs.chatty) { prefs.chatty = it })
        val ser = prefs.long("seriousUntil") - System.currentTimeMillis()
        if (ser > 0) c.addView(buttonRow(act("😐 Poważny jeszcze ${ser / 60_000 + 1} min – wyłącz") { Humor.playful(); rebuildRobotPage() }, tintFirst = true), lp(6))
        c.addView(buttonRow(act("😂 Rozśmiesz mnie") { if (RobotCtl.connected()) Humor.antic() else VoiceCmd.robotTalk(Humor.joke()) },
            act("💬 Powiedz coś") { VoiceCmd.robotTalk(Humor.quip(this)) }, tintFirst = true), lp(6))
        c.addView(note("Sam odzywa się tylko, gdy ktoś jest obok (kamera / ruch w ostatnich minutach), od 8 do 22, i gdy jest podłączony robot. Wygłupy całym ciałem: czkawka, kichnięcie, chrapanie, obraza, przegrzanie, taniec, błąd 404, mucha. Głosem: „${VoiceCmd.wakeName()}, rozśmiesz mnie”, „…bądź poważny” (30 min), „…wyluzuj”."))
        return c
    }

    private fun voiceLabel(v: android.speech.tts.Voice): String {
        val q = when { v.quality >= 400 -> "★★★"; v.quality >= 300 -> "★★"; else -> "★" }
        val net = if (Tts.isOffline(v)) "offline" else "🌐 internet"
        return "${v.name.substringAfter('-').substringAfter('-').take(24)} · $q · $net"
    }

    private fun voicePicker() {
        val de = prefs.voiceLang == "de"
        val vs = Tts.voices(de)
        if (vs.isEmpty()) { Toast.makeText(this, if (Tts.isReady()) "Brak głosów dla tego języka – zainstaluj dane głosowe" else "Głos Androida jeszcze się uruchamia – spróbuj za chwilę", Toast.LENGTH_LONG).show(); return }
        val names = listOf("Automatycznie (najlepszy offline)") + vs.map { voiceLabel(it) }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Głos robota")
            .setItems(names.toTypedArray()) { _, i -> VoiceFx.voiceName = if (i == 0) "" else vs[i - 1].name; VoiceFx.save(); voiceTest(); rebuildRobotPage() }
            .setNegativeButton("Anuluj", null).show()
    }

    private fun voiceTest() {
        val de = prefs.voiceLang == "de"
        VoiceCmd.robotTalk(if (de) "Hallo! Ich bin X. So klingt meine Stimme." else "Cześć! Jestem X. Tak brzmi mój głos.")
    }

    private fun commandsDialog() {
        val de = prefs.voiceLang == "de"
        val t = if (de)
            "Immer mit „${VoiceCmd.wakeName()}” (oder im Gespräch / wenn du ihn ansiehst ohne „${VoiceCmd.wakeName()}”):\n\n" +
            "KOPF: schau nach links / rechts / oben / unten, geradeaus, ein bisschen / ganz, schau dich um, bleib so, zurück\n\n" +
            "GESTEN: ja, nein, hallo, tanz, versteck dich, komm raus, verbeuge dich, denk nach, gähne, streck dich, seufz\n\n" +
            "GEFÜHLE: freu dich, traurig, wütend, überrascht, neugierig, müde\n\n" +
            "ARME: winke, Arme hoch / runter, linker / rechter Arm, flattern\n\n" +
            "LICHT: rot, grün, blau, gelb, orange, lila, rosa, weiß, türkis, dunkelblau, Regenbogen, atme, puls, blinke, heller, dunkler, Licht aus / an, Automatik\n\n" +
            "GEDÄCHTNIS: merk dir … · notiere · setz auf die Einkaufsliste · was muss ich kaufen · gekauft · erinnere mich … · welche Erinnerungen · neue Aufgabe · Aufgaben · wer hat Geburtstag · wer bin ich · okay (Erinnerung bestätigt)\n\n" +
            "ZUSTAND: stopp, beweg dich, schlaf, wach auf, schau mich an, nicht anschauen, schneller, langsamer, ruhiger, lebhafter, kalibrieren, Selbsttest, Modus KI / Roboter, zeig was du kannst, danke (Gespräch beenden)"
        else
            "Zawsze z „${VoiceCmd.wakeName()}” (w rozmowie albo gdy patrzysz – bez „${VoiceCmd.wakeName()}”):\n\n" +
            "GŁOWA: w lewo, w prawo, w górę, w dół, prosto, trochę / mocno, rozejrzyj się, zostań tak, wróć\n\n" +
            "GESTY: tak, nie, cześć, zatańcz, schowaj się, wyjdź, ukłoń się, pomyśl, ziewnij, przeciągnij się, westchnij, otrzep się\n\n" +
            "EMOCJE: ciesz się, smutek, złość, zdziw się, ciekawość, senność\n\n" +
            "PŁETWY: pomachaj, ręce w górę, opuść ręce, lewa / prawa ręka, machaj skrzydłami\n\n" +
            "ŚWIATŁO: czerwony, zielony, niebieski, żółty, pomarańczowy, fioletowy, różowy, biały, turkusowy, granatowy, tęcza, oddychaj, pulsuj, migaj, jaśniej, ciemniej, zgaś / włącz światło, automat\n\n" +
            "PAMIĘĆ: zapamiętaj → (powiedz co) · zanotuj · dodaj do zakupów → (co) · co mam kupić · wyczyść zakupy · przypomnij → (o czym i kiedy, np. „jutro o dziewiątej prezent”) · jakie mam przypomnienia · dodaj zadanie · jakie mam zadania · kto ma urodziny · kim jestem · dobrze (potwierdzenie przypomnienia)\n\n" +
            "STAN: stop, ruszaj się, idź spać, obudź się, patrz na mnie, nie patrz, szybciej, wolniej, spokojniej, żywiej, zbazuj się, sprawdź się, tryb AI / tryb robota, pokaż co umiesz, dziękuję / koniec (koniec rozmowy)\n\n" +
            "CHARAKTER: rozśmiesz mnie, wygłupiaj się, zrób coś śmiesznego, opowiedz kawał, bądź poważny, wyluzuj / bądź zabawny\n\n" +
            "Kilka naraz: „${VoiceCmd.wakeName()}, kiwnij i zaświeć na zielono”."
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(if (de) "Sprachbefehle" else "Komendy głosowe")
            .setMessage(t).setPositiveButton("OK", null).show()
    }

    // ---------------------------------------------------------------- v0.28: PAMIĘĆ X
    private var memFilter = 0
    private var memShowAll = false
    private fun memoryCard(): LinearLayout {
        val c = card()
        c.addView(cardTitle("PAMIĘĆ X"))
        c.addView(TextView(this).apply { setTextColor(Color.rgb(140, 200, 255)); textSize = 13f; text = Pamiec.stats() + "\n" + Pamiec.birthdaysText(14) })
        Pamiec.pending?.let { r -> c.addView(buttonRow(act("✔ Przyjęte: ${r.text.take(30)}") { Pamiec.ack(); rebuildRobotPage() }, tintFirst = true), lp(6)) }
        val types = listOf<String?>(null, Pamiec.SHOP, Pamiec.TASK, Pamiec.REM, Pamiec.NOTE, Pamiec.FACT)
        c.addView(segRow(listOf("Wszystko", "Zakupy", "Zadania", "Przyp.", "Notatki", "Fakty"), memFilter) { i -> memFilter = i; memShowAll = false; rebuildRobotPage() }, lp(8))
        val type = types[memFilter]
        val list = synchronized(Pamiec) {
            Pamiec.items.filter { (type == null || it.type == type) }.sortedWith(compareBy<Pamiec.Item> { it.done }.thenByDescending { if (it.type == Pamiec.REM && it.due > 0) -it.due else it.at })
        }
        if (list.isEmpty()) c.addView(note("Pusto. Dodaj przyciskiem poniżej albo głosem: „${VoiceCmd.wakeName()}, zapamiętaj”, „${VoiceCmd.wakeName()}, dodaj do zakupów”, „${VoiceCmd.wakeName()}, przypomnij”."))
        val shown = if (memShowAll) list else list.take(12)
        for (item in shown) {
            val icon = when (item.type) { Pamiec.SHOP -> "🛒"; Pamiec.TASK -> "📋"; Pamiec.REM -> "⏰"; Pamiec.NOTE -> "📝"; else -> "🧠" }
            val sub = listOfNotNull(Pamiec.fmtDue(item.due).takeIf { s -> s.isNotEmpty() }, item.about.takeIf { s -> s.isNotEmpty() }?.let { a -> "o: $a" },
                item.owner.takeIf { s -> s.isNotEmpty() }?.let { o -> "od: $o" }, item.repeat.takeIf { s -> s.isNotEmpty() }).joinToString(" · ")
            c.addView(Glass.textButton(this, (if (item.done) "✔ " else "") + "$icon  ${item.text}" + (if (sub.isNotEmpty()) "\n      $sub" else ""), null) { itemDialog(item) }.apply {
                textSize = 13.5f; gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(9), dp(12), dp(9))
                if (item.done) alpha = 0.55f
            }, lp(4))
        }
        if (!memShowAll && list.size > 12) c.addView(buttonRow(act("Pokaż wszystkie (${list.size})") { memShowAll = true; rebuildRobotPage() }), lp(4))
        c.addView(buttonRow(act("+ Dodaj") { itemDialog(null) }, act("Usuń zrobione") {
            synchronized(Pamiec) { Pamiec.items.removeAll { it.done } }; Pamiec.save(); rebuildRobotPage() }), lp(8))
        c.addView(label("Kopia zapasowa"))
        c.addView(buttonRow(act("Eksportuj") {
            val (_, where) = Pamiec.export(this); Toast.makeText(this, "Zapisano: $where", Toast.LENGTH_LONG).show()
        }, act("Wyślij na komputer") {
            val (uri, where) = Pamiec.export(this)
            if (uri == null) Toast.makeText(this, where, Toast.LENGTH_LONG).show()
            else startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, "Pamięć robota X").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Wyślij kopię pamięci"))
        }, act("Importuj…") {
            @Suppress("DEPRECATION") startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_MEM_IMPORT)
        }), lp(4))
        c.addView(note("Eksport: Pobrane/IX_Robot (stamtąd skopiujesz na komputer). „Wyślij” – Quick Share, Bluetooth, mail. Import: połącz z obecną pamięcią albo zastąp. Codziennie robi się też kopia automatyczna w aplikacji (7 dni)."))
        return c
    }

    private fun itemDialog(item: Pamiec.Item?) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0) }
        val types = Pamiec.TYPES
        var sel = types.indexOf(item?.type ?: (listOf(Pamiec.FACT, Pamiec.SHOP, Pamiec.TASK, Pamiec.REM, Pamiec.NOTE, Pamiec.FACT)[memFilter])).coerceAtLeast(0)
        box.addView(GlassSegmented(this, listOf("Fakt", "Notatka", "Zakupy", "Zadanie", "Przyp."), accent) { sel = it }.also { it.select(sel, false) })
        fun field(h: String, v: String) = EditText(this).apply { hint = h; setText(v); setTextColor(Color.WHITE); setHintTextColor(Color.GRAY) }.also { box.addView(it) }
        val text = field("Treść", item?.text ?: "")
        val about = field("Dotyczy osoby (imię, opcjonalnie)", item?.about ?: "")
        val whenF = field("Termin (np. jutro o 9, za 30 minut, 24 grudnia o 18)", if (item != null && item.due > 0) Pamiec.fmtDue(item.due) else "")
        val b = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(if (item == null) "Nowy wpis" else "Wpis").setView(box)
            .setPositiveButton("Zapisz") { _, _ ->
                val t = text.text.toString().trim(); if (t.isEmpty()) return@setPositiveButton
                val w = whenF.text.toString().trim()
                val due = if (w.isEmpty()) 0L else if (item != null && w == Pamiec.fmtDue(item.due)) item.due else Pamiec.parseWhen(w).first
                if (item == null) Pamiec.add(types[sel], t, VoiceCmd.speakerName() ?: "", about.text.toString().trim(), due)
                else { item.type = types[sel]; item.text = t; item.about = about.text.toString().trim(); item.due = due; item.tries = 0; item.lastSaid = 0; Pamiec.save() }
                if (w.isNotEmpty() && due <= 0) Toast.makeText(this, "Nie rozumiem terminu „$w”", Toast.LENGTH_LONG).show()
                rebuildRobotPage()
            }.setNegativeButton("Anuluj", null)
        if (item != null) b.setNeutralButton(if (item.done) "Przywróć" else "Zrobione ✔") { _, _ -> Pamiec.setDone(item, !item.done); rebuildRobotPage() }
        val d = b.show()
        if (item != null) box.addView(Glass.textButton(this, "Usuń wpis", null) { Pamiec.remove(item); d.dismiss(); rebuildRobotPage() }.apply { textSize = 13f }, lp(10))
    }

    // ---------------------------------------------------------------- v0.28: OSOBY I GŁOSY
    private var peopleInfo: TextView? = null
    private fun peopleText(): String {
        val sp = VoiceCmd.speakerName()
        return "Model głosu: ${VoskEar.spkStatus}" +
            "\nTeraz mówi: " + (sp?.let { "$it (%.0f%%)".format(VoiceCmd.speakerSim * 100) } ?: "—") +
            (if (VoiceCmd.lastSimName.isNotEmpty()) "\nOstatni głos najbliżej: ${VoiceCmd.lastSimName} (%.0f%%)".format(VoiceCmd.lastSim * 100) else "")
    }
    private fun peopleCard(): LinearLayout {
        val c = card()
        c.addView(cardTitle("OSOBY I GŁOSY"))
        peopleInfo = TextView(this).apply { setTextColor(Color.rgb(140, 200, 255)); textSize = 13f; text = peopleText() }
        c.addView(peopleInfo)
        c.addView(switchRow("Rozpoznawaj, kto mówi (po głosie)", prefs.spkOn) { prefs.spkOn = it; VoskEar.stop(); VoskEar.apply(this) })
        c.addView(sliderRow({ "Pewność rozpoznania: $it%" + if (it < 40) " (łatwo myli)" else if (it > 70) " (bardzo ostrożnie)" else "" }, 30, 90, prefs.spkThr) { prefs.spkThr = it })
        c.addView(switchRow("Witaj po imieniu (raz na kilka godzin)", prefs.greetByName) { prefs.greetByName = it })
        val ps = synchronized(Pamiec) { Pamiec.people.sortedBy { it.name } }
        if (ps.isEmpty()) c.addView(note("Brak osób. Dodaj domowników i naucz robota ich głosów – wtedy wie, kto mówi, wita po imieniu i podpisuje zapisy."))
        for (p in ps) {
            val sub = listOfNotNull(p.relation.takeIf { it.isNotBlank() }, p.birthday.takeIf { it.isNotBlank() }?.let { "ur. ${Pamiec.bdayText(it)}" },
                if (p.voice != null) "głos ✓ (${p.voiceN})" else "głos —").joinToString(" · ")
            c.addView(Glass.textButton(this, "👤  ${p.name}\n      $sub", null) { personDialog(p) }.apply {
                textSize = 13.5f; gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(9), dp(12), dp(9))
            }, lp(4))
        }
        c.addView(buttonRow(act("+ Osoba") { personDialog(null) }), lp(8))
        c.addView(note("Nauka głosu: wybierz osobę → „Naucz głos” i mów swobodnie ok. 20 s (np. przeczytaj wyświetlony tekst). Kilka nauk z różnych dni poprawia rozpoznawanie. Twarz (Face ID) służy tylko do trybu „Gdy patrzysz”."))
        return c
    }

    private fun personDialog(p: Pamiec.Person?) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), 0) }
        fun field(h: String, v: String) = EditText(this).apply { hint = h; setText(v); setTextColor(Color.WHITE); setHintTextColor(Color.GRAY) }.also { box.addView(it) }
        val name = field("Imię", p?.name ?: "")
        val rel = field("Kim jest (np. ja, syn, sąsiad)", p?.relation ?: "")
        val bd = field("Urodziny (np. 3 maja, 03.05.1990)", p?.birthday?.let { if (it.isNotBlank()) Pamiec.bdayText(it) else "" } ?: "")
        val likes = field("Co lubi", p?.likes ?: "")
        val notes = field("Notatki", p?.notes ?: "")
        val b = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(if (p == null) "Nowa osoba" else p.name).setView(box)
            .setPositiveButton("Zapisz") { _, _ ->
                val n = name.text.toString().trim(); if (n.isEmpty()) return@setPositiveButton
                val pp = p ?: Pamiec.upsertPerson(n)
                pp.name = n.replaceFirstChar { it.uppercase() }; pp.relation = rel.text.toString().trim()
                val bt = bd.text.toString().trim()
                pp.birthday = if (bt.isEmpty()) "" else Pamiec.parseBirthday(bt) ?: pp.birthday.also { Toast.makeText(this, "Nie rozumiem daty „$bt”", Toast.LENGTH_LONG).show() }
                pp.likes = likes.text.toString().trim(); pp.notes = notes.text.toString().trim()
                Pamiec.save(); rebuildRobotPage()
            }.setNegativeButton("Anuluj", null)
        if (p != null) b.setNeutralButton("Naucz głos") { _, _ -> enrollDialog(p) }
        val d = b.show()
        if (p != null) box.addView(Glass.textButton(this, "Usuń osobę", null) {
            AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Usunąć ${p.name}?")
                .setPositiveButton("Usuń") { _, _ -> Pamiec.removePerson(p); d.dismiss(); rebuildRobotPage() }.setNegativeButton("Anuluj", null).show()
        }.apply { textSize = 13f }, lp(10))
    }

    private fun enrollDialog(p: Pamiec.Person) {
        if (!VoskEar.spkReady) { Toast.makeText(this, "Brak modelu głosu (assets/vosk/spk) – patrz VOSK_MODELE.txt", Toast.LENGTH_LONG).show(); return }
        if (!VoskEar.ready) { Toast.makeText(this, "Ucho nie działa – włącz „Komendy głosowe offline”", Toast.LENGTH_LONG).show(); return }
        val read = if (prefs.voiceLang == "de")
            "Hallo X, ich bin ${p.name}. Heute ist ein schöner Tag. Ich trinke gern Kaffee und höre Musik. Eins, zwei, drei, vier, fünf, sechs, sieben, acht, neun, zehn. Bitte merk dir meine Stimme."
            else "Cześć X, jestem ${p.name}. Dzisiaj jest piękny dzień. Lubię dobrą kawę i muzykę. Raz, dwa, trzy, cztery, pięć, sześć, siedem, osiem, dziewięć, dziesięć. Zapamiętaj proszę mój głos."
        val tv = TextView(this).apply { setTextColor(Color.WHITE); textSize = 16f; setPadding(dp(18), dp(12), dp(18), dp(12)); text = "Mów swobodnie ok. 20 s, np. przeczytaj:\n\n„$read”\n\nZostało: 20 s" }
        val d = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Nauka głosu: ${p.name}").setView(tv)
            .setNegativeButton("Przerwij") { _, _ -> VoskEar.cancelEnroll() }.setCancelable(false).show()
        val tick = object : Runnable { override fun run() { if (d.isShowing) { tv.text = "Mów swobodnie, np. przeczytaj:\n\n„$read”\n\nZostało: ${VoskEar.enrollLeft} s"; tv.postDelayed(this, 500) } } }
        tv.postDelayed(tick, 500)
        VoskEar.enroll(20) { vec, n ->
            runOnUiThread {
                d.dismiss()
                if (vec == null || n < 2) { Toast.makeText(this, "Za mało mowy ($n) – spróbuj jeszcze raz, mów bliżej", Toast.LENGTH_LONG).show(); return@runOnUiThread }
                val old = p.voice
                p.voice = if (old != null && old.size == vec.size && p.voiceN > 0) VoskEar.norm(FloatArray(vec.size) { i -> old[i] * p.voiceN + vec[i] * n }) else vec
                p.voiceN += n; Pamiec.save()
                Toast.makeText(this, "Głos ${p.name} zapamiętany ✓ (próbek: ${p.voiceN})", Toast.LENGTH_LONG).show()
                Chirp.play(Chirp.HAPPY); rebuildRobotPage()
            }
        }
    }

    private fun aiText(): String {
        val code = Xiaozhi.activationCode
        return "Stan: ${Ai.status}" + (if (code.isNotEmpty()) "\nKOD AKTYWACJI: $code → xiaozhi.me → Dodaj urządzenie" else "")
    }

    private fun aiCard(): LinearLayout {
        val c = card()
        c.addView(cardTitle("AI — ROZMOWA Z ROBOTEM"))
        aiInfo = TextView(this).apply { setTextColor(Color.rgb(120, 190, 255)); textSize = 13f; text = aiText() }
        c.addView(aiInfo)
        val mic = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!mic) c.addView(buttonRow(act("Zezwól na mikrofon") { requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), REQ_MIC) }, tintFirst = true), lp(6))
        c.addView(switchRow("Asystent X włączony", AiConfig.enabled) { on ->
            AiConfig.enabled = on; AiConfig.save(); if (!on) Ai.stop(); rebuildRobotPage()
        })
        c.addView(label("Mózg robota"))
        c.addView(segRow(AiConfig.BACKENDS, AiConfig.backend) { i -> Ai.stop(); AiConfig.backend = i; AiConfig.save(); rebuildRobotPage() })
        c.addView(buttonRow(act(if (Ai.active) "■ Zakończ rozmowę" else "● Porozmawiaj z X") { Ai.toggle(); root.postDelayed({ rebuildRobotPage() }, 300) }, tintFirst = true), lp(6))
        c.addView(label("Charakter: X — robot-stacja na biurku"))
        c.addView(buttonRow(act("Edytuj charakter…") { personaDialog() }, act("Kopiuj dla Xiaozhi") {
            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("X", AiConfig.persona))
            Toast.makeText(this, "Skopiowano — wklej na xiaozhi.me w opisie roli agenta", Toast.LENGTH_LONG).show()
        }))
        c.addView(switchRow("Stuknięcie w płytkę = rozmowa", AiConfig.tapToTalk) { AiConfig.tapToTalk = it; AiConfig.save() })
        c.addView(switchRow("Rozmowa ciągła (słucha po odpowiedzi)", AiConfig.continuous) { AiConfig.continuous = it; AiConfig.save() })
        when (AiConfig.backend) {
            AiConfig.XIAOZHI -> {
                c.addView(note("Xiaozhi: przy pierwszym połączeniu na brzuchu i tutaj pojawi się 6-cyfrowy kod. Zaloguj się na xiaozhi.me → Konsola → Dodaj urządzenie → wpisz kod. Tam ustawisz też język polski, głos i charakter robota.\nID urządzenia: ${AiConfig.deviceId}"))
                c.addView(buttonRow(act("Adres serwera…") {
                    textDialog("Adres OTA Xiaozhi", AiConfig.otaUrl, "https://api.tenclass.net/xiaozhi/ota/") { AiConfig.otaUrl = it; AiConfig.save() }
                }, act("Nowe ID") {
                    AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Nowe ID urządzenia?")
                        .setMessage("Robot będzie wymagał ponownej aktywacji kodem na xiaozhi.me.")
                        .setPositiveButton("Tak") { _, _ -> Ai.stop(); AiConfig.resetIdentity(); rebuildRobotPage() }
                        .setNegativeButton("Anuluj", null).show()
                }), lp(6))
            }
            AiConfig.GROQ -> {
                c.addView(note("Groq (zapas, darmowy klucz): rozpoznawanie mowy Androida → model ${AiConfig.groqModel} → głos Androida. Klucz: console.groq.com → API Keys." +
                    (if (AiConfig.groqKey.isBlank()) "\n⚠️ Brak klucza." else "\nKlucz zapisany ✓")))
                c.addView(buttonRow(act("Klucz API…") {
                    textDialog("Klucz Groq", AiConfig.groqKey, "gsk_…") { AiConfig.groqKey = it; AiConfig.save(); rebuildRobotPage() }
                }, act("Model…") {
                    textDialog("Model Groq", AiConfig.groqModel, "openai/gpt-oss-120b") { AiConfig.groqModel = it; AiConfig.save(); rebuildRobotPage() }
                }), lp(6))
            }
        }
        c.addView(note("X steruje robotem i telefonem: „otwórz Spotify”, „puść jazz”, „następny utwór”, „głośność 30%”, „latarka”, „minutnik 10 minut”, „budzik na 7:00”, „nawiguj do domu”, „pokaż odjazdy z Jungfernstieg”, „jaka pogoda?”, „idź spać”, „zrób smutną minę”, „jakie mam powiadomienia?”. Charakter dla Xiaozhi ustawiasz na xiaozhi.me (Kopiuj dla Xiaozhi → wklej w opis roli). Na brzuchu: klawisz X MÓW = start/stop rozmowy (świeci podczas rozmowy), X WŁ/WYŁ = włącz/wyłącz asystenta. Można też dotknąć reaktora albo (opcja) stuknąć w płytkę."))
        return c
    }

    private fun personaDialog() {
        val et = EditText(this).apply {
            setText(AiConfig.persona); setTextColor(Color.WHITE); textSize = 13.5f; minLines = 6; maxLines = 14
            gravity = Gravity.TOP; setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Charakter robota X").setView(et)
            .setPositiveButton("Zapisz") { _, _ -> AiConfig.persona = et.text.toString().trim().ifEmpty { AiConfig.DEFAULT_PERSONA }; AiConfig.save() }
            .setNeutralButton("Domyślny") { _, _ -> AiConfig.persona = AiConfig.DEFAULT_PERSONA; AiConfig.save() }
            .setNegativeButton("Anuluj", null).show()
    }

    private fun textDialog(title: String, value: String, hint: String, f: (String) -> Unit) {
        val et = EditText(this).apply { setText(value); this.hint = hint; setTextColor(Color.WHITE); setSingleLine(); setPadding(dp(16), dp(12), dp(16), dp(12)) }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(title).setView(et)
            .setPositiveButton("Zapisz") { _, _ -> f(et.text.toString().trim()) }
            .setNegativeButton("Anuluj", null).show()
    }

    // ---------------------------------------------------------------- powiadomienia

    private fun notifCard(): LinearLayout {
        val n = Notif
        val c = card()
        c.addView(cardTitle("PASEK POWIADOMIEŃ"))
        val access = Notif.hasAccess(this)
        if (!access) {
            c.addView(note("Robot potrzebuje dostępu do powiadomień (Ustawienia → Dostęp do powiadomień → IX IMU Display Pro)."))
            c.addView(buttonRow(act("Nadaj dostęp") {
                try { startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) } catch (_: Exception) {}
            }, tintFirst = true), lp(6))
        }
        c.addView(switchRow("Pasek powiadomień", n.enabled) { n.enabled = it; n.save() })
        c.addView(switchRow("Na oczach DK2", n.onDk2) { n.onDk2 = it; n.save() })
        c.addView(label("Pozycja na DK2"))
        c.addView(segRow(Notif.POSITIONS, n.posDk2) { n.posDk2 = it; n.save(); n.showBar(4000) })
        c.addView(switchRow("Na brzuchu", n.onBelly) { n.onBelly = it; n.save() }, lp(6))
        c.addView(label("Pozycja na brzuchu"))
        c.addView(segRow(Notif.POSITIONS, n.posBelly) { n.posBelly = it; n.save(); n.showBar(4000) })
        c.addView(sliderRow({ "Krycie tła: $it%" }, 10, 100, n.alpha) { n.alpha = it; n.save() })
        c.addView(sliderRow({ "Widoczny przez: $it s" }, 3, 30, n.showSec) { n.showSec = it; n.save() })
        c.addView(switchRow("Piknięcie przy nowym", n.beep) { n.beep = it; n.save() })
        c.addView(switchRow("Mruganie nowej ikonki", n.blink) { n.blink = it; n.save() })
        c.addView(switchRow("Czytanie na głos (dla aplikacji „Czytaj”)", n.readAloud) { n.readAloud = it; n.save() })
        c.addView(label("Domyślnie dla nowych aplikacji"))
        c.addView(segRow(Notif.MODES, n.defaultMode) { n.defaultMode = it; n.save() })
        c.addView(buttonRow(act("Pokaż pasek") { n.showBar() }, act("Aplikacje…") { notifAppsDialog() }, tintFirst = true), lp(6))
        c.addView(note("Pasek pojawia się na zawołanie: przy nowym powiadomieniu, po dotknięciu zegara/ekranu stanu na brzuchu, przyciskiem lub na prośbę AI. W „Aplikacje…” wybierz dla każdej: Ikonka, Tekst (dymek), Czytaj (głos) albo Ignoruj."))
        return c
    }

    private fun notifAppsDialog() {
        val apps = Notif.seenApps.entries.toList()
        if (apps.isEmpty()) { Toast.makeText(this, "Brak aplikacji — pojawią się po pierwszych powiadomieniach", Toast.LENGTH_LONG).show(); return }
        val names = apps.map { "${it.value} · ${Notif.MODES[Notif.modeOf(it.key)]}" }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Powiadomienia aplikacji")
            .setItems(names) { _, i ->
                val pkg = apps[i].key
                AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(apps[i].value)
                    .setSingleChoiceItems(Notif.MODES.toTypedArray(), Notif.modeOf(pkg)) { d, m ->
                        Notif.modes[pkg] = m; Notif.save(); d.dismiss(); notifAppsDialog()
                    }.setNegativeButton("Wstecz") { _, _ -> notifAppsDialog() }.show()
            }.setNegativeButton("Zamknij", null).show()
    }

    // ---------------------------------------------------------------- przystanki

    /** v0.34: napis, który sam się odświeża co sekundę, dopóki jest na ekranie */
    private fun liveText(color: Int, f: () -> String) = TextView(this).apply {
        setTextColor(color); textSize = 13f; setPadding(0, dp(6), 0, 0); text = f()
        val tick = object : Runnable { override fun run() { if (isAttachedToWindow) { text = f(); postDelayed(this, 1000) } } }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { removeCallbacks(tick); post(tick) }
            override fun onViewDetachedFromWindow(v: View) { removeCallbacks(tick) }
        })
    }

    private fun weatherPlaceDialog() {
        val et = EditText(this).apply { hint = "np. Hamburg-Altona, Berlin, Gdańsk"; setText(Sky.homePlace); setTextColor(Color.WHITE); setPadding(dp(16), dp(12), dp(16), dp(12)) }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Miejsce pogody").setView(et)
            .setPositiveButton("Ustaw") { _, _ ->
                val q = et.text.toString().trim()
                if (q.isNotEmpty()) Thread {
                    val err = Sky.setHomeByName(this, q)
                    runOnUiThread {
                        Toast.makeText(this, err ?: "Pogoda dla: ${Sky.homePlace}", Toast.LENGTH_SHORT).show()
                        if (err == null) { RobotBus.s.weatherGps = false; robotChanged(false); Sky.refresh(this, true); rebuildRobotPage() }
                    }
                }.start()
            }
            .setNegativeButton("Anuluj", null).show()
    }

    private fun chooseStop(list: List<Transit.Stop>, title: String) {
        if (list.isEmpty()) {
            val why = if (Transit.lastError.isNotEmpty()) "Serwis odjazdów nie odpowiada (${Transit.lastError}). Spróbuj za chwilę." else "Nic nie znaleziono – spróbuj innej nazwy (np. „Hauptbahnhof”, „Jungfernstieg”)."
            Toast.makeText(this, why, Toast.LENGTH_LONG).show(); return
        }
        val names = list.map { s -> s.name + (if (s.dist >= 0) " · ${s.dist} m" else "") + (if (s.products.isNotEmpty()) " · ${s.products}" else "") }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(title).setItems(names) { _, i -> Transit.selectStop(list[i]); rebuildRobotPage(); Toast.makeText(this, "Przystanek: ${list[i].name}", Toast.LENGTH_SHORT).show() }
            .setNegativeButton("Anuluj", null).show()
    }

    private fun stopSearchDialog() {
        val et = EditText(this).apply { hint = "np. Jungfernstieg"; setTextColor(Color.WHITE); setPadding(dp(16), dp(12), dp(16), dp(12)) }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Szukaj przystanku").setView(et)
            .setPositiveButton("Szukaj") { _, _ ->
                val q = et.text.toString().trim()
                if (q.isNotEmpty()) { Toast.makeText(this, "Szukam „$q”…", Toast.LENGTH_SHORT).show(); Transit.search(q) { chooseStop(it, "Wyniki: $q") } }
            }
            .setNegativeButton("Anuluj", null).show()
    }

    private fun stopsNearby() {
        Toast.makeText(this, "Szukam przystanków w promieniu 2,5 km…", Toast.LENGTH_SHORT).show()
        Thread {
            Sky.updateLocation(this, true)
            val where = if (Sky.locInfo == "telefon") Sky.place else "${Sky.place} – ${Sky.locInfo}"
            Transit.nearby(Sky.lat, Sky.lon) { chooseStop(it, "Przystanki w pobliżu ($where)") }
        }.start()
    }

    // ---------------------------------------------------------------- sprzęt płytki DK2

    private fun hwText(): String {
        val bri = if (Dk2Ctl.curBrightness >= 0) Dk2Ctl.curBrightness.toString() else "?"
        val pers = if (Dk2Ctl.totalRows > 0 && Dk2Ctl.curPersistRows >= 0) "${Dk2Ctl.curPersistRows * 100 / Dk2Ctl.totalRows}%" else "?"
        val usb = when (Dk2Ctl.usbPortOn) { true -> "włączony"; false -> "wyłączony"; null -> "?" }
        val temp = if (Imu.samples > 0) "%.1f °C".format(Imu.temp) + (if (Imu.temp > RobotBus.s.tempWarn) " ⚠️ za gorąco" else "") else "?"
        return "Płytka: jasność $bri · świecenie $pers · port USB-A $usb\nTemperatura płytki: $temp"
    }

    private fun hardwareCard(): LinearLayout {
        val hc = card()
        hc.addView(cardTitle("EKRAN DK2 (SPRZĘT)"))
        hwInfo = TextView(this).apply { setTextColor(Color.rgb(120, 190, 255)); textSize = 13f; text = hwText() }
        hc.addView(hwInfo)
        val bri0 = if (prefs.dk2Bri >= 0) prefs.dk2Bri else 0
        hc.addView(sliderRow({ "Jasność panelu: $it / 255" }, 0, 255, bri0) { v -> prefs.dk2Bri = v; Dk2Ctl.setUser(v, prefs.dk2Pers) }, lp(8))
        hc.addView(sliderRow({ "Czas świecenia: $it%" + if (it < 100) " (ciemniej, mniej smużenia)" else "" }, 5, 100, prefs.dk2Pers) { v ->
            prefs.dk2Pers = v; Dk2Ctl.setUser(prefs.dk2Bri, v) })
        hc.addView(buttonRow(act("Domyślne") {
            prefs.dk2Bri = 0; prefs.dk2Pers = 100; Dk2Ctl.setUser(0, 100); rebuildScreenPage()
        }))
        hc.addView(switchRow("Port USB-A (i wewnętrzny J9)", Dk2Ctl.usbPortOn == true) { on ->
            Dk2Ctl.setUsbPort(on)
            Toast.makeText(this, "Zapisane w płytce. Zadziała po odłączeniu i ponownym podłączeniu zasilania płytki.", Toast.LENGTH_LONG).show()
        }, lp(8))
        hc.addView(note("Jasność i czas świecenia działają, gdy budzenie jest włączone. Port USB-A firmware włącza tylko przy zasilaczu albo z tym przełącznikiem."))
        return hc
    }

    private fun buildImuPage(page: LinearLayout) {
        val jc = card()
        jc.addView(cardTitle("ORIENTACJA GOGLI"))
        jc.addView(JetView(this, false), LinearLayout.LayoutParams(-1, dp(240)))
        imuInfo = TextView(this).apply { setTextColor(Color.argb(220, 255, 255, 255)); textSize = 13f; setPadding(0, dp(8), 0, 0) }
        jc.addView(imuInfo)
        val rb = buttonRow(
            act("Wyśrodkuj") { Imu.center() },
            act("● Zapis CSV") {
                if (Imu.recording) { Imu.stopRecording(); Toast.makeText(this, "Zapisano: Pobrane/iX AI Software/${Imu.csvName}", Toast.LENGTH_LONG).show() }
                else if (!Imu.startRecording(this)) Toast.makeText(this, "Zapis CSV wymaga Androida 10+", Toast.LENGTH_SHORT).show()
            },
            act("Pokaż na DK2") { StageBus.s.source = 6; changed(); rebuildScreenPage() },
            tintFirst = true)
        recButton = (rb.getChildAt(1) as TextView)
        jc.addView(rb)
        page.addView(jc, lp())

        // osie
        val ac = card()
        ac.addView(cardTitle("OSIE IMU"))
        ac.addView(note("Najprościej: „Kalibruj automatycznie” — 2 kroki, ok. 10 s."))
        ac.addView(buttonRow(act("Kalibruj automatycznie") { calibrateAxes() }, act("Resetuj osie") {
            Imu.setAxes(0, 2, 4); prefs.axes = intArrayOf(0, 2, 4); rebuildImuPage()
        }, tintFirst = true))
        val ax = Imu.axes()
        val labels = listOf("Prawo", "Przód (od ciebie)", "Góra")
        for (k in 0..2) {
            ac.addView(TextView(this).apply { text = labels[k]; setTextColor(Color.WHITE); textSize = 13.5f; setPadding(0, dp(10), 0, dp(4)) })
            ac.addView(segRow(Imu.AXIS_NAMES, ax[k]) { code ->
                val n = Imu.axes(); n[k] = code
                if (Imu.setAxes(n[0], n[1], n[2])) prefs.axes = n
                else Toast.makeText(this, "Każda oś musi być inna (X, Y, Z)", Toast.LENGTH_SHORT).show()
            })
        }
        ac.addView(note("Układ: prawo, przód (od ciebie), góra — gdy trzymasz ekran DK2 przed sobą. Po zmianie naciśnij „Wyśrodkuj”."))
        page.addView(ac, lp())

        val ch = card()
        ch.addView(cardTitle("WYKRESY (4 s)"))
        ch.addView(ChartView(this, true), LinearLayout.LayoutParams(-1, dp(120)))
        ch.addView(ChartView(this, false), LinearLayout.LayoutParams(-1, dp(120)).apply { topMargin = dp(8) })
        page.addView(ch, lp())

        val lc = card()
        lc.addView(cardTitle("POZIOMICA I KOMPAS"))
        val lr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        lr.addView(LevelView(this), LinearLayout.LayoutParams(0, dp(170), 1f))
        lr.addView(CompassView(this), LinearLayout.LayoutParams(0, dp(170), 1f))
        lc.addView(lr)
        lc.addView(note("Poziomica: z akcelerometru. Kompas: z magnetometru, a gdy płytka nie podaje danych z magnetometru — kierunek względny z żyroskopu (przycisk „Wyśrodkuj” zeruje)."))
        page.addView(lc, lp())

        // UDP
        val uc = card()
        uc.addView(cardTitle("WYSYŁANIE PRZEZ WI-FI (UDP)"))
        uc.addView(switchRow("Wysyłaj dane IMU", Imu.udpOn) { on -> if (on) Imu.startUdp() else Imu.stopUdp() })
        val host = EditText(this).apply {
            setText(prefs.udpHost); hint = "Adres IP (np. ESP32)"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; textSize = 14f
        }
        val port = EditText(this).apply {
            setText(prefs.udpPort.toString()); hint = "Port"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            inputType = InputType.TYPE_CLASS_NUMBER; textSize = 14f
        }
        val hr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        hr.addView(host, LinearLayout.LayoutParams(0, -2, 2f)); hr.addView(port, LinearLayout.LayoutParams(0, -2, 1f))
        uc.addView(hr)
        uc.addView(buttonRow(act("Zapisz adres") {
            val h = host.text.toString().trim(); val p = port.text.toString().toIntOrNull() ?: 4210
            prefs.udpHost = h; prefs.udpPort = p; Imu.udpHost = h; Imu.udpPort = p
            Toast.makeText(this, "Adres: $h:$p", Toast.LENGTH_SHORT).show()
        }))
        uc.addView(sliderRow({ "Częstotliwość: $it Hz" }, 5, 200, prefs.udpRate) { prefs.udpRate = it; Imu.udpRate = it })
        uc.addView(sliderRow({ "Strefa martwa: %.1f°".format(it / 10f) }, 0, 200, prefs.deadzone10) { prefs.deadzone10 = it; Imu.deadzone = it / 10f })
        uc.addView(switchRow("Blokada (zamroź wysyłane kąty)", Imu.locked) { Imu.locked = it })
        udpInfo = TextView(this).apply { setTextColor(Color.rgb(120, 190, 255)); textSize = 13f; setPadding(0, dp(6), 0, 0) }
        uc.addView(udpInfo)
        uc.addView(note("Format: IX,odchylenie,pochylenie,przechył,gx,gy,gz,ax,ay,az,blokada (tekst, jedna linia na pakiet). Pod sterowanie gimbalem Osmo przez ESP32."))
        page.addView(uc, lp())
    }

    // ---------------------------------------------------------------- zakładka DIAGNOSTYKA

    private fun buildDiagPage(page: LinearLayout) {
        val dc = card()
        dc.addView(cardTitle("DIAGNOSTYKA"))
        dc.addView(buttonRow(
            act("Wyślij ponownie") { if (Dk2Service.isRunning) Dk2Service.start(this, Dk2Service.ACTION_WAKE_NOW) else startWake() },
            act("Odczytaj raporty") {
                if (!Dk2Service.isRunning) Toast.makeText(this, "Najpierw włącz budzenie", Toast.LENGTH_SHORT).show()
                else { Dk2Service.start(this, Dk2Service.ACTION_DUMP); Toast.makeText(this, "Raporty zapisane w logu", Toast.LENGTH_SHORT).show() }
            }))
        dc.addView(buttonRow(act("Pokaż log") { snapshot(); showLog() }, act("Udostępnij log") { shareLog() }))
        page.addView(dc, lp())

        val sc = card()
        sc.addView(cardTitle("USTAWIENIA"))
        sc.addView(switchRow("Budź automatycznie po podłączeniu", prefs.autoWake) { prefs.autoWake = it })
        sc.addView(switchRow("Animacja startowa", prefs.splash) { prefs.splash = it })
        sc.addView(note("Szybki kafelek: panel szybkich ustawień → ołówek (edytuj) → przeciągnij „Obudź DK2”."))
        page.addView(sc, lp())
    }
}
