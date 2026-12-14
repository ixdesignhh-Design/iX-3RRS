package design.ix.imudisplaypro

import android.content.ContentUris
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Visualizer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import kotlin.math.sqrt

/**
 * Odtwarzacz robota X: pliki z telefonu + radio internetowe (radio-browser.info),
 * poziomy dla animacji (VU, suwaki, szpule), korektor, wyłącznik czasowy. — iX AI Software
 */
object Music {
    data class Track(val id: Long, val title: String, val artist: String, val dur: Long, val uri: Uri)
    data class Station(val name: String, val url: String, val country: String = "", val tags: String = "")

    const val FILE = 0; const val RADIO = 1
    @Volatile var tracks: List<Track> = emptyList()
    val queue = ArrayList<Int>()            // indeksy w tracks
    @Volatile var qPos = -1
    @Volatile var mode = FILE
    @Volatile var station: Station? = null
    @Volatile var playing = false
    @Volatile var paused = false
    @Volatile var preparing = false
    @Volatile var status = "stop"
    @Volatile var lastActive = 0L
    @Volatile var shuffle = false
    @Volatile var repeat = true
    @Volatile var seekDir = 0              // -1 przewijanie w tył, 1 w przód (animacja szpul)
    // poziomy do animacji
    @Volatile var level = 0f
    @Volatile var levelL = 0f
    @Volatile var levelR = 0f
    val bands = FloatArray(8)
    // wyłącznik czasowy
    @Volatile var sleepAt = 0L

    /** Stacje startowe — adres strumienia ustalany przy pierwszym włączeniu z katalogu radio-browser.info. */
    val DEFAULT_STATIONS = listOf(
        Station("RMF FM", "", "PL"), Station("Radio ZET", "", "PL"), Station("Radio 357", "", "PL"),
        Station("Polskie Radio Program III", "", "PL"), Station("NDR 2", "", "DE"), Station("Radio Hamburg", "", "DE"))
    val favorites = ArrayList<Station>()

    private var mp: MediaPlayer? = null
    private var vis: Visualizer? = null
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var ctx: Context? = null
    private val main = Handler(Looper.getMainLooper())
    val eqLevels = FloatArray(6) { 0.5f }   // 0..1 (0.5 = 0 dB)
    @Volatile var bassLevel = 0.3f
    @Volatile var trebleLevel = 0.5f

    fun init(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext
        val sp = c.getSharedPreferences("ix_music", Context.MODE_PRIVATE)
        try {
            val a = JSONArray(sp.getString("fav", "[]"))
            for (i in 0 until a.length()) a.getJSONObject(i).let { favorites.add(Station(it.optString("n"), it.optString("u"), it.optString("c"))) }
        } catch (_: Exception) {}
        if (favorites.isEmpty()) favorites.addAll(DEFAULT_STATIONS)
        shuffle = sp.getBoolean("shuffle", false); repeat = sp.getBoolean("repeat", true)
        main.post(tick)
    }

    fun saveFav() {
        val a = JSONArray(); favorites.forEach { a.put(JSONObject().put("n", it.name).put("u", it.url).put("c", it.country)) }
        ctx?.getSharedPreferences("ix_music", Context.MODE_PRIVATE)?.edit()?.putString("fav", a.toString())?.putBoolean("shuffle", shuffle)?.putBoolean("repeat", repeat)?.apply()
    }

    fun active() = playing || paused || preparing || System.currentTimeMillis() - lastActive < 1500
    fun title(): String = when {
        mode == RADIO -> station?.name ?: "Radio"
        qPos in queue.indices && queue[qPos] in tracks.indices -> tracks[queue[qPos]].title
        else -> "—"
    }
    fun artist(): String = if (mode == RADIO) "radio internetowe" else if (qPos in queue.indices && queue[qPos] in tracks.indices) tracks[queue[qPos]].artist else ""
    fun progress(): Float = try { val p = mp; if (p != null && mode == FILE && p.duration > 0) p.currentPosition / p.duration.toFloat() else 0f } catch (_: Exception) { 0f }
    fun position(): Int = try { mp?.currentPosition ?: 0 } catch (_: Exception) { 0 }
    fun duration(): Int = try { if (mode == FILE) mp?.duration ?: 0 else 0 } catch (_: Exception) { 0 }

    // ------------------------------------------------------------------ pliki

    fun scan(c: Context): Int {
        val out = ArrayList<Track>()
        val coll = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val proj = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION)
        try {
            c.contentResolver.query(coll, proj, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE")?.use { cur ->
                val ii = cur.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val ti = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val ai = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val di = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                while (cur.moveToNext()) {
                    val id = cur.getLong(ii)
                    val ar = cur.getString(ai) ?: ""
                    out.add(Track(id, cur.getString(ti) ?: "?", if (ar == "<unknown>") "" else ar, cur.getLong(di), ContentUris.withAppendedId(coll, id)))
                }
            }
        } catch (e: Exception) { HmdBus.log("Muzyka: ${e.message}") }
        tracks = out
        return out.size
    }

    fun playList(indices: List<Int>, start: Int = 0) {
        if (indices.isEmpty()) return
        queue.clear(); queue.addAll(indices)
        if (shuffle) queue.shuffle()
        qPos = start.coerceIn(0, queue.size - 1)
        mode = FILE
        open(tracks[queue[qPos]].uri.toString(), false)
    }

    fun playAll() = playList(tracks.indices.toList())

    /** Szuka utworu po nazwie / wykonawcy. */
    fun playByName(q: String): String {
        val c = ctx ?: return "brak"
        if (tracks.isEmpty()) scan(c)
        val s = q.lowercase().trim()
        val hits = tracks.indices.filter { tracks[it].title.lowercase().contains(s) || tracks[it].artist.lowercase().contains(s) }
        if (hits.isEmpty()) return "Nie znalazłem „$q” wśród ${tracks.size} utworów."
        main.post { playList(hits) }
        return "Puszczam: ${tracks[hits[0]].title}" + (if (hits.size > 1) " (i ${hits.size - 1} innych)" else "")
    }

    fun next() {
        if (mode == RADIO) { val i = favorites.indexOfFirst { it.url == station?.url }; playRadio(favorites[(i + 1).mod(favorites.size)]); return }
        if (queue.isEmpty()) return
        qPos = if (qPos + 1 < queue.size) qPos + 1 else if (repeat) 0 else { stop(); return }
        open(tracks[queue[qPos]].uri.toString(), false)
    }

    fun prev() {
        if (mode == RADIO) { val i = favorites.indexOfFirst { it.url == station?.url }; playRadio(favorites[(i - 1).mod(favorites.size)]); return }
        if (queue.isEmpty()) return
        if (position() > 4000) { seek(0); return }
        qPos = if (qPos > 0) qPos - 1 else queue.size - 1
        open(tracks[queue[qPos]].uri.toString(), false)
    }

    fun seek(ms: Int) { try { mp?.seekTo(ms.coerceAtLeast(0)) } catch (_: Exception) {} }
    fun skip(sec: Int) { if (mode == FILE) { seekDir = if (sec > 0) 1 else -1; seek(position() + sec * 1000); main.postDelayed({ seekDir = 0 }, 700) } }

    // ------------------------------------------------------------------ radio

    fun playRadio(st: Station) {
        mode = RADIO; station = st
        if (st.url.isNotBlank()) { open(st.url, true); return }
        preparing = true; status = "szukam stacji…"; lastActive = System.currentTimeMillis()
        Thread {
            val hit = search(st.name, st.country).firstOrNull() ?: search(st.name, "").firstOrNull()
            main.post {
                if (hit == null) { preparing = false; status = "nie znaleziono stacji"; return@post }
                val fixed = Station(st.name, hit.url, st.country)
                val i = favorites.indexOfFirst { it.name == st.name }
                if (i >= 0) { favorites[i] = fixed; saveFav() }
                station = fixed; open(fixed.url, true)
            }
        }.start()
    }

    fun playRadioByName(q: String): String {
        val s = q.lowercase()
        favorites.firstOrNull { it.name.lowercase().contains(s) }?.let { main.post { playRadio(it) }; return "Włączam ${it.name}" }
        val list = search(q, "")
        if (list.isEmpty()) return "Nie znalazłem stacji „$q”."
        main.post { playRadio(list[0]) }
        return "Włączam ${list[0].name}"
    }

    /** Wyszukiwanie stacji w katalogu radio-browser.info (bez klucza). */
    fun search(name: String, country: String): List<Station> {
        val q = StringBuilder("https://de1.api.radio-browser.info/json/stations/search?limit=40&hidebroken=true&order=clickcount&reverse=true")
        if (name.isNotBlank()) q.append("&name=").append(URLEncoder.encode(name, "UTF-8"))
        if (country.isNotBlank()) q.append("&countrycode=").append(country)
        return try {
            val a = JSONArray(Sky.get(URL(q.toString())))
            (0 until a.length()).mapNotNull { i ->
                val o = a.getJSONObject(i)
                val u = o.optString("url_resolved").ifBlank { o.optString("url") }
                if (u.isBlank()) null else Station(o.optString("name").trim(), u, o.optString("countrycode"), o.optString("tags"))
            }
        } catch (e: Exception) { HmdBus.log("Radio: ${e.message}"); emptyList() }
    }

    // ------------------------------------------------------------------ silnik

    private fun open(src: String, stream: Boolean) {
        val c = ctx ?: return
        release()
        preparing = true; status = "ładuję…"; lastActive = System.currentTimeMillis()
        val p = MediaPlayer()
        mp = p
        try {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            p.setWakeMode(c, PowerManager.PARTIAL_WAKE_LOCK)
            if (stream) p.setDataSource(src) else p.setDataSource(c, Uri.parse(src))
            p.setOnPreparedListener {
                if (mp !== it) return@setOnPreparedListener
                preparing = false; it.start(); playing = true; paused = false; status = if (mode == RADIO) "radio" else "odtwarzam"
                attachFx(it.audioSessionId)
                RobotBus.say("♪ ${title()}", 2500)
            }
            p.setOnCompletionListener { if (mp === it) { playing = false; next() } }
            p.setOnErrorListener { mp2, what, extra ->
                if (mp === mp2) { preparing = false; playing = false; status = "błąd ($what/$extra)"; RobotBus.say("Nie mogę odtworzyć", 2000) }
                true
            }
            p.prepareAsync()
        } catch (e: Exception) { preparing = false; status = "błąd: ${e.message}"; HmdBus.log("Muzyka: ${e.message}") }
    }

    private fun attachFx(session: Int) {
        try {
            vis = Visualizer(session).apply {
                captureSize = 256
                setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(v: Visualizer?, w: ByteArray?, rate: Int) {
                        if (w == null) return
                        var s = 0.0; var sl = 0.0; var sr = 0.0
                        for (i in w.indices) { val x = ((w[i].toInt() and 0xFF) - 128) / 128.0; s += x * x; if (i % 2 == 0) sl += x * x else sr += x * x }
                        val n = w.size.coerceAtLeast(1)
                        level = (sqrt(s / n) * 2.4).toFloat().coerceIn(0f, 1f)
                        levelL = (sqrt(sl / (n / 2.0)) * 2.4).toFloat().coerceIn(0f, 1f)
                        levelR = (sqrt(sr / (n / 2.0)) * 2.4).toFloat().coerceIn(0f, 1f)
                    }
                    override fun onFftDataCapture(v: Visualizer?, f: ByteArray?, rate: Int) {
                        if (f == null) return
                        val m = f.size / 2
                        for (b in 0 until 8) {
                            val lo = (1 shl b).coerceAtMost(m - 1); val hi = (1 shl (b + 1)).coerceAtMost(m)
                            var e = 0.0
                            for (k in lo until hi) { val re = f[2 * k].toDouble(); val im = f[2 * k + 1].toDouble(); e += sqrt(re * re + im * im) }
                            val v2 = (e / (hi - lo).coerceAtLeast(1) / 40.0).toFloat().coerceIn(0f, 1f)
                            bands[b] = bands[b] * 0.6f + v2 * 0.4f
                        }
                    }
                }, Visualizer.getMaxCaptureRate() / 2, true, true)
                enabled = true
            }
        } catch (e: Exception) { vis = null; HmdBus.log("Wizualizacja: ${e.message} (zezwól na mikrofon)") }
        try { eq = Equalizer(0, session).apply { enabled = true }; applyEq() } catch (_: Exception) { eq = null }
        try { bass = BassBoost(0, session).apply { enabled = true }; applyEq() } catch (_: Exception) { bass = null }
    }

    /** Korektor z suwaków decku (6 suwaków → pasma urządzenia), BASS i TREBLE. */
    fun applyEq() {
        val e = eq
        if (e != null) try {
            val n = e.numberOfBands.toInt(); val r = e.bandLevelRange
            for (b in 0 until n) {
                var v = eqLevels[(b * 6 / n).coerceIn(0, 5)]
                if (b == n - 1) v = (v + trebleLevel) / 2f
                e.setBandLevel(b.toShort(), (r[0] + (r[1] - r[0]) * v).toInt().toShort())
            }
        } catch (_: Exception) {}
        try { bass?.setStrength((bassLevel * 1000).toInt().toShort()) } catch (_: Exception) {}
    }

    fun pause() { try { mp?.pause(); paused = true; playing = false; status = "pauza" } catch (_: Exception) {} }
    fun resume() { try { if (mp != null && paused) { mp?.start(); paused = false; playing = true; status = if (mode == RADIO) "radio" else "odtwarzam" } else if (mp == null) { if (mode == RADIO) station?.let { playRadio(it) } else if (queue.isNotEmpty()) open(tracks[queue[qPos.coerceAtLeast(0)]].uri.toString(), false) else if (tracks.isNotEmpty()) playAll() } } catch (_: Exception) {} }
    fun toggle() { if (playing) pause() else resume() }
    fun stop() { release(); playing = false; paused = false; status = "stop"; lastActive = System.currentTimeMillis() }

    private fun release() {
        try { vis?.enabled = false; vis?.release() } catch (_: Exception) {}
        try { eq?.release(); bass?.release() } catch (_: Exception) {}
        vis = null; eq = null; bass = null
        try { mp?.release() } catch (_: Exception) {}
        mp = null
        level = 0f; levelL = 0f; levelR = 0f
    }

    // głośność systemowa 0..1
    fun volume(): Float { val am = ctx?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 0.5f; return am.getStreamVolume(AudioManager.STREAM_MUSIC) / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat() }
    fun setVolume(v: Float) { val am = ctx?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return; am.setStreamVolume(AudioManager.STREAM_MUSIC, (v.coerceIn(0f, 1f) * am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).toInt(), 0) }

    // wyłącznik czasowy + łagodne wyciszenie
    private val tick = object : Runnable {
        override fun run() {
            if (playing || paused) lastActive = System.currentTimeMillis()
            if (!playing) { level *= 0.85f; levelL *= 0.85f; levelR *= 0.85f; for (i in bands.indices) bands[i] *= 0.85f }
            val now = System.currentTimeMillis()
            if (sleepAt in 1..now) { sleepAt = 0; SleepBus.fallAsleep() }
            main.postDelayed(this, 250)
        }
    }
}
