package design.ix.imudisplaypro

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.abs
import kotlin.random.Random

/** Ustawienia robota na biurku — iX AI Software */
class RobotSettings {
    var robotMode = false        // autostart z oczami po zadokowaniu
    var style = 0                // 0 Cyber iX, 1 Robot LED, 2 ludzkie, 3 kreskówkowe
    var emotion = 0              // 0 neutralny, 1 radość, 2 smutek, 3 złość, 4 zdziwienie
    var state = 0                // stan ręczny (RobotBus.STATES)
    var color = 0                // RobotBus.COLORS
    var eyes = 1                 // 1 oko na połówkę panelu albo 2 oczy
    var gaze = 2                 // 0 auto (rozglądanie), 1 IMU, 2 kamera (ludzie, przedmioty; bez nikogo – rozgląda się) – v0.37 domyślnie 2
    var faceMirror = false
    var autoBlink = true
    var reactions = true         // stuknięcie / potrząśnięcie
    var tapSens = 50             // 0..100
    var nightSleep = true
    var nightFrom = 22
    var nightTo = 7
    var nightDim = 30            // % persystencji w nocy
    var tempWarn = 45            // °C
    var eyeSize = 100            // % rozmiaru
    var eyeX = 0                 // przesunięcie środka oczu, % szerokości (-40..40)
    var eyeY = 0                 // % wysokości
    var eyeGap = 50              // odstęp między oczami przy „2 oczy” (20..80 %)
    var independent = true       // niezależne mruganie/ruchy przy 2 oczach (pełny tryb)
    var bounce = true            // odbijanie oczu po mocnym uderzeniu
    var imuFollow = true         // oczy trzymają pozycję w przestrzeni (jak myśliwiec)
    var imuGain = 100            // siła śledzenia ruchu, %
    var coreStyle = 0            // reaktor na brzuchu: 0 Cyber iX, 1 przemysłowy, 2 plazma, 3 turbina
    var mouthStyle = 0           // Mouth.STYLES
    var mouthDk2 = false         // usta na DK2 pod oczami
    var mouthBelly = true        // usta na górze brzucha
    var sound = true
    var volume = 80
    var weatherGps = false       // pogoda/przystanki z lokalizacji telefonu (inaczej Hamburg)
    // twarze 3D
    var f3Depth = 60             // głębia „okna 3D” (śledzenie głowy widza), %
    var f3Parallax = 60          // paralaksa z IMU, %
    var f3Gloss = 70             // połysk / odbicia, %
    var f3Realism = 70           // realizm (styl ludzki), %
    var f3Iris = 0               // Face3D.IRIS
    var f3Ambient = true         // światło otoczenia z czujnika
    var bellyMatch = true        // brzuch dopasowany do stylu twarzy
    var faceGain = 250           // wzmocnienie śledzenia twarzy, %
    var tapeFace = true          // magnetofon zamiast twarzy przy muzyce
    var tapeBelly = true         // deck na brzuchu przy muzyce
    var keepOnLock = true        // działaj przy zablokowanym telefonie
    var miniNotify = true        // Mini-X przynosi powiadomienia
    var miniSec = 25             // czas wizyty Mini-X, s
    var bellyStyle = 0           // 0 auto (wg twarzy), 1 klasyczny, 2..5 motywy 3D, 6 HUD (obraz), 7 Humanoid (obraz)
    // v0.26 – oczy (osobno dla każdego rodzaju oczu)
    var imuMode = 3              // 0 wył., 1 „Żywe” (przeciwnie do przechyłu, bezwładność, dobicie), 2 „Kulki” (grawitacja), 3 „Myśliwiec” (v0.36)
    var imuSpring = 55           // sprężystość / odbicie od krawędzi, %
    var imuInert = 50            // bezwładność (wolniej dogania), %
    var imuInv = false           // odwróć kierunek w poziomie
    var microSacc = true         // mikroruchy źrenic
    var lidFollow = true         // powieka podąża za spojrzeniem
    var blinkRate = 100          // częstość mrugania, %
    var sacRate = 100            // częstość rozglądania się oczami, %
    var emoStrength = 100        // wyrazistość emocji, %
    // v0.36 – „Myśliwiec” (imuMode 3): cały obraz oczu trzyma się świata jak HUD odrzutowca
    var jetYaw = 100             // siła przesuwu w poziomie (obrót głowy), %
    var jetPitch = 100           // siła przesuwu w pionie (kiwanie), %
    var jetLevel = 100           // poziomowanie – obraz trzyma horyzont przy przechyle, %
    var jetBank = 60             // przechył w zakręcie (jak samolot), %
    var jetInert = 35            // bezwładność, %
    var jetSpring = 45           // dobicie (przelot i powrót), %
    var jetReturn = 25           // powrót do środka: 0 = trzyma, 100 = szybko wraca, %
    var jetLead = 40             // przewidywanie ruchu (mniejsze opóźnienie), ms
    var jetDead = 5              // martwa strefa (drgania), 0,1°
    var jetG = 50                // przeciążenie – oczy spłaszczają się w ruchu, %
    var jetZoom = 30             // zbliżenie przy pochyleniu do przodu, %
    var jetTrail = 40            // smuga za oczami przy szybkim ruchu, %
    var jetPupils = true         // do tego żywe źrenice (fizyka „Żywe”)
    var jetInvY = false          // odwróć kierunek w pionie

    fun toJson() = JSONObject().apply {
        put("robotMode", robotMode); put("style", style); put("emotion", emotion); put("state", state)
        put("color", color); put("eyes", eyes); put("gaze", gaze); put("faceMirror", faceMirror)
        put("autoBlink", autoBlink); put("reactions", reactions); put("tapSens", tapSens)
        put("nightSleep", nightSleep); put("nightFrom", nightFrom); put("nightTo", nightTo); put("nightDim", nightDim)
        put("tempWarn", tempWarn); put("eyeSize", eyeSize); put("eyeX", eyeX); put("eyeY", eyeY)
        put("eyeGap", eyeGap); put("independent", independent); put("bounce", bounce)
        put("imuFollow", imuFollow); put("imuGain", imuGain); put("coreStyle", coreStyle)
        put("mouthStyle", mouthStyle); put("mouthDk2", mouthDk2); put("mouthBelly", mouthBelly)
        put("sound", sound); put("volume", volume); put("weatherGps", weatherGps)
        put("f3Depth", f3Depth); put("f3Parallax", f3Parallax); put("f3Gloss", f3Gloss); put("f3Realism", f3Realism)
        put("f3Iris", f3Iris); put("f3Ambient", f3Ambient); put("bellyMatch", bellyMatch); put("bellyStyle", bellyStyle); put("miniNotify", miniNotify); put("miniSec", miniSec); put("faceGain", faceGain); put("tapeFace", tapeFace); put("tapeBelly", tapeBelly); put("keepOnLock", keepOnLock)
        put("imuMode", imuMode); put("imuSpring", imuSpring); put("imuInert", imuInert); put("imuInv", imuInv); put("microSacc", microSacc)
        put("lidFollow", lidFollow); put("blinkRate", blinkRate); put("sacRate", sacRate); put("emoStrength", emoStrength)
        put("jetYaw", jetYaw); put("jetPitch", jetPitch); put("jetLevel", jetLevel); put("jetBank", jetBank); put("jetInert", jetInert)
        put("jetSpring", jetSpring); put("jetReturn", jetReturn); put("jetLead", jetLead); put("jetDead", jetDead); put("jetG", jetG)
        put("jetZoom", jetZoom); put("jetTrail", jetTrail); put("jetPupils", jetPupils); put("jetInvY", jetInvY)
    }

    fun fromJson(j: JSONObject) {
        robotMode = j.optBoolean("robotMode", robotMode); style = j.optInt("style", style); emotion = j.optInt("emotion", emotion)
        state = j.optInt("state", state).let { if (it == RobotBus.ST_SPEAK || it == RobotBus.ST_LISTEN || it == RobotBus.ST_THINK) RobotBus.ST_NONE else it }   // v0.30: „mówi” zapisane na stałe = głuchy robot
        color = j.optInt("color", color); eyes = j.optInt("eyes", eyes); gaze = j.optInt("gaze", gaze)
        faceMirror = j.optBoolean("faceMirror", faceMirror); autoBlink = j.optBoolean("autoBlink", autoBlink)
        reactions = j.optBoolean("reactions", reactions); tapSens = j.optInt("tapSens", tapSens)
        nightSleep = j.optBoolean("nightSleep", nightSleep); nightFrom = j.optInt("nightFrom", nightFrom)
        nightTo = j.optInt("nightTo", nightTo); nightDim = j.optInt("nightDim", nightDim); tempWarn = j.optInt("tempWarn", tempWarn)
        eyeSize = j.optInt("eyeSize", eyeSize); eyeX = j.optInt("eyeX", eyeX); eyeY = j.optInt("eyeY", eyeY)
        eyeGap = j.optInt("eyeGap", eyeGap); independent = j.optBoolean("independent", independent); bounce = j.optBoolean("bounce", bounce)
        imuFollow = j.optBoolean("imuFollow", imuFollow); imuGain = j.optInt("imuGain", imuGain); coreStyle = j.optInt("coreStyle", coreStyle)
        mouthStyle = j.optInt("mouthStyle", mouthStyle); mouthDk2 = j.optBoolean("mouthDk2", mouthDk2); mouthBelly = j.optBoolean("mouthBelly", mouthBelly)
        sound = j.optBoolean("sound", sound); volume = j.optInt("volume", volume); weatherGps = j.optBoolean("weatherGps", weatherGps)
        f3Depth = j.optInt("f3Depth", f3Depth); f3Parallax = j.optInt("f3Parallax", f3Parallax); f3Gloss = j.optInt("f3Gloss", f3Gloss)
        f3Realism = j.optInt("f3Realism", f3Realism); f3Iris = j.optInt("f3Iris", f3Iris); f3Ambient = j.optBoolean("f3Ambient", f3Ambient)
        bellyMatch = j.optBoolean("bellyMatch", bellyMatch); bellyStyle = j.optInt("bellyStyle", bellyStyle); miniNotify = j.optBoolean("miniNotify", miniNotify); miniSec = j.optInt("miniSec", miniSec); faceGain = j.optInt("faceGain", faceGain); tapeFace = j.optBoolean("tapeFace", tapeFace); tapeBelly = j.optBoolean("tapeBelly", tapeBelly); keepOnLock = j.optBoolean("keepOnLock", keepOnLock)
        // v0.26: stare „śledzenie ruchu jak myśliwiec” → tryb „Żywe”
        imuMode = j.optInt("imuMode", if (j.has("imuMode")) imuMode else if (j.optBoolean("imuFollow", imuFollow)) 1 else 0)
        imuSpring = j.optInt("imuSpring", imuSpring); imuInert = j.optInt("imuInert", imuInert); imuInv = j.optBoolean("imuInv", imuInv)
        microSacc = j.optBoolean("microSacc", microSacc); lidFollow = j.optBoolean("lidFollow", lidFollow)
        blinkRate = j.optInt("blinkRate", blinkRate); sacRate = j.optInt("sacRate", sacRate); emoStrength = j.optInt("emoStrength", emoStrength)
        jetYaw = j.optInt("jetYaw", jetYaw); jetPitch = j.optInt("jetPitch", jetPitch); jetLevel = j.optInt("jetLevel", jetLevel)
        jetBank = j.optInt("jetBank", jetBank); jetInert = j.optInt("jetInert", jetInert); jetSpring = j.optInt("jetSpring", jetSpring)
        jetReturn = j.optInt("jetReturn", jetReturn); jetLead = j.optInt("jetLead", jetLead); jetDead = j.optInt("jetDead", jetDead)
        jetG = j.optInt("jetG", jetG); jetZoom = j.optInt("jetZoom", jetZoom); jetTrail = j.optInt("jetTrail", jetTrail)
        jetPupils = j.optBoolean("jetPupils", jetPupils); jetInvY = j.optBoolean("jetInvY", jetInvY)
    }
}

/**
 * Mózg robota (bez AI): emocje, stany, reakcje na IMU, sen w nocy, temperatura, bateria,
 * kierunek patrzenia (rozglądanie / IMU / twarz z kamery). — iX AI Software
 */
object RobotBus {
    val STYLES = listOf("Cyber iX", "Robot LED") + Face3D.NAMES + Skins.NAMES
    val EMOTIONS = listOf("Neutralny", "Radość", "Smutek", "Złość", "Zdziwienie")
    // stany: 0 brak (czuwa), 1 sen, 2 ładowanie, 3 skanowanie, 4 błąd, 5 słucha, 6 mówi, 7 zawroty, 8 gorąco, 9 myśli, 10 zmęczony
    val STATES = listOf("Czuwa", "Sen", "Ładowanie", "Skanowanie", "Błąd", "Słucha", "Mówi", "Zawroty", "Gorąco", "Myśli", "Zmęczony", "Śmiech", "Ból")
    const val ST_NONE = 0; const val ST_SLEEP = 1; const val ST_CHARGING = 2; const val ST_SCAN = 3; const val ST_ERROR = 4
    const val ST_LISTEN = 5; const val ST_SPEAK = 6; const val ST_DIZZY = 7; const val ST_HOT = 8; const val ST_THINK = 9; const val ST_TIRED = 10
    const val ST_LAUGH = 11; const val ST_PAIN = 12
    val COLORS = intArrayOf(0xFF40C4FF.toInt(), 0xFF34C759.toInt(), 0xFFFFD60A.toInt(), 0xFFFF453A.toInt(), 0xFFBF5AF2.toInt(), 0xFFE6E8EC.toInt(), 0xFFFF9F0A.toInt())
    val BELLY_STYLES = listOf("Auto (wg twarzy)", "Klasyczny iX", "Obiektyw", "Pixar", "Hologram", "Ludzki", "HUD Obiektyw", "Humanoid", "Boombox")
    val CORE_STYLES = listOf("Cyber iX", "Przemysłowy", "Plazma", "Turbina")
    val COLOR_NAMES = listOf("Niebieski", "Zielony", "Żółty", "Czerwony", "Fiolet", "Srebrny", "Pomarańcz")

    val s = RobotSettings()
    private var ctx: Context? = null
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<() -> Unit>()

    // stany chwilowe (reakcje)
    @Volatile private var tempState = 0
    @Volatile private var tempStateUntil = 0L
    @Volatile private var tempEmotion = -1
    @Volatile private var tempEmotionUntil = 0L
    @Volatile private var autoState = 0
    @Volatile private var awakeUntil = 0L

    // kierunek patrzenia z kamery (-1..1)
    @Volatile var faceX = 0f
    @Volatile var faceY = 0f
    @Volatile var faceSeen = 0L
    @Volatile var headX = 0f; @Volatile var headY = 0f   // v0.37: dla GŁOWY robota (GAZE): 1 = 25° obrotu / 15° kiwnięcia
    @Volatile var realFaceAt = 0L       // v0.36: kiedy ostatnio była prawdziwa twarz (nie sylwetka / przedmiot)
    @Volatile var faceStatus = "wyłączone"
    // v0.26
    @Volatile var faceSize = 0f          // odległość oczu / szerokość obrazu (większa = bliżej)
    @Volatile var motionX = 0f           // ruch w kadrze (bez twarzy): −1..1
    @Volatile var motionAt = 0L
    @Volatile var imuQuietUntil = 0L     // własny ruch robota – nie traktuj DK2 jak stuknięcia

    fun init(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext
        try { sp()?.getString("robot", null)?.let { s.fromJson(JSONObject(it)) } } catch (_: Exception) {}
        if (Prefs(c).flag("webOn")) WebServer.start(c)   // v0.40: strona WWW robota
        profStyle = s.style
        // v0.36: powrót „Myśliwca” – raz włącz go we wszystkich rodzajach oczu (potem wybór użytkownika zostaje)
        sp()?.let { p ->
            if (!p.getBoolean("jet36", false)) {
                val e = p.edit()
                if (s.imuMode != 0) s.imuMode = 3
                p.all.keys.filter { it.startsWith("eyeProf_") }.forEach { k ->
                    try { val j = JSONObject(p.getString(k, "{}") ?: "{}"); if (j.optInt("imuMode", 1) != 0) { j.put("imuMode", 3); e.putString(k, j.toString()) } } catch (_: Exception) {}
                }
                e.putString("robot", s.toJson().toString()).putBoolean("jet36", true).apply()
            }
            // v0.37: raz – oczy śledzą ludzi (kamera) i Myśliwiec, wspólne dla wszystkich oczu
            // v0.39: raz – automatyczne poziomowanie wyłączone (sumowało błędy pomiaru → głowa po chwili opadała)
            if (!p.getBoolean("lvl39", false)) {
                p.edit().putBoolean("rxLvlAuto", false).putBoolean("rxLvlIdle", false).putBoolean("rxLvlAfterEmo", false).putBoolean("lvl39", true).apply()
            }
            if (!p.getBoolean("gaze37", false)) {
                s.gaze = 2; if (s.imuMode == 0 || s.imuMode == 1) s.imuMode = 3; if (s.faceGain > 300) s.faceGain = 250
                p.edit().putString("robot", s.toJson().toString()).putBoolean("gaze37", true).apply()
            }
        }
        PhoneSense.start(c)   // v0.26: czujniki telefonu (ciało robota)
        SoundFx.init(c); Haptic.init(c); Transit.init(c); Notif.init(c); Ai.init(c); Pamiec.init(c); VoskEar.apply(c); Face3D.init(c); Skins.init(c); Music.init(c); SleepBus.init(c); FaceId.init(c); VisionCfg.init(c)
        applyAudio()
        bkSt = s.state; bkEmo = s.emotion
        main.postDelayed(backTick, 1000)
    }

    // v0.27: ustawiona ręcznie mina / stan nie trzyma się „kurczowo” – po rxBackSec wraca do normalnego
    private var bkSt = 0; private var bkEmo = 0; private var stAt = 0L; private var emoAt = 0L
    private val backTick = object : Runnable {
        override fun run() {
            main.postDelayed(this, 1000)
            val c = ctx ?: return
            val sec = Prefs(c).rxBackSec; if (sec <= 0) return
            val now = System.currentTimeMillis(); var ch = false
            if (s.state != ST_NONE && s.state != ST_SLEEP && s.state != ST_CHARGING && now - stAt > sec * 1000L) { s.state = ST_NONE; ch = true }
            if (s.emotion != 0 && now - emoAt > sec * 1000L) { s.emotion = 0; ch = true }
            if (ch) changed()
        }
    }

    fun applyAudio() { SoundFx.enabled = s.sound; SoundFx.volume = s.volume / 100f; Sky.useGps = s.weatherGps }

    // ---------------------------------------------------------------- usta: poziom otwarcia z komunikatu
    /** 0..1 — samogłoski otwierają usta bardziej; po napisaniu komunikatu usta się zamykają. */
    fun mouthLevel(t: Float): Float {
        // prawdziwy głos (AI / TTS): usta wg głośności dźwięku
        if (Ai.voiceLevel > 0.01f || effectiveState() == ST_SPEAK) return (Ai.voiceLevel * 1.6f).coerceIn(0f, 1f)
        if (speechQuiet) return 0f
        if (!speechVisible()) return 0f
        val msg = speech
        val idx = ((System.currentTimeMillis() - speechStart) / 35L).toInt()
        if (idx >= msg.length + 6) return 0f
        val ch = msg.getOrNull(idx.coerceAtMost(msg.length - 1))?.lowercaseChar() ?: ' '
        val base = when {
            ch in "aąeęoóuyi" -> 0.95f; ch.isLetter() -> 0.5f; ch == ' ' -> 0.12f; else -> 0.3f
        }
        val tail = if (idx >= msg.length) (1f - (idx - msg.length) / 6f).coerceIn(0f, 1f) else 1f
        return (base * (0.8f + 0.2f * kotlin.math.sin(t * 30f))) * tail
    }

    // ---------------------------------------------------------------- informacje na DK2 (odjazdy, pogoda)
    private var infoRestore = -1
    private var infoUntil = 0L
    /** Pokaż na DK2 źródło [src] przez [ms] ms, potem wróć do poprzedniego (np. oczu). */
    fun showOnDk2(src: Int, ms: Long = 20_000) {
        if (infoUntil == 0L) infoRestore = StageBus.s.source
        StageBus.s.source = src; StageBus.changed()
        infoUntil = System.currentTimeMillis() + ms
        SoundFx.play(SoundFx.INFO)
    }

    private fun sp() = ctx?.getSharedPreferences("ix_robot", Context.MODE_PRIVATE)

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    // v0.26: KAŻDY RODZAJ OCZU MA WŁASNE USTAWIENIA (rozmiar, położenie, odstęp, kolor, patrzenie, IMU, mruganie…)
    // v0.37: patrzenie, śledzenie, IMU i Myśliwiec są WSPÓLNE dla wszystkich oczu (do 0.36 osobno – w części oczu
    //        śledzenie było wyłączone i trzeba było szukać). Osobno zostaje tylko wygląd (rozmiar, położenie, kolor, 3D, usta).
    private val EYE_KEYS = listOf("eyes", "color", "autoBlink", "eyeSize", "eyeX", "eyeY", "eyeGap", "independent",
        "bounce", "microSacc", "lidFollow", "blinkRate", "sacRate", "emoStrength",
        "f3Depth", "f3Parallax", "f3Gloss", "f3Realism", "f3Iris", "f3Ambient", "mouthStyle")   // v0.39: mouthDk2 wspólne – wyłączone usta znikają ze WSZYSTKICH twarzy
    private var profStyle = -1
    private fun saveProfile(style: Int) {
        val all = s.toJson(); val j = JSONObject()
        EYE_KEYS.forEach { k -> if (all.has(k)) j.put(k, all.get(k)) }
        sp()?.edit()?.putString("eyeProf_$style", j.toString())?.apply()
    }
    /** zmiana stylu → zapisz ustawienia poprzednich oczu i wczytaj ustawienia nowych */
    fun syncProfile() {
        if (profStyle < 0) { profStyle = s.style; return }
        if (profStyle != s.style) {
            val newStyle = s.style
            s.style = profStyle; saveProfile(profStyle); s.style = newStyle   // wartości w s należą jeszcze do poprzednich oczu
            try { sp()?.getString("eyeProf_$newStyle", null)?.let { val j = JSONObject(it); val keep = JSONObject(); EYE_KEYS.forEach { k -> if (j.has(k)) keep.put(k, j.get(k)) }; s.fromJson(keep) } } catch (_: Exception) {}
            profStyle = newStyle
        }
        saveProfile(s.style)
    }

    fun changed() {
        val now = System.currentTimeMillis()
        if (s.state != bkSt) { bkSt = s.state; stAt = now }
        if (s.emotion != bkEmo) { bkEmo = s.emotion; emoAt = now }
        syncProfile()
        sp()?.edit()?.putString("robot", s.toJson().toString())?.apply()
        main.post { listeners.toList().forEach { it() } }
    }

    /** Krótka reakcja: stan na [ms] milisekund. */
    fun flashState(st: Int, ms: Long) { tempState = st; tempStateUntil = System.currentTimeMillis() + ms }
    fun flashEmotion(e: Int, ms: Long) { tempEmotion = e; tempEmotionUntil = System.currentTimeMillis() + ms }

    fun effectiveState(): Int {
        val now = System.currentTimeMillis()
        if (now < tempStateUntil) return tempState
        if (s.state != ST_NONE) return s.state
        return autoState
    }

    fun effectiveEmotion(): Int {
        if (System.currentTimeMillis() < tempEmotionUntil) return tempEmotion
        return s.emotion
    }

    fun color(): Int = when (effectiveState()) {
        ST_ERROR, ST_PAIN -> 0xFFFF453A.toInt()
        ST_HOT -> 0xFFFF6B3A.toInt()
        else -> COLORS[s.color.coerceIn(0, COLORS.size - 1)]
    }

    /** Kolor rdzenia na brzuchu wg emocji / stanu. */
    fun coreColor(): Int = when (effectiveState()) {
        ST_ERROR, ST_PAIN -> 0xFFFF453A.toInt()
        ST_HOT -> 0xFFFF6B3A.toInt()
        ST_SLEEP -> 0xFF3A4A7A.toInt()
        ST_LAUGH -> 0xFFFFD60A.toInt()
        else -> when (effectiveEmotion()) {
            1 -> 0xFFFFD60A.toInt(); 2 -> 0xFF4A7BFF.toInt(); 3 -> 0xFFFF453A.toInt(); 4 -> 0xFFBF5AF2.toInt()
            else -> COLORS[s.color.coerceIn(0, COLORS.size - 1)]
        }
    }

    // ---------------------------------------------------------------- mowa (dymek), dotyk brzucha, odbijanie

    @Volatile var speech = ""
    @Volatile var speechUntil = 0L
    @Volatile var speechStart = 0L
    fun say(text: String, ms: Long = 2500) { speechQuiet = false; speech = text; speechStart = System.currentTimeMillis(); speechUntil = speechStart + ms + text.length * 35L; lastTalkIdx = -1 }
    private var lastTalkIdx = -1
    /** Dymek bez piknięć — gdy mówi prawdziwy głos (AI / czytanie powiadomień). */
    @Volatile var speechQuiet = false
    fun sayQuiet(text: String, ms: Long = 3000) { say(text, ms); speechQuiet = true }
    fun speechVisible() = System.currentTimeMillis() < speechUntil

    @Volatile var touchX = 0f
    @Volatile var touchY = 1f
    @Volatile var touchUntil = 0L
    /** Oczy patrzą tam, gdzie dotknięto brzucha (x: -1..1 lewo/prawo, y: dół). */
    fun lookAtTouch(x: Float, y: Float = 1f) { touchX = x.coerceIn(-1f, 1f); touchY = y.coerceIn(-1f, 1f); touchUntil = System.currentTimeMillis() + 1500 }
    fun touchActive() = System.currentTimeMillis() < touchUntil

    @Volatile var bounceSeq = 0
    @Volatile var bounceForce = 0f
    @Volatile var bounceUntil = 0L
    fun startBounce(force: Float) { bounceForce = force; bounceUntil = System.currentTimeMillis() + 3200; bounceSeq++ }

    /** Reakcja na siłę uderzenia w płytkę (m/s² ponad tło). */
    fun onHit(f: Float) {
        val now = System.currentTimeMillis()
        if (autoState == ST_SLEEP) awakeUntil = now + 60_000
        when {
            f < 4f -> { flashEmotion(1, 1600); say("Miło 🙂", 1600); SoundFx.play(SoundFx.PURR, 0.7f) }
            f < 14f -> { flashEmotion(4, 1300); say("Hej!", 1300); SoundFx.play(SoundFx.POKE) }
            else -> {
                // krótki błysk bólu, potem te same oczy zmniejszają się i odbijają od krawędzi
                flashState(ST_PAIN, 450)
                SoundFx.play(SoundFx.OUCH)
                say(if (f > 28f) "AŁA! To bardzo boli!" else "Ała! To boli!", 3000)
                if (s.bounce) main.postDelayed({ startBounce(f); flashEmotion(4, 3300); SoundFx.play(SoundFx.BOING) }, 450)
                if (s.bounce) for (k in 1..3) main.postDelayed({ SoundFx.play(SoundFx.BOING, 0.5f, 1f + k * 0.15f) }, 450L + k * 700L)
                main.postDelayed({ flashState(ST_DIZZY, 1800); flashEmotion(3, 4500); SoundFx.play(SoundFx.DIZZY) }, if (s.bounce) 3800 else 1500)
            }
        }
        HmdBus.log("Robot: uderzenie %.1f m/s²".format(f))
    }

    /** Łaskotanie brzucha. */
    fun onTickle() { flashState(ST_LAUGH, 2200); flashEmotion(1, 3500); say("Hahaha! Łaskocze!", 2200); SoundFx.play(SoundFx.GIGGLE); RobotLife.onTickle() }
    /** Szturchnięcie brzucha. */
    fun onPoke() { flashEmotion(4, 1300); say("Hej!", 1200); SoundFx.play(SoundFx.POKE); RobotLife.onPoke() }
    /** Głaskanie brzucha. */
    fun onStroke() { flashEmotion(1, 2000); if (!speechVisible()) { say("Mrr… miło", 1500); SoundFx.play(SoundFx.PURR) } }

    fun faceActive() = (s.gaze == 2 || Vision.locked()) && System.currentTimeMillis() - faceSeen < 2500   // v0.36: „patrz na to” zawsze

    // ---------------------------------------------------------------- pętla mózgu (w usłudze)

    private var running = false
    private var lastState = 0
    private var lastTaps = 0
    private var dimmed = false
    private var lastAiTap = 0L
    private var lastStyle = -1
    private var lastEmo = -1

    fun start(c: Context) {
        init(c)
        if (running) return
        running = true
        lastTaps = Imu.tapCount
        main.post(tick)
    }

    fun stop() {
        running = false
        main.removeCallbacks(tick)
        if (dimmed) { dimmed = false; Dk2Ctl.useNight(false) }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.currentTimeMillis()
            // style 3D: animacja i dźwięk startu przy zmianie stylu (i przy starcie), dźwięk emocji
            if (s.style != lastStyle) {
                if (lastStyle >= 0 && profStyle != s.style) { syncProfile(); main.post { listeners.toList().forEach { it() } } }
                lastStyle = s.style
                if (Face3D.is3D(s.style)) { Face3D.intro(); Face3D.startSound(s.style) }
                if (Skins.isSkin(s.style)) { Skins.trim(s.style); SoundFx.play(if (s.style == Skins.HUD) SoundFx.LENS_START else SoundFx.STARTUP) }
                Face3D.updateLight()
            }
            val emoNow = effectiveEmotion()
            if (emoNow != lastEmo) { if (lastEmo >= 0 && Face3D.is3D(s.style)) Face3D.emotionSound(s.style); if (lastEmo >= 0) blinkSeq++; lastEmo = emoNow }   // v0.26: mrugnięcie przy zmianie emocji
            // reakcje na IMU
            // v0.26: robot sam się rusza (emocja, gest, spojrzenie) → IMU w DK2 widzi ruch głowy, a to nie stuknięcie
            val ownMove = RobotX.state == RobotX.ConnState.CONNECTED && (now < imuQuietUntil || RobotX.status.busy || RobotX.status.emotion >= 0)
            if (ownMove) lastTaps = Imu.tapCount
            if (s.reactions && Imu.samples > 0 && !ownMove) {
                Imu.tapThreshold = 0.8f + (100 - s.tapSens) * 0.05f
                val taps = Imu.tapCount
                if (taps != lastTaps) {
                    lastTaps = taps
                    val f = Imu.lastTapStrength
                    // lekkie stuknięcie = rozmowa z AI (jeśli włączone), mocne = reakcja
                    if (AiConfig.enabled && AiConfig.tapToTalk && AiConfig.backend != AiConfig.OFF && f < 14f && now - lastAiTap > 1200) { lastAiTap = now; Ai.toggle() }
                    else onHit(f)
                }
                if (Imu.shakeLevel > 3.5f && effectiveState() != ST_DIZZY && effectiveState() != ST_PAIN) {
                    flashState(ST_DIZZY, 2500); say("Kręci mi się w głowie…", 2500); SoundFx.play(SoundFx.DIZZY)
                }
            } else lastTaps = Imu.tapCount
            // stan automatyczny: sen w nocy, gorąco, zmęczenie (bateria)
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val night = s.nightSleep && inNight(hour) && now > awakeUntil
            autoState = when {
                Imu.temp > s.tempWarn -> ST_HOT
                night -> ST_SLEEP
                batteryLow() -> ST_TIRED
                else -> ST_NONE
            }
            // przyciemnienie ekranu DK2 w nocy
            if (night != dimmed) { dimmed = night; Dk2Ctl.useNight(night) }
            // dźwięki przy zmianie stanu
            val es = effectiveState()
            if (es != lastState) {
                when (es) {
                    ST_SLEEP -> SoundFx.play(SoundFx.SLEEP); ST_SCAN -> SoundFx.play(SoundFx.SCAN)
                    ST_HOT, ST_ERROR -> SoundFx.play(SoundFx.ALERT); ST_THINK -> SoundFx.play(SoundFx.SERVO, 0.6f)
                    ST_CHARGING -> SoundFx.play(SoundFx.BEEP)
                    ST_NONE -> if (lastState == ST_SLEEP) SoundFx.play(SoundFx.WAKE)
                }
                lastState = es
            }
            // „mowa” sci-fi przy pisaniu komunikatu (co ~3 znaki)
            if (speechVisible() && !speechQuiet) {
                val idx = ((now - speechStart) / 35L).toInt()
                if (idx < speech.length && idx / 3 != lastTalkIdx) { lastTalkIdx = idx / 3; if (speech.getOrNull(idx)?.isLetter() == true) SoundFx.talk() }
            }
            // koniec czasowego pokazu informacji na DK2
            if (infoUntil != 0L && now > infoUntil) {
                infoUntil = 0L
                if (infoRestore >= 0 && (StageBus.s.source == 9 || StageBus.s.source == 10 || StageBus.s.source == 11)) { StageBus.s.source = infoRestore; StageBus.changed() }
            }
            main.postDelayed(this, 40)
        }
    }

    private fun inNight(h: Int): Boolean =
        if (s.nightFrom <= s.nightTo) h >= s.nightFrom && h < s.nightTo else h >= s.nightFrom || h < s.nightTo

    private var batCheck = 0L
    private var batLow = false
    private fun batteryLow(): Boolean {
        val now = System.currentTimeMillis()
        if (now - batCheck > 30_000) {
            batCheck = now
            val c = ctx ?: return false
            val i = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) ?: 100
            val plugged = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            batLow = level < 15 && !plugged
        }
        return batLow
    }

    /** Podłączenie ładowarki — krótka animacja ładowania. */
    fun onPowerConnected() { flashState(ST_CHARGING, 4000) }

    // losowe rozglądanie
    private var nextSaccade = 0L
    private var sacX = 0f
    private var sacY = 0f
    // v0.24: OCZY PROWADZĄ – robot zapowiada spojrzenie (EV LOOK), oczy skaczą od razu, a gdy głowa dojedzie,
    // oczy wracają bliżej środka (jak u człowieka: głowa przejmuje spojrzenie).
    @Volatile var robotLookX = 0f
    @Volatile var robotLookY = 0f
    @Volatile var robotLookAt = 0L
    @Volatile var blinkSeq = 0
    fun robotLook(x: Float, y: Float) {
        val big = kotlin.math.abs(x - robotLookX) > 0.5f
        robotLookX = x.coerceIn(-1f, 1f); robotLookY = y.coerceIn(-1f, 1f); robotLookAt = System.currentTimeMillis()
        if (big) blinkSeq++   // duży obrót → mrugnięcie (jak u Disneya)
    }
    fun autoGaze(out: FloatArray) {
        val now = System.currentTimeMillis()
        val rt = now - robotLookAt
        if (rt < 6000) {
            val k = if (rt < 250) 1f else (1f - (rt - 250) / 800f * 0.6f).coerceAtLeast(0.4f)
            out[0] = robotLookX * 0.85f * k; out[1] = robotLookY * 0.6f * k
            nextSaccade = now + 1500
            return
        }
        if (now > nextSaccade) {
            nextSaccade = now + ((900 + Random.nextLong(3200)) * 100L / s.sacRate.coerceIn(20, 300))
            if (Random.nextFloat() < 0.35f) { sacX = 0f; sacY = 0f }
            else { sacX = Random.nextFloat() * 1.6f - 0.8f; sacY = Random.nextFloat() * 1.0f - 0.5f }
        }
        out[0] = sacX; out[1] = sacY
    }
}

/**
 * Sterowanie sprzętem płytki DK2 przez USB (raporty Feature z firmware Oculusa):
 * 0x0D — jasność / persystencja panelu, 0x02 — przełącznik zasilania portu USB-A (override power).
 */
object Dk2Ctl {
    // ustawienia użytkownika
    @Volatile var brightness = -1        // 0..255, -1 = nie zmieniaj
    @Volatile var persistence = 100      // % czasu świecenia
    @Volatile var nightPersistence = 30
    @Volatile private var night = false
    @Volatile var usbPortWanted: Boolean? = null

    // odczytane z płytki
    @Volatile var curBrightness = -1
    @Volatile var curPersistRows = -1
    @Volatile var totalRows = -1
    @Volatile var usbPortOn: Boolean? = null
    @Volatile var displayDirty = false

    var onChange: (() -> Unit)? = null

    fun setUser(bri: Int, pers: Int) { brightness = bri; persistence = pers; displayDirty = true; onChange?.invoke() }
    fun useNight(on: Boolean) { night = on; nightPersistence = RobotBus.s.nightDim; displayDirty = true; onChange?.invoke() }
    fun setUsbPort(on: Boolean) { usbPortWanted = on; onChange?.invoke() }

    /** Docelowa persystencja (%) z uwzględnieniem trybu nocnego. */
    fun targetPersistence() = if (night) minOf(nightPersistence, persistence) else persistence
}
