package design.ix.imudisplaypro

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.SpeakerModel
import java.io.File
import java.util.concurrent.LinkedBlockingQueue

/**
 * v0.27 — „ucho” robota: rozpoznawanie komend offline (Vosk, model PL/DE w APK) — iX AI Software.
 *
 * Model leży w assets/vosk/pl i assets/vosk/de. Przy pierwszym uruchomieniu (albo po zmianie modelu) jest
 * rozpakowywany do pamięci aplikacji – aktualizacja aplikacji go nie kasuje.
 * Rozpoznawanie w trybie gramatyki (tylko słowa komend + [unk]) → szybko i bez pomyłek.
 * Mikrofon: gdy rozmawia Xiaozhi, „ucho” dostaje te same próbki (feed) – komendy działają w trakcie rozmowy;
 * gdy słucha Groq (rozpoznawanie Androida), ucho odpoczywa, a tekst z Groq trafia do VoiceCmd.onAiText.
 * v0.28: model głosu (assets/vosk/spk) – kto mówi; dyktowanie (wolny tekst do pamięci); nauka głosu osoby.
 */
object VoskEar {
    private const val RATE = 16000
    @Volatile var status = "wyłączone"; private set
    @Volatile var progress = -1; private set            // rozpakowywanie modelu 0..100, −1 = nie trwa
    @Volatile var ready = false; private set
    @Volatile var level = 0f; private set               // poziom mikrofonu (podgląd w ustawieniach)
    @Volatile private var running = false
    private var thread: Thread? = null
    private var ctx: Context? = null
    private var model: Model? = null
    private var modelLang = ""
    private var spk: SpeakerModel? = null
    @Volatile var spkReady = false; private set
    @Volatile var spkStatus = "brak"; private set
    private val fed = LinkedBlockingQueue<ShortArray>(64)
    // v0.28: dyktowanie (wolny tekst) i nauka głosu – obsługiwane w wątku ucha
    @Volatile private var dictCb: ((String) -> Unit)? = null
    @Volatile private var dictUntil = 0L
    @Volatile private var enrollCb: ((FloatArray?, Int) -> Unit)? = null
    @Volatile private var enrollUntil = 0L
    private val enrollVecs = ArrayList<FloatArray>()
    @Volatile var enrollLeft = 0; private set
    @Volatile var dictating = false; private set

    /** następna wypowiedź jako wolny tekst (np. „mleko i chleb”); cb("") gdy cisza */
    fun dictate(sec: Int = 8, cb: (String) -> Unit) {
        if (!ready) { cb(""); return }
        dictUntil = System.currentTimeMillis() + sec * 1000L; dictCb = cb; dictating = true
    }
    /** nauka głosu: zbieraj odciski głosu przez sec sekund; cb(średni wektor albo null, liczba próbek) */
    fun enroll(sec: Int, cb: (FloatArray?, Int) -> Unit) {
        if (!ready || !spkReady) { cb(null, 0); return }
        synchronized(enrollVecs) { enrollVecs.clear() }
        enrollUntil = System.currentTimeMillis() + sec * 1000L; enrollCb = cb
    }
    fun cancelEnroll() { enrollUntil = 1 }
    @Volatile private var lastFed = 0L

    fun statusText() = "Ucho (komendy offline): $status"

    fun init(c: Context) { if (ctx == null) ctx = c.applicationContext }

    /** włącz / wyłącz wg ustawień (bezpieczne do wielokrotnego wywołania) */
    fun apply(c: Context) {
        init(c)
        val p = Prefs(c)
        if (!p.voiceOn) { stop(); status = "wyłączone"; return }
        if (c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { stop(); status = "brak zgody na mikrofon"; return }
        if (running && modelLang == p.voiceLang) return
        stop(); start(c)
    }

    fun onModeChanged() { ctx?.let { apply(it) } }

    private fun start(c: Context) {
        running = true
        thread = Thread({ loop(c.applicationContext) }, "VoskEar").also { it.isDaemon = true; it.start() }
    }

    fun stop() {
        running = false
        thread?.let { it.interrupt(); try { it.join(1500) } catch (_: InterruptedException) {} }
        thread = null; ready = false
    }

    /** próbki 16 kHz mono z mikrofonu Xiaozhi (wątek nagrywania) */
    fun feed(pcm: ShortArray, n: Int) {
        if (!running || !ready) return
        lastFed = System.currentTimeMillis()
        if (!fed.offer(pcm.copyOf(n))) { fed.poll(); fed.offer(pcm.copyOf(n)) }
    }

    // ---------------------------------------------------------------- model
    private fun assetFiles(c: Context, dir: String, out: MutableList<String>) {
        val list = try { c.assets.list(dir) } catch (_: Exception) { null } ?: return
        if (list.isEmpty()) { out += dir; return }
        for (n in list) assetFiles(c, "$dir/$n", out)
    }

    /** rozpakuj assets/vosk/<lang> → files/vosk/<lang> (tylko gdy zawartość się zmieniła) */
    private fun ensureModel(c: Context, lang: String): File? {
        val d = ensureDir(c, "vosk/$lang")
        if (d == null && progress < 0 && !status.startsWith("rozpak")) status = "brak modelu „$lang” w APK (folder assets/vosk/$lang)"
        return d
    }

    private fun ensureDir(c: Context, dir: String): File? {
        val lang = dir.substringAfterLast('/')
        val files = ArrayList<String>(); assetFiles(c, dir, files)
        files.removeAll { it == dir }
        if (files.isEmpty() || (files.size == 1 && files[0].endsWith("README", true))) return null
        val dst = File(c.filesDir, dir)
        val sig = files.size.toString() + ":" + files.sorted().joinToString("|").hashCode()
        val mark = File(dst, ".ix_model")
        if (mark.exists() && mark.readText() == sig) return dst
        status = "rozpakowuję model ($lang)…"
        if (lang != "spk") android.os.Handler(android.os.Looper.getMainLooper()).post { RobotBus.say("Rozpakowuję model głosu ($lang)… ⏳", 4000) }
        dst.deleteRecursively(); dst.mkdirs()
        val buf = ByteArray(64 * 1024)
        for ((i, f) in files.withIndex()) {
            if (!running) return null
            progress = i * 100 / files.size
            val out = File(c.filesDir, f); out.parentFile?.mkdirs()
            c.assets.open(f).use { inp -> out.outputStream().use { o -> while (true) { val r = inp.read(buf); if (r <= 0) break; o.write(buf, 0, r) } } }
        }
        mark.writeText(sig); progress = -1
        if (lang != "spk") android.os.Handler(android.os.Looper.getMainLooper()).post { RobotBus.say("Model głosu gotowy – powiedz „${VoiceCmd.wakeName()}, cześć” 👋", 3500) }
        return dst
    }

    // ---------------------------------------------------------------- pętla
    @SuppressLint("MissingPermission")
    private fun loop(c: Context) {
        val p = Prefs(c)
        val lang = p.voiceLang
        try {
            LibVosk.setLogLevel(LogLevel.WARNINGS)
            if (model == null || modelLang != lang) {
                try { model?.close() } catch (_: Exception) {}
                model = null
                val dir = ensureModel(c, lang) ?: run { running = false; return }
                status = "wczytuję model ($lang)…"
                model = Model(dir.absolutePath); modelLang = lang
            }
        } catch (e: Throwable) { status = "błąd modelu: ${e.message}"; running = false; progress = -1; return }
        // v0.28: model głosu (kto mówi) – opcjonalny
        if (spk == null) {
            try {
                val sd = ensureDir(c, "vosk/spk")
                if (sd != null) { spk = SpeakerModel(sd.absolutePath); spkReady = true; spkStatus = "gotowy" } else spkStatus = "brak modelu (assets/vosk/spk)"
            } catch (e: Throwable) { spkStatus = "błąd: ${e.message}" }
        }
        val rec = try { Recognizer(model, RATE.toFloat(), VoiceCmd.grammar(lang)).also { it.setWords(true); if (spkReady && p.spkOn) it.setSpeakerModel(spk) } }
            catch (e: Throwable) { status = "błąd rozpoznawania: ${e.message}"; running = false; return }
        var free: Recognizer? = null
        fun freeRec(): Recognizer? {
            if (free == null) free = try { Recognizer(model, RATE.toFloat()).also { if (spkReady) it.setSpeakerModel(spk) } } catch (e: Throwable) { null }
            return free
        }
        ready = true
        status = "słucha (${lang.uppercase()}) – powiedz „${VoiceCmd.wakeName()}, …”"
        var ar: AudioRecord? = null
        val frame = ShortArray(1600)   // 100 ms
        try {
            while (running) {
                // mikrofon zajęty przez rozmowę? → próbki z Xiaozhi albo przerwa (Groq używa rozpoznawania Androida)
                val external = Xiaozhi.isRecording() || System.currentTimeMillis() - lastFed < 400
                // v0.33: cała rozmowa Groq (słucha → myśli → mówi → znów słucha), nie tylko chwila słuchania –
                // inaczej Vosk zajmował mikrofon między zdaniami i rozpoznawanie Google kończyło się błędem / ucho odpowiadało równolegle
                val groq = GroqAi.isActive()
                if (external || groq) {
                    ar?.let { try { it.stop() } catch (_: Exception) {}; it.release() }; ar = null
                    if (groq) { Thread.sleep(150); continue }
                    val f = fed.poll(300, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                    route(rec, ::freeRec, f, f.size)
                    continue
                }
                fed.clear()
                var a = ar
                if (a == null) {
                    val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                    val na = try { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400)) }
                        catch (e: Exception) { status = "mikrofon: ${e.message}"; Thread.sleep(2000); continue }
                    if (na.state != AudioRecord.STATE_INITIALIZED) { na.release(); status = "mikrofon zajęty"; Thread.sleep(2000); continue }
                    na.startRecording(); ar = na; a = na
                    if (status.startsWith("mikrofon")) status = "słucha (${lang.uppercase()}) – powiedz „${VoiceCmd.wakeName()}, …”"
                }
                val n = a.read(frame, 0, frame.size)
                if (n <= 0) { Thread.sleep(20); continue }
                route(rec, ::freeRec, frame, n)
            }
        } catch (_: InterruptedException) {
        } catch (e: Throwable) { status = "błąd: ${e.message}"
        } finally {
            ar?.let { try { it.stop() } catch (_: Exception) {}; it.release() }
            try { rec.close() } catch (_: Exception) {}
            try { free?.close() } catch (_: Exception) {}
            ready = false
            if (!running && status.startsWith("słucha")) status = "zatrzymane"
        }
    }

    private fun spkVec(js: JSONObject): FloatArray? {
        val a = js.optJSONArray("spk") ?: return null
        if (js.optInt("spk_frames", 0) < 60) return null
        return FloatArray(a.length()) { a.optDouble(it).toFloat() }
    }

    /** v0.28: dźwięk → nauka głosu / dyktowanie / komendy */
    private fun route(rec: Recognizer, freeRec: () -> Recognizer?, pcm: ShortArray, n: Int) {
        var s = 0.0; for (i in 0 until n) s += pcm[i] * pcm[i].toDouble()
        level = (kotlin.math.sqrt(s / n) / 4000.0).toFloat().coerceIn(0f, 1f)
        val now = System.currentTimeMillis()
        // nauka głosu
        enrollCb?.let { cb ->
            val fr = freeRec()
            if (fr == null) { enrollCb = null; cb(null, 0); return }
            enrollLeft = ((enrollUntil - now) / 1000).toInt().coerceAtLeast(0)
            val fin = now >= enrollUntil
            if (fr.acceptWaveForm(pcm, n) || fin) {
                val js = try { JSONObject(if (fin) fr.finalResult else fr.result) } catch (_: Exception) { null }
                js?.let { spkVec(it) }?.let { v -> synchronized(enrollVecs) { enrollVecs += norm(v) } }
            }
            if (fin) {
                enrollCb = null
                val l = synchronized(enrollVecs) { ArrayList(enrollVecs) }
                cb(if (l.isEmpty()) null else mean(l), l.size); rec.reset()
            }
            return
        }
        // dyktowanie
        dictCb?.let { cb ->
            val fr = freeRec()
            if (fr == null) { dictCb = null; dictating = false; cb(""); return }
            val fin = now >= dictUntil
            if (fr.acceptWaveForm(pcm, n) || fin) {
                val js = try { JSONObject(if (fin) fr.finalResult else fr.result) } catch (_: Exception) { null }
                val t = js?.optString("text")?.trim() ?: ""
                if (t.isNotEmpty() || fin) {
                    js?.let { spkVec(it) }?.let { VoiceCmd.onSpeakerVector(it) }
                    dictCb = null; dictating = false; rec.reset(); cb(t)
                }
            }
            return
        }
        accept(rec, pcm, n)
    }

    fun norm(v: FloatArray): FloatArray { var s = 0.0; v.forEach { s += it * it }; val k = (1.0 / kotlin.math.sqrt(s.coerceAtLeast(1e-9))).toFloat(); return FloatArray(v.size) { v[it] * k } }
    private fun mean(l: List<FloatArray>): FloatArray { val m = FloatArray(l[0].size); for (v in l) for (i in m.indices) m[i] += v[i] / l.size; return norm(m) }

    private fun accept(rec: Recognizer, pcm: ShortArray, n: Int) {
        if (!rec.acceptWaveForm(pcm, n)) return
        val js = try { JSONObject(rec.result) } catch (_: Exception) { return }
        spkVec(js)?.let { VoiceCmd.onSpeakerVector(it) }
        val text = js.optString("text").replace("[unk]", "").trim()
        if (text.isEmpty()) return
        // pewność słowa budzącego (iks / x / eks / ix)
        var wake = 0f
        js.optJSONArray("result")?.let { a ->
            for (i in 0 until a.length()) {
                val w = a.optJSONObject(i) ?: continue
                if (VoiceCmd.isWakeWord(w.optString("word"))) wake = maxOf(wake, w.optDouble("conf", 0.0).toFloat())
            }
        }
        VoiceCmd.onVosk(text, wake)
    }
}
