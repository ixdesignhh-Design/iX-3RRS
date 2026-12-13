package design.ix.imudisplaypro

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

/**
 * Zapasowy mózg: rozpoznawanie mowy Androida (pl-PL) → Groq (model OpenAI-zgodny, narzędzia robota)
 * → głos Androida z efektem robota. Wymaga darmowego klucza z console.groq.com. — iX AI Software
 */
object GroqAi {
    private val main = Handler(Looper.getMainLooper())
    private var sr: SpeechRecognizer? = null
    @Volatile private var running = false
    /** v0.33: numer rozmowy – odpowiedź z poprzedniej (po stop / zmianie mózgu) nie jest już wypowiadana */
    @Volatile private var session = 0
    private val history = ArrayList<JSONObject>()
    @Volatile private var lastAnswer = ""

    /** v0.37: rozpoznany tekst to w większości słowa ostatniej odpowiedzi robota (echo z głośnika) */
    private fun isEcho(t: String): Boolean {
        fun words(x: String) = x.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }
        val a = words(t); if (a.size < 2 || lastAnswer.isBlank()) return false
        val b = words(lastAnswer).toSet()
        return a.count { it in b } >= a.size * 0.7f
    }

    private fun system() = AiConfig.persona + " Na końcu odpowiedzi możesz dodać znacznik emocji w nawiasach kwadratowych: " +
        "[happy], [sad], [angry], [surprised] albo [neutral]. Nie używaj Markdown ani emoji. " +
        (if (de()) "WICHTIG: Antworte immer auf Deutsch, kurz und natürlich. " else "") + "Teraz jest " +
        java.text.SimpleDateFormat("EEEE d MMMM yyyy, HH:mm", Locale("pl", "PL")).format(java.util.Date()) + ". " +
        Pamiec.promptContext().let { if (it.isBlank()) "" else "Z twojej pamięci: $it" }   // v0.28

    /** v0.27: rozpoznawanie Androida trzyma mikrofon (VoskEar odpoczywa) */
    @Volatile private var listening = false
    fun isListening() = running && listening
    /** v0.33: trwa rozmowa Groq (słucha, myśli albo mówi) – ucho Vosk oddaje wtedy mikrofon */
    fun isActive() = running
    private fun de() = Ai.ctx?.let { Prefs(it).voiceLang } == "de"

    fun start(c: Context) {
        if (AiConfig.groqKey.isBlank()) { Ai.error("Brak klucza Groq — wpisz go w zakładce Robot → AI"); return }
        running = true
        val s = ++session
        main.post { if (s == session) listen(c) }
    }

    fun stop() {
        running = false; listening = false; session++
        main.post { try { sr?.destroy() } catch (_: Exception) {}; sr = null }
        Tts.stop()
    }

    /** v0.33: błąd kończy też rozmowę Groq (wcześniej running zostawało true) */
    private fun fail(msg: String) { running = false; listening = false; Ai.error(msg) }

    private fun listen(c: Context) {
        if (!running) return
        if (!SpeechRecognizer.isRecognitionAvailable(c)) { fail("Rozpoznawanie mowy niedostępne na tym telefonie"); return }
        val s = session
        val r = sr ?: SpeechRecognizer.createSpeechRecognizer(c).also { sr = it }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { listening = true; Ai.listening() }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { listening = false; Ai.thinking() }
            override fun onError(error: Int) {
                listening = false
                // 7 = brak dopasowania, 6 = cisza → koniec rozmowy
                if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) { Ai.idle(); Ai.active = false; running = false; Ai.status = "gotowe (cisza)" }
                else fail("Rozpoznawanie mowy: błąd $error")
            }
            override fun onResults(results: Bundle?) {
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                listening = false
                if (t.isBlank()) { Ai.idle(); Ai.active = false; running = false; return }
                if (s != session || !running) return
                // v0.37: echo – mikrofon złapał własne słowa robota → nie odpowiadaj sam sobie, słuchaj dalej
                if (isEcho(t)) { HmdBus.log("Groq: pominięto echo „$t”"); if (running && AiConfig.continuous) main.postDelayed({ listen(c) }, 500) else { Ai.idle(); Ai.active = false; running = false }; return }
                Ai.userSaid(t)
                // v0.27: czysta komenda („w lewo”, „na zielono”) – wykonana od razu, bez pytania modelu
                if (VoiceCmd.onAiText(t)) { if (running && AiConfig.continuous) main.postDelayed({ listen(c) }, 900) else { Ai.idle(); Ai.active = false; running = false }; return }
                Ai.thinking()
                Thread { ask(c, t, s) }.start()
            }
            override fun onPartialResults(partial: Bundle?) {
                partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { if (it.isNotBlank()) RobotBus.sayQuiet("Ty: $it", 1500) }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (de()) "de-DE" else "pl-PL").putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        r.startListening(i)
    }

    private fun post(body: JSONObject): JSONObject {
        val r = MiniHttp.post("https://api.groq.com/openai/v1/chat/completions", body.toString(), mapOf("Authorization" to "Bearer ${AiConfig.groqKey.trim()}"))
        if (r.code !in 200..299) throw Exception("Groq HTTP ${r.code}: ${r.body.take(160)}")
        return JSONObject(r.body)
    }

    private fun ask(c: Context, text: String, s: Int) {
        try {
            history.add(JSONObject().put("role", "user").put("content", text))
            while (history.size > 12) history.removeAt(0)
            var answer = ""
            for (round in 0 until 4) {
                if (s != session) return   // v0.33: rozmowę przerwano – nie pytaj dalej
                val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", system()))
                history.forEach { msgs.put(it) }
                val res = post(JSONObject().put("model", AiConfig.groqModel).put("messages", msgs)
                    .put("tools", AiTools.openAiList()).put("tool_choice", "auto").put("temperature", 0.7).put("max_tokens", 400))
                val msg = res.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
                val calls = msg.optJSONArray("tool_calls")
                if (calls != null && calls.length() > 0) {
                    history.add(JSONObject().put("role", "assistant").put("content", msg.optString("content", "")).put("tool_calls", calls))
                    for (k in 0 until calls.length()) {
                        val tc = calls.getJSONObject(k); val fn = tc.getJSONObject("function")
                        val args = try { JSONObject(fn.optString("arguments", "{}").ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
                        val out = AiTools.call(fn.optString("name"), args)
                        history.add(JSONObject().put("role", "tool").put("tool_call_id", tc.optString("id")).put("content", out))
                    }
                    continue
                }
                answer = msg.optString("content", "").trim()
                history.add(JSONObject().put("role", "assistant").put("content", answer))
                break
            }
            // znacznik emocji
            Regex("\\[(happy|sad|angry|surprised|neutral)]", RegexOption.IGNORE_CASE).find(answer)?.let { Ai.emotion(it.groupValues[1]) }
            answer = answer.replace(Regex("\\[[a-zA-Z]+]"), "").replace("*", "").trim()
            if (answer.isEmpty()) answer = "Gotowe."
            // v0.33: rozmowę zatrzymano albo zmieniono mózg w trakcie myślenia → nie mów (wcześniej Groq odzywał się razem z Xiaozhi)
            if (s != session || !running) return
            Ai.robotSays(answer)
            lastAnswer = answer
            Tts.speak(c, answer) {
                if (s != session) return@speak
                // v0.37: chwila ciszy po mowie (pogłos w pokoju), dopiero potem mikrofon
                if (running && AiConfig.continuous) main.postDelayed({ if (s == session) listen(c) }, 700) else { Ai.idle(); Ai.active = false; running = false }
            }
        } catch (e: Exception) { if (s == session) fail("Groq: ${e.message}") }
    }
}

/**
 * Głos Androida (pl-PL) z efektem robota: synteza do pliku → efekt → odtwarzanie z poziomem dla ust.
 * Używany przez Groq i do czytania powiadomień.
 */
object Tts {
    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    @Volatile private var stopFlag = false
    private val playLock = Any()
    /** v0.30: ile zdań jest w drodze (synteza + odtwarzanie) – ucho nie słucha robota */
    private val active = java.util.concurrent.atomic.AtomicInteger(0)
    fun isBusy() = active.get() > 0
    /** v0.29: każde zdanie ma swój plik i swoje „gotowe” (jeden wspólny słuchacz – wcześniej drugie zdanie gubiło pierwsze) */
    private val pending = java.util.concurrent.ConcurrentHashMap<String, Pair<File, () -> Unit>>()
    @Volatile private var listenerSet = false

    private fun ensureListener(t: TextToSpeech) {
        if (listenerSet) return
        listenerSet = true
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                val (f, done) = pending.remove(utteranceId ?: return) ?: return
                Thread { play(f); f.delete(); done() }.start()
            }
            @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) {
                val (f, done) = pending.remove(utteranceId ?: return) ?: return
                f.delete(); done()
            }
            // v0.33: tts.stop() woła onStop (nie onDone/onError) – bez tego licznik „mówi” zostawał > 0 na zawsze,
            // ucho Vosk było głuche („pominięte – robot mówi”), a Humor milkł
            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                val (f, done) = pending.remove(utteranceId ?: return) ?: return
                f.delete(); done()
            }
        })
    }

    fun init(c: Context) {
        if (tts != null) return
        VoiceFx.init(c)
        tts = TextToSpeech(c.applicationContext) { st ->
            ready = st == TextToSpeech.SUCCESS
            if (ready) tts?.setLanguage(if (Ai.ctx?.let { Prefs(it).voiceLang } == "de") Locale.GERMANY else Locale("pl", "PL"))
        }
    }

    fun isReady() = ready

    fun stop() { stopFlag = true; try { tts?.stop() } catch (_: Exception) {} }

    /** v0.29: głosy Androida dla języka (offline pierwsze) */
    fun voices(de: Boolean): List<Voice> {
        val t = tts ?: return emptyList()
        if (!ready) return emptyList()
        val lang = if (de) "de" else "pl"
        return try {
            (t.voices ?: emptySet()).filter { it.locale.language == lang }
                .sortedWith(compareBy<Voice>({ !isOffline(it) }, { -it.quality }, { it.name }))
        } catch (_: Exception) { emptyList() }
    }

    fun isOffline(v: Voice) = !v.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in (v.features ?: emptySet())

    /** wybrany głos albo najlepszy offline (robot mówi bez internetu) */
    private fun pickVoice(t: TextToSpeech, de: Boolean) {
        val all = voices(de)
        if (all.isEmpty()) return
        val v = all.firstOrNull { it.name == VoiceFx.voiceName } ?: all.firstOrNull { isOffline(it) } ?: return
        try { if (t.voice?.name != v.name) t.voice = v } catch (_: Exception) {}
    }

    fun speak(c: Context, text: String, done: () -> Unit) = speak(c, text, done, 0)

    private fun speak(c: Context, text: String, done: () -> Unit, waited: Int) {
        init(c)
        // v0.33: nie mów w tym samym czasie co głos Xiaozhi (dwa głosy naraz) – poczekaj, aż skończy (maks. ~30 s)
        if (Xiaozhi.isSpeaking() && waited < 60) { Handler(Looper.getMainLooper()).postDelayed({ speak(c, text, done, waited + 1) }, 500); return }
        stopFlag = false
        val t = tts
        if (t == null || !ready) { Handler(Looper.getMainLooper()).postDelayed({ if (ready) speak(c, text, done, waited) else done() }, 800); return }
        val de = Prefs(c).voiceLang == "de"
        try { t.setLanguage(if (de) Locale.GERMANY else Locale("pl", "PL")) } catch (_: Exception) {}   // v0.27: przełącznik języka
        pickVoice(t, de)                                                                                 // v0.29: głos offline / wybrany
        t.setPitch(AiConfig.voicePitch / 100f); t.setSpeechRate(AiConfig.voiceRate / 100f)
        val id = "ix" + System.nanoTime()
        val f = File(c.cacheDir, "ix_tts_$id.wav")                                                      // v0.29: osobny plik – zdania się nie nadpisują
        // v0.30: po mowie stan wraca sam (wcześniej „mówi” mogło zostać na zawsze → ucho głuche)
        val prev = RobotBus.s.state.let { if (it == RobotBus.ST_SPEAK || it == RobotBus.ST_LISTEN || it == RobotBus.ST_THINK) RobotBus.ST_NONE else it }
        active.incrementAndGet()
        val finish: () -> Unit = {
            active.decrementAndGet()
            Handler(Looper.getMainLooper()).post { if (!Ai.active && RobotBus.s.state == RobotBus.ST_SPEAK) { RobotBus.s.state = prev; RobotBus.changed() } }
            done()
        }
        pending[id] = Pair(f, finish)
        ensureListener(t)
        Ai.speaking()
        if (t.synthesizeToFile(text, null, f, id) != TextToSpeech.SUCCESS) { pending.remove(id)?.second?.invoke() }
    }

    /** Odtwarza plik WAV (PCM 16 bit mono) przez VoicePlayer (efekt robota + poziom ust). Po kolei – bez nakładania. */
    private fun play(f: File) = synchronized(playLock) {
        try {
            RandomAccessFile(f, "r").use { raf ->
                val hdr = ByteArray(44); raf.readFully(hdr)
                val rate = (hdr[24].toInt() and 0xFF) or ((hdr[25].toInt() and 0xFF) shl 8) or ((hdr[26].toInt() and 0xFF) shl 16)
                val ch = hdr[22].toInt()
                val p = VoicePlayer(if (rate in 8000..48000) rate else 22050)
                val buf = ByteArray(4096); val pcm = ShortArray(2048)
                while (!stopFlag) {
                    val n = raf.read(buf); if (n <= 0) break
                    var k = 0; var i = 0
                    while (i + 1 < n) { pcm[k++] = ((buf[i].toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)).toShort(); i += 2 * ch.coerceAtLeast(1) }
                    p.write(pcm, k)
                }
                if (!stopFlag) p.drain(4000)
                Thread.sleep(150); p.release()
            }
        } catch (e: Exception) { HmdBus.log("TTS: ${e.message}") }
        Ai.voiceLevel = 0f
    }
}
