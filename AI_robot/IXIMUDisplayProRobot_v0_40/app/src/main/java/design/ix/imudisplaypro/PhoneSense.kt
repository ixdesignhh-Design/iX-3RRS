package design.ix.imudisplaypro

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Czujniki telefonu = „ciało” Robota X (v0.26) — iX AI Software
 * Telefon siedzi na kopule, więc jego IMU mówi, co dzieje się z całym robotem (DK2 mówi o głowie).
 *  • przechył całego robota (względem pozycji „prosto”), robot stoi / jest ruszany
 *  • zdarzenia: KNOCK (stuk w stół/obudowę), PICKUP / PUTDOWN (podniesienie / odstawienie), SHAKE, TILT
 *  • zbliżeniowy: NEAR / FAR (ręka przy brzuchu)
 *  • światło: lux (zmrok, cień – logika w RobotLife)
 *  • NFC: NFC:<id karty> (czytnik włączany w aktywnościach)
 * Zdarzenia trafiają do [onEvent] na wątku głównym.
 */
object PhoneSense : SensorEventListener {
    private val main = Handler(Looper.getMainLooper())
    private var sm: SensorManager? = null
    private var on = false

    @Volatile var lux = -1f; private set
    @Volatile var near = false; private set
    @Volatile var held = false; private set
    var onEvent: ((String) -> Unit)? = null

    private val g = FloatArray(3)            // grawitacja (filtr)
    private var g0: FloatArray? = null       // „prosto” (uczy się samo, gdy robot stoi)
    private var gInit = false
    @Volatile private var gyroMag = 0f
    private var lastMove = 0L
    private var stillSince = 0L
    private var liftSince = 0L
    private var lastKnock = 0L
    private var lastPick = 0L
    private var tiltSince = 0L
    private var tiltSent = false
    private val shakes = ArrayDeque<Long>()
    private var lastShake = 0L
    private var nearSince = 0L

    fun start(c: Context) {
        if (on) return
        val m = c.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        sm = m; on = true
        m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        m.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        m.getDefaultSensor(Sensor.TYPE_PROXIMITY)?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        m.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { m.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        HmdBus.log("Czujniki telefonu: start")
    }

    fun stop() { if (!on) return; sm?.unregisterListener(this); on = false }

    /** przechył całego robota względem pozycji „prosto” [°] (0, gdy nie znana) */
    fun bodyTiltDeg(): Float {
        val r = g0 ?: return 0f
        val n = sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2]); val n0 = sqrt(r[0] * r[0] + r[1] * r[1] + r[2] * r[2])
        if (n < 1f || n0 < 1f) return 0f
        val c = ((g[0] * r[0] + g[1] * r[1] + g[2] * r[2]) / (n * n0)).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(c).toDouble()).toFloat()
    }
    /** robot stoi spokojnie (nikt go nie rusza) */
    fun bodyStill(): Boolean = on && gInit && System.currentTimeMillis() - lastMove > 800
    fun active() = on && gInit
    /** obecna pozycja robota = „prosto” */
    fun recenter() { if (gInit) g0 = g.copyOf() }

    fun onNfc(id: String) { post("NFC:$id") }

    private fun post(ev: String) { main.post { onEvent?.invoke(ev) } }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    override fun onSensorChanged(e: SensorEvent) {
        val now = System.currentTimeMillis()
        when (e.sensor.type) {
            Sensor.TYPE_LIGHT -> lux = if (lux < 0) e.values[0] else lux * 0.7f + e.values[0] * 0.3f
            Sensor.TYPE_PROXIMITY -> {
                val nr = e.values[0] < (e.sensor.maximumRange * 0.5f).coerceAtMost(5f)
                if (nr != near) { near = nr; if (nr) { nearSince = now; post("NEAR") } else post("FAR") }
            }
            Sensor.TYPE_GYROSCOPE -> {
                val m = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
                gyroMag = m
                if (m > 0.25f) lastMove = now
                if (m > 6f) {   // potrząsanie: kilka szybkich obrotów
                    if (shakes.isEmpty() || now - shakes.last() > 120) shakes.addLast(now)
                    while (shakes.isNotEmpty() && now - shakes.first() > 1200) shakes.removeFirst()
                    if (shakes.size >= 3 && now - lastShake > 3000) { lastShake = now; shakes.clear(); post("SHAKE") }
                }
            }
            Sensor.TYPE_ACCELEROMETER -> {
                val a = e.values
                if (!gInit) { g[0] = a[0]; g[1] = a[1]; g[2] = a[2]; gInit = true; return }
                for (i in 0..2) g[i] += (a[i] - g[i]) * 0.08f
                val lx = a[0] - g[0]; val ly = a[1] - g[1]; val lz = a[2] - g[2]
                val lin = sqrt(lx * lx + ly * ly + lz * lz)
                if (lin > 0.6f) lastMove = now
                // pozycja „prosto”: pierwsze 3 s spokoju
                if (lin < 0.3f && gyroMag < 0.1f) { if (stillSince == 0L) stillSince = now } else stillSince = 0L
                if (g0 == null && stillSince != 0L && now - stillSince > 3000) g0 = g.copyOf()
                val gn = sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2]).coerceAtLeast(1f)
                val up = (lx * g[0] + ly * g[1] + lz * g[2]) / gn   // przyspieszenie w górę
                // stuknięcie: krótki impuls bez obrotu
                val thr = 2.2f + (100 - RobotBus.s.tapSens.coerceIn(0, 100)) * 0.04f
                if (!held && lin > thr && gyroMag < 1.2f && now - lastKnock > 700 && RobotX.status.emotion < 0) { lastKnock = now; post("KNOCK") }
                // podniesienie: przyspieszenie w górę przez > 80 ms
                if (up > 2.0f) { if (liftSince == 0L) liftSince = now } else liftSince = 0L
                if (!held && liftSince != 0L && now - liftSince > 80 && now - lastPick > 4000) { held = true; lastPick = now; post("PICKUP") }
                if (held && stillSince != 0L && now - stillSince > 1500 && bodyTiltDeg() < 10f) { held = false; post("PUTDOWN") }
                if (held && now - lastPick > 30000) held = false
                // przechylenie całego robota
                val tilt = bodyTiltDeg()
                if (!held && tilt > 18f) { if (tiltSince == 0L) tiltSince = now; if (!tiltSent && now - tiltSince > 600) { tiltSent = true; post("TILT") } }
                else if (tilt < 8f) { tiltSince = 0L; tiltSent = false }
            }
        }
    }
}

/** v0.26: czytnik NFC (karta / brelok przy brzuchu) – włączany, gdy aplikacja jest na ekranie */
object NfcHelp {
    fun enable(a: android.app.Activity) {
        if (!Prefs(a).flag("rxPhNfc")) return
        val ad = android.nfc.NfcAdapter.getDefaultAdapter(a) ?: return
        try {
            ad.enableReaderMode(a, { tag -> PhoneSense.onNfc(tag.id.joinToString("") { "%02X".format(it) }) },
                android.nfc.NfcAdapter.FLAG_READER_NFC_A or android.nfc.NfcAdapter.FLAG_READER_NFC_B or
                    android.nfc.NfcAdapter.FLAG_READER_NFC_F or android.nfc.NfcAdapter.FLAG_READER_NFC_V or
                    android.nfc.NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS, null)
        } catch (_: Exception) {}
    }
    fun disable(a: android.app.Activity) { try { android.nfc.NfcAdapter.getDefaultAdapter(a)?.disableReaderMode(a) } catch (_: Exception) {} }
}
