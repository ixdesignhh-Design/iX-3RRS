package design.ix.imudisplaypro

import android.os.Handler
import android.os.Looper
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Poziom głowy Robota X z akcelerometru DK2 — iX AI Software (v0.19, firmware v0.9)
 *
 * Akcelerometr mierzy grawitację: prawdziwy poziom ekranu, bez dryfu (w spoczynku).
 * Kalibracja: robot robi 2 ruchy testowe (kiw +8°, przechył +8°) i aplikacja uczy się,
 * jak IMU widzi te ruchy (macierz 2×2) — nie trzeba ustawiać osi, kierunków ani montażu.
 * Korekta: błąd = zmierzone − przewidziane dla zadanej pozycji → komenda LVL do firmware,
 * które przesuwa liczniki kroków (odzyskuje zgubione kroki) i dojeżdża prosto.
 */
object RobotLevel {
    private val h = Handler(Looper.getMainLooper())
    private var prefs: Prefs? = null

    var busy = false; private set
    var info = "Nie skalibrowano"; private set
    var onInfo: (() -> Unit)? = null

    private var prevEmo = -1
    private var prevBusy = false
    private var pendingAt = 0L
    private var lastIdleCheck = 0L
    private var homedAt = 0L
    /** v0.39: suma korekt od bazowania – LVL przestawia licznik kroków NA STAŁE, więc błędy pomiaru się sumowały
     *  i głowa po kilku minutach opadała. Teraz najwyżej ±4° łącznie i ±2° na raz. */
    private var sumN = 0f; private var sumT = 0f
    private var autoCalTried = false
    /** v0.23: robot ≥ 0.13 zna STILL (na chwilę tylko baza, bez „Życia”) – czysty pomiar */
    private fun still(ms: Int) = RobotX.send("STILL $ms")
    fun calibrated(p: Prefs) = p.rxLvlCal && p.rxLvlV23

    private const val TEST_DEG = 12f
    private const val OK_DEG = 0.6f      // tolerancja
    private const val MAX_DEG = 12f      // większy błąd = zła kalibracja / uderzenie

    fun init(p: Prefs) {
        prefs = p
        info = if (calibrated(p)) "Gotowy" else "Nauczy się sam po bazowaniu (ok. 10 s)"
    }

    private fun say(t: String) { info = t; onInfo?.invoke() }

    private fun imuOk() = HmdBus.state.imuHz > 50 || Imu.samples > 0
    fun ready(): Boolean =
        RobotX.state == RobotX.ConnState.CONNECTED && RobotX.status.homed && imuOk()

    // ---------------------------------------------------------------- pomiar

    /** średni kierunek grawitacji z DK2 (wektor jednostkowy) albo null */
    private fun sampleG(ms: Long, cb: (FloatArray?) -> Unit) {
        val sum = DoubleArray(3); var n = 0
        val s0 = Imu.samples; val t0 = System.currentTimeMillis()
        h.post(object : Runnable {
            override fun run() {
                val a = Imu.rawAccel()
                for (k in 0..2) sum[k] += a[k].toDouble(); n++
                if (System.currentTimeMillis() - t0 < ms) { h.postDelayed(this, 10); return }
                if (Imu.samples == s0 || n == 0) { cb(null); return }
                val g = FloatArray(3) { (sum[it] / n).toFloat() }
                val l = sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2])
                if (l < 5f || l > 15f) { cb(null); return }   // brak danych albo robot w ruchu
                cb(FloatArray(3) { g[it] / l })
            }
        })
    }

    private fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(
        a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
    private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    private fun norm(a: FloatArray): FloatArray { val l = sqrt(dot(a, a)).coerceAtLeast(1e-6f); return FloatArray(3) { a[it] / l } }

    /** odchylenie g od wektora odniesienia, w dwóch osiach prostopadłych [deg] */
    private fun errOf(g: FloatArray, ref: FloatArray): FloatArray {
        val pick = if (abs(ref[0]) < 0.6f) floatArrayOf(1f, 0f, 0f) else floatArrayOf(0f, 1f, 0f)
        val u = norm(cross(ref, pick)); val v = cross(ref, u)
        val r = cross(ref, g)
        return floatArrayOf(dot(r, u) * 57.2958f, dot(r, v) * 57.2958f)
    }

    // ---------------------------------------------------------------- kalibracja

    /**
     * v0.20: test wyżej (tam głowa ma najwięcej miejsca) i w OBIE strony (+12° i −12°).
     * Liczy się różnica pomiarów, więc luz w przegubach się znosi. Wynik pokazany zwykłymi liczbami.
     */
    fun calibrate() {
        val p = prefs ?: return
        if (busy) return
        if (!ready()) { say("Najpierw: połącz, zbazuj i włącz gogle DK2 (czujnik)"); return }
        if (RobotX.status.emotion >= 0) RobotX.cmdEmoStop()
        busy = true
        val z = (p.rxDzBase + 10).coerceIn(p.rxDzLo, p.rxDzHi).toFloat()
        val yaw = RobotX.status.yaw
        val a = TEST_DEG
        fun pose(n: Float, t: Float) = RobotX.cmdPose(n, t, z, yaw)
        val pts = listOf(0f to 0f, a to 0f, -a to 0f, 0f to a, 0f to -a)
        val g = arrayOfNulls<FloatArray>(pts.size)
        fun step(i: Int) {
            if (i >= pts.size) { RobotX.cmdPose(0f, 0f, p.rxDzBase.toFloat(), yaw); finish(p, g); return }
            val (n, t) = pts[i]
            say("Kalibracja ${i + 1}/${pts.size}: " + when (i) { 0 -> "prosto"; 1 -> "kiw +12°"; 2 -> "kiw −12°"; 3 -> "przechył +12°"; else -> "przechył −12°" })
            still(3500); pose(n, t)
            h.postDelayed({
                val err = RobotX.lastErr; val errAt = RobotX.lastErrAt
                sampleG(600) { v ->
                    if (v == null) { pose(0f, 0f); fail("brak danych z czujnika DK2"); return@sampleG }
                    if (System.currentTimeMillis() - errAt < 2500 && err.isNotEmpty()) { pose(0f, 0f); fail("robot odmówił ruchu: $err"); return@sampleG }
                    g[i] = v; step(i + 1)
                }
            }, 1600)
        }
        step(0)
    }

    private fun finish(p: Prefs, g: Array<FloatArray?>) {
        val g0 = g[0]!!
        val nP = errOf(g[1]!!, g0); val nM = errOf(g[2]!!, g0)
        val tP = errOf(g[3]!!, g0); val tM = errOf(g[4]!!, g0)
        val span = 2 * TEST_DEG
        val c1 = floatArrayOf((nP[0] - nM[0]) / span, (nP[1] - nM[1]) / span)   // kiw → czujnik
        val c2 = floatArrayOf((tP[0] - tM[0]) / span, (tP[1] - tM[1]) / span)   // przechył → czujnik
        val g1 = hypot(c1[0], c1[1]); val g2 = hypot(c2[0], c2[1])
        val seenN = g1 * span; val seenT = g2 * span
        val cosA = (c1[0] * c2[0] + c1[1] * c2[1]) / (g1 * g2).coerceAtLeast(1e-4f)
        val angle = Math.toDegrees(kotlin.math.acos(cosA.coerceIn(-1f, 1f).toDouble())).toFloat()
        val info = "kiw 24° → czujnik ${"%.0f".format(seenN)}°, przechył 24° → ${"%.0f".format(seenT)}°"
        when {
            g1 < 0.15f || g2 < 0.15f -> fail("głowa rusza się za mało ($info). Sprawdź luz i limity.")
            angle < 30f || angle > 150f -> fail("kiw i przechył wyglądają dla czujnika tak samo ($info, kąt ${"%.0f".format(angle)}°)")
            else -> {
                p.rxLvlRef = trueLevel(g0, g[3]!!, g[4]!!); p.rxLvlM = floatArrayOf(c1[0], c2[0], c1[1], c2[1]); p.rxLvlCal = true; p.rxLvlV23 = true
                busy = false
                RobotX.send(if (RobotConfig.imuOn(p)) "IMU 1" else "IMU 0")   // robot w trybie auto: z IMU bez szybkiego bazowania
                say("Skalibrowano ✓ ($info)")
            }
        }
    }

    private fun fail(why: String) { busy = false; say("Kalibracja nieudana: $why") }

    /**
     * v0.23: „prosto” = prawdziwy pion, nie pozycja z chwili kalibracji (wcześniej krzywa głowa
     * przy kalibracji zostawała krzywa na zawsze). Przechył (+/−) przesuwa grawitację wzdłuż osi
     * „prawo” ekranu – tę oś czujnika zerujemy. Kiw zostaje z bazowania.
     */
    private fun trueLevel(g0: FloatArray, gTp: FloatArray, gTm: FloatArray): FloatArray {
        val d = FloatArray(3) { gTp[it] - gTm[it] }
        var up = 0; for (k in 1..2) if (abs(g0[k]) > abs(g0[up])) up = k
        var side = -1; for (k in 0..2) if (k != up && (side < 0 || abs(d[k]) > abs(d[side]))) side = k
        if (side < 0 || abs(g0[side]) > 0.26f) return g0          // > 15°: czujnik zamontowany skośnie – zostaw
        val r = g0.copyOf(); r[side] = 0f
        return norm(r)
    }

    /** „Poziom = tu”: obecny ekran (przy zadanym 0/0) to prawdziwy poziom */
    fun setLevelHere() {
        val p = prefs ?: return
        if (busy || !ready()) { say("Najpierw połącz, zbazuj i włącz DK2"); return }
        val st = RobotX.status
        if (abs(st.nod) > 0.5f || abs(st.tilt) > 0.5f || st.busy || st.emotion >= 0) { say("Ustaw kiw i przechył na 0 i poczekaj"); return }
        busy = true
        sampleG(600) { g ->
            busy = false
            if (g == null) { say("Brak danych IMU"); return@sampleG }
            p.rxLvlRef = g
            say(if (p.rxLvlCal) "Poziom zapisany ✓" else "Poziom zapisany – wykonaj jeszcze „Kalibruj IMU”")
        }
    }

    // ---------------------------------------------------------------- korekta

    fun correct(manual: Boolean, tries: Int = 3) {
        val p = prefs ?: return
        if (busy) return
        if (!calibrated(p)) { if (manual) say("Najpierw „Naucz czujnik” (robi się sam po bazowaniu)"); return }
        if (!ready()) { if (manual) say("Brak połączenia / bazowania / IMU"); return }
        val st0 = RobotX.status
        if (st0.busy || st0.emotion >= 0) { if (manual) say("Robot w ruchu – spróbuj za chwilę"); return }
        // v0.37: przy śledzeniu twarzy głowa CELOWO jest wychylona – pomiar wziąłby to za krzywiznę i
        // „poprawiał” kiw w dół (głowa stopniowo opadała). Automat czeka, aż śledzenie odpocznie.
        if (RobotLife.gazeBusy()) { if (manual) say("Głowa śledzi człowieka – poziomowanie po chwili spokoju"); return }
        // v0.26: poziom głowy liczony dla robota stojącego prosto – gdy całe ciało jest przechylone albo ruszane
        // (telefon na kopule to widzi), korekta zrobiłaby „samolot”. Wstrzymaj.
        if (PhoneSense.active() && (PhoneSense.bodyTiltDeg() > 2.5f || !PhoneSense.bodyStill())) {
            if (manual) say("Robot stoi krzywo albo jest ruszany – poziomowanie wstrzymane (Telefon: „Pozycja prosto”)"); return
        }
        busy = true
        still(2600)
        h.postDelayed({ measureAndFix(p, manual, tries) }, 1100)   // ~1 s: warstwy „Życia” wygasają, głowa stoi w bazie
    }

    private fun measureAndFix(p: Prefs, manual: Boolean, tries: Int) {
        sampleG(500) { g ->
            val st = RobotX.status
            if (g == null || st.busy || st.emotion >= 0 || RobotLife.gazeBusy()) { busy = false; if (manual) say("Pomiar przerwany"); return@sampleG }
            val m = p.rxLvlM; val e = errOf(g, p.rxLvlRef)
            // przewidziane odchylenie dla zadanej pozycji
            val pe0 = m[0] * st.nod + m[1] * st.tilt; val pe1 = m[2] * st.nod + m[3] * st.tilt
            val d0 = e[0] - pe0; val d1 = e[1] - pe1
            val det = m[0] * m[3] - m[1] * m[2]
            val dn = (m[3] * d0 - m[1] * d1) / det; val dt = (-m[2] * d0 + m[0] * d1) / det
            val err = hypot(dn, dt)
            when {
                err < OK_DEG -> { busy = false; say("Poziom OK (błąd ${"%.1f".format(err)}°)") }
                err > MAX_DEG -> { busy = false; say("Błąd ${"%.0f".format(err)}° – za duży, skalibruj ponownie lub zbazuj") }
                else -> {
                    val cn = dn.coerceIn(-2f, 2f); val ct = dt.coerceIn(-2f, 2f)
                    if (abs(sumN + cn) > 4f || abs(sumT + ct) > 4f) {
                        busy = false; say("Korekty już ±4° od bazowania – zbazuj robota (Najważniejsze → Wyprostuj głowę)"); return@sampleG
                    }
                    sumN += cn; sumT += ct
                    RobotX.cmdLevel(cn, ct)
                    say("Korekta: kiw ${"%+.1f".format(dn)}°, przechył ${"%+.1f".format(dt)}°")
                    h.postDelayed({
                        if (tries > 1) { still(2600); h.postDelayed({ measureAndFix(p, manual, tries - 1) }, 1100) } else busy = false
                    }, 500)
                }
            }
        }
    }

    /** wywoływać przy każdym statusie (10/s) */
    fun onStatus() {
        val p = prefs ?: return
        val st = RobotX.status; val now = System.currentTimeMillis()
        if (!st.homed) { homedAt = 0L; sumN = 0f; sumT = 0f; prevEmo = st.emotion; prevBusy = st.busy; return }
        if (homedAt == 0L) homedAt = now
        // v0.23: sam się uczy – raz po bazowaniu, gdy gogle DK2 dają dane
        if (!calibrated(p) && !autoCalTried && !busy && imuOk() && now - homedAt > 4000 && !st.busy && st.emotion < 0) {
            autoCalTried = true; calibrate(); return
        }
        val auto = p.rxLvlAuto
        if (prevEmo >= 0 && st.emotion < 0 && (auto || p.rxLvlAfterEmo)) pendingAt = now + 800
        if (prevBusy && !st.busy && st.emotion < 0 && auto) pendingAt = now + 800      // po każdym ruchu (POSE, LOOK, LCD)
        prevEmo = st.emotion; prevBusy = st.busy
        if (pendingAt != 0L && now >= pendingAt && !st.busy && !busy) { pendingAt = 0L; lastIdleCheck = now; correct(false) }
        if ((auto || p.rxLvlIdle) && st.emotion < 0 && !st.busy && !busy && now - lastIdleCheck > 30000) {
            lastIdleCheck = now; correct(false, 2)
        }
    }

    /** nowe połączenie – pozwól znów na samodzielną kalibrację */
    fun onConnect() { autoCalTried = false; homedAt = 0L }
}
