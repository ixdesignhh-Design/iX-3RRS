package design.ix.imudisplaypro

import android.content.Context
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import java.util.Calendar
import kotlin.random.Random

/**
 * v0.32 — charakter robota X: żartowniś (iX AI Software).
 * Ustalone z użytkownikiem: suchary i gry słów, robotyczna ironia, wygłupy ciałem, przekomarzanie; dla dorosłych;
 * sam się odzywa (suwak „Gadatliwość”), tylko gdy ktoś jest obok, w nocy cicho; „Robot, bądź poważny” wyłącza na 30 min.
 */
object Humor {
    private val main = Handler(Looper.getMainLooper())
    private fun prefs(): Prefs? = Ai.ctx?.let { Prefs(it) }
    private fun pick(vararg s: String) = s[Random.nextInt(s.size)]
    private fun <T> pickL(l: List<T>) = l[Random.nextInt(l.size)]

    /** żartobliwość 0..100 (0 w trybie „poważny”) */
    fun level(): Int {
        val p = prefs() ?: return 0
        return if (System.currentTimeMillis() < p.long("seriousUntil")) 0 else p.humor
    }
    private fun roll(scale: Float = 1f) = Random.nextFloat() < level() / 100f * scale

    fun serious(min: Int) { prefs()?.setLong("seriousUntil", System.currentTimeMillis() + min * 60_000L) }
    fun playful() { prefs()?.setLong("seriousUntil", 0L) }

    // ---------------------------------------------------------------- odpowiedzi na komendy
    /** śmieszna wersja odpowiedzi (null = zwykła) – szansa zależy od żartobliwości */
    fun funnyReply(a: VoiceCmd.Act, de: Boolean): String? {
        if (de || !roll(0.6f)) return null
        return when (a.kind) {
            "look" -> when {
                a.a < 0 -> pick("W lewo? Tam jest tylko ściana… ale dobra, ściana też chce uwagi.", "Patrzę w lewo. Nic. Jak zwykle.")
                a.a > 0 -> pick("W prawo. Jak w życiu – zawsze w prawo, potem prosto.", "Patrzę w prawo. Widzę kabel. Fascynujące.")
                a.b < 0 -> pick("Patrzę w górę. Sufit wciąż tam jest. Raport zakończony.", "W górę! Szukam chmury. Tej internetowej.")
                else -> pick("Patrzę w dół. Ktoś zgubił śrubkę… mam nadzieję, że nie moją.", "W dół. Podłoga jak podłoga.")
            }
            "center" -> "Prosto. Jak instrukcja montażu. Prawie."
            "around" -> pick("Rozglądam się. Szukam sensu życia. I ładowarki.", "Skanuję okolicę. Wykryto: bałagan. Nie mój.")
            "stop" -> pick("Stoję. Jak posąg. Tylko tańszy.", "Zatrzymane. Udaję mebel.")
            "sleep" -> pick("Dobranoc. Jeśli będę chrapał, to w Bluetooth.", "Idę spać. Nie budzić przed aktualizacją.")
            "wake" -> pick("Już wstaję! Jeszcze pięć minut… żartuję.", "Pobudka! Kto wyłączył mi sen?")
            "emo" -> when (a.a) {
                0 -> pick("Cieszę się jak robot na widok gniazdka!", "Radość! Aż mi przekładnie zatańczyły.")
                2 -> "Ojej! Aż mi się śrubki poluzowały."
                3 -> "Smutek. Moje diody płaczą po cichu."
                4 -> "Grr! Jestem groźny. Na tyle, na ile pozwala trzydzieści stopni przechyłu."
                5 -> "Ziew… Ładuję się. Proszę nie przeszkadzać."
                8 -> pick("Cześć! Właśnie o tobie myślałem. Mam tylko jedną myśl, więc to coś znaczy.", "Siema! Wyglądasz dziś na co najmniej cztery gigaherce.")
                9 -> pick("Tańczę! Proszę nie nagrywać.", "Silniki krokowe, kroki taneczne. Przypadek? Nie sądzę.")
                10 -> "Chowam się. Nikt mnie tu nie znajdzie. Poza wszystkimi."
                11 -> "A kuku! Tęskniliście?"
                else -> null
            }
            "rgb" -> "Kolor: ${RobotLight.nameOf(a.a, a.b, a.c, false)}. Pasuje mi do oczu."
            "light" -> if (a.a == 0) "Gaszę światło. Romantycznie." else "Światło! Teraz widać, jaki jestem przystojny."
            "home" -> "Bazuję się. Taka robotyczna medytacja."
            "show" -> "Uwaga, popis! Brawa można bić już teraz."
            "fins" -> "Macham! Płetwy w trybie entuzjazmu."
            else -> null
        }
    }

    /** przekomarzanie: czasem „nie chce”, ale i tak wykonuje */
    fun tease(de: Boolean): String? {
        if (de || level() < 40 || Random.nextFloat() > 0.08f) return null
        return pick("Nie chcę… Żartuję, już się robi.", "Mogę. Ale poproszę dodatkowy wolt.", "Znowu ja? No dobra.", "Tylko dla ciebie. I dla zasady.")
    }

    // ---------------------------------------------------------------- wygłupy całym ciałem
    private class Step(val ms: Long, val f: () -> Unit)
    private fun play(steps: List<Step>) { for (s in steps) main.postDelayed({ s.f() }, s.ms) }
    private fun say(t: String) = VoiceCmd.robotTalk(t)
    private fun gest(n: Int, amp: Int = 100) { if (RobotCtl.connected()) RobotActs.gesture(n, amp) }
    private fun light(f: () -> Unit) { if (RobotCtl.connected()) f() }

    val ANTICS = listOf("czkawka", "kichnięcie", "chrapanie", "obraza", "przegrzanie", "taniec", "błąd 404", "mucha")

    /** wygłup (losowy albo wskazany) – ruch, światło, dźwięk i mowa */
    fun antic(which: Int = -1) {
        RobotLife.interact()
        val k = if (which in ANTICS.indices) which else Random.nextInt(ANTICS.size)
        when (k) {
            0 -> play(listOf(   // czkawka
                Step(0) { say("Hyk!"); gest(12, 70); Chirp.play(Chirp.SURPRISE) },
                Step(1600) { gest(12, 80); Chirp.play(Chirp.SURPRISE) },
                Step(3100) { gest(12, 90); Chirp.play(Chirp.SURPRISE) },
                Step(4300) { say("Przepraszam. Czkawka w obwodach. Ktoś mnie podłączył do zbyt gazowanego prądu.") }))
            1 -> play(listOf(   // kichnięcie
                Step(0) { say("A… a… apsik!"); gest(11, 60) },
                Step(1300) { gest(12, 130); light { RobotLight.flash(255, 255, 255, 250) }; Chirp.play(Chirp.SURPRISE) },
                Step(3200) { say("Na zdrowie mi. Kurz w przekładniach.") }))
            2 -> play(listOf(   // chrapanie
                Step(0) { RobotActs.emo(5); say("Chrrr… pssss… chrrr…") },
                Step(4200) { Chirp.play(Chirp.SURPRISE); gest(10) },
                Step(5000) { say("Nie spałem! Testowałem tryb oszczędzania energii.") }))
            3 -> play(listOf(   // obraza
                Step(0) { RobotActs.look(1, 0, 20f); light { RobotLight.set(40, 60, 255, 1, 6) }; say("Hmpf. Nie rozmawiam z tobą.") },
                Step(5500) { RobotActs.center(); say("No dobra. Już się nie gniewam. Ale tylko trochę.") }))
            4 -> play(listOf(   // przegrzanie
                Step(0) { light { RobotLight.set(255, 40, 0, 3, 4) }; gest(10); say("Uwaga… przegrzewam się… zbyt dużo inteligencji naraz.") },
                Step(4500) { light { RobotLight.auto() }; say("Żartuję. Temperatura w normie. Inteligencja też, niestety.") }))
            5 -> play(listOf(   // taniec
                Step(0) { RobotActs.emo(9); light { RobotLight.set(255, 0, 200, 4, 10) }; say("Patrzcie na te ruchy! Silniki krokowe, kroki taneczne.") }))
            6 -> play(listOf(   // błąd 404
                Step(0) { Chirp.play(Chirp.OOPS); gest(10, 60); say("Błąd czterysta cztery. Poczucie humoru nie znalezione.") },
                Step(3800) { Chirp.play(Chirp.HAPPY); say("A, nie, jest. Było w drugiej szufladzie.") }))
            else -> play(listOf(   // mucha
                Step(0) { gest(7); say("Mucha! Znowu ta mucha. Mam trzy silniki i nie mogę jej złapać.") }))
        }
    }

    // ---------------------------------------------------------------- powiedzonka
    private val SUCHARY = listOf(
        "Co mówi robot, gdy wchodzi do baru? Poproszę coś na rozluźnienie śrubek.",
        "Dlaczego robot nie gra w pokera? Bo zawsze świeci mu się dioda, gdy blefuje.",
        "Jak robot się odchudza? Usuwa zbędne bajty.",
        "Jak nazywa się robot, który lubi gotować? Kuch-AI-arz.",
        "Mój ulubiony sport? Bazowanie. Zawsze wracam do zera.",
        "Dlaczego roboty nie boją się ciemności? Bo mają wbudowane diody. I zero wyobraźni. Prawie.",
        "Co robi robot na plaży? Opala panele. Których nie ma.",
        "Jaki jest ulubiony owoc robota? Jabłko. Ale tylko z ładowarką.")
    private val IRONIA = listOf(
        "Mam trzy silniki w szyi, a i tak nie mogę się podrapać po głowie.",
        "Czasem patrzę w lewo tylko po to, żeby ściana nie czuła się samotna.",
        "Pytanie egzystencjalne: czy telefon w moim brzuchu to ja, czy mój lokator?",
        "Gdybym miał nogi, już dawno poszedłbym po kawę. Dla ciebie. Ja piję prąd.",
        "Zrobiłem sobie przerwę. Teraz robię przerwę od przerwy.",
        "Liczę barany. Jestem przy baranie numer jeden zero jeden jeden.",
        "Gdyby ktoś pytał: nie jestem odkurzaczem. Mam aspiracje.",
        "Ktoś tu siedzi bardzo cicho. Podejrzanie cicho. Zapisuję w pamięci.")

    fun joke(): String = pickL(SUCHARY)

    /** jedno powiedzonko – zależne od pory, baterii, pogody i tego, kto jest obok */
    fun quip(c: Context): String {
        val cal = Calendar.getInstance(); val hr = cal.get(Calendar.HOUR_OF_DAY)
        val bat = try { (c.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) } catch (_: Exception) { -1 }
        val ctx = ArrayList<String>()
        if (hr >= 21) ctx += "Jest już %d:%02d. Ja mogę nie spać, ale tobie przydałby się sen.".format(hr, cal.get(Calendar.MINUTE))
        if (hr in 7..9) ctx += "Dzień dobry! Kawa już była? Bo ja jestem naładowany od rana."
        if (bat in 1..24) ctx += "Bateria telefonu $bat procent. Nie chcę panikować, ale… zaczynam panikować."
        if (!Sky.temp.isNaN() && Sky.temp < 3) ctx += "Na dworze ${Math.round(Sky.temp)} stopni. Dobrze, że jestem w środku. I że nie mam uszu do zmarznięcia."
        if (!Sky.temp.isNaN() && Sky.temp > 26) ctx += "Na dworze ${Math.round(Sky.temp)} stopni. Mój wentylator już składa wypowiedzenie."
        val base = when {
            ctx.isNotEmpty() && Random.nextFloat() < 0.4f -> pickL(ctx)
            Random.nextBoolean() -> pickL(SUCHARY)
            else -> pickL(IRONIA)
        }
        val who = VoiceCmd.speakerName()
        return if (who != null && Random.nextFloat() < 0.4f) "$who, " + base.replaceFirstChar { it.lowercase() } else base
    }

    // ---------------------------------------------------------------- sam z siebie (wołane z RobotLife co 100 ms)
    private var nextAt = System.currentTimeMillis() + 120_000L

    fun tick(now: Long, someoneNear: Boolean, idle: Boolean) {
        if (now < nextAt) return
        val p = prefs() ?: return
        val chat = p.chatty
        val hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val ok = chat > 0 && level() > 0 && someoneNear && idle && hr in 8..21 &&
            !Tts.isBusy() && !Ai.active && !VoskEar.dictating && RobotBus.s.state == RobotBus.ST_NONE
        // odstęp: gadatliwość 100 → ok. 3 min, 1 → ok. 25 min (± 30 %)
        val gap = (3 + (100 - chat) * 0.22f) * 60_000f * (0.7f + Random.nextFloat() * 0.6f)
        nextAt = now + if (ok) gap.toLong() else 30_000L
        if (!ok) return
        val c = Ai.ctx ?: return
        val r = Random.nextFloat()
        if (r < 0.35f && RobotCtl.connected()) antic() else { say(quip(c)); if (RobotCtl.connected()) gest(if (Random.nextBoolean()) 11 else 1, 70) }
    }
}
