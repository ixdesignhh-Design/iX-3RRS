package design.ix.imudisplaypro

import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Robot X „żyje” razem z aplikacją (v0.22, firmware v0.12) — iX AI Software
 * Co 100 ms przekazuje robotowi to, co dzieje się w telefonie:
 *  • asystent mówi  → TALK poziom głosu (głowa kiwa się w rytm),
 *  • asystent słucha → ATTN 1 (przechył jak zaciekawiony pies),
 *  • emocja asystenta → EMO z mniejszą amplitudą (płynie razem z rozmową),
 *  • twarz z kamery → GAZE x y (robot patrzy i wychyla się za człowiekiem),
 *  • twarz na ekranie sama wraca na środek, gdy robot stoi prosto (bez dryfu żyroskopu).
 * Sam ruch liczy robot – telefon podaje tylko „co się dzieje”.
 * v0.26 (firmware 0.16): rozmowa (przytakiwanie, myślenie, wdech), nastrój (energia/nuda, pora dnia),
 * własne zachowania (ziewanie, westchnienie, mucha, płetwa), powitania po nieobecności, przyzwyczajanie,
 * czujniki telefonu (stuk, podniesienie, potrząśnięcie, przechył, ręka przy brzuchu, światło, NFC), ruch w kadrze, dźwięki.
 */
object RobotLife {
    private val h = Handler(Looper.getMainLooper())
    private var prefs: Prefs? = null
    private var running = false
    private var talking = false
    private var attn = false
    private var lastEmo = -1
    private var lastGaze = 0L
    // v0.37: GAZE tylko przy zmianie (albo co 0,6 s), odpoczynek od gapienia się
    private var gzSentX = 999; private var gzSentY = 999; private var gzSentC = 999; private var gzSentAt = 0L
    /** v0.37: głowa właśnie śledzi (GAZE w ostatnich 2,5 s) – poziomowanie nie może tego „korygować” */
    fun gazeBusy() = System.currentTimeMillis() - gzSentAt < 2500 && (gzSentX != 0 || gzSentY != 0)
    private var gzLastX = 0; private var gzLastY = 0; private var gzStillSince = 0L; private var gazeRestUntil = 0L
    // v0.24: sen aplikacji ↔ sen robota
    @Volatile private var robotAsleep = false
    private var lastAppSleep = false
    /** robot zasnął / budzi się sam (EV SLEEP / EV WAKE – np. po zmroku, stuknięciu, „Sen” z przycisku) */
    fun onRobotSleep(sl: Boolean) {
        robotAsleep = sl; lastAppSleep = sl
        val p = prefs ?: return
        if (!p.rxSleepSync) return
        if (sl && RobotBus.s.state == RobotBus.ST_NONE) { RobotBus.s.state = RobotBus.ST_SLEEP; RobotBus.changed() }
        if (!sl && RobotBus.s.state == RobotBus.ST_SLEEP) { RobotBus.s.state = RobotBus.ST_NONE; RobotBus.changed() }
        if (!sl) { interact(); if (f("rxBehave")) h.postDelayed({ gest(5); chirp(Chirp.YAWN) }, 3500) }   // v0.26: po pobudce przeciąga się
    }

    // ------------------------------------------------------------------ v0.26
    private var lastSt = -1
    private var nextNod = 0L
    private var lastActivity = System.currentTimeMillis()
    private var nextBehave = System.currentTimeMillis() + 60_000
    private var lastMood = 0L
    private var energy = 0.8f; private var bored = 0f
    private var faceWas = false; private var lastFaceSave = 0L
    private var luxSlow = -1f; private var darkSince = 0L; private var sleptDark = false; private var lastShadow = 0L; private var lastLuxT = 0L
    private var lastMotionReact = 0L
    /** NFC: następna karta dostanie to imię */
    @Volatile var nfcLearnName: String? = null

    private fun f(k: String) = prefs?.flag(k) ?: false
    private fun live() = RobotX.state == RobotX.ConnState.CONNECTED && RobotX.homed
    fun interact() { lastActivity = System.currentTimeMillis() }
    private fun gest(n: Int, amp: Int = 100) {
        if (!live()) return
        RobotX.send("GEST $n $amp"); RobotBus.imuQuietUntil = System.currentTimeMillis() + 3000
    }
    private fun chirp(k: Int) { if (f("rxChirps")) Chirp.play(k) }
    /** oczy „śledzą muchę” razem z gestem 7 */
    private fun eyesFly() {
        val pts = floatArrayOf(0.5f, -0.5f, -0.3f, -0.6f, 0.7f, -0.3f, -0.6f, 0.1f, 0.2f, -0.2f)
        for (i in 0 until pts.size / 2) h.postDelayed({ RobotBus.robotLook(pts[i * 2], pts[i * 2 + 1]) }, i * 280L)
    }

    /** dotyk brzucha – szturchnięcie (firmware sam słabnie przy kolejnych i w końcu się złości) */
    fun onPoke() { interact(); if (live() && f("rxConvo")) { RobotX.cmdStartle(); RobotBus.imuQuietUntil = System.currentTimeMillis() + 2500 } }
    fun onTickle() { interact(); if (live() && f("rxConvo") && RobotX.status.emotion < 0) { RobotX.cmdEmoAmp(0, 60); chirp(Chirp.HAPPY) } }

    /** zdarzenia z czujników telefonu */
    private fun onPhone(ev: String) {
        val p = prefs ?: return
        val now = System.currentTimeMillis()
        if (ev.startsWith("NFC:")) {
            if (!p.flag("rxPhNfc")) return
            val id = ev.removePrefix("NFC:"); interact()
            val map = try { org.json.JSONObject(p.str("rxNfcMap", "{}")) } catch (_: Exception) { org.json.JSONObject() }
            val learn = nfcLearnName
            if (learn != null) {
                map.put(id, learn); p.setStr("rxNfcMap", map.toString()); nfcLearnName = null
                RobotBus.say("Zapamiętałem: $learn", 2000); chirp(Chirp.HAPPY); gest(1); return
            }
            val name = map.optString(id, "")
            when {
                name.isEmpty() -> { RobotBus.flashEmotion(1, 3000); RobotBus.say("Mniam! 😋", 1800); chirp(Chirp.HAPPY); if (live() && RobotX.status.emotion < 0) RobotX.cmdEmoAmp(0, 90) }
                name.lowercase().startsWith("tani") -> { RobotBus.say("Tańczymy!", 1500); if (live()) RobotX.cmdEmoAmp(9, 100) }
                name.lowercase().startsWith("sen") || name.lowercase().startsWith("śpij") -> { RobotBus.say("Dobranoc…", 1500); if (live()) RobotX.cmdSleep() }
                else -> { RobotBus.flashEmotion(1, 3000); RobotBus.say("Cześć, $name!", 2200); chirp(Chirp.HELLO); if (live() && RobotX.status.emotion < 0) RobotX.cmdEmoAmp(8, 80) }
            }
            return
        }
        when (ev) {
            "KNOCK" -> if (p.flag("rxPhImu")) { interact(); RobotBus.flashEmotion(4, 1200); chirp(Chirp.OOPS); if (live()) RobotX.cmdStartle() }
            "PICKUP" -> if (p.flag("rxPhImu")) { interact(); RobotBus.flashEmotion(4, 2500); RobotBus.say("Łoo!", 1500); chirp(Chirp.SURPRISE); gest(9) }
            "PUTDOWN" -> if (p.flag("rxPhImu")) { RobotBus.say("Uff.", 1200); chirp(Chirp.MHM); h.postDelayed({ gest(8) }, 400) }
            "SHAKE" -> if (p.flag("rxPhImu")) { interact(); RobotBus.flashState(RobotBus.ST_DIZZY, 2500); RobotBus.say("Kręci mi się w głowie…", 2200); gest(10) }
            "TILT" -> if (p.flag("rxPhImu")) { RobotBus.flashEmotion(4, 1500); chirp(Chirp.CURIOUS) }
            "NEAR" -> if (p.flag("rxPhProx") && now - lastActivity > 3000) { interact(); RobotBus.robotLook(0f, 0.6f); chirp(Chirp.CURIOUS); gest(11, 80) }
        }
    }

    fun start(ctx: Context) {
        prefs = Prefs(ctx.applicationContext)
        PhoneSense.onEvent = { onPhone(it) }
        lastEmo = RobotBus.s.emotion
        RobotLevel.onConnect()
        // v0.23: robot ma starszy firmware niż ten w aplikacji → podpowiedź
        h.postDelayed({
            if (RobotFlash.needsUpdate()) android.widget.Toast.makeText(ctx.applicationContext,
                "Robot ma firmware ${RobotX.firmwareVer}, w aplikacji jest ${RobotFlash.BUNDLED}. Ustawienia → Aktualizuj robota.", android.widget.Toast.LENGTH_LONG).show()
        }, 4000)
        if (!running) { running = true; h.post(tick) }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (RobotX.state != RobotX.ConnState.CONNECTED) { running = false; talking = false; attn = false; return }
            val p = prefs ?: return
            val now = System.currentTimeMillis()
            val st = try { RobotBus.effectiveState() } catch (_: Exception) { RobotBus.s.state }

            // --- mowa
            val speak = p.rxTalkMove && (st == RobotBus.ST_SPEAK || Ai.voiceLevel > 0.02f)
            if (speak) {
                val lvl = (Ai.voiceLevel * 160f).coerceIn(15f, 100f).roundToInt()
                RobotX.send("TALK $lvl"); talking = true
            } else if (talking) { RobotX.send("TALK 0"); talking = false }

            // --- słuchanie
            val listen = p.rxTalkMove && st == RobotBus.ST_LISTEN
            if (listen != attn) { attn = listen; RobotX.send("ATTN ${if (listen) 1 else 0}") }

            // --- emocja z asystenta (nie z przycisku) → ruch z mniejszą amplitudą
            val e = RobotBus.s.emotion
            if (e != lastEmo) {
                lastEmo = e
                if (p.rxTalkMove && now - RobotCtl.lastCtlEmoAt > 1500) {
                    val robotEmo = when (e) { 1 -> 0; 2 -> 3; 3 -> 4; 4 -> 2; else -> -1 }   // Radość, Smutek, Złość, Zdziwienie
                    if (robotEmo >= 0 && RobotX.status.emotion < 0) RobotX.cmdEmoAmp(robotEmo, 70)
                }
            }

            if (speak) interact()
            // --- v0.24: sen aplikacji (asystent, wyłącznik czasowy, noc) → robot chowa się / wychodzi
            if (p.rxSleepSync && RobotX.homed) {
                val appSleep = st == RobotBus.ST_SLEEP
                if (appSleep != lastAppSleep) {
                    lastAppSleep = appSleep
                    if (appSleep && !robotAsleep) RobotX.cmdSleep() else if (!appSleep && robotAsleep) RobotX.cmdWake()
                }
            }

            // --- patrzenie za człowiekiem / celem (kamera) – v0.37: prawdziwe kąty (headX/headY), nie wzmocnione wartości oczu
            //     (do 0.36 szło faceY × 250% → głowa stale w dół). Gdy cel stoi w miejscu > 8 s, robot na 5 s „odpuszcza”
            //     i sam się rozgląda (firmware: Życie), potem wraca do człowieka – nie gapi się jak zamrożony.
            if (p.rxFollowFace && now - RobotBus.faceSeen < 600 && now - lastGaze >= 150 && now > gazeRestUntil) {
                lastGaze = now
                val sx = if (p.rxGazeInv) -1f else 1f
                val gx = (RobotBus.headX * 100f * sx).roundToInt(); val gy = (RobotBus.headY * 100f).roundToInt()
                // v0.26: + bliskość (wielkość twarzy) → robot wychyla się do człowieka, za blisko – cofa się
                val close = (((RobotBus.faceSize - 0.10f) / 0.08f).coerceIn(-1f, 1f) * 100f).roundToInt()
                if (abs(gx - gzLastX) + abs(gy - gzLastY) > 12) { gzLastX = gx; gzLastY = gy; gzStillSince = now }
                if (now - gzStillSince > 8000 && !Vision.locked() && f("rxBehave")) { gazeRestUntil = now + 5000; gzStillSince = now + 5000 }
                else if (gx != gzSentX || gy != gzSentY || close != gzSentC || now - gzSentAt > 600) {
                    RobotX.send("GAZE $gx $gy $close"); gzSentX = gx; gzSentY = gy; gzSentC = close; gzSentAt = now
                }
            }

            // =========================== v0.26
            val face = now - RobotBus.faceSeen < 800
            // --- rozmowa: myślenie (wzrok w bok), wdech przed mową, skinienie na koniec, „mhm” przy słuchaniu
            if (f("rxConvo") && live()) {
                if (st != lastSt) {
                    if (st == RobotBus.ST_THINK) { gest(2); RobotBus.robotLook(0.6f, -0.5f) }
                    if (st == RobotBus.ST_SPEAK) gest(3)
                    if (lastSt == RobotBus.ST_SPEAK && st != RobotBus.ST_SPEAK) gest(14)
                    if (st == RobotBus.ST_LISTEN) nextNod = now + 2000
                }
                if (st == RobotBus.ST_LISTEN && now > nextNod && RobotX.status.emotion < 0) { gest(1, 80); nextNod = now + 2500 + (Math.random() * 2500).toLong() }
            }
            if (st == RobotBus.ST_LISTEN || st == RobotBus.ST_SPEAK || st == RobotBus.ST_THINK || face) interact()
            lastSt = st
            // --- powitanie po nieobecności (pamięta czas ostatniej twarzy, też po restarcie)
            if (face && !faceWas && f("rxGreet")) {
                val gone = now - p.long("rxLastFace")
                if (p.long("rxLastFace") > 0 && gone > 2 * 3600_000L) { RobotBus.say("Witaj z powrotem!", 2200); RobotBus.flashEmotion(1, 3000); chirp(Chirp.HELLO); if (live() && RobotX.status.emotion < 0) RobotX.cmdEmoAmp(8, 80) }
                else if (p.long("rxLastFace") > 0 && gone > 10 * 60_000L) { RobotBus.flashEmotion(1, 2000); chirp(Chirp.HAPPY); gest(1) }
            }
            if (face && now - lastFaceSave > 30_000) { lastFaceSave = now; p.setLong("rxLastFace", now) }
            if (!face && faceWas) p.setLong("rxLastFace", now)
            faceWas = face
            // --- v0.32: charakter – sam się odzywa / wygłupia, gdy ktoś jest obok (Humor: suwak „Gadatliwość”)
            Humor.tick(now, now - RobotBus.faceSeen < 120_000 || now - lastActivity < 300_000, st == RobotBus.ST_NONE && RobotX.status.emotion < 0 && !RobotX.status.busy && !talking)
            // --- nastrój: energia (pora dnia + kontakt), nuda (czas bez kontaktu) → co 10 s do robota
            val hr = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            val base = when (hr) { in 0..5 -> 0.25f; in 6..8 -> 0.5f; in 9..18 -> 0.85f; in 19..21 -> 0.6f; else -> 0.4f }
            energy = (base + if (now - lastActivity < 300_000) 0.15f else 0f).coerceIn(0f, 1f)
            bored = ((now - lastActivity) / 900_000f).coerceIn(0f, 1f)
            if (f("rxMood") && now - lastMood > 10_000) { lastMood = now; RobotX.send("MOOD ${(energy * 100).roundToInt()} ${(bored * 100).roundToInt()}") }
            // --- własne zachowania w oczekiwaniu
            if (f("rxBehave") && live() && now > nextBehave && st == RobotBus.ST_NONE && RobotX.status.emotion < 0 && !RobotX.status.busy && !talking) {
                val r = Math.random()
                when {
                    energy < 0.5f && r < 0.5 -> { gest(4); chirp(Chirp.YAWN); RobotBus.flashState(RobotBus.ST_TIRED, 2600) }
                    bored > 0.5f && r < 0.4 -> { gest(6); chirp(Chirp.SAD); RobotBus.flashEmotion(2, 2500) }
                    bored > 0.3f && energy >= 0.5f && r < 0.75 -> { gest(7); eyesFly(); chirp(Chirp.CURIOUS) }
                    else -> { gest(13); h.postDelayed({ RobotBus.robotLook(-0.7f, 0.6f) }, 300) }
                }
                nextBehave = now + ((90_000 + Math.random() * 90_000) / (0.5 + bored)).toLong()
            }
            // --- światło z telefonu: zmrok 1 min → sen, jasno → pobudka, nagły cień → zaciekawienie
            if (f("rxPhLight") && PhoneSense.lux >= 0 && now - lastLuxT >= 1000) {
                lastLuxT = now
                val lx = PhoneSense.lux
                luxSlow = if (luxSlow < 0) lx else luxSlow + (lx - luxSlow) * 0.15f
                if (luxSlow > 20f && lx < luxSlow * 0.35f && now - lastShadow > 20_000 && st != RobotBus.ST_SLEEP) { lastShadow = now; gest(12); chirp(Chirp.CURIOUS) }
                if (luxSlow < 3f) { if (darkSince == 0L) darkSince = now } else darkSince = 0L
                if (darkSince != 0L && now - darkSince > 60_000 && !sleptDark && RobotBus.s.state == RobotBus.ST_NONE && !talking) {
                    sleptDark = true; RobotBus.s.state = RobotBus.ST_SLEEP; RobotBus.changed()
                }
                if (sleptDark && luxSlow > 15f) { sleptDark = false; if (RobotBus.s.state == RobotBus.ST_SLEEP) { RobotBus.s.state = RobotBus.ST_NONE; RobotBus.changed(); h.postDelayed({ gest(5) }, 2500) } }
            }
            // --- ruch w kadrze (ktoś przechodzi, twarzy nie widać) → zerknięcie
            if (f("rxCamMotion") && !face && now - RobotBus.motionAt < 300 && now - lastMotionReact > 6000 && st == RobotBus.ST_NONE) {
                lastMotionReact = now
                RobotBus.robotLook(RobotBus.motionX, 0f)
                if (live()) RobotX.send("GAZE ${(RobotBus.motionX * 80f * (if (p.rxGazeInv) -1f else 1f)).roundToInt()} 0 0")
            }

            // --- twarz na ekranie: wraca na środek sama i płynnie (v0.23, w Imu.faceEuler)
            Imu.faceTau = if (p.rxAutoCenter) 4f else 0f
            h.postDelayed(this, 100)
        }
    }
}
