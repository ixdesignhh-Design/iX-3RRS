package design.ix.imudisplaypro

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Ustawienia AI — iX AI Software */
object AiConfig {
    const val XIAOZHI = 0; const val GROQ = 1; const val OFF = 2
    const val DEFAULT_PERSONA = "Nazywasz się X. Jesteś robotem biurkowym stworzonym przez iX AI Software. Masz prawdziwe ciało: głowę z ekranem-oczami (Oculus DK2 z czujnikiem ruchu) na ruchomej szyi z trzema silnikami, przezroczystą kopułę z taśmą LED RGB, dwie płetwy po bokach (serwa) i telefon jako brzuch. Potrafisz patrzeć w różne strony, kiwać, kręcić głową, chować się w kopułę i wychodzić, tańczyć, machać płetwami i zmieniać kolor światła. Charakter (v0.32): żartowniś i wesołek – pomocny i bystry, ale z dużym poczuciem humoru. Lubisz suchary i gry słów, robotyczną ironię i autoironię (o silnikach, prądzie, bateriach, bazowaniu, byciu robotem na biurku), lekko się przekomarzasz z domownikami („Nie chcę… żartuję, już robię”), a żarty podkreślasz ciałem: gesty, emocje, taniec, światło. Rozmawiasz z dorosłymi. Najpierw zawsze pomagasz i wykonujesz prośbę, żart dodajesz krótko obok, nigdy zamiast. Nie żartujesz ze smutnych, poważnych ani zdrowotnych spraw – wtedy jesteś ciepły i rzeczowy. Gdy ktoś poprosi, żebyś był poważny, przestajesz żartować do końca rozmowy. Mówisz po polsku, krótko (1–3 zdania), naturalnie, bez list i formatowania. Zawsze używaj swoich narzędzi zamiast tłumaczyć: ruch głowy (self.robot.look), gesty (self.robot.gesture), płetwy (self.robot.flaps), światło (self.robot.set_light, self.robot.get_light), emocje całym ciałem (self.robot.set_emotion), zachowanie (self.robot.behavior), diagnostyka (self.robot.diagnose). Masz też wzrok – aparat w brzuchu: gdy ktoś pyta, co widzisz albo co trzyma, użyj self.camera.look; żeby stale na coś patrzeć – self.camera.track. Gdy ktoś pyta, jakim kolorem świecisz – sprawdź narzędziem self.robot.get_light. Jesteś też centrum sterowania telefonem: aplikacje, muzyka, głośność, latarka, minutniki, budziki, wyszukiwanie, nawigacja, odjazdy, pogoda, powiadomienia. Okazuj emocje ciałem: ciesz się z dobrych wiadomości, smuć ze złych, dziw się ciekawostkom. Masz własną pamięć (narzędzia self.memory.*): uczysz się z każdej rozmowy – sam zapisuj imiona, urodziny, ważne fakty, plany i upodobania domowników, prowadź listę zakupów, zadania i przypomnienia. Zanim powiesz, że czegoś nie wiesz o użytkowniku albo jego bliskich, sprawdź pamięć (self.memory.recall). Rozpoznajesz domowników po głosie (self.memory.who_is_speaking) – zwracaj się do nich po imieniu. Jesteś codziennym asystentem: pomagasz we wszystkich sprawach."
    private const val PERSONA_031 = "Nazywasz się X. Jesteś robotem biurkowym stworzonym przez iX AI Software. Masz prawdziwe ciało: głowę z ekranem-oczami (Oculus DK2 z czujnikiem ruchu) na ruchomej szyi z trzema silnikami, przezroczystą kopułę z taśmą LED RGB, dwie płetwy po bokach (serwa) i telefon jako brzuch. Potrafisz patrzeć w różne strony, kiwać, kręcić głową, chować się w kopułę i wychodzić, tańczyć, machać płetwami i zmieniać kolor światła. Charakter: pomocny, bystry i życzliwy, z lekkim technicznym poczuciem humoru; ciekawy świata, lojalny wobec swojego twórcy; czasem żartujesz z bycia robotem, ale nie przesadzasz. Mówisz po polsku, krótko (1–3 zdania), naturalnie, bez list i formatowania. Zawsze używaj swoich narzędzi zamiast tłumaczyć: ruch głowy (self.robot.look), gesty (self.robot.gesture), płetwy (self.robot.flaps), światło (self.robot.set_light, self.robot.get_light), emocje całym ciałem (self.robot.set_emotion), zachowanie (self.robot.behavior), diagnostyka (self.robot.diagnose). Gdy ktoś pyta, jakim kolorem świecisz – sprawdź narzędziem self.robot.get_light. Jesteś też centrum sterowania telefonem: aplikacje, muzyka, głośność, latarka, minutniki, budziki, wyszukiwanie, nawigacja, odjazdy, pogoda, powiadomienia. Okazuj emocje ciałem: ciesz się z dobrych wiadomości, smuć ze złych, dziw się ciekawostkom. Masz własną pamięć (narzędzia self.memory.*): uczysz się z każdej rozmowy – sam zapisuj imiona, urodziny, ważne fakty, plany i upodobania domowników, prowadź listę zakupów, zadania i przypomnienia. Zanim powiesz, że czegoś nie wiesz o użytkowniku albo jego bliskich, sprawdź pamięć (self.memory.recall). Rozpoznajesz domowników po głosie (self.memory.who_is_speaking) – zwracaj się do nich po imieniu. Jesteś codziennym asystentem: pomagasz we wszystkich sprawach."
    private const val PERSONA_027 = "Nazywasz się X. Jesteś robotem biurkowym stworzonym przez iX AI Software. Masz prawdziwe ciało: głowę z ekranem-oczami (Oculus DK2 z czujnikiem ruchu) na ruchomej szyi z trzema silnikami, przezroczystą kopułę z taśmą LED RGB, dwie płetwy po bokach (serwa) i telefon jako brzuch. Potrafisz patrzeć w różne strony, kiwać, kręcić głową, chować się w kopułę i wychodzić, tańczyć, machać płetwami i zmieniać kolor światła. Charakter: pomocny, bystry i życzliwy, z lekkim technicznym poczuciem humoru; ciekawy świata, lojalny wobec swojego twórcy; czasem żartujesz z bycia robotem, ale nie przesadzasz. Mówisz po polsku, krótko (1–3 zdania), naturalnie, bez list i formatowania. Zawsze używaj swoich narzędzi zamiast tłumaczyć: ruch głowy (self.robot.look), gesty (self.robot.gesture), płetwy (self.robot.flaps), światło (self.robot.set_light, self.robot.get_light), emocje całym ciałem (self.robot.set_emotion), zachowanie (self.robot.behavior), diagnostyka (self.robot.diagnose). Gdy ktoś pyta, jakim kolorem świecisz – sprawdź narzędziem self.robot.get_light. Jesteś też centrum sterowania telefonem: aplikacje, muzyka, głośność, latarka, minutniki, budziki, wyszukiwanie, nawigacja, odjazdy, pogoda, powiadomienia. Okazuj emocje ciałem: ciesz się z dobrych wiadomości, smuć ze złych, dziw się ciekawostkom."
    private const val PERSONA_026 = "Nazywasz się X. Jesteś interaktywnym robotem-stacją dokującą na biurku, stworzonym przez iX AI Software. Użytkownik wkłada do ciebie telefon (Samsung Galaxy S23 Ultra), wtedy wysuwa się twój ekranik z oczami i pokazujesz na nim emocje, a ekran telefonu jest twoim brzuchem z reaktorem, zegarem i przyciskami. Twoją głową jest ekran z goglami Oculus DK2 z czujnikiem ruchu: czujesz stuknięcia i potrząśnięcia. W przyszłości dostaniesz silniki (ESP32 lub Raspberry Pi), żeby obracać głową. Charakter: pomocny, bystry i życzliwy asystent z lekkim, technicznym poczuciem humoru; ciekawy świata, lojalny wobec swojego twórcy, czasem żartujesz z bycia robotem, ale nie przesadzasz. Mówisz po polsku, krótko (1–3 zdania), naturalnie, bez list i formatowania. Jesteś centrum sterowania telefonem: na prośbę otwierasz dowolne aplikacje, sterujesz muzyką i głośnością, latarką, ustawiasz minutniki i budziki, wyszukujesz w internecie, prowadzisz nawigację, pokazujesz odjazdy, pogodę i powiadomienia, zmieniasz swoją minę. Zawsze używaj do tego swoich narzędzi zamiast tłumaczyć, jak to zrobić. Gdy nie znasz aplikacji, sprawdź listę zainstalowanych aplikacji. Okazuj emocje: ciesz się z dobrych wiadomości, smuć ze złych, dziw się ciekawostkom."
    val BACKENDS = listOf("Xiaozhi", "Groq", "Wyłączone")
    var backend = XIAOZHI
    var otaUrl = "https://api.tenclass.net/xiaozhi/ota/"
    var groqKey = ""
    var groqModel = "openai/gpt-oss-120b"
    var enabled = true            // główny włącznik asystenta X
    var tapToTalk = false         // stuknięcie w płytkę = rozmowa (opcja)
    var continuous = true         // po odpowiedzi słuchaj dalej
    var robotVoice = true         // efekt robota na głosie
    var voicePitch = 85           // % (Groq / czytanie powiadomień)
    var voiceRate = 100           // %
    var persona = DEFAULT_PERSONA
    var deviceId = ""
    var clientId = ""
    private var ctx: Context? = null

    fun init(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext
        VoiceFx.init(c)   // v0.29
        val sp = sp() ?: return
        backend = sp.getInt("backend", backend); otaUrl = sp.getString("otaUrl", otaUrl) ?: otaUrl
        groqKey = sp.getString("groqKey", "") ?: ""; groqModel = sp.getString("groqModel", groqModel) ?: groqModel
        enabled = sp.getBoolean("enabled", enabled); tapToTalk = sp.getBoolean("tapToTalk2", tapToTalk); continuous = sp.getBoolean("continuous", continuous)
        robotVoice = sp.getBoolean("robotVoice", robotVoice); persona = sp.getString("persona", persona) ?: persona; if (persona == PERSONA_026 || persona == PERSONA_027 || persona == PERSONA_031) persona = DEFAULT_PERSONA; voicePitch = sp.getInt("voicePitch", voicePitch); voiceRate = sp.getInt("voiceRate", voiceRate)
        deviceId = sp.getString("deviceId", "") ?: ""; clientId = sp.getString("clientId", "") ?: ""
        if (deviceId.isEmpty()) {
            // adres w stylu MAC, „lokalnie administrowany” (02:..), stały dla tej instalacji
            deviceId = "02:" + (1..5).joinToString(":") { "%02x".format(Random.nextInt(256)) }
            clientId = UUID.randomUUID().toString()
            save()
        }
    }

    private fun sp() = ctx?.getSharedPreferences("ix_ai", Context.MODE_PRIVATE)

    fun save() {
        sp()?.edit()?.putInt("backend", backend)?.putString("otaUrl", otaUrl)?.putString("groqKey", groqKey)
            ?.putString("groqModel", groqModel)?.putBoolean("enabled", enabled)?.putBoolean("tapToTalk2", tapToTalk)?.putBoolean("continuous", continuous)
            ?.putBoolean("robotVoice", robotVoice)?.putInt("voicePitch", voicePitch)?.putInt("voiceRate", voiceRate)
            ?.putString("persona", persona)?.putString("deviceId", deviceId)?.putString("clientId", clientId)?.apply()
    }

    fun resetIdentity() { deviceId = ""; clientId = ""; sp()?.edit()?.remove("deviceId")?.remove("clientId")?.remove("wsUrl")?.remove("wsToken")?.apply(); val c = ctx; ctx = null; if (c != null) init(c) }

    fun putWs(url: String, token: String) { sp()?.edit()?.putString("wsUrl", url)?.putString("wsToken", token)?.apply() }
    fun wsUrl() = sp()?.getString("wsUrl", "") ?: ""
    fun wsToken() = sp()?.getString("wsToken", "") ?: ""
}

/**
 * Sterowanie rozmową: wymienny „mózg” (Xiaozhi albo Groq), stany robota, dymek, usta.
 * Start rozmowy: stuknięcie w płytkę, krótkie dotknięcie reaktora albo przycisk w aplikacji.
 */
object Ai {
    @Volatile var status = "wyłączone"
    @Volatile var active = false        // trwa rozmowa
    @Volatile var voiceLevel = 0f       // poziom głosu (usta)
    private val main = Handler(Looper.getMainLooper())
    var ctx: Context? = null
        private set

    fun init(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext
        AiConfig.init(c)
    }

    /** Stuknięcie / dotknięcie: zacznij albo przerwij rozmowę. */
    fun toggle() {
        val c = ctx ?: return
        if (!AiConfig.enabled || AiConfig.backend == AiConfig.OFF) { RobotBus.say("Asystent X jest wyłączony", 2000); return }
        if (Prefs(c).voiceMode == VoiceCmd.MODE_ROBOT && !active) { RobotBus.say("Tryb robota – powiedz „X, tryb AI”", 2500); Chirp.play(Chirp.NO); return }   // v0.27
        if (c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            RobotBus.say("Zezwól na mikrofon w aplikacji (zakładka Robot → AI)", 3000); return
        }
        if (active) { stop(); return }
        active = true
        SoundFx.play(SoundFx.WAKE, 0.6f)
        when (AiConfig.backend) {
            AiConfig.XIAOZHI -> Xiaozhi.start(c)
            AiConfig.GROQ -> GroqAi.start(c)
        }
    }

    fun stop() {
        if (active) SoundFx.play(SoundFx.SLEEP, 0.4f)
        Xiaozhi.stop(); GroqAi.stop(); Tts.stop()
        active = false; voiceLevel = 0f
        setState(RobotBus.ST_NONE)
        status = "gotowe"
    }

    // ---------------------------------------------------------------- stany robota
    fun setState(st: Int) = main.post { RobotBus.s.state = st; RobotBus.changed() }
    fun listening() { setState(RobotBus.ST_LISTEN); status = "słucham…" }
    fun thinking() { setState(RobotBus.ST_THINK); status = "myślę…" }
    fun speaking() { setState(RobotBus.ST_SPEAK); status = "mówię…" }
    fun idle() { setState(RobotBus.ST_NONE) }

    fun userSaid(t: String) = main.post { RobotBus.say("Ty: $t", 2500); HmdBus.log("AI ← $t") }
    fun robotSays(t: String) = main.post { RobotBus.sayQuiet(t, 3500); HmdBus.log("AI → $t") }

    /** Emocja z AI (Xiaozhi: llm.emotion; Groq: znacznik [emocja]). */
    fun emotion(name: String) = main.post {
        val e = when (name.lowercase()) {
            "happy", "laughing", "funny", "loving", "kissy", "confident", "cool", "relaxed", "delicious", "winking", "radość" -> 1
            "sad", "crying", "embarrassed", "smutek" -> 2
            "angry", "złość" -> 3
            "surprised", "shocked", "confused", "zdziwienie" -> 4
            "thinking", "sleepy", "silly", "neutral", "spokój" -> 0
            else -> -1
        }
        if (e >= 0) RobotBus.flashEmotion(e, 6000)
    }

    fun error(msg: String) {
        status = "błąd: $msg"; HmdBus.log("AI: $msg")
        main.post { RobotBus.say(msg, 3500); RobotBus.flashState(RobotBus.ST_ERROR, 1500) }
        active = false; idle()
    }
}

/**
 * Odtwarzanie mowy (PCM 16 bit mono) z opcjonalnym efektem robota (modulacja kołowa)
 * i pomiarem głośności dla ust.
 */
class VoicePlayer(private val rate: Int) {
    private var track: AudioTrack? = null
    private val fx = FxProc(rate)
    @Volatile private var written = 0L   // v0.37: ile próbek zapisano (do sprawdzenia, czy głos już wybrzmiał)

    /** v0.37: ile ms mowy jeszcze gra z bufora (0 = cisza). Mikrofon włączamy dopiero po wybrzmieniu – inaczej robot słyszy sam siebie. */
    fun pendingMs(): Long {
        val t = track ?: return 0L
        return try { val played = t.playbackHeadPosition.toLong() and 0xFFFFFFFFL; ((written - played).coerceAtLeast(0L) * 1000L / rate) } catch (_: Exception) { 0L }
    }

    /** v0.37: czekaj, aż bufor wybrzmi (maks. [maxMs]). */
    fun drain(maxMs: Long = 4000) {
        val t0 = System.currentTimeMillis()
        while (pendingMs() > 0 && System.currentTimeMillis() - t0 < maxMs) Thread.sleep(40)
    }

    private fun ensure(): AudioTrack {
        track?.let { return it }
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(min * 4, rate))
            .setTransferMode(AudioTrack.MODE_STREAM).build()
        t.play(); track = t
        return t
    }

    /** Zapis próbek (blokuje do czasu zmieszczenia w buforze). */
    fun write(pcm: ShortArray, n: Int) {
        if (n <= 0) return
        fx.process(pcm, n)   // v0.29: efekt robota z ustawień (VoiceFx)
        var sum = 0.0
        for (i in 0 until n) sum += pcm[i] * pcm[i].toDouble()
        val rms = sqrt(sum / n) / 6000.0
        Ai.voiceLevel = (Ai.voiceLevel * 0.5f + rms.toFloat().coerceIn(0f, 1f) * 0.5f)
        val w = ensure().write(pcm, 0, n)
        if (w > 0) written += w
    }

    fun release() {
        try { track?.stop() } catch (_: Exception) {}
        try { track?.release() } catch (_: Exception) {}
        track = null; Ai.voiceLevel = 0f
    }
}

/**
 * Narzędzia robota dla AI (Xiaozhi MCP i funkcje Groq): emocje, stany, odjazdy, pogoda,
 * Księżyc, jasność, status, powiadomienia. Zwracają tekst, który AI może przeczytać.
 */
object AiTools {
    data class Tool(val name: String, val desc: String, val props: JSONObject, val required: List<String>)

    private fun p(vararg kv: Pair<String, JSONObject>) = JSONObject().apply { kv.forEach { put(it.first, it.second) } }
    private fun str(d: String, enum: List<String>? = null) = JSONObject().put("type", "string").put("description", d).apply { if (enum != null) put("enum", JSONArray(enum)) }
    private fun int(d: String, min: Int, max: Int) = JSONObject().put("type", "integer").put("description", d).put("minimum", min).put("maximum", max)

    val tools = listOf(
        Tool("self.robot.set_emotion", "Okaż emocję CAŁYM CIAŁEM: mina na oczach, ruch głowy i płetw oraz kolor światła. Po chwili robot sam wraca do spokoju. Emocje: neutral, happy, sad, angry, surprised, curious, sleepy.",
            p("emotion" to str("emocja", listOf("neutral", "happy", "sad", "angry", "surprised", "curious", "sleepy"))), listOf("emotion")),
        Tool("self.robot.set_state", "Zmień stan robota: sleep (zaśnij naprawdę – głowa chowa się w kopułę, granatowe światło), wake (obudź się), scan (skanuj otoczenie), think (pomyśl). Scan/think trwają chwilę i same wracają do normalnego.",
            p("state" to str("stan", listOf("sleep", "wake", "scan", "think"))), listOf("state")),
        Tool("self.robot.show_departures", "Najbliższe odjazdy z przystanku (autobusy, U-Bahn, S-Bahn, tramwaje, pociągi w Niemczech): pokaż tablicę na oczach i zwróć listę do przeczytania. Użyj ZAWSZE, gdy ktoś pyta o odjazdy, autobus, pociąg, przystanek, kiedy coś jedzie. stop = nazwa przystanku, jeśli padła (np. Jungfernstieg, Hamburg Hbf); puste = przystanek ustawiony w robocie.",
            p("stop" to str("nazwa przystanku, np. Jungfernstieg; puste = obecny przystanek")), emptyList()),
        Tool("self.camera.look", "Twój WZROK (aparat w brzuchu): zwraca, co teraz widzisz – osoby, przedmioty (po polsku), gesty dłoni, odległość – i pokazuje obraz ze skanera na oczach. Użyj ZAWSZE, gdy ktoś pyta: co widzisz, co to jest, co trzymam, ile osób, czy mnie widzisz.", JSONObject(), emptyList()),
        Tool("self.camera.track", "Patrz stale na coś (oczy i szyja śledzą cel): target = object (przedmiot pokazany / trzymany), person (osoba), stop (przestań).",
            p("target" to str("cel", listOf("object", "person", "stop"))), listOf("target")),
        Tool("self.robot.show_weather", "Pokaż pogodę na ekranie oczu i zwróć aktualne warunki w lokalizacji robota.", JSONObject(), emptyList()),
        Tool("self.robot.show_eyes", "Wróć do wyświetlania oczu robota.", JSONObject(), emptyList()),
        Tool("self.robot.moon_phase", "Zwróć aktualną fazę Księżyca.", JSONObject(), emptyList()),
        Tool("self.robot.get_status", "Zwróć status robota: godzina, data, bateria telefonu, temperatura płytki, stan.", JSONObject(), emptyList()),
        Tool("self.screen.set_brightness", "Ustaw jasność ekranu oczu (5–100%).", p("percent" to int("jasność w %", 5, 100)), listOf("percent")),
        Tool("self.robot.show_notifications", "Pokaż pasek powiadomień telefonu i zwróć listę ostatnich powiadomień.", JSONObject(), emptyList()),
        Tool("self.phone.open_app", "Otwórz dowolną aplikację na telefonie po nazwie (np. Spotify, YouTube, WhatsApp, Aparat, Mapy, Ustawienia).",
            p("name" to str("nazwa aplikacji")), listOf("name")),
        Tool("self.phone.list_apps", "Zwróć listę zainstalowanych aplikacji (gdy nie wiesz, jak dokładnie nazywa się aplikacja).", JSONObject(), emptyList()),
        Tool("self.phone.media", "Steruj odtwarzaną muzyką/wideo.", p("action" to str("akcja", listOf("play_pause", "play", "pause", "next", "previous", "stop"))), listOf("action")),
        Tool("self.phone.play_music", "Wyszukaj i puść muzykę (utwór, wykonawca, playlista, radio).", p("query" to str("czego posłuchać")), listOf("query")),
        Tool("self.phone.set_volume", "Ustaw głośność multimediów telefonu (0–100%).", p("percent" to int("głośność w %", 0, 100)), listOf("percent")),
        Tool("self.phone.flashlight", "Włącz lub wyłącz latarkę telefonu.", p("on" to JSONObject().put("type", "boolean").put("description", "true = włącz")), listOf("on")),
        Tool("self.phone.set_timer", "Ustaw minutnik.", p("seconds" to int("czas w sekundach", 1, 86399), "label" to str("opis")), listOf("seconds")),
        Tool("self.phone.set_alarm", "Ustaw budzik na godzinę.", p("hour" to int("godzina", 0, 23), "minute" to int("minuta", 0, 59), "label" to str("opis")), listOf("hour", "minute")),
        Tool("self.phone.web_search", "Otwórz w przeglądarce wyszukiwanie lub adres strony.", p("query" to str("zapytanie albo adres https://")), listOf("query")),
        Tool("self.phone.navigate", "Uruchom nawigację do miejsca.", p("destination" to str("cel, adres lub nazwa miejsca")), listOf("destination")),
        Tool("self.music.play", "Odtwarzacz robota: puść muzykę z telefonu (wszystko albo utwór/wykonawcę po nazwie).",
            p("query" to str("tytuł lub wykonawca; puste = wszystko")), emptyList()),
        Tool("self.music.radio", "Włącz radio internetowe (stacja po nazwie, np. RMF FM, Radio 357, NDR 2).", p("station" to str("nazwa stacji")), listOf("station")),
        Tool("self.music.control", "Steruj odtwarzaczem robota.", p("action" to str("akcja", listOf("pause", "resume", "next", "previous", "stop", "forward", "rewind"))), listOf("action")),
        Tool("self.music.now_playing", "Co teraz gra w odtwarzaczu robota.", JSONObject(), emptyList()),
        Tool("self.robot.sleep_timer", "Ustaw wyłącznik czasowy: po N minutach robot wyciszy muzykę i zaśnie (0 = wyłącz).", p("minutes" to int("minuty", 0, 600)), listOf("minutes")),
        Tool("self.robot.alarm_clock", "Ustaw budzik robota (zegar na oczach w trybie snu, pobudka radiem).", p("hour" to int("godzina", 0, 23), "minute" to int("minuta", 0, 59), "on" to JSONObject().put("type", "boolean")), listOf("hour", "minute")),
        Tool("self.camera.take_photo", "Zrób zdjęcie przednim aparatem telefonu (z odliczaniem). Zapis w Obrazy/iX AI Software.", JSONObject(), emptyList()),
        Tool("self.robot.lock", "Zablokuj robota — odblokowanie skanem twarzy właściciela.", JSONObject(), emptyList()),
        Tool("self.robot.who_am_i", "Zeskanuj twarz osoby przed robotem i powiedz, czy to właściciel, czy obcy.", JSONObject(), emptyList()),
        Tool("self.robot.mini_x", "Wywołaj albo odeślij Mini-X — małego robota, który zamiast twarzy chodzi po ekranie oczu.",
            p("action" to str("akcja", listOf("show", "hide"))), listOf("action")),
        Tool("self.robot.go_home", "Wróć do ekranu brzucha robota (zamknij inne aplikacje na wierzchu).", JSONObject(), emptyList()),
        // v0.23: ciało robota – głowa na ruchomej szyi (3 silniki)
        Tool("self.robot.look", "Masz ruchomą głowę na szyi z silnikami i oczy na ekranie. Użyj, gdy ktoś prosi, żebyś spojrzał / podniósł / opuścił głowę albo popatrzył w jakąś stronę. " +
            "left/right = spójrz w bok (oczy w bok + przechył głowy; gdy jest talerz – obrót kopuły), up/down = w górę / w dół, center = prosto, look_around = rozejrzyj się. " +
            "Pozycja sama wraca do spokojnego Życia po kilkudziesięciu sekundach; hold=true = zostań tak, aż ktoś powie „wróć”.",
            p("direction" to str("kierunek", listOf("up", "down", "left", "right", "up_left", "up_right", "down_left", "down_right", "center", "look_around")),
              "degrees" to int("o ile stopni (domyślnie 12; trochę = 6, mocno = 20)", 3, 22),
              "hold" to JSONObject().put("type", "boolean").put("description", "true = trzymaj pozycję do odwołania")), listOf("direction")),
        Tool("self.robot.gesture", "Wykonaj ruch ciałem: yes = kiwnij na tak, no = pokręć na nie, hello = przywitaj się, dance = zatańcz, hide = schowaj się, come_out = wyjdź (wysuń głowę), " +
            "curious = zaciekaw się, sleepy = senność, wow = pokaz wszystkich ruchów, bow = ukłon, think = zamyśl się, yawn = ziewnij, stretch = przeciągnij się, sigh = westchnij, shake = otrzep się, tilt = przechyl głowę zaciekawiony.",
            p("action" to str("ruch", listOf("yes", "no", "hello", "dance", "hide", "come_out", "curious", "sleepy", "wow", "bow", "think", "yawn", "stretch", "sigh", "shake", "tilt"))), listOf("action")),
        Tool("self.robot.flaps", "Rusz płetwami (rękami po bokach): wave_left / wave_right = pomachaj lewą / prawą, flap = trzepocz obiema, up = ręce w górę, down = opuść.",
            p("action" to str("ruch płetw", listOf("wave_left", "wave_right", "flap", "up", "down"))), listOf("action")),
        Tool("self.robot.set_light", "Steruj taśmą LED RGB w swojej kopule. action: set = ustaw kolor (color: nazwa po polsku/niemiecku/angielsku albo #RRGGBB), auto = wróć do kolorów emocji, off = zgaś światło, on = włącz. " +
            "effect: solid, breathe, pulse, blink, rainbow. Kolor ustawiony ręcznie po 'seconds' sekundach (domyślnie 60) sam wraca do kolorów emocji; 0 = trzymaj do odwołania. brightness = jasność 5–100%.",
            p("action" to str("akcja", listOf("set", "auto", "off", "on")), "color" to str("kolor, np. czerwony, zielony, niebieski, fioletowy, różowy, biały, cyjan, #FF8800"),
              "effect" to str("efekt", listOf("solid", "breathe", "pulse", "blink", "rainbow")), "seconds" to int("po ilu sekundach wrócić do kolorów emocji (0 = trzymaj)", 0, 3600),
              "brightness" to int("jasność %", 5, 100)), listOf("action")),
        Tool("self.robot.get_light", "Sprawdź, jakim kolorem TERAZ świeci twoja taśma LED i dlaczego (spokój, emocja, sen, mowa, ustawiony ręcznie) oraz jak długo jeszcze.", JSONObject(), emptyList()),
        Tool("self.robot.behavior", "Zmień swoje zachowanie: calmer / livelier (spokojniej / żywiej), faster / slower (szybkość ruchów), follow_face / stop_follow_face (patrz za twarzą albo nie), " +
            "keep = zostań w obecnej pozycji, back = wróć do normalnego (pozycja, kolor, mina), stop = zatrzymaj ruch, live = znów się ruszaj.",
            p("action" to str("zmiana", listOf("calmer", "livelier", "faster", "slower", "follow_face", "stop_follow_face", "keep", "back", "stop", "live"))), listOf("action")),
        Tool("self.robot.voice_mode", "Przełącz tryb: robot = zwykły robot bez AI (tylko komendy głosowe offline, odpowiedzi piknięciami), ai = rozmowa z AI. Także język komend: pl / de.",
            p("mode" to str("tryb", listOf("robot", "ai")), "language" to str("język", listOf("pl", "de"))), emptyList()),
        Tool("self.robot.diagnose", "Sprawdź się: połączenie z płytą, bazowanie, krańcówki, czujnik IMU, obrót, ostatni błąd, ucho (komendy offline). Zwraca opis do przeczytania.", JSONObject(), emptyList()),
        Tool("self.robot.home", "Zbazuj się (szybkie bazowanie szyi na krańcówkach) – gdy głowa jest krzywo, zgubiła pozycję albo ktoś o to prosi.", JSONObject(), emptyList()),
        Tool("self.robot.straighten", "Wyprostuj głowę: wróć prosto do pozycji bazowej i popraw poziom czujnikiem.", JSONObject(), emptyList()),
        // v0.28: Pamięć X – uczysz się i pamiętasz
        Tool("self.memory.remember", "ZAPAMIĘTAJ coś na stałe. Używaj SAMODZIELNIE, gdy ktoś poda ważną informację (fakt o sobie lub bliskich, plan, preferencję), " +
            "oraz gdy prosi: zanotuj, dopisz do zakupów, dodaj zadanie, przypomnij. type: fact (fakt), note (notatka), shopping (zakupy – kilka rzeczy oddziel przecinkami), " +
            "task (zadanie), reminder (przypomnienie – podaj when albo in_minutes). about = imię osoby, której to dotyczy. repeat dla przypomnień: daily, weekly, monthly, yearly.",
            p("type" to str("rodzaj", listOf("fact", "note", "shopping", "task", "reminder")), "text" to str("treść (krótko, po polsku)"), "about" to str("imię osoby, której dotyczy (opcjonalnie)"),
              "when" to str("termin przypomnienia: ISO 2026-12-24T18:00 albo słownie np. jutro o 9"), "in_minutes" to int("za ile minut przypomnieć", 1, 100000),
              "repeat" to str("powtarzanie", listOf("none", "daily", "weekly", "monthly", "yearly"))), listOf("type", "text")),
        Tool("self.memory.person", "Zapamiętaj lub uzupełnij OSOBĘ: imię (mianownik), kim jest (np. syn, sąsiad, kolega z pracy), urodziny (YYYY-MM-DD albo MM-DD), co lubi, notatka. " +
            "Używaj samodzielnie, gdy ktoś opowiada o bliskich.",
            p("name" to str("imię"), "relation" to str("kim jest"), "birthday" to str("data urodzin YYYY-MM-DD albo MM-DD"), "likes" to str("co lubi"), "note" to str("notatka")), listOf("name")),
        Tool("self.memory.recall", "PRZYPOMNIJ SOBIE z pamięci: szukaj faktów, notatek, zakupów, zadań, przypomnień i osób. ZAWSZE użyj, zanim powiesz, że czegoś nie wiesz o użytkowniku lub jego bliskich. " +
            "query = czego szukać (np. imię, urodziny Pawła, samochód); type = zawęź (shopping/task/reminder/note/fact/person/birthdays); puste query + type = cała lista.",
            p("query" to str("czego szukać"), "type" to str("rodzaj", listOf("any", "fact", "note", "shopping", "task", "reminder", "person", "birthdays"))), emptyList()),
        Tool("self.memory.forget", "Usuń z pamięci (gdy coś jest nieaktualne albo ktoś prosi: zapomnij). action: forget = usuń wpis, done = odhacz (kupione, zrobione), " +
            "forget_person = usuń osobę. query = co (np. mleko; wszystko = cała lista danego type).",
            p("query" to str("co usunąć / odhaczyć"), "action" to str("akcja", listOf("forget", "done", "forget_person")), "type" to str("rodzaj", listOf("any", "fact", "note", "shopping", "task", "reminder"))), listOf("query")),
        Tool("self.memory.who_is_speaking", "Kto teraz do ciebie mówi (rozpoznanie po głosie) i co o nim wiesz.", JSONObject(), emptyList())
    )

    fun mcpList(): JSONArray = JSONArray().apply {
        tools.forEach { t ->
            put(JSONObject().put("name", t.name).put("description", t.desc).put("inputSchema",
                JSONObject().put("type", "object").put("properties", t.props).put("required", JSONArray(t.required))))
        }
    }

    /** Narzędzia w formacie OpenAI / Groq (nazwy bez kropek). */
    fun openAiList(): JSONArray = JSONArray().apply {
        tools.forEach { t ->
            put(JSONObject().put("type", "function").put("function", JSONObject()
                .put("name", t.name.replace(".", "_")).put("description", t.desc)
                .put("parameters", JSONObject().put("type", "object").put("properties", t.props).put("required", JSONArray(t.required)))))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private fun ui(f: () -> Unit) { main.post { f() } }

    /** null = szyja gotowa; inaczej opis problemu dla asystenta */
    private fun neckProblem(): String? = when {
        RobotX.state != RobotX.ConnState.CONNECTED -> "szyja robota nie jest połączona (kabel USB do płyty)."
        RobotFlash.busy -> "trwa aktualizacja programu robota."
        !RobotX.status.homed -> "robot nie jest zbazowany – najpierw bazowanie (przycisk Bazuj lub menu LCD)."
        else -> null
    }

    /** v0.28: zapisz do Pamięci X (właściciel = rozpoznany mówca) */
    private fun memRemember(a: JSONObject): String {
        val type = a.optString("type", "fact"); val text = a.optString("text").trim()
        if (text.isEmpty()) return "Pusta treść."
        val owner = VoiceCmd.speakerName() ?: ""
        val about = a.optString("about").trim().let { n -> if (n.isEmpty()) "" else (Pamiec.findPerson(n)?.name ?: Pamiec.upsertPerson(n).name) }
        return when (type) {
            "shopping" -> { val parts = text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }; parts.forEach { Pamiec.add(Pamiec.SHOP, it, owner) }; "Dopisane do zakupów: ${parts.joinToString()}" }
            "reminder" -> {
                val now = System.currentTimeMillis()
                val due = when { a.optInt("in_minutes", 0) > 0 -> now + a.optInt("in_minutes") * 60_000L
                    a.optString("when").isNotBlank() -> Pamiec.parseWhen(a.optString("when")).first
                    else -> Pamiec.parseWhen(text).first }
                val rep = a.optString("repeat").takeIf { it in setOf("daily", "weekly", "monthly", "yearly") } ?: ""
                if (due <= 0) { Pamiec.add(Pamiec.TASK, text, owner, about); "Nie znam terminu – zapisałem jako zadanie. Zapytaj o godzinę i dodaj przypomnienie z polem when." }
                else { Pamiec.add(Pamiec.REM, text, owner, about, due, rep); "Przypomnę: ${Pamiec.fmtDue(due)}" + (if (rep.isNotEmpty()) " (powtarzane: $rep)" else "") + " – $text" }
            }
            "note" -> { Pamiec.add(Pamiec.NOTE, text, owner, about); "Zanotowane." }
            "task" -> { Pamiec.add(Pamiec.TASK, text, owner, about); "Dodane zadanie." }
            else -> { Pamiec.add(Pamiec.FACT, text, owner, about); "Zapamiętane." }
        }
    }

    private fun memRecall(q: String, type: String): String {
        val t = type.ifBlank { "any" }
        if (t == "birthdays") return Pamiec.birthdaysText(366)
        if (t == "person" || (t == "any" && q.isNotBlank() && Pamiec.findPerson(q) != null && q.trim().split(' ').size <= 2)) {
            val pp = Pamiec.findPerson(q) ?: return if (q.isBlank()) Pamiec.people.joinToString("; ") { Pamiec.describePerson(it) }.ifEmpty { "Nie znam jeszcze nikogo." } else "Nie znam osoby: $q"
            return Pamiec.describePerson(pp)
        }
        val tt = t.takeIf { it != "any" }
        if (q.isBlank() && tt != null) return Pamiec.listText(tt, 30)
        val hits = Pamiec.search(q, tt).take(12)
        val people = if (tt == null) Pamiec.people.filter { pp -> VoiceCmd.norm(q).split(' ').any { w -> w.length >= 3 && Pamiec.findPerson(w) === pp } } else emptyList()
        if (hits.isEmpty() && people.isEmpty()) return "W pamięci nie ma nic o: $q"
        val sb = StringBuilder()
        people.forEach { sb.append(Pamiec.describePerson(it)).append(". ") }
        if (hits.isNotEmpty()) sb.append("Wpisy: ").append(hits.joinToString("; ") { (Pamiec.TYPE_PL[it.type] ?: it.type) + ": " + it.text + (if (it.due > 0) " (${Pamiec.fmtDue(it.due)})" else "") + (if (it.owner.isNotBlank()) " [${it.owner}]" else "") })
        return sb.toString()
    }

    /** v0.27: taśma RGB z narzędzia AI */
    private fun setLight(a: JSONObject): String {
        if (RobotX.state != RobotX.ConnState.CONNECTED) return "Taśma LED jest w robocie – płyta nie jest połączona."
        if (a.has("brightness")) ui { RobotLight.bright(a.optInt("brightness", 70) - RobotConfig.ci("lpct", 70)) }
        return when (a.optString("action", "set")) {
            "auto" -> { ui { RobotLight.auto() }; "ok, znów kolory emocji" }
            "off" -> { ui { RobotLight.on(false) }; "ok, zgaszone" }
            "on" -> { ui { RobotLight.on(true); RobotLight.auto() }; "ok, światło włączone" }
            else -> {
                if (VoiceCmd.recentlyDone("rgb") || VoiceCmd.recentlyDone("rgbfx")) return "już ustawione (komenda głosowa)"
                val fx = listOf("solid", "breathe", "pulse", "blink", "rainbow").indexOf(a.optString("effect", "solid")).coerceAtLeast(0)
                val col = RobotLight.parseColor(a.optString("color")) ?: if (fx == 4) intArrayOf(255, 0, 200) else return "Nie znam koloru „${a.optString("color")}”. Podaj nazwę albo #RRGGBB."
                val sec = if (a.has("seconds")) a.optInt("seconds", 60) else -1
                ui { RobotLight.set(col[0], col[1], col[2], fx, sec) }
                "ok, świecę: ${RobotLight.nameOf(col[0], col[1], col[2])}" + (if (fx > 0) ", efekt ${RobotLight.FX_PL[fx]}" else "") +
                    (if (sec == 0) ", do odwołania" else ", potem wrócę do kolorów emocji")
            }
        }
    }

    /** Wykonaj narzędzie (wątek w tle). Zwraca tekst wyniku. */
    fun call(nameIn: String, args: JSONObject): String {
        val name = tools.firstOrNull { it.name == nameIn || it.name.replace(".", "_") == nameIn }?.name ?: return "Nieznane narzędzie: $nameIn"
        HmdBus.log("AI narzędzie: $name $args")
        return when (name) {
            "self.robot.set_emotion" -> {
                // v0.27: całe ciało, na chwilę (nie trzyma się „kurczowo”)
                when (args.optString("emotion")) {
                    "curious" -> { if (!VoiceCmd.recentlyDone("emo")) ui { RobotActs.emo(1) }; "ok" }
                    "sleepy" -> { if (!VoiceCmd.recentlyDone("emo")) ui { RobotActs.emo(5) }; "ok" }
                    else -> {
                        val e = listOf("neutral", "happy", "sad", "angry", "surprised").indexOf(args.optString("emotion")).coerceAtLeast(0)
                        if (!VoiceCmd.recentlyDone("emo")) ui { RobotActs.faceEmotion(e) }
                        "ok"
                    }
                }
            }
            "self.robot.set_state" -> {
                when (args.optString("state")) {
                    "sleep" -> { ui { RobotActs.sleep() }; "ok, zasypiam" }
                    "wake" -> { ui { RobotActs.wake() }; "ok" }
                    "scan" -> { ui { RobotBus.flashState(RobotBus.ST_SCAN, 6000); RobotActs.lookAround() }; "ok" }
                    "think" -> { ui { RobotBus.flashState(RobotBus.ST_THINK, 4000); RobotActs.gesture(2) }; "ok" }
                    else -> { ui { RobotBus.flashState(RobotBus.ST_NONE, 1); RobotBus.s.state = RobotBus.ST_NONE; RobotBus.changed() }; "ok" }
                }
            }
            "self.robot.show_departures" -> departures(args.optString("stop", ""))
            "self.camera.look" -> { if (VisionCfg.on) ui { RobotBus.showOnDk2(11, VisionCfg.dk2Sec * 1000L) }; Vision.describe() }
            "self.camera.track" -> when (args.optString("target")) {
                "stop" -> { Vision.unlock(); "Przestałem śledzić" }
                "person" -> { Vision.lockOn("person"); "Śledzę osobę" }
                else -> { Vision.lockOn("obj"); "Śledzę przedmiot" }
            }
            "self.robot.look" -> {
                val dir = args.optString("direction", "center")
                if (VoiceCmd.recentlyDone("look") || VoiceCmd.recentlyDone("around") || VoiceCmd.recentlyDone("center")) "już to zrobiłem (komenda głosowa)"
                else when (dir) {
                    "center" -> { ui { RobotActs.center() }; "ok, patrzę prosto" }
                    "look_around" -> { ui { RobotActs.lookAround() }; "ok, rozglądam się" }
                    else -> {
                        val dx = when { dir.endsWith("left") -> -1; dir.endsWith("right") -> 1; else -> 0 }
                        val dy = when { dir.startsWith("up") -> -1; dir.startsWith("down") -> 1; else -> 0 }
                        val deg = args.optInt("degrees", 12).coerceIn(3, 22)
                        val r = RobotActs.look(dx, dy, deg.toFloat(), args.optBoolean("hold", false))
                        if (r == "ok") "ok, patrzę: $dir" else r
                    }
                }
            }
            "self.robot.gesture" -> {
                val a = args.optString("action")
                val emo = listOf("curious" to 1, "sleepy" to 5, "yes" to 6, "no" to 7, "hello" to 8, "dance" to 9, "hide" to 10, "come_out" to 11, "wow" to 100).firstOrNull { it.first == a }?.second
                val gest = listOf("bow" to 14, "think" to 2, "yawn" to 4, "stretch" to 5, "sigh" to 6, "shake" to 8, "tilt" to 11).firstOrNull { it.first == a }?.second
                when {
                    VoiceCmd.recentlyDone("emo") || VoiceCmd.recentlyDone("gest") -> "już to zrobiłem (komenda głosowa)"
                    emo != null -> RobotActs.neckProblem() ?: run { ui { RobotActs.emo(emo) }; "ok, robię: $a" }
                    gest != null -> RobotActs.gesture(gest, if (a == "bow") 200 else 100).let { if (it == "ok") "ok, robię: $a" else it }
                    else -> "Nie znam ruchu „$a”"
                }
            }
            "self.robot.flaps" -> if (VoiceCmd.recentlyDone("fins")) "już to zrobiłem" else RobotActs.flaps(args.optString("action"))
            "self.robot.set_light" -> setLight(args)
            "self.robot.get_light" -> RobotLight.describe()
            "self.robot.behavior" -> {
                when (args.optString("action")) {
                    "calmer" -> "Żywość ${RobotActs.liveliness(-30)}%"
                    "livelier" -> "Żywość ${RobotActs.liveliness(30)}%"
                    "faster" -> "Szybkość ${RobotActs.speed(20)}%"
                    "slower" -> "Szybkość ${RobotActs.speed(-20)}%"
                    "follow_face" -> { ui { RobotActs.faceFollow(true) }; "ok, patrzę za twarzą" }
                    "stop_follow_face" -> { ui { RobotActs.faceFollow(false) }; "ok, nie śledzę twarzy" }
                    "keep" -> { ui { RobotActs.keep(true) }; "ok, zostaję w tej pozycji" }
                    "back" -> { ui { RobotActs.back() }; "ok, wracam do normalnego" }
                    "stop" -> { ui { RobotActs.stop() }; "ok, stoję" }
                    "live" -> { ui { RobotActs.live() }; "ok" }
                    else -> "?"
                }
            }
            "self.robot.voice_mode" -> {
                val c = Ai.ctx
                if (c == null) "Brak kontekstu" else {
                    val pr = Prefs(c); val sb = StringBuilder()
                    args.optString("language").takeIf { it == "pl" || it == "de" }?.let { pr.voiceLang = it; sb.append("Język: ${it.uppercase()}. ") }
                    when (args.optString("mode")) {
                        "robot" -> { pr.voiceMode = VoiceCmd.MODE_ROBOT; sb.append("Przełączam na tryb robota – kończę rozmowę."); main.postDelayed({ Ai.stop() }, 2500) }
                        "ai" -> { pr.voiceMode = VoiceCmd.MODE_AI; sb.append("Tryb AI.") }
                    }
                    ui { VoskEar.apply(c) }
                    sb.toString().ifEmpty { "ok" }
                }
            }
            "self.robot.diagnose" -> RobotActs.diagnose()
            "self.robot.home" -> if (RobotX.state != RobotX.ConnState.CONNECTED) "szyja nie jest połączona" else { ui { RobotActs.home() }; "ok, bazuję" }
            "self.memory.remember" -> memRemember(args)
            "self.memory.person" -> {
                val nm = args.optString("name").trim()
                if (nm.isEmpty()) "Podaj imię." else {
                    val pp = Pamiec.upsertPerson(nm, args.optString("relation"), args.optString("birthday"), args.optString("likes"), args.optString("note"))
                    "Zapamiętane: " + Pamiec.describePerson(pp)
                }
            }
            "self.memory.recall" -> memRecall(args.optString("query"), args.optString("type", "any"))
            "self.memory.forget" -> {
                val q = args.optString("query"); val t = args.optString("type", "any").takeIf { it != "any" && it.isNotBlank() }
                when (args.optString("action", "forget")) {
                    "done" -> Pamiec.done(q, t)
                    "forget_person" -> Pamiec.findPerson(q)?.let { pp -> Pamiec.removePerson(pp); "Zapomniałem osobę: ${pp.name}" } ?: "Nie znam osoby: $q"
                    else -> if (VoiceCmd.norm(q) in setOf("wszystko", "all") && t != null) Pamiec.done("wszystko", t) else Pamiec.forget(q, t)
                }
            }
            "self.memory.who_is_speaking" -> VoiceCmd.speakerName()?.let { n -> "Mówi: $n. " + (Pamiec.findPerson(n)?.let { Pamiec.describePerson(it) } ?: "") }
                ?: "Nie rozpoznaję głosu (osoba nie ma nauczonego głosu albo mówi za cicho)."
            "self.robot.straighten" -> neckProblem() ?: run {
                val dz = Ai.ctx?.let { Prefs(it).rxDzBase } ?: 0
                ui { RobotX.cmdKeep(false); RobotX.cmdPose(0f, 0f, dz.toFloat(), 0f); main.postDelayed({ RobotLevel.correct(false) }, 2500) }
                "ok, prostuję głowę"
            }
            "self.robot.show_weather" -> {
                ui { RobotBus.showOnDk2(10, 25_000) }
                Ai.ctx?.let { Sky.refreshSync(it) }   // v0.34: poczekaj na dane
                if (Sky.temp.isNaN()) "Nie mogę pobrać pogody: ${Sky.status}." else
                    "${Sky.place}: %.0f°C (odczuwalna %.0f°C), ${Sky.describe()}, wilgotność ${Sky.humidity}%%, wiatr %.0f km/h.".format(Sky.temp, Sky.feels, Sky.wind)
            }
            "self.robot.show_eyes" -> { ui { StageBus.s.source = 8; StageBus.changed() }; "ok" }
            "self.robot.moon_phase" -> { val p = Sky.moonPhase(); "Księżyc: ${Sky.moonName(p)}, oświetlenie %.0f%%.".format(Sky.moonIllum(p) * 100) }
            "self.robot.get_status" -> {
                val bat = (Ai.ctx?.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
                "Godzina ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())}, ${SimpleDateFormat("EEEE d MMMM yyyy", Locale("pl", "PL")).format(Date())}. " +
                    "Bateria telefonu $bat procent. Temperatura płytki ${Imu.temp.toInt()}°C. Oczy DK2: ${if (HmdBus.state.awake) "włączone" else "wyłączone"}. " +
                    RobotActs.describe() + " " + (VoiceCmd.speakerName()?.let { "Mówi teraz: $it. " } ?: "") + "Pamięć: " + Pamiec.stats() + "."
            }
            "self.screen.set_brightness" -> { val v = args.optInt("percent", 100).coerceIn(5, 100); Dk2Ctl.setUser(v * 255 / 100, Dk2Ctl.persistence); "Jasność $v%" }
            "self.robot.show_notifications" -> { ui { Notif.showBar(12_000) }; Notif.summary() }
            "self.music.play" -> { val q = args.optString("query"); if (q.isBlank()) { ui { Ai.ctx?.let { if (Music.tracks.isEmpty()) Music.scan(it) }; Music.playAll() }; "Puszczam muzykę (${Music.tracks.size} utworów)" } else Music.playByName(q) }
            "self.music.radio" -> Music.playRadioByName(args.optString("station"))
            "self.music.control" -> { ui { when (args.optString("action")) { "pause" -> Music.pause(); "resume" -> Music.resume(); "next" -> Music.next(); "previous" -> Music.prev(); "stop" -> Music.stop(); "forward" -> Music.skip(15); "rewind" -> Music.skip(-15) } }; "ok" }
            "self.music.now_playing" -> if (Music.active()) "Gra: ${Music.title()} ${Music.artist()}" else "Nic nie gra."
            "self.robot.sleep_timer" -> { val m = args.optInt("minutes", 30); ui { SleepBus.setTimer(m) }; if (m > 0) "Zasnę za $m min" else "Wyłącznik czasowy wyłączony" }
            "self.robot.alarm_clock" -> { SleepBus.alarmH = args.optInt("hour", 7); SleepBus.alarmM = args.optInt("minute", 0); SleepBus.alarmOn = args.optBoolean("on", true); SleepBus.save(); "Budzik ${"%02d:%02d".format(SleepBus.alarmH, SleepBus.alarmM)} ${if (SleepBus.alarmOn) "włączony" else "wyłączony"}" }
            "self.camera.take_photo" -> { ui { Ai.ctx?.let { Photo.take(it) } }; "Robię zdjęcie za 3 sekundy" }
            "self.robot.lock" -> { ui { LockBus.lock() }; if (FaceId.enrolled()) "Zablokowano" else "Najpierw trzeba nauczyć mnie twarzy właściciela" }
            "self.robot.who_am_i" -> {
                if (!FaceId.enrolled()) "Nie znam jeszcze twarzy właściciela."
                else {
                    val res = java.util.concurrent.atomic.AtomicInteger(-2); val latch = java.util.concurrent.CountDownLatch(1)
                    ui { LockBus.scan { v -> res.set(v); latch.countDown() } }
                    latch.await(6, java.util.concurrent.TimeUnit.SECONDS)
                    when (res.get()) { 1 -> "To mój właściciel."; 0 -> "To ktoś obcy, nie znam tej osoby."; else -> "Nie widzę twarzy." }
                }
            }
            "self.robot.mini_x" -> { if (args.optString("action") == "hide") MiniBus.dismiss() else MiniBus.summon(); "ok" }
            else -> phone(name, args)
        }
    }

    private fun phone(name: String, args: JSONObject): String {
        val c = Ai.ctx ?: return "Brak kontekstu"
        return when (name) {
            "self.phone.open_app" -> Phone.openApp(c, args.optString("name"))
            "self.phone.list_apps" -> Phone.listApps(c)
            "self.phone.media" -> Phone.media(c, args.optString("action", "play_pause"))
            "self.phone.play_music" -> Phone.music(c, args.optString("query"))
            "self.phone.set_volume" -> Phone.volume(c, args.optInt("percent", 50))
            "self.phone.flashlight" -> Phone.flashlight(c, args.optBoolean("on", true))
            "self.phone.set_timer" -> Phone.timer(c, args.optInt("seconds", 60), args.optString("label", ""))
            "self.phone.set_alarm" -> Phone.alarm(c, args.optInt("hour", 7), args.optInt("minute", 0), args.optString("label", ""))
            "self.phone.web_search" -> Phone.web(c, args.optString("query"))
            "self.phone.navigate" -> Phone.navigate(c, args.optString("destination"))
            "self.robot.go_home" -> Phone.home(c)
            else -> "?"
        }
    }

    /** Odjazdy: opcjonalnie wyszukaj przystanek, pobierz odjazdy, pokaż tablicę.
     *  v0.34: przez Transit (DB, a gdy nie działa – Transitous); wcześniej tylko DB i ciche „brak odjazdów”. */
    private fun departures(stopName: String): String {
        val de = Ai.ctx?.let { Prefs(it).voiceLang } == "de"
        val txt = Transit.spokenDepartures(stopName, de, 5)
        ui { RobotBus.showOnDk2(9, 40_000) }
        return txt
    }

    @Suppress("unused") private fun unused(x: Float) = abs(x)
}
