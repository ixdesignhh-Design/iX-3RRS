package design.ix.imudisplaypro

import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * v0.27 — wspólne „ciało” robota dla komend głosowych i asystenta AI — iX AI Software.
 * Taśma RGB (firmware 0.17: RGB/RGBQ/FLASH/CALM), patrzenie (oczy + głowa), gesty, płetwy, emocje całym ciałem,
 * powrót do „Życia”, diagnostyka i opis stanu robota.
 */
object RobotLight {
    /** nazwy kolorów → RGB (klucze bez polskich znaków, małe litery) */
    data class Named(val pl: String, val de: String, val r: Int, val g: Int, val b: Int)
    val COLORS = listOf(
        Named("czerwony", "rot", 255, 0, 0),
        Named("pomarańczowy", "orange", 255, 90, 0),
        Named("żółty", "gelb", 255, 190, 0),
        Named("zielony", "grün", 0, 255, 0),
        Named("turkusowy", "türkis", 0, 255, 170),
        Named("cyjan iX", "cyan", 0, 200, 255),
        Named("niebieski", "blau", 0, 50, 255),
        Named("granatowy", "dunkelblau", 20, 0, 120),
        Named("fioletowy", "lila", 150, 0, 255),
        Named("różowy", "rosa", 255, 30, 130),
        Named("biały", "weiß", 255, 255, 255))
    val FX_PL = listOf("stały", "oddech", "puls", "miganie", "tęcza")
    val SRC_PL = mapOf("CALM" to "spokój (oddech Życia)", "EMO" to "kolor emocji", "SLEEP" to "sen (granatowy)", "MAN" to "ustawiony ręcznie",
        "TALK" to "mowa (puls z głosem)", "LISTN" to "słuchanie (zieleń)", "OFF" to "wyłączone")

    // ostatnia odpowiedź „RGB r g b źródło efekt pozostało jasność tryb”
    @Volatile var r = 0; @Volatile var g = 0; @Volatile var b = 0
    @Volatile var src = ""; @Volatile var fx = -1; @Volatile var left = 0; @Volatile var pct = 70; @Volatile var mode = 1
    @Volatile var at = 0L
    // ostatni kolor ustawiony z aplikacji (gdy robot nie odpowiada)
    @Volatile var lastSetName = ""; @Volatile var lastSetAt = 0L

    fun parse(line: String) {
        val t = line.trim().split(' ')
        if (t.size < 5) return
        r = t[1].toIntOrNull() ?: 0; g = t[2].toIntOrNull() ?: 0; b = t[3].toIntOrNull() ?: 0
        src = t[4]; fx = t.getOrNull(5)?.toIntOrNull() ?: -1; left = t.getOrNull(6)?.toIntOrNull() ?: 0
        pct = t.getOrNull(7)?.toIntOrNull() ?: pct; mode = t.getOrNull(8)?.toIntOrNull() ?: mode
        at = System.currentTimeMillis()
    }

    /** najbliższa nazwa koloru (odległość w przestrzeni RGB, po normalizacji jasności) */
    fun nameOf(rr: Int, gg: Int, bb: Int, de: Boolean = false): String {
        val mx = maxOf(rr, gg, bb)
        if (mx < 8) return if (de) "aus" else "zgaszone"
        val k = 255f / mx
        val (x, y, z) = Triple(rr * k, gg * k, bb * k)
        val best = COLORS.minByOrNull { c ->
            val m2 = maxOf(c.r, c.g, c.b).coerceAtLeast(1); val q = 255f / m2
            val dx = x - c.r * q; val dy = y - c.g * q; val dz = z - c.b * q; sqrt(dx * dx + dy * dy + dz * dz)
        }!!
        return if (de) best.de else best.pl
    }

    /** kolor z tekstu: nazwa PL/DE albo #RRGGBB */
    fun parseColor(s: String): IntArray? {
        val t = VoiceCmd.norm(s).trim()
        Regex("#?([0-9a-f]{6})").find(t)?.let { val v = it.groupValues[1].toInt(16); return intArrayOf(v shr 16 and 255, v shr 8 and 255, v and 255) }
        for (c in COLORS) {
            val keys = listOf(VoiceCmd.norm(c.pl), VoiceCmd.norm(c.de))
            if (keys.any { k -> t.contains(k.split(' ')[0].take(5)) }) return intArrayOf(c.r, c.g, c.b)
        }
        val alt = mapOf("red" to 0, "orange" to 1, "yellow" to 2, "green" to 3, "cyan" to 5, "turquoise" to 4, "blue" to 6, "navy" to 7,
            "purple" to 8, "violet" to 8, "pink" to 9, "white" to 10, "czerwien" to 0, "zielen" to 3, "magenta" to 9, "morsk" to 4, "violett" to 8, "pink " to 9)
        for ((k, i) in alt) if (t.contains(k.trim())) { val c = COLORS[i]; return intArrayOf(c.r, c.g, c.b) }
        return null
    }

    /** ustaw kolor ręczny; sec = −1 → domyślny czas z ustawień (potem wraca do kolorów emocji) */
    fun set(rr: Int, gg: Int, bb: Int, fxi: Int = 0, sec: Int = -1) {
        val c = Ai.ctx; val s = if (sec >= 0) sec else (c?.let { Prefs(it).rgbSec } ?: 60)
        RobotX.send("RGB $rr $gg $bb ${fxi.coerceIn(0, 4)} $s")
        lastSetName = nameOf(rr, gg, bb); lastSetAt = System.currentTimeMillis()
        query(400)
    }
    fun auto() { RobotX.send("RGB AUTO"); query(300) }
    fun flash(rr: Int, gg: Int, bb: Int, ms: Int = 300) = RobotX.send("FLASH $rr $gg $bb $ms")
    fun on(v: Boolean) { RobotConfig.cfg["lit"] = if (v) 1f else 0f; RobotX.send("LIGHT ${if (v) 1 else 0} ${RobotConfig.ci("lpct", 70)}") }
    fun bright(delta: Int): Int {
        val v = (RobotConfig.ci("lpct", 70) + delta).coerceIn(5, 100)
        RobotConfig.cfg["lpct"] = v.toFloat(); RobotX.send("LIGHT 1 $v"); return v
    }

    private val main by lazy { Handler(Looper.getMainLooper()) }
    fun query(delay: Long = 0) { main.postDelayed({ RobotX.send("RGBQ") }, delay) }

    /** zapytaj robota i poczekaj na odpowiedź (wątek w tle!) */
    fun fetch(timeoutMs: Long = 800): Boolean {
        if (!RobotCtl.connected()) return false
        val t0 = System.currentTimeMillis(); RobotX.send("RGBQ")
        while (System.currentTimeMillis() - t0 < timeoutMs) { if (at >= t0) return true; Thread.sleep(40) }
        return false
    }

    fun describe(de: Boolean = false, fetchNow: Boolean = true): String {
        if (!RobotCtl.connected()) return if (de) "Licht: Roboter nicht verbunden." else "Światło: robot nie jest połączony."
        val fresh = if (fetchNow) fetch() else at > 0   // v0.28: bez czekania na wątku UI
        if (!fresh) return "Światło: brak odpowiedzi robota" + (if (lastSetName.isNotEmpty()) ", ostatnio ustawiony kolor: $lastSetName." else ".")
        val name = nameOf(r, g, b)
        val what = SRC_PL[src] ?: src
        val emo = if (src == "EMO" && fx in RobotCtl.EMO_NAMES.indices) " (${RobotCtl.EMO_NAMES[fx]})" else ""
        val eff = if (src == "MAN" && fx in FX_PL.indices) ", efekt ${FX_PL[fx]}" else ""
        val back = when { src == "MAN" && left > 0 -> ", za $left s wróci do kolorów emocji"; src == "MAN" && left < 0 -> ", trzymany do odwołania"; else -> "" }
        val strip = if (mode == 1) "taśma RGB" else "2 strefy jednokolorowe"
        return "Światło ($strip, jasność $pct%): $name [R$r G$g B$b], $what$emo$eff$back."
    }
}

object RobotActs {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private fun ctx(): Context? = Ai.ctx
    private fun prefs(): Prefs? = ctx()?.let { Prefs(it) }

    /** null = szyja gotowa; inaczej opis problemu */
    fun neckProblem(): String? = when {
        RobotX.state != RobotX.ConnState.CONNECTED -> "szyja robota nie jest połączona (kabel USB do płyty)."
        RobotFlash.busy -> "trwa aktualizacja programu robota."
        !RobotX.status.homed -> "robot nie jest zbazowany – najpierw bazowanie."
        else -> null
    }

    fun backMs(): Long = ((prefs()?.rxBackSec ?: 25).coerceAtLeast(0) * 1000L).let { if (it == 0L) 3_600_000L else it }

    // ---------------------------------------------------------------- patrzenie (oczy prowadzą, głowa za nimi)
    private var eyeX = 0f; private var eyeY = 0f; private var eyeUntil = 0L
    private val eyeHold = object : Runnable {
        override fun run() {
            if (System.currentTimeMillis() >= eyeUntil) return
            RobotBus.robotLook(eyeX, eyeY); main.postDelayed(this, 2500)
        }
    }
    private fun eyes(x: Float, y: Float, holdMs: Long) {
        eyeX = x; eyeY = y; eyeUntil = System.currentTimeMillis() + holdMs
        main.removeCallbacks(eyeHold); RobotBus.robotLook(x, y); main.postDelayed(eyeHold, 2500)
        RobotBus.imuQuietUntil = System.currentTimeMillis() + 2500
    }

    /**
     * dx: −1 lewo, 0, +1 prawo; dy: −1 góra, 0, +1 dół; amount w stopniach.
     * Bez talerza: oczy mocno w bok + przechył głowy w tę stronę. Z talerzem: dodatkowo obrót kopuły.
     */
    fun look(dx: Int, dy: Int, amount: Float = 12f, hold: Boolean = false): String {
        val p = prefs()
        val inv = if (p?.rxGazeInv == true) -1f else 1f
        val keepMs = if (hold) 3_600_000L else backMs()
        eyes(dx * 0.95f * inv, dy * 0.8f, keepMs)
        neckProblem()?.let { return "oczy patrzą, ale $it" }
        val a = amount.coerceIn(3f, 22f)
        val yawOn = p?.rxYawOn == true && RobotConfig.ci("yok", 1) != 0
        val nod = dy * a
        val tilt = dx * inv * (if (yawOn) a * 0.3f else a * 0.75f)
        val yaw = if (yawOn) dx * inv * a * 2.5f else 0f
        val dz = (p?.rxDzBase ?: 0) + (if (dy < 0) 3 else 0)
        main.post {
            if (RobotX.status.emotion >= 0) RobotX.cmdEmoStop()
            RobotX.cmdPose(nod, tilt, dz.toFloat(), yaw)
            RobotX.send("KEEP ${if (hold) 1 else 0}")
        }
        return "ok"
    }

    fun center() {
        val dz = prefs()?.rxDzBase ?: 0
        eyes(0f, 0f, 500)
        if (neckProblem() == null) main.post { RobotX.send("KEEP 0"); RobotX.cmdPose(0f, 0f, dz.toFloat(), 0f) }
    }

    /** rozejrzyj się: lewo → prawo → góra → środek */
    fun lookAround() {
        val seq = listOf(Triple(-1, 0, 900L), Triple(1, 0, 1300L), Triple(0, -1, 1000L), Triple(0, 0, 900L))
        var t = 0L
        for ((x, y, d) in seq) { main.postDelayed({ if (x == 0 && y == 0) center() else look(x, y, 14f) }, t); t += d }
    }

    fun keep(on: Boolean) { RobotX.send("KEEP ${if (on) 1 else 0}"); if (on) eyeUntil = System.currentTimeMillis() + 3_600_000L }

    /** „wróć”: wszystko do normalnego „Życia” – pozycja, kolor, mina */
    fun back() {
        RobotX.send("KEEP 0"); center(); RobotLight.auto()
        RobotBus.flashEmotion(0, 1); RobotBus.flashState(RobotBus.ST_NONE, 1)
        if (RobotBus.s.state != RobotBus.ST_SLEEP) { RobotBus.s.state = RobotBus.ST_NONE }
        RobotBus.s.emotion = 0; RobotBus.changed()
    }

    // ---------------------------------------------------------------- emocje całym ciałem (twarz + szyja + płetwy + światło z firmware)
    /** idx w kolejności firmware: 0 Radość … 11 Pobudka, 100 = pokaz */
    fun emo(idx: Int): String {
        RobotCtl.playEmo(idx)
        return neckProblem()?.let { "mina zmieniona, ale $it" } ?: "ok"
    }

    /** twarz: 0 neutral, 1 radość, 2 smutek, 3 złość, 4 zdziwienie → emocja ciała */
    fun faceEmotion(face: Int) {
        RobotBus.flashEmotion(face, backMs())
        val body = when (face) { 1 -> 0; 2 -> 3; 3 -> 4; 4 -> 2; else -> -1 }
        if (body >= 0 && neckProblem() == null && RobotX.status.emotion < 0) main.post { RobotX.cmdEmoAmp(body, 90) }
    }

    fun gesture(n: Int, amp: Int = 100): String {
        neckProblem()?.let { return it }
        main.post { RobotX.send("GEST $n $amp") }
        return "ok"
    }

    /** płetwy: wave_left, wave_right, flap, up, down
     *  v0.34: płetwy nie potrzebują bazowania szyi – bez bazowania ruch idzie samymi komendami FLAP
     *  (wcześniej „robot nie jest zbazowany” i płetwy w ogóle nie reagowały). */
    fun flaps(kind: String): String {
        if (RobotX.state != RobotX.ConnState.CONNECTED) return "płyta robota nie jest połączona (kabel USB)."
        if (RobotFlash.busy) return "trwa aktualizacja programu robota."
        if (RobotX.status.homed) {
            when (kind) {
                "wave_left", "wave" -> main.post { RobotX.send("GEST 15 100") }
                "wave_right" -> main.post { RobotX.send("GEST 16 100") }
                "flap" -> main.post { RobotX.send("GEST 17 100") }
                "up" -> main.post { RobotX.cmdFlap(120, 120, 400) }
                "down" -> main.post { RobotX.cmdFlap(12, 12, 400) }
                else -> return "nie znam ruchu płetw „$kind”"
            }
            return "ok"
        }
        // bez bazowania: sekwencja pozycji (lewa, prawa) co ~220 ms
        val seq: List<Pair<Int, Int>> = when (kind) {
            "wave_left", "wave" -> listOf(107 to 12, 57 to 12, 107 to 12, 57 to 12, 107 to 12, 12 to 12)
            "wave_right" -> listOf(12 to 107, 12 to 57, 12 to 107, 12 to 57, 12 to 107, 12 to 12)
            "flap" -> listOf(92 to 92, 32 to 32, 92 to 92, 32 to 32, 92 to 92, 12 to 12)
            "up" -> listOf(120 to 120)
            "down" -> listOf(12 to 12)
            else -> return "nie znam ruchu płetw „$kind”"
        }
        seq.forEachIndexed { i, (l, r) -> main.postDelayed({ RobotX.cmdFlap(l, r, 200) }, i * 220L) }
        if (seq.size > 1) main.postDelayed({ RobotX.send("FLAP FREE") }, seq.size * 220L + 300L)
        return "ok"
    }

    fun sleep() { main.removeCallbacks(resume); main.post { RobotX.cmdSleep(); RobotBus.s.state = RobotBus.ST_SLEEP; RobotBus.changed() } }
    fun wake() { main.post { RobotX.cmdWake(); if (RobotBus.s.state == RobotBus.ST_SLEEP) { RobotBus.s.state = RobotBus.ST_NONE; RobotBus.changed() } } }
    private val resume = Runnable { if (RobotCtl.connected() && RobotBus.s.state != RobotBus.ST_SLEEP) RobotX.send("LIFE ${if (prefs()?.rxLifeOn != false) 1 else 0}") }
    /** stop: zatrzymaj ruch; po czasie powrotu robot sam znów „żyje” */
    fun stop() { main.post { RobotX.cmdStop(); main.removeCallbacks(resume); main.postDelayed(resume, backMs().coerceAtMost(120_000L)) } }
    fun live() { main.post { RobotX.cmdLife(true); RobotX.send("KEEP 0") } }
    fun home() { main.post { RobotX.cmdQuickHome() } }

    fun speed(delta: Int): Int {
        val p = prefs() ?: return 100
        val v = (p.rxSpeedPct + delta).coerceIn(30, 160); p.rxSpeedPct = v; RobotX.cmdSpeed(v); return v
    }
    fun liveliness(delta: Int): Int {
        val p = prefs() ?: return 100
        val v = (p.rxLifeAmp + delta).coerceIn(20, 200); p.rxLifeAmp = v; RobotX.cmdLifeAmp(v); return v
    }
    fun faceFollow(on: Boolean) {
        val p = prefs() ?: return
        p.rxFollowFace = on
        if (on && RobotBus.s.gaze != 2) { RobotBus.s.gaze = 2; RobotBus.changed() }
    }

    // ---------------------------------------------------------------- stan i diagnostyka
    fun describe(): String {
        val sb = StringBuilder()
        val np = neckProblem()
        if (np != null) sb.append("Szyja: $np ") else {
            val s = RobotX.status
            val emo = if (s.emotion in RobotCtl.EMO_NAMES.indices) "gra emocję ${RobotCtl.EMO_NAMES[s.emotion]}" else if (s.emotion == 100) "pokaz WOW" else "spokojne Życie"
            sb.append("Szyja: firmware ${RobotX.firmwareVer}, głowa kiw ${s.nod.roundToInt()}°, przechył ${s.tilt.roundToInt()}°, wysokość ${s.dz.roundToInt()} mm" +
                (if (abs(s.yaw) > 1) ", obrót ${s.yaw.roundToInt()}°" else "") + ", $emo. ")
        }
        sb.append("Mina na oczach: ${RobotBus.EMOTIONS.getOrElse(RobotBus.effectiveEmotion()) { "?" }}, stan: ${RobotBus.STATES.getOrElse(RobotBus.effectiveState()) { "?" }}. ")
        sb.append(RobotLight.describe()).append(' ')
        val p = prefs()
        if (p != null) sb.append("Tryb głosu: ${if (p.voiceMode == 0) "Robot (bez AI)" else "AI"}, język ${p.voiceLang.uppercase()}, powrót do Życia po ${p.rxBackSec} s.")
        return sb.toString()
    }

    fun diagnose(): String {
        val sb = StringBuilder()
        when (RobotX.state) {
            RobotX.ConnState.CONNECTED -> sb.append("Połączenie z płytą działa, firmware ${RobotX.firmwareVer.ifEmpty { "?" }}. ")
            else -> { sb.append("Brak połączenia z płytą robota (${RobotX.errorMsg.ifEmpty { "kabel USB" }}). "); return sb.toString() }
        }
        val s = RobotX.status
        sb.append(if (s.homed) "Bazowanie wykonane. " else "Robot NIE jest zbazowany. ")
        val es = s.endstops
        val pressed = listOf("korba 1", "korba 2", "korba 3", "obrót").filterIndexed { i, _ -> es and (1 shl i) != 0 }
        sb.append(if (pressed.isEmpty()) "Żadna krańcówka nie jest wciśnięta. " else "Wciśnięte krańcówki: ${pressed.joinToString()}. ")
        sb.append("Korby: %.0f°, %.0f°, %.0f°. ".format(s.k1, s.k2, s.k3))
        val p = prefs()
        sb.append(if (p != null && RobotConfig.imuOn(p)) "Czujnik IMU w głowie prostuje głowę. " else "Prostowanie czujnikiem IMU wyłączone. ")
        if (p?.rxYawOn == true) sb.append(if (RobotConfig.ci("yok", 1) == 0) "Obrót kopuły wyłączony – brak krańcówki obrotu. " else "Obrót kopuły aktywny. ")
        else sb.append("Talerz obrotu nie jest zamontowany. ")
        if (RobotX.lastErr.isNotEmpty() && System.currentTimeMillis() - RobotX.lastErrAt < 10 * 60_000) sb.append("Ostatni błąd: ${RobotX.lastErr}. ")
        sb.append(VoskEar.statusText()).append('.')
        return sb.toString()
    }
}
