package design.ix.imudisplaypro

import android.os.Handler
import android.os.Looper
import java.text.Normalizer

/**
 * v0.27 — komendy głosowe robota (PL / DE) — iX AI Software.
 *
 * Źródła tekstu:
 *  • VoskEar (offline, słowo budzące „X” / „Hej X”) – tryb Robot i tryb AI,
 *  • rozpoznana mowa z rozmowy AI (Xiaozhi „stt”, Groq) – szybka komenda wykonuje się od razu, zanim AI odpowie.
 * Kilka komend w jednym zdaniu: „X, kiwnij i zaświeć na zielono”. Po komendzie przez kilka sekund kolejne bez „X”.
 * Odpowiedź „po robociemu”: piknięcia (Chirp), mignięcie taśmy, oczy.
 */
object VoiceCmd {
    const val MODE_ROBOT = 0; const val MODE_AI = 1
    private val main by lazy { Handler(Looper.getMainLooper()) }
    /** tylko do testów na komputerze (bez Androida) */
    @Volatile var testLang: String? = null

    /** v0.31: słowo budzące – 0 „X”, 1 „Hej X”, 2 „Robot” (DE „Roboter”); przy „Robot” działa też „X” */
    private val ROBOT_WAKE_PL = listOf("robot=", "robocie=")
    private val ROBOT_WAKE_DE = listOf("roboter=")
    fun wakeName(): String {
        val p = Ai.ctx?.let { Prefs(it) } ?: return "Robot"
        return when (p.voiceWake) { 1 -> "Hej X"; 2 -> if (p.voiceLang == "de") "Roboter" else "Robot"; else -> "X" }
    }
    /** słowo z Vosk, które może być słowem budzącym (pewność liczy VoskEar) */
    fun isWakeWord(w: String) = norm(w) in setOf("iks", "x", "eks", "ix", "robot", "robocie", "roboter")

    data class Act(val kind: String, val a: Int = 0, val b: Int = 0, val c: Int = 0, val d: Int = 0)

    @Volatile var lastHeard = ""; @Volatile var lastHeardAt = 0L
    // v0.30: wszystko, co ucho usłyszało (także bez „X”) + dlaczego nic się nie stało
    @Volatile var lastRaw = ""; @Volatile var lastRawAt = 0L; @Volatile var lastWhy = ""; @Volatile var lastWake = 0f; @Volatile var lastThr = 0f
    @Volatile private var hintAt = 0L
    @Volatile var lastDone = ""; @Volatile var lastDoneAt = 0L
    @Volatile private var windowUntil = 0L
    private val doneAt = HashMap<String, Long>()

    // ---------------------------------------------------------------- normalizacja
    fun norm(s: String): String {
        var t = s.lowercase().replace('ł', 'l').replace("ß", "ss")
        t = Normalizer.normalize(t, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        return t.replace(Regex("[^a-z0-9# ]"), " ").replace(Regex("\\s+"), " ").trim()
    }

    private fun m(tok: String, stem: String) = if (stem.endsWith("=")) tok == stem.dropLast(1) else tok.startsWith(stem)
    private fun has(toks: List<String>, stems: List<String>) = toks.any { t -> stems.any { m(t, it) } }

    // ---------------------------------------------------------------- słowniki
    private class Lang(
        val wake: List<String>, val hey: List<String>, val split: List<String>,
        val small: List<String>, val big: List<String>, val fill: List<String>,
        val left: List<String>, val right: List<String>, val up: List<String>, val down: List<String>, val center: List<String>,
        val around: List<String>, val fins: List<String>, val colors: List<Pair<String, Int>>,
        val rules: List<Pair<(List<String>) -> Boolean, (List<String>) -> Act?>>
    )

    private fun any(vararg st: String): (List<String>) -> Boolean = { t -> has(t, st.toList()) }
    private fun all(vararg groups: List<String>): (List<String>) -> Boolean = { t -> groups.all { g -> has(t, g) } }

    private val PL: Lang by lazy {
        val fins = listOf("rek", "rece", "raczk", "pletw", "skrzydl", "ramion", "lapk", "lapy")
        val colors = listOf("czerw" to 0, "pomarancz" to 1, "zolt" to 2, "ziel" to 3, "turkus" to 4, "morsk" to 4, "cyjan" to 5, "cyan" to 5,
            "niebiesk" to 6, "blekit" to 6, "granat" to 7, "fiolet" to 8, "purpur" to 8, "rozow" to 9, "bial" to 10)
        Lang(
            wake = listOf("iks=", "x=", "eks=", "iksie=", "iksa="), hey = listOf("hej=", "hey=", "ej="),
            split = listOf("i", "potem", "oraz", "nastepnie", "a"),
            small = listOf("troche", "troszke", "lekko", "odrobine", "delikatnie"), big = listOf("mocno", "bardzo", "maksymaln", "calkiem", "daleko", "duzo"),
            fill = listOf("patrz", "spojrz", "popatrz", "zobacz", "glow", "sie=", "na=", "w=", "we=", "do=", "z=", "ze=", "mnie=", "mi=", "prosze", "robot", "iks=", "x=", "eks=", "hej=",
                "swiatl", "kolor", "zaswiec", "swiec", "zrob", "teraz", "to=", "ten=", "ta=", "jeszcze", "moze", "dziekuje", "okej", "ok=", "dobrze", "no=", "strone", "kierunk",
                "siebie", "przed", "ty=", "sobie", "raz=", "oczy", "oczami", "szybko", "na=", "po=", "jak=", "co=", "mam=", "moje", "moja", "jakie", "lista", "liste", "jest", "ma=", "przeczytaj", "powiedz"),
            left = listOf("lewo", "lewa", "lewej", "lewa"), right = listOf("prawo", "prawa", "prawej"),
            up = listOf("gor", "sufit", "niebo"), down = listOf("dol", "podlog", "ziemi"), center = listOf("prosto", "wprost", "srodek", "srodka"),
            around = listOf("rozejrz", "rozglad"), fins = fins, colors = colors,
            rules = listOf(
                // v0.28: pamięć i rozmowa
                any("dziekuje", "dzieki", "koniec=") to { _ -> Act("endconv") },
                any("zapamietaj", "zapisz", "zapamietac") to { _ -> Act("remember") },
                any("zanotuj", "notatk") to { t -> if (has(t, listOf("jakie", "pokaz", "przeczytaj", "moje"))) Act("list", 1) else Act("noteadd") },
                all(listOf("dodaj", "dopisz", "wpisz"), listOf("zakup", "list")) to { _ -> Act("shopadd") },
                all(listOf("dodaj", "dopisz", "nowe=", "nowa="), listOf("zadani")) to { _ -> Act("taskadd") },
                any("wyczysc", "kupione", "kupilem") to { t -> if (has(t, listOf("zakup", "list", "wszystk", "kupione", "kupilem"))) Act("shopclear") else null },
                any("przypomnij", "przypomniec") to { _ -> Act("remind") },
                // v0.34: odjazdy z przystanku (bieżący przystanek; w trybie AI także po nazwie)
                any("odjazd", "odjezdz", "odjedzie", "autobus", "przystan", "tramwaj", "pociag", "metro=", "kolejk") to { _ -> Act("depart") },
                // v0.29: proste pytania – odpowiedź mową bez internetu
                { t: List<String> -> !has(t, listOf("przypomn")) && has(t, listOf("godzin")) && has(t, listOf("ktora", "ile=", "jaka", "jest", "powiedz")) } to { _ -> Act("chat", Phrases.Q_TIME) },
                { t: List<String> -> !has(t, listOf("przypomn")) && has(t, listOf("dzis", "data=", "date=", "dzien=")) && has(t, listOf("jaki", "jaka", "ktory", "data=", "date=", "mamy")) } to { _ -> Act("chat", Phrases.Q_DATE) },
                any("imie=", "imienia", "nazywasz") to { _ -> Act("chat", Phrases.Q_NAME) },
                all(listOf("kim="), listOf("jestes")) to { _ -> Act("chat", Phrases.Q_WHO) },
                all(listOf("jak="), listOf("masz", "czujesz", "leci")) to { _ -> Act("chat", Phrases.Q_HOW) },
                all(listOf("co="), listOf("slychac")) to { _ -> Act("chat", Phrases.Q_HOW) },
                all(listOf("co="), listOf("robisz")) to { _ -> Act("chat", Phrases.Q_DOING) },
                all(listOf("ile="), listOf("lat=")) to { _ -> Act("chat", Phrases.Q_AGE) },
                // v0.32: charakter – wygłupy, powaga, przekomarzanie
                { t: List<String> -> has(t, listOf("spowaz")) || (has(t, listOf("badz", "zachowuj")) && has(t, listOf("powazn"))) || (has(t, listOf("przestan", "dosc", "koniec")) && has(t, listOf("wyglup", "zart"))) } to { _ -> Act("humor", 0) },
                { t: List<String> -> has(t, listOf("wyluzuj")) || (has(t, listOf("badz")) && has(t, listOf("zabawn", "wesol"))) || (has(t, listOf("mozesz")) && has(t, listOf("wyglup", "zart"))) } to { _ -> Act("humor", 1) },
                { t: List<String> -> has(t, listOf("rozsmiesz", "rozbaw", "wyglup")) || (has(t, listOf("zrob")) && has(t, listOf("smieszn"))) } to { _ -> Act("humor", 2) },
                any("glupi", "glupek", "durny", "beznadziej") to { _ -> Act("humor", 3) },
                any("kawal", "dowcip", "zart", "smieszn") to { _ -> Act("chat", Phrases.Q_JOKE) },
                any("pogod", "temperatur", "zimno", "cieplo") to { _ -> Act("chat", Phrases.Q_WEATHER) },
                any("bateri", "naladow", "akumul") to { _ -> Act("chat", Phrases.Q_BATTERY) },
                any("brawo", "super", "fajn", "kocham", "madry", "madra", "grzeczn", "swietn") to { _ -> Act("chat", Phrases.Q_PRAISE) },
                any("przypomnien") to { _ -> Act("list", 4) },
                any("zakup", "kupic", "kupienia") to { _ -> Act("list", 2) },
                any("zadani") to { _ -> Act("list", 3) },
                any("urodzin") to { _ -> Act("bdays") },
                any("kim=", "poznajesz", "mowi=") to { t -> if (has(t, listOf("jestem", "poznajesz", "mowi", "kim"))) Act("whoami") else null },
                { t: List<String> -> t.size <= 2 && has(t, listOf("dobrze", "okej", "ok=", "przyjalem", "przyjeto", "jasne", "zrobione", "wiem=")) } to { _ -> Act("ack") },
                all(listOf("tryb"), listOf("ai=", "aj=", "sztuczn", "rozmow", "asystent", "inteligen")) to { _ -> Act("mode", MODE_AI) },
                all(listOf("tryb"), listOf("robot")) to { _ -> Act("mode", MODE_ROBOT) },
                any("rozmawiaj", "porozmawiaj", "pogadaj", "rozmawiajmy", "pogadajmy") to { _ -> Act("talk") },
                all(listOf("pokaz"), listOf("umiesz", "potrafisz")) to { _ -> Act("show") },
                all(listOf("co="), listOf("umiesz", "potrafisz")) to { _ -> Act("chat", Phrases.Q_HELP) },   // v0.29
                any("pomoc", "pomoz") to { _ -> Act("chat", Phrases.Q_HELP) },
                any("sprawdz", "diagnostyk", "autotest", "test=") to { _ -> Act("check") },
                any("bazuj", "zbazuj", "bazowanie", "kalibruj", "skalibruj") to { _ -> Act("home") },
                // v0.36: WZROK – co widzisz / patrz na to / przestań patrzeć
                { t: List<String> -> has(t, listOf("widzisz", "trzymam")) || (has(t, listOf("co=")) && has(t, listOf("pokazuj", "reku", "rece", "dloni"))) || (has(t, listOf("co=")) && has(t, listOf("to=")) && has(t, listOf("jest="))) } to { _ -> Act("see") },
                all(listOf("pokaz"), listOf("skaner", "wzrok")) to { _ -> Act("see") },
                all(listOf("przestan", "pusc", "zostaw"), listOf("patrz", "sledz", "obserw", "cel=", "celu", "to=")) to { _ -> Act("unlock") },
                { t: List<String> -> !has(t, listOf("nie=", "lew", "praw", "gor", "dol", "prost", "srod")) && has(t, listOf("patrz", "popatrz", "spojrz", "sledz", "obserw", "skup")) && has(t, listOf("to=", "tego", "ten=", "te=", "ta=", "przedmiot", "rzecz")) } to { _ -> Act("lock") },
                all(listOf("nie="), listOf("patrz", "sledz", "obserwuj", "gap")) to { _ -> Act("face", 0) },
                all(listOf("patrz", "spojrz", "sledz", "popatrz"), listOf("mnie=")) to { _ -> Act("face", 1) },
                all(listOf("nie="), listOf("ruszaj")) to { _ -> Act("stop") },
                any("zostan", "trzymaj", "zamarz", "zastygnij") to { _ -> Act("keep") },
                any("wroc", "normalnie", "powrot", "odpocznij", "spocznij") to { _ -> Act("back") },
                any("stop=", "stoj", "zatrzymaj", "przestan", "dosc", "wystarczy") to { _ -> Act("stop") },
                any("ruszaj", "zyj=", "ozyj") to { _ -> Act("live") },
                any("spac", "spij", "zasnij", "usnij", "dobranoc", "drzemk") to { _ -> Act("sleep") },
                any("obudz", "wstawaj", "pobudka", "wstan") to { _ -> Act("wake") },
                any("szybciej") to { _ -> Act("speed", 20) }, any("wolniej") to { _ -> Act("speed", -20) },
                any("spokojn", "spokojniej", "lagodniej") to { _ -> Act("lively", -30) }, any("zywiej", "energiczn", "zwawiej") to { _ -> Act("lively", 30) },
                // płetwy (przed patrzeniem: „prawa ręka”, „ręce do góry”)
                all(fins, listOf("gor", "podnies", "unies")) to { _ -> Act("fins", 3) },
                all(fins, listOf("opusc", "dol", "zamknij", "schowaj")) to { _ -> Act("fins", 4) },
                all(fins, listOf("lew")) to { _ -> Act("fins", 0) },
                all(fins, listOf("praw")) to { _ -> Act("fins", 1) },
                any("trzepocz", "trzepnij", "machaj") to { _ -> Act("fins", 2) },
                any("pomachaj", "machnij", "pomachac") to { _ -> Act("fins", 0) },
                // światło
                any("tecz", "kolorowo") to { _ -> Act("rgbfx", 4) },
                any("jasniej", "rozjasnij", "jasno") to { _ -> Act("bright", 25) },
                any("ciemniej", "przyciemnij", "slabiej") to { _ -> Act("bright", -25) },
                all(listOf("zgas", "wylacz"), listOf("swiatl", "lamp", "diod", "led", "tasm")) to { _ -> Act("light", 0) },
                any("zgas") to { _ -> Act("light", 0) },
                all(listOf("automat", "emocj"), listOf("swiatl", "kolor", "swiec")) to { _ -> Act("auto") },
                all(listOf("wlacz", "zapal", "zaswiec"), listOf("swiatl", "lamp", "diod", "tasm")) to { t -> if (has(t, colors.map { it.first })) null else Act("light", 1) },
                { t: List<String> -> has(t, colors.map { it.first }) } to { t -> colorAct(t, PL) },
                any("oddychaj", "oddech") to { _ -> Act("rgbfx", 1) }, any("pulsuj", "puls") to { _ -> Act("rgbfx", 2) }, any("migaj", "mrugaj") to { _ -> Act("rgbfx", 3) },
                // emocje
                any("ciesz", "radosc", "radosn", "usmiech", "wesol", "szczesliw") to { _ -> Act("emo", 0) },
                any("smut", "placz", "przykro") to { _ -> Act("emo", 3) },
                any("zlosc", "wsciek", "zly=", "zla=", "zdenerw", "gniew") to { _ -> Act("emo", 4) },
                any("zdziw", "zaskocz", "wow=") to { _ -> Act("emo", 2) },
                any("ciekaw", "zaciekaw", "zainteres") to { _ -> Act("emo", 1) },
                any("senn", "spiacy", "spiaca", "zmeczon") to { _ -> Act("emo", 5) },
                // gesty
                any("tak=", "przytaknij", "kiwnij", "potwierdz") to { _ -> Act("emo", 6) },
                any("pokrec", "zaprzecz") to { _ -> Act("emo", 7) },
                { t: List<String> -> t.size <= 2 && has(t, listOf("nie=")) } to { _ -> Act("emo", 7) },
                any("czesc", "witaj", "przywitaj", "siema", "hejka", "dzien") to { _ -> Act("emo", 8) },
                any("tancz", "zatancz", "taniec", "tanczy") to { _ -> Act("emo", 9) },
                any("schowaj", "chowaj", "ukryj") to { _ -> Act("emo", 10) },
                any("wyjdz", "wysun", "wychodz") to { _ -> Act("emo", 11) },
                any("uklon", "sklon") to { _ -> Act("gest", 14, 200) },
                any("pomysl", "zastanow", "mysl") to { _ -> Act("gest", 2) },
                any("ziew") to { _ -> Act("gest", 4) }, any("przeciag") to { _ -> Act("gest", 5) },
                any("westchn") to { _ -> Act("gest", 6) }, any("otrzep", "otrzas") to { _ -> Act("gest", 8) },
                any("much") to { _ -> Act("gest", 7) }, any("nachyl", "przechyl") to { _ -> Act("gest", 11) },
                any("zawrot") to { _ -> Act("gest", 10) },
                all(listOf("pokaz")) to { _ -> Act("show") }
            ))
    }

    private val DE: Lang by lazy {
        val fins = listOf("arm", "flugel", "floss", "hand", "hande")
        val colors = listOf("dunkelblau" to 7, "rot=" to 0, "rote" to 0, "orange" to 1, "gelb" to 2, "grun" to 3, "turkis" to 4, "cyan" to 5,
            "blau" to 6, "lila" to 8, "violett" to 8, "rosa" to 9, "pink" to 9, "weiss" to 10)
        Lang(
            wake = listOf("iks=", "ix=", "x="), hey = listOf("hey=", "hei=", "he="),
            split = listOf("und", "dann", "danach"),
            small = listOf("bisschen", "etwas", "leicht", "wenig"), big = listOf("ganz", "stark", "weit", "maximal", "sehr"),
            fill = listOf("schau", "guck", "sieh", "kopf", "dich=", "nach=", "zu=", "in=", "im=", "die=", "der=", "das=", "den=", "bitte", "roboter", "iks=", "ix=", "hey=",
                "licht", "farbe", "leucht", "mach", "jetzt", "mal=", "ok=", "okay", "zur=", "seite", "richtung", "du=", "mir=", "auf=", "ein=", "so=", "was=", "muss", "ich=", "hat=", "meine", "welche", "die=", "sag"),
            left = listOf("link"), right = listOf("recht"), up = listOf("oben", "hoch", "deck", "himmel"), down = listOf("unten", "runter", "boden"),
            center = listOf("geradeaus", "gerade", "mitte", "vorne"), around = listOf("umschau", "umsehen", "um="), fins = fins, colors = colors,
            rules = listOf(
                any("danke", "ende=", "fertig") to { _ -> Act("endconv") },
                any("merk", "speicher") to { _ -> Act("remember") },
                any("notier", "notiz") to { t -> if (has(t, listOf("welche", "zeig", "lies", "meine"))) Act("list", 1) else Act("noteadd") },
                all(listOf("setz", "schreib", "fug"), listOf("einkauf", "liste")) to { _ -> Act("shopadd") },
                all(listOf("neue", "setz", "schreib"), listOf("aufgabe")) to { _ -> Act("taskadd") },
                any("gekauft") to { _ -> Act("shopclear") },
                any("erinnere") to { _ -> Act("remind") },
                // v0.29: einfache Fragen – Antwort per Sprache ohne Internet
                { t: List<String> -> has(t, listOf("spat=")) || (has(t, listOf("uhr=")) && has(t, listOf("wie=", "wieviel"))) } to { _ -> Act("chat", Phrases.Q_TIME) },
                { t: List<String> -> has(t, listOf("datum")) || (has(t, listOf("tag=", "heute")) && has(t, listOf("welch", "was="))) } to { _ -> Act("chat", Phrases.Q_DATE) },
                all(listOf("wie="), listOf("heisst")) to { _ -> Act("chat", Phrases.Q_NAME) },
                all(listOf("wer="), listOf("bist")) to { _ -> Act("chat", Phrases.Q_WHO) },
                all(listOf("wie="), listOf("geht")) to { _ -> Act("chat", Phrases.Q_HOW) },
                all(listOf("wie="), listOf("alt=")) to { _ -> Act("chat", Phrases.Q_AGE) },
                all(listOf("was="), listOf("machst")) to { _ -> Act("chat", Phrases.Q_DOING) },
                // v0.32: Charakter
                { t: List<String> -> has(t, listOf("ernst")) && !has(t, listOf("nicht=")) } to { _ -> Act("humor", 0) },
                any("locker") to { _ -> Act("humor", 1) },
                { t: List<String> -> has(t, listOf("quatsch", "lachen")) || (has(t, listOf("mach=")) && has(t, listOf("lustig"))) } to { _ -> Act("humor", 2) },
                any("dumm", "doof", "blod") to { _ -> Act("humor", 3) },
                any("witz", "lustig") to { _ -> Act("chat", Phrases.Q_JOKE) },
                { t: List<String> -> (has(t, listOf("was=")) && has(t, listOf("siehst", "halte", "zeig"))) || has(t, listOf("siehst")) } to { _ -> Act("see") },   // v0.36
                all(listOf("hor=", "lass"), listOf("schau", "verfolg", "beobacht")) to { _ -> Act("unlock") },
                { t: List<String> -> has(t, listOf("verfolg", "beobacht")) || (has(t, listOf("schau", "guck")) && has(t, listOf("das=", "dies"))) } to { _ -> Act("lock") },
                any("abfahrt", "haltestell", "bus=", "busse", "zug=", "zuge", "strassenbahn", "bahn=") to { _ -> Act("depart") },   // v0.34
                any("wetter", "temperatur", "kalt=", "warm=") to { _ -> Act("chat", Phrases.Q_WEATHER) },
                any("akku", "batterie") to { _ -> Act("chat", Phrases.Q_BATTERY) },
                any("super", "toll=", "brav=", "klasse") to { _ -> Act("chat", Phrases.Q_PRAISE) },
                any("erinnerungen") to { _ -> Act("list", 4) },
                any("einkauf", "kaufen") to { _ -> Act("list", 2) },
                any("aufgaben") to { _ -> Act("list", 3) },
                any("geburtstag") to { _ -> Act("bdays") },
                all(listOf("wer="), listOf("bin=")) to { _ -> Act("whoami") },
                any("erkennst") to { _ -> Act("whoami") },
                { t: List<String> -> t.size <= 2 && has(t, listOf("gut=", "okay", "ok=", "klar", "erledigt", "verstanden")) } to { _ -> Act("ack") },
                all(listOf("modus"), listOf("ki=", "ka=", "ai=", "kunstlich", "assistent", "gesprach", "intelligenz")) to { _ -> Act("mode", MODE_AI) },
                all(listOf("modus"), listOf("roboter")) to { _ -> Act("mode", MODE_ROBOT) },
                any("unterhalt", "sprich", "reden", "gesprach") to { _ -> Act("talk") },
                all(listOf("zeig"), listOf("kannst")) to { _ -> Act("show") },
                all(listOf("was="), listOf("kannst")) to { _ -> Act("chat", Phrases.Q_HELP) },   // v0.29
                any("hilfe", "hilf=") to { _ -> Act("chat", Phrases.Q_HELP) },
                any("selbsttest", "prufe", "diagnose", "test=") to { _ -> Act("check") },
                any("kalibrier", "referenz", "homing") to { _ -> Act("home") },
                all(listOf("nicht="), listOf("schau", "anschau", "beobacht", "guck")) to { _ -> Act("face", 0) },
                all(listOf("schau", "guck", "sieh"), listOf("mich=")) to { _ -> Act("face", 1) },
                any("bleib", "halte", "einfrier") to { _ -> Act("keep") },
                any("zuruck", "normal", "entspann") to { _ -> Act("back") },
                any("stopp", "stop=", "halt=", "anhalten", "aufhor", "genug") to { _ -> Act("stop") },
                any("beweg", "leb") to { _ -> Act("live") },
                any("schlaf", "nacht") to { _ -> Act("sleep") },
                any("wach", "aufwach", "aufsteh") to { _ -> Act("wake") },
                any("schneller") to { _ -> Act("speed", 20) }, any("langsamer") to { _ -> Act("speed", -20) },
                any("ruhiger") to { _ -> Act("lively", -30) }, any("lebhafter", "lebendiger") to { _ -> Act("lively", 30) },
                all(fins, listOf("hoch", "oben", "heb")) to { _ -> Act("fins", 3) },
                all(fins, listOf("runter", "unten", "senk")) to { _ -> Act("fins", 4) },
                all(fins, listOf("link")) to { _ -> Act("fins", 0) },
                all(fins, listOf("recht")) to { _ -> Act("fins", 1) },
                any("flatter", "schwing") to { _ -> Act("fins", 2) },
                any("wink") to { _ -> Act("fins", 0) },
                any("regenbogen", "bunt") to { _ -> Act("rgbfx", 4) },
                any("heller") to { _ -> Act("bright", 25) }, any("dunkler") to { _ -> Act("bright", -25) },
                all(listOf("licht", "lampe", "led"), listOf("aus=")) to { _ -> Act("light", 0) },
                any("ausschalt") to { _ -> Act("light", 0) },
                any("automatik", "automatisch") to { _ -> Act("auto") },
                all(listOf("licht", "lampe"), listOf("an=", "ein=")) to { t -> if (has(t, colors.map { it.first })) null else Act("light", 1) },
                { t: List<String> -> has(t, colors.map { it.first }) } to { t -> colorAct(t, DE) },
                any("atme", "atmen") to { _ -> Act("rgbfx", 1) }, any("puls") to { _ -> Act("rgbfx", 2) }, any("blink") to { _ -> Act("rgbfx", 3) },
                any("freu", "froh", "lach", "gluck") to { _ -> Act("emo", 0) },
                any("traurig", "wein") to { _ -> Act("emo", 3) },
                any("wutend", "sauer", "bose", "arger") to { _ -> Act("emo", 4) },
                any("uberrasch", "staun", "wow=") to { _ -> Act("emo", 2) },
                any("neugier", "interess") to { _ -> Act("emo", 1) },
                any("mude", "schlafrig") to { _ -> Act("emo", 5) },
                any("ja=", "nick") to { _ -> Act("emo", 6) },
                any("nein=", "kopfschutt") to { _ -> Act("emo", 7) },
                { t: List<String> -> has(t, listOf("schuttel")) && has(t, listOf("kopf")) } to { _ -> Act("emo", 7) },
                any("hallo", "servus", "gruss", "hi=", "moin") to { _ -> Act("emo", 8) },
                any("tanz") to { _ -> Act("emo", 9) },
                any("versteck") to { _ -> Act("emo", 10) },
                any("raus=", "rauskommen") to { _ -> Act("emo", 11) },
                any("verbeug") to { _ -> Act("gest", 14, 200) },
                any("denk", "uberleg") to { _ -> Act("gest", 2) },
                any("gahn") to { _ -> Act("gest", 4) }, any("streck") to { _ -> Act("gest", 5) },
                any("seufz") to { _ -> Act("gest", 6) }, any("schuttel") to { _ -> Act("gest", 8) },
                any("fliege") to { _ -> Act("gest", 7) }, any("neig") to { _ -> Act("gest", 11) },
                any("schwindel") to { _ -> Act("gest", 10) }
            ))
    }

    private fun colorAct(t: List<String>, L: Lang): Act? {
        val idx = L.colors.firstOrNull { (st, _) -> has(t, listOf(st)) }?.second ?: return null
        val c = RobotLight.COLORS[idx]
        val fx = when {
            has(t, listOf("oddych", "oddech", "atme", "atmen")) -> 1
            has(t, listOf("pulsuj", "puls")) -> 2
            has(t, listOf("migaj", "mrugaj", "blink")) -> 3
            else -> 0
        }
        return Act("rgb", c.r, c.g, c.b, fx)
    }

    private fun lang(): Lang = if ((testLang ?: Ai.ctx?.let { Prefs(it).voiceLang }) == "de") DE else PL

    // ---------------------------------------------------------------- analiza
    /** jeden fragment → akcja (null = nie rozumiem) */
    private fun parseSeg(t: List<String>, L: Lang): Act? {
        if (t.isEmpty()) return null
        for ((test, make) in L.rules) if (test(t)) make(t)?.let { return it }
        // patrzenie
        if (has(t, L.around)) {
            if (L === PL || has(t, listOf("schau", "sieh", "umschau", "umsehen"))) return Act("around")
        }
        val dx = when { has(t, L.left) -> -1; has(t, L.right) -> 1; else -> 0 }
        val dy = when { has(t, L.up) -> -1; has(t, L.down) -> 1; else -> 0 }
        val amt = when { has(t, L.small) -> 6; has(t, L.big) -> 20; else -> 12 }
        if (dx != 0 || dy != 0) return Act("look", dx, dy, amt)
        if (has(t, L.center)) return Act("center")
        return null
    }

    /** ile słów zdania rozpoznaliśmy (0..1) – zabezpieczenie przed przypadkowym „tak” w zwykłej rozmowie */
    private fun coverage(t: List<String>, L: Lang): Float {
        if (t.isEmpty()) return 0f
        val known = L.fill + L.small + L.big + L.left + L.right + L.up + L.down + L.center + L.around + L.fins + L.split + L.colors.map { it.first } + STEMS_EXTRA
        val ruleStems = ruleWords(L)
        val n = t.count { tok -> known.any { m(tok, it) } || ruleStems.any { m(tok, it) } }
        return n / t.size.toFloat()
    }
    private val STEMS_EXTRA = listOf("trochu", "glowa", "glowe", "glowka", "kopf", "nie=", "nicht=")
    private val ruleCache = HashMap<Lang, List<String>>()
    /** słowa z reguł – wyciągnięte z list (reguły są lambdami, więc trzymamy osobną listę słów rdzeni) */
    private fun ruleWords(L: Lang): List<String> = ruleCache.getOrPut(L) {
        val src = if (L === PL) WORDS_PL else WORDS_DE
        src.split(' ').filter { it.isNotBlank() }.map { norm(it) }.filter { it.length >= 2 }.map { if (it.length <= 3) "$it=" else it.take(maxOf(3, it.length - 2)) }
    }

    /** całe zdanie → lista akcji; pure = każdy fragment zrozumiany i mało obcych słów */
    fun parse(text: String): Pair<List<Act>, Boolean> {
        val L = lang()
        val toks = norm(text).split(' ').filter { it.isNotBlank() && !L.wake.any { w -> m(it, w) } && !L.hey.any { w -> m(it, w) } }
        if (toks.isEmpty()) return Pair(emptyList(), false)
        val segs = ArrayList<List<String>>(); var cur = ArrayList<String>()
        for (tk in toks) { if (tk in L.split || tk == ",") { if (cur.isNotEmpty()) segs += cur; cur = ArrayList() } else cur += tk }
        if (cur.isNotEmpty()) segs += cur
        val acts = ArrayList<Act>(); var allOk = true
        for (s in segs) { val a = parseSeg(s, L); if (a != null) acts += a else allOk = false }
        val pure = acts.isNotEmpty() && allOk && coverage(toks, L) >= 0.75f && toks.size <= 14
        return Pair(acts, pure)
    }

    // ---------------------------------------------------------------- wejścia
    // ---------------------------------------------------------------- v0.28: kto mówi (odcisk głosu Vosk)
    @Volatile var speaker = ""; @Volatile var speakerAt = 0L; @Volatile var speakerSim = 0f
    @Volatile var lastSim = 0f; @Volatile var lastSimName = ""
    private val greetedAt = HashMap<String, Long>()
    fun speakerName(): String? = if (speaker.isNotEmpty() && System.currentTimeMillis() - speakerAt < 30_000) speaker else null

    fun onSpeakerVector(v: FloatArray) {
        val c = Ai.ctx ?: return
        val p = Prefs(c); if (!p.spkOn) return
        val nv = VoskEar.norm(v)
        val sc = synchronized(Pamiec) { Pamiec.people.filter { it.voice != null && it.voice!!.size == nv.size }.map { pp -> pp.name to dot(nv, pp.voice!!) } }.sortedByDescending { it.second }
        if (sc.isEmpty()) return
        val best = sc[0]; val second = sc.getOrNull(1)?.second ?: -1f
        lastSim = best.second; lastSimName = best.first
        if (best.second >= p.spkThr / 100f && best.second - second >= 0.03f) { speaker = best.first; speakerAt = System.currentTimeMillis(); speakerSim = best.second }
    }
    private fun dot(a: FloatArray, b: FloatArray): Float { var s = 0f; for (i in a.indices) s += a[i] * b[i]; return s }

    // ---------------------------------------------------------------- v0.28: słuchanie bez „X”
    @Volatile private var convOpen = false
    /** opis bieżącego trybu słuchania (karta GŁOS) */
    fun listenState(): String {
        val c = Ai.ctx ?: return ""
        val p = Prefs(c); val now = System.currentTimeMillis()
        return when {
            p.listenAlways -> "👂 zawsze słucha (bez „${wakeName()}”)" + (if (p.alwaysSafe) ", „stop/tak/nie” tylko z „${wakeName()}”" else "")
            now < windowUntil -> "👂 rozmowa – słucha bez „${wakeName()}” jeszcze ${(windowUntil - now) / 1000} s"
            lookingAtRobot(p) -> "👀 patrzysz na robota – słucha bez „${wakeName()}”"
            else -> "czeka na „${wakeName()}”"
        }
    }
    private fun lookingAtRobot(p: Prefs) = p.listenLook && System.currentTimeMillis() - RobotBus.realFaceAt < p.lookGraceSec * 1000L && kotlin.math.abs(RobotBus.faceX) < 0.75f

    private fun openConv(p: Prefs) {
        val now = System.currentTimeMillis()
        val was = now < windowUntil
        windowUntil = now + (if (p.listenConv) p.convSilenceSec else p.voiceFollowSec) * 1000L
        if (p.listenConv && !was) { convOpen = true; main.post { RobotBus.say("👂 Słucham – mów bez „${wakeName()}”", 1800) } }
    }

    /** VoskEar: tekst (bez interpunkcji) + pewność słowa budzącego */
    fun onVosk(text: String, wakeConf: Float) {
        val c = Ai.ctx ?: return
        val p = Prefs(c)
        val L = lang()
        val toks = norm(text).split(' ').filter { it.isNotBlank() }
        if (toks.isEmpty()) return
        val now = System.currentTimeMillis()
        lastRaw = text; lastRawAt = now; lastWake = wakeConf
        // v0.30: robot sam mówi – nie słuchaj siebie (tylko gdy naprawdę mówi; stary stan „mówi” nie blokuje ucha)
        if (Tts.isBusy() || Xiaozhi.isSpeaking() || (Ai.active && RobotBus.s.state == RobotBus.ST_SPEAK)) { lastWhy = "pominięte – robot mówi"; return }
        // v0.33: trwa rozmowa z AI – to samo zdanie słyszy AI (Xiaozhi stt / Groq) i samo wykonuje szybkie komendy (onAiText).
        // Wcześniej ucho Vosk też odpowiadało głosem offline → dwa głosy naraz i podwójne komendy.
        if (Ai.active) { lastWhy = "pominięte – trwa rozmowa z AI"; return }
        val wakeList = if (p.voiceWake == 2) L.wake + (if (L === DE) ROBOT_WAKE_DE else ROBOT_WAKE_PL) else L.wake   // v0.31
        val wi = toks.indexOfFirst { t -> wakeList.any { m(t, it) } }
        val needHey = p.voiceWake == 1
        val heyOk = !needHey || (wi > 0 && L.hey.any { m(toks[wi - 1], it) })
        val thr = 0.95f - p.voiceSens.coerceIn(0, 100) * 0.006f              // czułość 0 → 0,95 … 100 → 0,35
        val woke = wi in 0..2 && heyOk && wakeConf >= thr
        lastThr = thr
        if (woke) {
            lastWhy = "„${wakeName()}” usłyszane"
            val rest = toks.drop(wi + 1)
            lastHeard = text; lastHeardAt = now
            openConv(p)
            val sp = speakerName()
            val greet = sp != null && p.greetByName && now - (greetedAt[sp] ?: 0L) > 3 * 3_600_000L
            if (greet) { greetedAt[sp!!] = now; main.post { RobotBus.say("Cześć, $sp! 👋", 2000); beep(Chirp.HELLO) } }
            if (rest.isEmpty()) { if (!greet) main.post { ackListen() }; return }
            val (acts, _) = parse(rest.joinToString(" "))
            if (acts.isEmpty()) { main.post { notUnderstood(rest.joinToString(" "), p) }; return }
            main.post { run(acts, fromAi = false) }
            return
        }
        val conv = now < windowUntil
        val look = lookingAtRobot(p)
        if (!conv && !look && !p.listenAlways) {
            // v0.30: pokaż, że ucho słyszy, ale czeka na „X”
            lastWhy = when {
                wi in 0..2 && !heyOk -> "brak „Hej” przed „X”"
                wi in 0..2 -> "„${wakeName()}” za cicho / niewyraźnie (pewność %.0f%%, próg %.0f%%) – zwiększ czułość".format(wakeConf * 100, thr * 100)
                else -> "czekam na „${wakeName()}” na początku zdania"
            }
            if (p.showHeard && now - hintAt > 6000) { hintAt = now; main.post { RobotBus.sayQuiet("👂 „$text” – $lastWhy", 2500) } }
            return
        }
        val (acts, pure) = parse(text)
        if (acts.isEmpty() || !pure) { lastWhy = "bez „${wakeName()}”: nie rozpoznano komendy"; return }
        if (!conv && !look && p.alwaysSafe && toks.size <= 2 && acts.all { it.kind in setOf("stop", "ack", "endconv") || (it.kind == "emo" && it.a in 6..7) }) return
        lastHeard = text; lastHeardAt = now
        if (conv || p.listenConv) openConv(p)
        main.post { run(acts, fromAi = false) }
    }

    /** tekst rozpoznany w rozmowie z AI: szybka komenda od razu; true = była to czysta komenda */
    private val AI_HANDLES = setOf("chat", "remember", "noteadd", "shopadd", "taskadd", "remind", "list", "bdays", "whoami", "shopclear", "endconv", "humor", "depart", "see")
    /** speak = false: odpowiedź i tak przyjdzie głosem z serwera (Xiaozhi) – robot nie mówi sam (v0.33) */
    fun onAiText(text: String, speak: Boolean = true): Boolean {
        val (all, pure) = parse(text)
        if (!pure) return false
        val acts = all.filter { it.kind !in AI_HANDLES }   // v0.28: pamięć w rozmowie obsługuje AI (narzędzia self.memory.*)
        if (acts.isEmpty()) return false
        lastHeard = text; lastHeardAt = System.currentTimeMillis()
        main.post { run(acts, fromAi = true, mute = !speak) }
        return true
    }

    /** czy narzędzie AI dubluje komendę wykonaną przed chwilą (głos był szybszy) */
    fun recentlyDone(kind: String, ms: Long = 5000): Boolean = synchronized(doneAt) { (doneAt[kind] ?: 0L) > System.currentTimeMillis() - ms }

    // ---------------------------------------------------------------- wykonanie
    private fun run(acts: List<Act>, fromAi: Boolean, mute: Boolean = false) {
        var delay = 0L
        val rm = Ai.ctx?.let { Prefs(it).voiceReply } ?: 1                   // v0.29: piknięcia / piknięcie + mowa / mowa
        val chirp = !fromAi && rm != 2
        val talk = !fromAi && rm >= 1
        for ((i, a) in acts.withIndex()) {
            val key = a.kind + (if (a.kind == "look") "" else ":${a.a}")
            // ten sam ruch z Vosk i z rozmowy AI w ciągu 2 s – tylko raz
            val dup = synchronized(doneAt) { val t = doneAt[key] ?: 0L; val d = System.currentTimeMillis() - t < 2000; doneAt[key] = System.currentTimeMillis(); doneAt[a.kind] = System.currentTimeMillis(); d }
            if (dup) continue
            main.postDelayed({ exec(a, chirp && i == 0, talk && i == 0, mute) }, delay)
            delay += when (a.kind) { "emo", "show" -> 2600L; "gest", "fins" -> 1400L; "around" -> 4200L; "look" -> 900L; else -> 250L }
        }
        lastDone = acts.joinToString { it.kind }; lastDoneAt = System.currentTimeMillis()
        HmdBus.log("Głos: $lastHeard → $lastDone")
    }

    private fun ackColor(r: Int = 0, g: Int = 200, b: Int = 255) { if (RobotCtl.connected()) RobotLight.flash(r, g, b, 350) }

    private fun exec(a: Act, chirp: Boolean, talk: Boolean = false, mute: Boolean = false) {
        val c = Ai.ctx ?: return
        val p = Prefs(c)
        fun say(t: String) = RobotBus.say(t, 1500)
        when (a.kind) {
            "look" -> { RobotActs.look(a.a, a.b, a.c.toFloat()); if (chirp) beep(Chirp.CURIOUS); ackColor() }
            "center" -> { RobotActs.center(); if (chirp) beep(Chirp.ACK) }
            "around" -> { RobotActs.lookAround(); if (chirp) beep(Chirp.CURIOUS) }
            "keep" -> { RobotActs.keep(true); if (chirp) beep(Chirp.ACK); ackColor(255, 255, 255); say("Zostaję tak") }
            "back" -> { RobotActs.back(); if (chirp) beep(Chirp.MHM) }
            "stop" -> { RobotActs.stop(); if (chirp) beep(Chirp.ACK); ackColor(255, 60, 0) }
            "live" -> { RobotActs.live(); if (chirp) beep(Chirp.HAPPY) }
            "sleep" -> { RobotActs.sleep(); if (chirp) beep(Chirp.YAWN) }
            "wake" -> { RobotActs.wake(); if (chirp) beep(Chirp.HELLO) }
            "emo" -> {
                RobotActs.emo(a.a)
                if (chirp) beep(when (a.a) { 0, 9, 11 -> Chirp.HAPPY; 3 -> Chirp.SAD; 4 -> Chirp.ANGRY; 2 -> Chirp.SURPRISE; 5, 10 -> Chirp.YAWN; 6 -> Chirp.MHM; 7 -> Chirp.NO; 8 -> Chirp.HELLO; else -> Chirp.CURIOUS })
            }
            "gest" -> { RobotActs.gesture(a.a, if (a.b > 0) a.b else 100); if (chirp) beep(if (a.a == 4) Chirp.YAWN else Chirp.MHM) }
            "fins" -> { RobotActs.flaps(listOf("wave_left", "wave_right", "flap", "up", "down")[a.a.coerceIn(0, 4)]); if (chirp) beep(Chirp.HAPPY) }
            "rgb" -> { RobotLight.set(a.a, a.b, a.c, a.d); if (chirp) beep(Chirp.ACK); say("💡 ${RobotLight.nameOf(a.a, a.b, a.c, p.voiceLang == "de")}") }
            "rgbfx" -> {
                val cal = intArrayOf(RobotConfig.ci("cr", 0), RobotConfig.ci("cg", 200), RobotConfig.ci("cb", 255))
                RobotLight.set(cal[0], cal[1], cal[2], a.a); if (chirp) beep(Chirp.ACK)
            }
            "bright" -> { val v = RobotLight.bright(a.a); if (chirp) beep(if (a.a > 0) Chirp.ACK else Chirp.MHM); say("💡 $v%") }
            "light" -> { RobotLight.on(a.a != 0); if (a.a != 0) RobotLight.auto(); if (chirp) beep(if (a.a != 0) Chirp.ACK else Chirp.MHM) }
            "auto" -> { RobotLight.auto(); if (chirp) beep(Chirp.ACK) }
            "face" -> { RobotActs.faceFollow(a.a != 0); if (chirp) beep(if (a.a != 0) Chirp.CURIOUS else Chirp.MHM); say(if (a.a != 0) "Patrzę na ciebie 👀" else "Nie śledzę twarzy") }
            "speed" -> { val v = RobotActs.speed(a.a); if (chirp) beep(Chirp.ACK); say("Szybkość $v%") }
            "lively" -> { val v = RobotActs.liveliness(a.a); if (chirp) beep(if (a.a > 0) Chirp.HAPPY else Chirp.MHM); say("Żywość $v%") }
            "home" -> { RobotActs.home(); if (chirp) beep(Chirp.ACK); say("Bazowanie…") }
            "check" -> {
                if (chirp) beep(Chirp.CURIOUS)
                Thread {
                    val txt = RobotActs.diagnose()
                    if (mute) main.post { RobotBus.sayQuiet(txt, 6000) } else robotTalk(txt)   // v0.33: w Xiaozhi tylko napis
                }.start()
            }
            "show" -> { RobotActs.emo(100); RobotLight.set(255, 0, 200, 4, 20); if (chirp) beep(Chirp.HELLO) }
            "mode" -> {
                p.voiceMode = a.a
                if (a.a == MODE_ROBOT) Ai.stop()
                beep(if (a.a == MODE_AI) Chirp.HELLO else Chirp.ACK)
                say(if (a.a == MODE_AI) "Tryb AI 🤖💬" else "Tryb robota 🤖")
                VoskEar.onModeChanged()
            }
            // v0.28: pamięć (offline, w trybie Robot i AI)
            "endconv" -> { windowUntil = 0; convOpen = false; beep(Chirp.MHM); say("👋") }
            "ack" -> { if (Pamiec.ack()) beep(Chirp.ACK) else if (chirp) beep(Chirp.MHM) }
            "remember", "noteadd", "shopadd", "taskadd", "remind" -> dictateFor(a.kind, p)
            "list" -> {
                val type = listOf(Pamiec.FACT, Pamiec.NOTE, Pamiec.SHOP, Pamiec.TASK, Pamiec.REM)[a.a.coerceIn(0, 4)]
                speak(Pamiec.listText(type))
            }
            "shopclear" -> { val r = Pamiec.done("wszystko", Pamiec.SHOP); beep(Chirp.ACK); say("🛒 $r") }
            "bdays" -> speak(Pamiec.birthdaysText(31))
            "whoami" -> {
                val sp = speakerName()
                speak(if (sp != null) "Poznaję cię, jesteś $sp." else if (Pamiec.people.none { it.voice != null }) "Nie znam jeszcze żadnego głosu. Naucz mnie w karcie Osoby i głosy." else "Nie poznaję tego głosu.")
            }
            // v0.36: wzrok robota
            "see" -> {
                if (chirp) beep(Chirp.CURIOUS)
                val txt = Vision.describe(p.voiceLang == "de")
                if (VisionCfg.on) RobotBus.showOnDk2(11, VisionCfg.dk2Sec * 1000L)
                if (mute) RobotBus.sayQuiet(txt, 6000) else robotTalk(txt)
            }
            "lock" -> { if (chirp) beep(Chirp.CURIOUS); if (!VisionCfg.on) say("Wzrok wyłączony") else Vision.lockOn(if (a.a == 1) "person" else "") }
            "unlock" -> { Vision.unlock(); if (chirp) beep(Chirp.MHM); say(if (p.voiceLang == "de") "Okay" else "Dobrze, już nie patrzę") }
            // v0.34: odjazdy – pobranie w tle, tablica na oczach, odpowiedź mową
            "depart" -> {
                if (chirp) beep(Chirp.MHM)
                say(if (p.voiceLang == "de") "🚌 Abfahrten…" else "🚌 Sprawdzam odjazdy…")
                val de = p.voiceLang == "de"
                Thread {
                    val txt = Transit.spokenDepartures("", de)
                    main.post { RobotBus.showOnDk2(9, 40_000) }
                    if (mute) main.post { RobotBus.sayQuiet(txt, 8000) } else robotTalk(txt)
                }.start()
            }
            // v0.34: pogoda – najpierw pobierz (wcześniej od razu „nie mam danych”)
            "chat" -> if (a.a == Phrases.Q_WEATHER) {
                if (chirp) beep(Chirp.MHM)
                Thread { Sky.refreshSync(c); robotTalk(Phrases.answer(a.a, c, p.voiceLang == "de")); main.post { RobotBus.showOnDk2(10, 20_000) } }.start()
            } else { if (chirp) beep(Chirp.MHM); robotTalk(Phrases.answer(a.a, c, p.voiceLang == "de"), if (chirp) 300L else 0L)   // v0.29: proste pytania offline
                if (a.a == Phrases.Q_PRAISE) RobotBus.flashEmotion(1, 2500) }
            "humor" -> humorAct(a.a, chirp, p.voiceLang == "de")
            "talk" -> {
                if (p.voiceMode == MODE_AI) { if (!Ai.active) Ai.toggle() }
                else { beep(Chirp.NO); say("Tryb robota – powiedz „${wakeName()}, tryb AI”") }
            }
        }
        if (a.kind !in setOf("look", "rgb", "stop", "keep", "list", "bdays", "whoami", "remember", "noteadd", "shopadd", "taskadd", "remind", "endconv", "ack", "chat", "humor")) ackColor()
        // v0.29: robot mówi (offline) – krótko, po piknięciu
        if (talk) {
            val de = p.voiceLang == "de"
            val plain = Phrases.reply(a, de)
            // v0.32: charakter – czasem przekomarzanie albo śmieszna wersja odpowiedzi (wykonanie i tak od razu)
            val t = if (plain != null && a.kind in FUN_KINDS) (Humor.tease(de)?.let { "$it $plain" } ?: Humor.funnyReply(a, de) ?: plain) else plain
            t?.let { robotTalk(it, if (chirp) 380L else 0L) }
        }
    }

    private val FUN_KINDS = setOf("look", "center", "around", "stop", "sleep", "wake", "emo", "rgb", "light", "home", "show", "fins")

    /** v0.32: 0 = bądź poważny (30 min), 1 = wygłupy z powrotem, 2 = rozśmiesz mnie, 3 = obraza */
    private fun humorAct(k: Int, chirp: Boolean, de: Boolean) {
        val c = Ai.ctx ?: return
        when (k) {
            0 -> { Humor.serious(30); beep(Chirp.MHM); RobotBus.flashEmotion(0, 2000)
                robotTalk(if (de) "In Ordnung. Ich bin jetzt ernst. Eine halbe Stunde lang." else "Dobrze. Jestem poważny. Bardzo poważny. Przez pół godziny.", if (chirp) 300L else 0L) }
            1 -> { Humor.playful(); beep(Chirp.HAPPY); RobotBus.flashEmotion(1, 2500)
                robotTalk(if (de) "Juhu! Der Spaß ist zurück." else "Hura! Wracam do wygłupów.", if (chirp) 300L else 0L) }
            2 -> if (de || !RobotCtl.connected()) { beep(Chirp.HAPPY); robotTalk(if (de) Phrases.answer(Phrases.Q_JOKE, c, true) else Humor.joke(), 300L) }
                 else Humor.antic()
            else -> if (Humor.level() > 0 && !de && RobotCtl.connected()) Humor.antic(3)
                 else { beep(Chirp.SAD); RobotBus.flashEmotion(2, 2500); robotTalk(if (de) "Das habe ich gehört. Ich bin jetzt beleidigt." else if (Humor.level() > 0) "Słyszałem to. Zapisuję w pamięci. Na zawsze." else "Przykro mi. Postaram się lepiej.", 300L) }
        }
    }

    // ---------------------------------------------------------------- v0.28: dyktowanie do pamięci
    private fun speak(t: String) = robotTalk(t)

    /** v0.29: dźwięk „po robociemu” – chyba że w ustawieniach „tylko mowa” */
    private fun beep(k: Int) { if (Ai.ctx?.let { Prefs(it).voiceReply } != 2) Chirp.play(k) }

    /** v0.29: robot mówi głosem (Android TTS offline + efekt robota); po mowie wraca poprzedni stan (np. sen) */
    fun robotTalk(t: String, delayMs: Long = 0L) {
        val c = Ai.ctx ?: return
        main.postDelayed({
            val prev = RobotBus.s.state.let { if (it == RobotBus.ST_SPEAK || it == RobotBus.ST_LISTEN) RobotBus.ST_NONE else it }
            RobotBus.sayQuiet(t, 2500L + t.length * 40L)
            Tts.speak(c, t) { main.post { if (!Ai.active && RobotBus.s.state == RobotBus.ST_SPEAK) { RobotBus.s.state = prev; RobotBus.changed() } } }
        }, delayMs)
    }

    private fun dictateFor(kind: String, p: Prefs) {
        val ask = when (kind) { "shopadd" -> "🛒 Co dopisać?"; "taskadd" -> "📋 Jakie zadanie?"; "remind" -> "⏰ O czym i kiedy przypomnieć?"; "noteadd" -> "📝 Co zanotować?"; else -> "🧠 Co zapamiętać?" }
        Chirp.play(Chirp.LISTEN); RobotBus.say(ask, 8000)
        if (RobotCtl.connected()) RobotLight.flash(0, 255, 120, 600)
        val until = System.currentTimeMillis() + 2000
        windowUntil = maxOf(windowUntil, until)
        VoskEar.dictate(10) { text -> main.post { saveDictated(kind, text, p) } }
    }

    private fun saveDictated(kind: String, text: String, p: Prefs) {
        if (text.isBlank()) { beep(Chirp.OOPS); RobotBus.say("Nic nie usłyszałem", 1500); return }
        val owner = speakerName() ?: ""
        val nice = text.trim()
        when (kind) {
            "shopadd" -> {
                val parts = nice.split(Regex("\\s+(i|oraz|und|a)\\s+|,")).map { it.trim() }.filter { it.isNotEmpty() }
                parts.forEach { Pamiec.add(Pamiec.SHOP, it, owner) }
                beep(Chirp.ACK); RobotBus.say("🛒 + " + parts.joinToString(", "), 2500)
            }
            "taskadd" -> { Pamiec.add(Pamiec.TASK, nice, owner); beep(Chirp.ACK); RobotBus.say("📋 $nice", 2500) }
            "noteadd" -> { Pamiec.add(Pamiec.NOTE, nice, owner); beep(Chirp.ACK); RobotBus.say("📝 $nice", 2500) }
            "remind" -> {
                val (due, rest) = Pamiec.parseWhen(nice)
                val what = rest.ifBlank { nice }
                if (due <= 0) { Pamiec.add(Pamiec.TASK, what, owner); beep(Chirp.MHM); speak("Nie usłyszałem godziny – zapisałem jako zadanie: $what") }
                else { Pamiec.add(Pamiec.REM, what, owner, due = due); beep(Chirp.ACK); RobotBus.say("⏰ ${Pamiec.fmtDue(due)}: $what", 3500) }
            }
            else -> {
                // „Paweł ma urodziny trzeciego maja” → osoba + urodziny
                val n = norm(nice)
                var about = ""
                if (n.contains("urodzin") || n.contains("geburtstag")) {
                    val bd = Pamiec.parseBirthday(nice)
                    val name = guessName(nice)
                    if (name != null) { Pamiec.upsertPerson(name, birthday = bd); about = Pamiec.findPerson(name)?.name ?: name }
                }
                Pamiec.add(Pamiec.FACT, nice, owner, about = about)
                beep(Chirp.ACK); RobotBus.say("🧠 Zapamiętane: $nice", 3000)
            }
        }
    }

    private val NAME_STOP = setOf("ma", "mam", "maja", "urodziny", "urodzin", "ur", "w", "na", "jest", "to", "moj", "moja", "moje", "syn", "corka", "kolega", "kolezanka",
        "hat", "am", "geburtstag", "mein", "meine", "der", "die", "das", "ist", "im", "i", "a", "dzien", "dnia", "roku")
    private fun guessName(t: String): String? {
        val toks = norm(t).split(' ').filter { it.isNotEmpty() }
        for ((i, tk) in toks.withIndex()) {
            if (tk in NAME_STOP || tk.length < 3 || tk.any { it.isDigit() }) continue
            if (Pamiec.parseBirthday(tk + " stycznia") != null && NumWords.day(toks, i) > 0) continue
            if (listOf("stycz", "lut", "mar", "kwie", "maj", "czerw", "lip", "sierp", "wrze", "pazdz", "listop", "grud", "januar", "februar", "april", "juni", "juli", "august", "septem", "oktob", "novem", "dezem").any { tk.startsWith(it) }) continue
            if (NumWords.day(toks, i) > 0) continue
            Pamiec.findPerson(tk)?.let { return it.name }
            return tk.replaceFirstChar { it.uppercase() }
        }
        return null
    }

    private fun ackListen() {
        beep(Chirp.LISTEN)
        Ai.ctx?.let { val p = Prefs(it); if (p.voiceReply == 2) robotTalk(Phrases.listening(p.voiceLang == "de")) }   // v0.29
        RobotBus.flashEmotion(4, 900)
        if (RobotCtl.connected()) { RobotLight.flash(0, 255, 120, 500); RobotX.send("GEST 11 60") }
    }

    private fun notUnderstood(t: String, p: Prefs) {
        if (p.voiceMode == MODE_AI && AiConfig.enabled && AiConfig.backend != AiConfig.OFF) {
            // „X, …” z czymś spoza listy → rozmowa z AI
            if (!Ai.active) Ai.toggle()
            return
        }
        beep(Chirp.OOPS)
        if (p.voiceReply >= 1) robotTalk(Phrases.notUnderstood(p.voiceLang == "de"), if (p.voiceReply == 1) 350L else 0L)   // v0.29
        RobotBus.flashEmotion(4, 1200)
        if (RobotCtl.connected()) { RobotX.send("GEST 11 80"); RobotLight.flash(255, 120, 0, 400) }
        RobotBus.say("?? „$t”", 1800)
    }

    // ---------------------------------------------------------------- słowa dla Vosk (gramatyka) – pełne formy z polskimi znakami
    const val WORDS_PL = "iks eks hej x tryb trybie ai sztuczna inteligencja robota robot rozmawiaj porozmawiaj pogadajmy rozmawiajmy pokaż co umiesz potrafisz " +
        "sprawdź się diagnostyka test zbazuj bazowanie skalibruj nie patrz na mnie śledź zostań tak trzymaj wróć normalnie spocznij odpocznij stop stój zatrzymaj " +
        "przestań wystarczy ruszaj żyj idź spać śpij zaśnij uśnij dobranoc obudź wstawaj pobudka ręce ręka ręką rękę rączki płetwy płetwa płetwami skrzydła skrzydło ramiona " +
        "w górę do góry górę góry podnieś unieś opuść dół dołu w dół lewa lewą lewo prawa prawą prawo pomachaj machaj machnij trzepocz tęcza tęczę kolorowo jaśniej ciemniej " +
        "zgaś wyłącz włącz zapal zaświeć świeć światło światła lampę taśmę automat automatycznie kolory kolor emocji czerwony czerwono czerwień pomarańczowy pomarańczowo " +
        "żółty żółto zielony zielono turkusowy turkusowo cyjan niebieski niebiesko granatowy granatowo fioletowy fioletowo różowy różowo biały biało oddychaj oddech " +
        "pulsuj migaj mrugaj ciesz się radość uśmiechnij wesoły smutek smutny smutno płacz złość zły zła wściekły zdziw zdziwienie wow zaskoczony ciekawość zaciekawiony " +
        "senny śpiący zmęczony przytaknij kiwnij pokręć głową głowa głowę cześć witaj przywitaj siema tańcz zatańcz taniec schowaj chowaj wyjdź wysuń ukłoń ukłon pomyśl " +
        "zastanów ziewnij przeciągnij westchnij otrzep mucha nachyl przechyl rozejrzyj rozglądaj prosto wprost przed siebie środek spójrz popatrz trochę lekko mocno " +
        "bardzo maksymalnie i potem oraz a proszę szybciej wolniej spokojniej żywiej energicznie teraz " +
        "zapamiętaj zapisz zanotuj notatka notatki notatkę dodaj dopisz wpisz do zakupów zakupy listy listę lista kupić kupione wyczyść co mam przypomnij przypomnienia " +
        "czy robocie przypomnienie zadanie zadania nowe jakie moje kto ma urodziny kim jestem mówi poznajesz mnie dobrze okej przyjąłem jasne zrobione wiem dziękuję dzięki koniec przeczytaj " +
        "która godzina godzinę jest ile jaki jaka który dzisiaj dziś dzień data datę mamy jak się masz czujesz leci słychać jesteś imię nazywasz robisz lat umiesz " +
        "pomoc pomóż opowiedz powiedz kawał dowcip żart coś śmiesznego pogoda pogodę temperatura zimno ciepło bateria baterii naładowany brawo super fajny fajnie " +
        "kocham cię mądry grzeczny świetnie " +
        "odjazdy odjazd odjazdów najbliższe najbliższy następny autobus autobusy pociąg pociągi tramwaj przystanek przystanku przystanków kiedy jedzie odjeżdża podaj metro kolejka " +
        "rozśmiesz rozbaw zrób śmiesznego wygłupiaj wygłupy wygłupów wygłup bądź poważny poważna poważnie spoważniej zachowuj zabawny zabawna wesoły wyluzuj możesz " +
        "żartować żarty dość głupi głupek durny beznadziejny " +
        "widzisz ci trzymam pokazuję ręku dłoni to tego ten przedmiot rzecz obserwuj skup skaner wzrok puść zostaw cel"
    const val WORDS_DE = "iks ix hey modus ki roboter künstliche intelligenz unterhalte sprich mit mir reden zeig was du kannst selbsttest prüfe dich kalibrieren " +
        "referenz schau guck sieh mich an nicht bleib so halte zurück normal stopp halt anhalten hör auf genug beweg dich schlaf schlafen gute nacht wach auf aufwachen " +
        "arme arm flügel hoch runter links rechts winke wink flattern regenbogen bunt heller dunkler licht aus an ein lampe automatik rot orange gelb grün türkis cyan " +
        "blau dunkelblau lila violett rosa pink weiß atme puls blinke freu fröhlich lach traurig wütend sauer böse überrascht staune wow neugierig müde ja nicke nein " +
        "schüttel den kopf hallo servus tanz tanze versteck komm raus verbeuge denk nach gähne streck seufz um oben unten geradeaus gerade vorne bisschen etwas leicht " +
        "ganz stark weit und dann bitte schneller langsamer ruhiger lebhafter jetzt " +
        "merk dir speichere notiere notiz notizen setz schreib auf die einkaufsliste einkaufen kaufen gekauft was muss ich erinnere mich erinnerungen aufgabe aufgaben " +
        "neue welche meine wer hat geburtstag bin erkennst gut okay klar erledigt verstanden danke ende fertig lies sag " +
        "wie spät ist es uhr wieviel welcher welchen tag datum heute geht dir wer bist heißt kannst hilfe hilf witz erzähl lustig wetter temperatur kalt warm " +
        "akku batterie super toll brav klasse machst alt einen " +
        "abfahrt abfahrten haltestelle nächste nächsten bus busse zug züge straßenbahn wann fährt " +
        "siehst halte verfolge beobachte das dies " +
        "sei ernst locker quatsch lachen bring zum mach lustiges dumm doof blöd"

    /** gramatyka Vosk: każde słowo osobno (dowolne połączenia) + [unk] dla obcych słów */
    fun grammar(lang: String): String {
        val words = (if (lang == "de") WORDS_DE else WORDS_PL).split(' ').filter { it.isNotBlank() }.distinct()
        val sb = StringBuilder("[")
        words.forEach { sb.append('"').append(it).append("\",") }
        sb.append("\"[unk]\"]")
        return sb.toString()
    }
}
