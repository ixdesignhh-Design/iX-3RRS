package design.ix.imudisplaypro

import android.content.Context
import android.os.BatteryManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * v0.29 — głos robota X (iX AI Software).
 *  • VoiceFx: ustawienia efektu robotycznego (brzęczenie, metal, cyfrowość) + gotowe głosy,
 *  • FxProc: obróbka próbek (używa VoicePlayer – czyli Groq, Xiaozhi, powiadomienia i tryb Robot),
 *  • Phrases: krótkie odpowiedzi mową w trybie Robot (offline) i odpowiedzi na proste pytania.
 */
object VoiceFx {
    /** brzęczenie (modulacja kołowa) [Hz], 0 = wył. */
    @Volatile var ring = 55
    /** siła brzęczenia 0..100 */
    @Volatile var mix = 45
    /** metal (krótkie echo – puszka) 0..100 */
    @Volatile var metal = 30
    /** cyfrowość (8-bit) 0..100 */
    @Volatile var crush = 0
    /** nazwa głosu Androida; "" = automatycznie najlepszy offline */
    @Volatile var voiceName = ""
    private var ctx: Context? = null

    class Preset(val name: String, val pitch: Int, val rate: Int, val ring: Int, val mix: Int, val metal: Int, val crush: Int)
    val PRESETS = listOf(
        Preset("Klasyczny", 85, 100, 55, 45, 30, 0),
        Preset("Mały robot", 145, 110, 90, 40, 20, 0),
        Preset("Duży robot", 60, 90, 30, 55, 60, 0),
        Preset("Retro 8-bit", 100, 100, 70, 35, 10, 60),
        Preset("Metalowa puszka", 90, 95, 40, 30, 85, 0),
        Preset("Ludzki", 100, 100, 0, 0, 0, 0))

    fun init(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext
        val sp = sp() ?: return
        ring = sp.getInt("ring", ring); mix = sp.getInt("mix", mix); metal = sp.getInt("metal", metal)
        crush = sp.getInt("crush", crush); voiceName = sp.getString("voiceName", "") ?: ""
    }
    private fun sp() = ctx?.getSharedPreferences("ix_voice", Context.MODE_PRIVATE)
    fun save() { sp()?.edit()?.putInt("ring", ring)?.putInt("mix", mix)?.putInt("metal", metal)?.putInt("crush", crush)?.putString("voiceName", voiceName)?.apply() }

    fun apply(p: Preset) {
        AiConfig.voicePitch = p.pitch; AiConfig.voiceRate = p.rate; AiConfig.robotVoice = p.ring > 0 || p.metal > 0 || p.crush > 0
        ring = p.ring; mix = p.mix; metal = p.metal; crush = p.crush
        AiConfig.save(); save()
    }
}

/** Obróbka mowy: brzęczenie → metal → cyfrowość. Jeden obiekt na jedno odtwarzanie. */
class FxProc(private val rate: Int) {
    private var ph = 0.0
    private val dLen = (rate * 0.007).toInt().coerceAtLeast(16)     // 7 ms – rezonans „puszki”
    private val dl = FloatArray(dLen)
    private var di = 0
    private var hold = 0f
    private var holdN = 0

    fun process(pcm: ShortArray, n: Int) {
        if (!AiConfig.robotVoice) return
        val mix = (if (VoiceFx.ring > 0) VoiceFx.mix else 0) / 100f
        val step = 2 * PI * VoiceFx.ring / rate
        val fb = VoiceFx.metal / 100f * 0.72f
        val cr = VoiceFx.crush / 100f
        val levels = if (cr > 0f) (1 shl (15 - (cr * 10f).toInt())).toFloat() else 0f
        val holdLen = 1 + (cr * 4f).toInt()
        val gain = 1f + 0.6f * mix + 0.7f * fb          // wyrównanie głośności (efekt ścisza mowę)
        for (i in 0 until n) {
            var x = pcm[i] / 32768f
            if (mix > 0f) {
                val m = sin(ph).toFloat(); ph += step
                x = x * (1f - mix) + x * m * mix * 1.3f
            }
            if (fb > 0f) {
                val y = x + fb * dl[di]
                dl[di] = y; di = if (di + 1 >= dLen) 0 else di + 1
                x = y * (1f - fb * 0.45f)
            }
            if (cr > 0f) {
                if (holdN <= 0) { hold = Math.round(x * levels) / levels; holdN = holdLen }
                holdN--; x = hold
            }
            x *= gain
            if (x > 0.85f) x = 0.85f + (x - 0.85f) * 0.3f else if (x < -0.85f) x = -0.85f + (x + 0.85f) * 0.3f   // miękkie obcięcie
            pcm[i] = (x.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }
        if (ph > 1e6) ph %= (2 * PI)
    }
}

/** Odpowiedzi mową w trybie Robot (bez internetu). */
object Phrases {
    private fun pick(vararg s: String) = s[Random.nextInt(s.size)]

    /** krótka odpowiedź na wykonaną komendę; null = bez mowy (komenda sama mówi albo nic nie trzeba) */
    fun reply(a: VoiceCmd.Act, de: Boolean): String? = if (de) replyDe(a) else replyPl(a)

    private fun replyPl(a: VoiceCmd.Act): String? = when (a.kind) {
        "look" -> when {
            a.a < 0 -> pick("Patrzę w lewo.", "Już patrzę w lewo.", "W lewo.")
            a.a > 0 -> pick("Patrzę w prawo.", "Już patrzę w prawo.", "W prawo.")
            a.b < 0 -> pick("Patrzę w górę.", "Co tam jest na górze?")
            else -> pick("Patrzę w dół.", "Coś tu leży?")
        }
        "center" -> pick("Patrzę prosto.", "Prosto przed siebie.")
        "around" -> pick("Rozejrzę się.", "Sprawdzam okolicę.")
        "keep" -> "Zostaję tak."
        "back" -> pick("Wracam do siebie.", "Wracam.")
        "stop" -> pick("Zatrzymuję się.", "Stoję.")
        "live" -> pick("Ożywam!", "Już się ruszam.")
        "sleep" -> pick("Dobranoc.", "Idę spać. Dobranoc.")
        "wake" -> pick("Już nie śpię!", "Dzień dobry! Wstaję.")
        "emo" -> when (a.a) {
            0 -> pick("Hura! Cieszę się!", "Ale fajnie!")
            1 -> pick("Hmm, ciekawe…", "O, a co to?")
            2 -> pick("Ojej! Nie spodziewałem się!", "Wow!")
            3 -> pick("Smutno mi…", "Och… szkoda.")
            4 -> pick("Grr! Jestem zły!", "Ale mnie to złości!")
            5 -> pick("Ale jestem śpiący…", "Mmm, zmęczony jestem.")
            6 -> pick("Tak, tak.", "Zgadzam się.")
            7 -> pick("O nie, nie.", "Nie, nie.")
            8 -> pick("Cześć! Miło cię widzieć.", "Witaj!", "Hej, cześć!")
            9 -> pick("Tańczymy!", "Muzyka w moich silnikach!")
            10 -> pick("Chowam się.", "Nie ma mnie.")
            11 -> pick("Już jestem!", "A kuku!")
            else -> null
        }
        "gest" -> when (a.a) { 2 -> "Hmm, niech pomyślę…"; 4 -> "Aaa… ziew."; 14 -> "Kłaniam się."; 5 -> "Ale się przeciągnę."; 6 -> "Ech…"; else -> null }
        "fins" -> when (a.a) { 0 -> "Macham lewą płetwą."; 1 -> "Macham prawą płetwą."; 2 -> "Trzepoczę!"; 3 -> "Płetwy do góry!"; else -> "Opuszczam płetwy." }
        "rgb" -> "Kolor: ${RobotLight.nameOf(a.a, a.b, a.c, false)}."
        "rgbfx" -> if (a.a == 4) "Tęcza!" else "Zmieniam światło."
        "bright" -> if (a.a > 0) "Jaśniej." else "Ciemniej."
        "light" -> if (a.a != 0) "Włączam światło." else "Gaszę światło."
        "auto" -> "Kolory według nastroju."
        "face" -> if (a.a != 0) "Patrzę na ciebie." else "Dobrze, nie patrzę."
        "speed" -> if (a.a > 0) "Szybciej." else "Wolniej."
        "lively" -> if (a.a > 0) "Będę żywszy!" else "Spokojnie, spokojnie."
        "home" -> "Bazuję się. Chwileczkę."
        "show" -> "Patrz, co potrafię!"
        "mode" -> if (a.a == VoiceCmd.MODE_AI) "Tryb AI. Porozmawiajmy." else "Tryb robota. Mówię bez internetu."
        "endconv" -> pick("Proszę bardzo!", "Do usłyszenia!", "Nie ma za co.")
        "ack" -> "Dobrze."
        "shopclear" -> "Lista zakupów wyczyszczona."
        "talk" -> "Jestem w trybie robota. Powiedz: ${VoiceCmd.wakeName()}, tryb AI."
        else -> null
    }

    private fun replyDe(a: VoiceCmd.Act): String? = when (a.kind) {
        "look" -> when { a.a < 0 -> "Ich schaue nach links."; a.a > 0 -> "Ich schaue nach rechts."; a.b < 0 -> "Ich schaue nach oben."; else -> "Ich schaue nach unten." }
        "center" -> "Geradeaus."
        "around" -> "Ich schaue mich um."
        "keep" -> "Ich bleibe so."
        "back" -> "Ich komme zurück."
        "stop" -> "Ich halte an."
        "live" -> "Ich bewege mich wieder!"
        "sleep" -> "Gute Nacht."
        "wake" -> "Ich bin wach!"
        "emo" -> when (a.a) { 0 -> "Juhu! Ich freue mich!"; 1 -> "Hmm, interessant…"; 2 -> "Oh! Wow!"; 3 -> "Ich bin traurig…"; 4 -> "Grr! Ich bin wütend!"; 5 -> "Ich bin so müde…"
            6 -> "Ja, ja."; 7 -> "Nein, nein."; 8 -> "Hallo! Schön, dich zu sehen."; 9 -> "Wir tanzen!"; 10 -> "Ich verstecke mich."; 11 -> "Da bin ich!"; else -> null }
        "gest" -> if (a.a == 2) "Hmm, lass mich nachdenken…" else null
        "fins" -> "Ich winke!"
        "rgb" -> "Farbe: ${RobotLight.nameOf(a.a, a.b, a.c, true)}."
        "light" -> if (a.a != 0) "Licht an." else "Licht aus."
        "face" -> if (a.a != 0) "Ich schaue dich an." else "Gut, ich schaue nicht."
        "home" -> "Referenzfahrt. Einen Moment."
        "show" -> "Schau, was ich kann!"
        "mode" -> if (a.a == VoiceCmd.MODE_AI) "KI-Modus." else "Robotermodus. Ich spreche ohne Internet."
        "endconv" -> "Gern geschehen!"
        "ack" -> "Gut."
        "talk" -> "Ich bin im Robotermodus. Sag: ${VoiceCmd.wakeName()}, KI-Modus."
        else -> null
    }

    fun notUnderstood(de: Boolean): String { val w = VoiceCmd.wakeName()
        return if (de) pick("Das habe ich nicht verstanden. Sag: $w, was kannst du?", "Wie bitte?")
        else pick("Nie zrozumiałem. Powiedz: $w, co umiesz.", "Słucham? Powtórz, proszę.", "Hmm, tego jeszcze nie umiem.") }

    fun listening(de: Boolean) = if (de) "Ja?" else pick("Tak?", "Słucham?")

    // ---------------------------------------------------------------- proste pytania (offline)
    const val Q_TIME = 0; const val Q_DATE = 1; const val Q_HOW = 2; const val Q_WHO = 3; const val Q_HELP = 4; const val Q_JOKE = 5
    const val Q_WEATHER = 6; const val Q_BATTERY = 7; const val Q_PRAISE = 9; const val Q_NAME = 10; const val Q_DOING = 12; const val Q_AGE = 13

    private val JOKES_PL = listOf(
        "Dlaczego robot nie może się nudzić? Bo zawsze ma coś do przetworzenia.",
        "Jaki jest ulubiony taniec robota? Robo-walc, raz-dwa-trzy, restart.",
        "Mój terapeuta powiedział, że mam za dużo bagażu. To był tylko bufor.",
        "Ile robotów potrzeba, żeby wkręcić żarówkę? Żadnego. Ja wolę taśmę LED.",
        "Wiesz, czemu nie piję kawy? Bo i tak mam za dużo napięcia.",
        "Zapytałem kalkulator o radę. Powiedział, żebym wszystko przemyślał jeszcze raz… od zera.",
        "Moje ulubione warzywo? Kalafior. Ma tyle rozgałęzień, co mój kod.",
        "Robot do robota: masz ładne śrubki. Drugi na to: dzięki, sam dokręcałem.")
    private val JOKES_DE = listOf(
        "Warum ist einem Roboter nie langweilig? Er hat immer etwas zu verarbeiten.",
        "Ich trinke keinen Kaffee. Ich stehe sowieso unter Spannung.",
        "Was sagt ein Roboter zum anderen? Schöne Schrauben! Danke, selbst angezogen.")

    fun answer(q: Int, c: Context, de: Boolean): String {
        val now = Date()
        val loc = if (de) Locale.GERMANY else Locale("pl", "PL")
        return when (q) {
            Q_TIME -> (if (de) "Es ist " else "Jest godzina ") + SimpleDateFormat("H:mm", loc).format(now) + "."
            Q_DATE -> (if (de) "Heute ist " else "Dzisiaj jest ") + SimpleDateFormat("EEEE, d MMMM yyyy", loc).format(now) + "."
            Q_HOW -> {
                val bat = battery(c)
                if (de) pick("Mir geht's prima! Alle Motoren laufen.", "Gut, danke! Der Akku hat $bat Prozent.")
                else pick("Świetnie! Wszystkie silniki działają.", "Dobrze, dziękuję! Bateria ma $bat procent.", "Czuję się naładowany. Dosłownie.")
            }
            Q_WHO -> if (de) "Ich bin X, ein Schreibtischroboter von iX AI Software. Ich kann mich bewegen, leuchten, mir Dinge merken und dich erinnern."
                else "Jestem X, robot biurkowy od iX AI Software. Umiem się ruszać, świecić, zapamiętywać i przypominać."
            Q_NAME -> if (de) "Ich heiße X." else "Mam na imię X."
            Q_HELP -> { val w = VoiceCmd.wakeName()
                if (de) "Sag zum Beispiel: $w, schau nach links. $w, leuchte grün. $w, wie spät ist es. $w, erzähl einen Witz. $w, erinnere mich."
                else "Powiedz na przykład: $w, spójrz w lewo. $w, zaświeć na zielono. $w, która godzina. $w, opowiedz kawał. $w, dodaj do zakupów. $w, przypomnij mi." }
            Q_JOKE -> if (de) JOKES_DE[Random.nextInt(JOKES_DE.size)] else if (Random.nextBoolean()) Humor.joke() else JOKES_PL[Random.nextInt(JOKES_PL.size)]
            Q_WEATHER -> {
                Sky.refresh(c)
                if (Sky.temp.isNaN()) (if (de) "Ich habe noch keine Wetterdaten. Dafür brauche ich kurz Internet." else "Nie mam jeszcze danych o pogodzie. Potrzebuję na chwilę internetu.")
                else if (de) "In ${Sky.place} sind es ${Math.round(Sky.temp)} Grad."
                else "W ${Sky.place} jest ${Math.round(Sky.temp)} stopni, ${Sky.describe()}."
            }
            Q_BATTERY -> { val b = battery(c); if (de) "Der Akku hat $b Prozent." else "Bateria telefonu ma $b procent." }
            Q_PRAISE -> if (de) pick("Danke! Das freut mich.", "Oh, danke!") else pick("Dziękuję! Bardzo mi miło.", "Och, aż mi się diody rumienią.", "Dzięki! Ty też jesteś super.")
            Q_DOING -> if (de) "Ich warte auf Befehle und passe auf." else pick("Czekam na polecenia i obserwuję.", "Myślę o prądzie. I o tobie, oczywiście.")
            Q_AGE -> if (de) "Ich bin noch ganz neu." else "Jestem całkiem nowy. Ciągle mnie ulepszasz."
            else -> notUnderstood(de)
        }
    }

    private fun battery(c: Context): Int = try {
        (c.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    } catch (_: Exception) { -1 }
}
