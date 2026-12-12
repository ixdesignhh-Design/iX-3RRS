package design.ix.imudisplaypro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

/**
 * Odjazdy na żywo w całych Niemczech (pociągi, S-Bahn, U-Bahn, autobusy, tramwaje, promy). Domyślnie Hamburg Hbf.
 * v0.34: dwa darmowe źródła. Najpierw Deutsche Bahn (v6.db.transport.rest), a gdy nie odpowiada –
 * Transitous (api.transitous.org, otwarte dane DELFI z opóźnieniami). Wcześniej było tylko DB: po wyłączeniu
 * starego systemu DB (HAFAS) serwis często zwraca błąd, a aplikacja pokazywała „Nic nie znaleziono”.
 * Przystanki z Transitous mają id z przedrostkiem „tx:”.
 */
object Transit {
    data class Stop(val id: String, val name: String, val dist: Int = -1, val products: String = "")
    data class Dep(val time: Long, val planned: Long, val delayMin: Int, val line: String, val product: String,
                   val direction: String, val platform: String, val cancelled: Boolean)

    private const val BASE = "https://v6.db.transport.rest"
    private const val TX = "https://api.transitous.org"
    @Volatile var stop = Stop("8002549", "Hamburg Hbf")
    @Volatile var deps: List<Dep> = emptyList()
    @Volatile var updated = 0L
    @Volatile var status = "brak danych"
    /** v0.34: skąd ostatnie dane / ostatni błąd – pokazywane w aplikacji */
    @Volatile var source = ""
    @Volatile var lastError = ""
    @Volatile var boardStyle = 1        // 0 DB, 1 HVV LED, 2 PKP
    val STYLES = listOf("DB", "HVV LED", "PKP")
    private var ctx: Context? = null
    @Volatile private var fetching = false
    /** przystanek DB → odpowiednik w Transitous (gdy DB nie działa) */
    private val txAlias = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** v0.34: po awarii DB przez 10 min pytamy od razu Transitous (bez czekania na DB) */
    @Volatile private var dbDownUntil = 0L
    private fun dbOk() = System.currentTimeMillis() > dbDownUntil
    private fun dbFailed(e: Exception) { dbDownUntil = System.currentTimeMillis() + 10 * 60_000L; HmdBus.log("DB transport.rest: ${e.message} – przez 10 min Transitous") }

    fun init(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext
        val sp = sp() ?: return
        stop = Stop(sp.getString("stopId", stop.id) ?: stop.id, sp.getString("stopName", stop.name) ?: stop.name)
        boardStyle = sp.getInt("boardStyle", boardStyle)
    }

    private fun sp() = ctx?.getSharedPreferences("ix_transit", Context.MODE_PRIVATE)

    fun selectStop(s: Stop) {
        stop = s; deps = emptyList(); updated = 0; status = "ładowanie…"
        sp()?.edit()?.putString("stopId", s.id)?.putString("stopName", s.name)?.apply()
        val fav = favorites().toMutableList(); fav.removeAll { it.id == s.id }; fav.add(0, Stop(s.id, s.name))
        saveFavorites(fav.take(8))
        refresh(true)
    }

    /** v0.34: usuń przystanek z ulubionych (długie przytrzymanie) */
    fun removeFavorite(s: Stop) {
        val fav = favorites().filter { it.id != s.id }
        saveFavorites(fav)
    }

    fun setStyle(i: Int) { boardStyle = i; sp()?.edit()?.putInt("boardStyle", i)?.apply() }

    fun favorites(): List<Stop> {
        val a = try { JSONArray(sp()?.getString("fav", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        val out = ArrayList<Stop>()
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(Stop(it.optString("id"), it.optString("name"))) }
        if (out.isEmpty()) out.add(Stop("8002549", "Hamburg Hbf"))
        return out
    }

    private fun saveFavorites(l: List<Stop>) {
        val a = JSONArray(); l.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name)) }
        sp()?.edit()?.putString("fav", a.toString())?.apply()
    }

    // ---------------------------------------------------------------- odjazdy

    /** Odśwież co 30 s (lub od razu) – w tle. */
    fun refresh(force: Boolean = false) {
        if (fetching) return
        if (!force && System.currentTimeMillis() - updated < 30_000) return
        fetching = true
        Thread { try { fetchNow() } finally { fetching = false } }.start()
    }

    /** v0.34: pobierz odjazdy teraz (blokuje – wołać z wątku w tle). true = są dane. */
    fun fetchNow(): Boolean {
        val s = stop
        val errs = ArrayList<String>()
        if (!s.id.startsWith("tx:") && dbOk()) {
            try { setDeps(s, dbDepartures(s.id), "Deutsche Bahn"); return true } catch (e: Exception) { errs += "DB: ${e.message}"; dbFailed(e) }
        }
        try {
            val txId = if (s.id.startsWith("tx:")) s.id.removePrefix("tx:") else txAlias[s.id] ?: txFindStop(s.name)?.id?.removePrefix("tx:")?.also { txAlias[s.id] = it }
                ?: throw Exception("nie znaleziono przystanku „${s.name}”")
            setDeps(s, txDepartures(txId), "Transitous"); return true
        } catch (e: Exception) { errs += "Transitous: ${e.message}" }
        lastError = errs.joinToString("; ")
        status = "błąd: $lastError"; HmdBus.log("Odjazdy: $status")
        return false
    }

    private fun setDeps(s: Stop, l: List<Dep>, src: String) {
        if (stop.id != s.id) return   // w międzyczasie wybrano inny przystanek
        deps = l.sortedBy { it.time }; updated = System.currentTimeMillis(); status = "ok"; source = src; lastError = ""
    }

    private fun parseTime(v: String): Long {
        if (v.isEmpty() || v == "null") return 0L
        val t = v.replace(Regex("\\.\\d+"), "").replace("Z", "+00:00")
        return try { SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).parse(t)?.time ?: 0L } catch (_: Exception) { 0L }
    }

    private fun dbDepartures(id: String): List<Dep> {
        val txt = Net.get(URL("$BASE/stops/${URLEncoder.encode(id, "UTF-8")}/departures?duration=120&results=15&remarks=false"), 6000, 0)
        val arr = if (txt.trimStart().startsWith("[")) JSONArray(txt) else JSONObject(txt).optJSONArray("departures") ?: JSONArray()
        val out = ArrayList<Dep>()
        for (i in 0 until arr.length()) {
            val d = arr.getJSONObject(i)
            val planned = parseTime(d.optString("plannedWhen", ""))
            val w = parseTime(d.optString("when", "")).let { if (it == 0L) planned else it }
            if (w == 0L) continue
            val line = d.optJSONObject("line")
            out.add(Dep(w, if (planned > 0) planned else w, d.optInt("delay", 0) / 60, line?.optString("name") ?: "?",
                line?.optString("product") ?: "", d.optString("direction", ""),
                d.optString("platform", "").let { if (it == "null") "" else it }, d.optBoolean("cancelled", false)))
        }
        return out
    }

    private fun txProduct(mode: String) = when (mode) {
        "SUBURBAN" -> "suburban"; "SUBWAY", "METRO" -> "subway"; "BUS", "COACH" -> "bus"; "TRAM" -> "tram"; "FERRY" -> "ferry"
        "HIGHSPEED_RAIL", "LONG_DISTANCE", "NIGHT_RAIL" -> "nationalExpress"; else -> "regional"
    }

    private fun txDepartures(id: String): List<Dep> {
        val txt = Net.get(URL("$TX/api/v1/stoptimes?stopId=${URLEncoder.encode(id, "UTF-8")}&n=15"), 10000)
        val arr = JSONObject(txt).optJSONArray("stopTimes") ?: JSONArray()
        val out = ArrayList<Dep>()
        for (i in 0 until arr.length()) {
            val d = arr.getJSONObject(i)
            val pl = d.optJSONObject("place") ?: continue
            val planned = parseTime(pl.optString("scheduledDeparture", ""))
            val w = parseTime(pl.optString("departure", "")).let { if (it == 0L) planned else it }
            if (w == 0L) continue
            val line = d.optString("displayName", "").ifBlank { d.optString("routeShortName", "") }.ifBlank { d.optString("tripShortName", "?") }
            val delay = if (planned > 0 && d.optBoolean("realTime", false)) ((w - planned) / 60_000).toInt() else 0
            out.add(Dep(w, if (planned > 0) planned else w, delay, line, txProduct(d.optString("mode", "")),
                d.optString("headsign", ""), pl.optString("track", "").ifBlank { pl.optString("scheduledTrack", "") }.let { if (it == "null") "" else it },
                d.optBoolean("cancelled", false) || d.optBoolean("tripCancelled", false)))
        }
        return out
    }

    // ---------------------------------------------------------------- szukanie przystanków

    /** v0.34: wyszukaj przystanek (blokuje). DB, a gdy nie działa / nic nie ma – Transitous. */
    fun searchSync(q: String): List<Stop> {
        val errs = ArrayList<String>()
        if (dbOk()) try {
            val r = parseStops(JSONArray(Net.get(URL("$BASE/locations?query=${URLEncoder.encode(q, "UTF-8")}&results=12&stops=true&addresses=false&poi=false"), 6000, 0)))
            if (r.isNotEmpty()) { lastError = ""; return r }
        } catch (e: Exception) { errs += "DB: ${e.message}"; dbFailed(e) }
        try {
            val r = txSearch(q)
            lastError = if (r.isEmpty() && errs.isNotEmpty()) errs.joinToString() else ""
            return r
        } catch (e: Exception) { errs += "Transitous: ${e.message}" }
        lastError = errs.joinToString("; "); HmdBus.log("Szukaj przystanku: $lastError")
        return emptyList()
    }

    private fun txSearch(q: String): List<Stop> {
        val a = JSONArray(Net.get(URL("$TX/api/v1/geocode?text=${URLEncoder.encode(q, "UTF-8")}&type=STOP&language=de"), 10000))
        val out = ArrayList<Stop>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (o.optString("type") != "STOP") continue
            val area = o.optJSONArray("areas")?.let { ar -> (0 until ar.length()).mapNotNull { ar.optJSONObject(it) }.firstOrNull { it.optBoolean("default") }?.optString("name") } ?: ""
            val name = o.optString("name")
            out.add(Stop("tx:" + o.optString("id"), if (area.isNotBlank() && !name.contains(area)) "$name ($area)" else name))
            if (out.size >= 12) break
        }
        return out.distinctBy { it.name }
    }

    private fun txFindStop(name: String): Stop? = try { txSearch(name).firstOrNull() } catch (_: Exception) { null }

    /** Wyszukiwanie przystanku po nazwie (wątek w tle, wynik na wątku głównym przez callback). */
    fun search(q: String, cb: (List<Stop>) -> Unit) = Thread {
        val r = searchSync(q)
        android.os.Handler(android.os.Looper.getMainLooper()).post { cb(r) }
    }.start()

    /** Przystanki w promieniu 2,5 km. */
    fun nearby(lat: Double, lon: Double, cb: (List<Stop>) -> Unit) = Thread {
        val errs = ArrayList<String>()
        var r: List<Stop> = emptyList()
        if (dbOk()) try {
            r = parseStops(JSONArray(Net.get(URL(String.format(Locale.US, "$BASE/locations/nearby?latitude=%.5f&longitude=%.5f&distance=2500&results=25", lat, lon)), 6000, 0)))
        } catch (e: Exception) { errs += "DB: ${e.message}"; dbFailed(e) }
        if (r.isEmpty()) try { r = txNearby(lat, lon) } catch (e: Exception) { errs += "Transitous: ${e.message}" }
        lastError = if (r.isEmpty()) errs.joinToString("; ") else ""
        if (lastError.isNotEmpty()) HmdBus.log("Przystanki w pobliżu: $lastError")
        android.os.Handler(android.os.Looper.getMainLooper()).post { cb(r) }
    }.start()

    private fun dist(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Int {
        val k = Math.cos(Math.toRadians((lat1 + lat2) / 2))
        val dx = (lon2 - lon1) * 111_320.0 * k; val dy = (lat2 - lat1) * 110_540.0
        return Math.sqrt(dx * dx + dy * dy).toInt()
    }

    private fun txNearby(lat: Double, lon: Double): List<Stop> {
        val dLat = 2500 / 110_540.0; val dLon = 2500 / (111_320.0 * Math.cos(Math.toRadians(lat)))
        val url = String.format(Locale.US, "$TX/api/v1/map/stops?min=%.5f,%.5f&max=%.5f,%.5f", lat - dLat, lon - dLon, lat + dLat, lon + dLon)
        val a = JSONArray(Net.get(URL(url), 10000))
        val out = ArrayList<Stop>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val id = o.optString("parentId", "").ifBlank { o.optString("stopId", "") }.let { if (it == "null") "" else it }
            if (id.isEmpty()) continue
            out.add(Stop("tx:$id", o.optString("name"), dist(lat, lon, o.optDouble("lat", lat), o.optDouble("lon", lon))))
        }
        // perony tego samego przystanku → jeden wpis (najbliższy)
        return out.sortedBy { it.dist }.distinctBy { it.name }.filter { it.dist <= 2500 }.take(25)
    }

    private fun parseStops(a: JSONArray): List<Stop> {
        val out = ArrayList<Stop>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (o.optString("type") != "stop" && o.optString("type") != "station") continue
            val p = o.optJSONObject("products")
            val prods = if (p == null) "" else listOf("bus" to "Bus", "suburban" to "S", "subway" to "U", "tram" to "Tram", "regional" to "RE", "nationalExpress" to "ICE", "ferry" to "Prom")
                .filter { p.optBoolean(it.first) }.joinToString(" ") { it.second }
            out.add(Stop(o.optString("id"), o.optString("name"), o.optInt("distance", -1), prods))
        }
        return out
    }

    // ---------------------------------------------------------------- v0.34: dla głosu i AI

    /** Najbliższe odjazdy jako zdanie do przeczytania (blokuje). stopName puste = bieżący przystanek. */
    fun spokenDepartures(stopName: String, de: Boolean = false, max: Int = 4): String {
        if (stopName.isNotBlank()) {
            val found = searchSync(stopName).firstOrNull()
                ?: return if (de) "Ich finde keine Haltestelle „$stopName“." else "Nie znalazłem przystanku „$stopName”." + (if (lastError.isNotEmpty()) " Serwis odjazdów nie odpowiada." else "")
            android.os.Handler(android.os.Looper.getMainLooper()).post { selectStop(found) }
            stop = found; deps = emptyList()
        }
        if (!fetchNow()) return if (de) "Die Abfahrtsdaten sind gerade nicht erreichbar." else "Nie mogę teraz pobrać odjazdów – serwis nie odpowiada albo nie ma internetu."
        val now = System.currentTimeMillis()
        val list = deps.filter { it.time > now - 30_000 && !it.cancelled }.take(max)
        if (list.isEmpty()) return if (de) "Von ${stop.name} fährt in den nächsten zwei Stunden nichts." else "Z przystanku ${stop.name} nic nie odjeżdża w ciągu dwóch godzin."
        val parts = list.map {
            val m = ((it.time - now) / 60_000).toInt()
            val whenTxt = if (de) (if (m <= 0) "jetzt" else "in $m Minuten") else (if (m <= 0) "teraz" else "za $m min")
            val late = if (it.delayMin > 0) (if (de) ", ${it.delayMin} Minuten Verspätung" else ", spóźniony ${it.delayMin} min") else ""
            "${it.line} ${if (de) "nach" else "do"} ${it.direction} $whenTxt$late"
        }
        return (if (de) "Abfahrten ab ${stop.name}: " else "Odjazdy z ${stop.name}: ") + parts.joinToString("; ") + "."
    }
}

/** Tablica odjazdów na ekranie DK2 (style DB / HVV LED / PKP). */
class BoardView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val hm = SimpleDateFormat("HH:mm", Locale.getDefault())
    private var running = false

    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; Transit.refresh(true); postInvalidateOnAnimation() }
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }

    private fun lineColor(d: Transit.Dep): Int = when {
        d.product == "suburban" -> Color.rgb(0, 150, 64)
        d.product == "subway" -> when (d.line.trim()) { "U1" -> Color.rgb(0, 90, 170); "U2" -> Color.rgb(230, 0, 40); "U3" -> Color.rgb(255, 210, 0); "U4" -> Color.rgb(0, 150, 160); else -> Color.rgb(0, 90, 170) }
        d.product == "bus" -> Color.rgb(226, 0, 26)
        d.product == "tram" -> Color.rgb(200, 30, 60)
        d.product == "nationalExpress" || d.product == "national" -> Color.rgb(240, 240, 240)
        d.product == "ferry" -> Color.rgb(0, 140, 200)
        else -> Color.rgb(120, 130, 145)
    }

    override fun onDraw(c: Canvas) {
        Transit.refresh()
        val w = width.toFloat(); val h = height.toFloat(); val u = min(w, h)
        val style = Transit.boardStyle
        val bg = when (style) { 0 -> Color.rgb(10, 40, 110); 2 -> Color.rgb(8, 20, 60); else -> Color.rgb(6, 6, 8) }
        val fg = when (style) { 0 -> Color.WHITE; 2 -> Color.rgb(255, 210, 0); else -> Color.rgb(255, 176, 0) }
        c.drawColor(bg)
        val m = u * 0.04f
        // nagłówek: znak „H”, nazwa przystanku, zegar
        val hh = h * 0.13f
        p.color = Color.rgb(255, 210, 0); c.drawCircle(m + hh * 0.4f, m + hh * 0.45f, hh * 0.38f, p)
        p.color = Color.rgb(0, 120, 60); p.typeface = Typeface.create("sans-serif", Typeface.BOLD); p.textAlign = Paint.Align.CENTER
        p.textSize = hh * 0.5f; c.drawText("H", m + hh * 0.4f, m + hh * 0.62f, p)
        p.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD); p.textAlign = Paint.Align.LEFT
        p.color = fg; p.textSize = hh * 0.42f
        val name = Transit.stop.name
        var ns = p.textSize; while (p.measureText(name) > w * 0.55f && ns > 10) { ns *= 0.92f; p.textSize = ns }
        c.drawText(name, m + hh, m + hh * 0.6f, p)
        p.textAlign = Paint.Align.RIGHT; p.textSize = hh * 0.42f
        c.drawText(clock.format(Date()), w - m, m + hh * 0.6f, p)
        p.color = Color.argb(80, Color.red(fg), Color.green(fg), Color.blue(fg))
        c.drawRect(m, m + hh * 1.0f, w - m, m + hh * 1.0f + 2f, p)
        // wiersze
        val deps = Transit.deps
        val top = m + hh * 1.15f
        val rows = 7
        val rh = (h - top - m * 1.6f) / rows
        p.textAlign = Paint.Align.LEFT
        if (deps.isEmpty()) {
            p.color = fg; p.textSize = rh * 0.45f; p.textAlign = Paint.Align.CENTER
            c.drawText(when { Transit.status == "ok" -> "Brak odjazdów w najbliższych 2 godzinach"; Transit.status.startsWith("błąd") -> "Brak połączenia z serwisem odjazdów"; else -> "Ładowanie odjazdów…" }, w / 2, top + rh * 2f, p)
        }
        val now = System.currentTimeMillis()
        for ((i, d) in deps.filter { it.time > now - 60_000 }.take(rows).withIndex()) {
            val y = top + i * rh
            if (style == 1 && i % 2 == 1) { p.color = Color.argb(18, 255, 176, 0); c.drawRect(m, y, w - m, y + rh, p) }
            val base = y + rh * 0.66f
            // godzina + opóźnienie
            p.textAlign = Paint.Align.LEFT; p.color = fg; p.textSize = rh * 0.46f
            c.drawText(hm.format(Date(d.planned)), m, base, p)
            val tw = p.measureText("00:00")
            p.textSize = rh * 0.3f
            p.color = when { d.cancelled -> Color.rgb(255, 70, 60); d.delayMin > 0 -> Color.rgb(255, 120, 80); else -> Color.rgb(80, 220, 120) }
            c.drawText(if (d.cancelled) "odwołany" else if (d.delayMin > 0) "+${d.delayMin}" else "planowo", m, base + rh * 0.3f, p)
            // linia (znaczek)
            val lx = m + tw * 1.2f; val lw = u * 0.16f
            p.color = lineColor(d)
            c.drawRoundRect(RectF(lx, y + rh * 0.18f, lx + lw, y + rh * 0.78f), rh * 0.12f, rh * 0.12f, p)
            p.color = if (d.product == "nationalExpress" || d.product == "national" || p.color == Color.rgb(255, 210, 0)) Color.BLACK else Color.WHITE
            p.textAlign = Paint.Align.CENTER; p.textSize = rh * 0.38f
            c.drawText(d.line.take(6), lx + lw / 2, y + rh * 0.62f, p)
            // kierunek
            p.textAlign = Paint.Align.LEFT; p.color = fg; p.textSize = rh * 0.42f
            val dx = lx + lw + u * 0.03f
            val mins = ((d.time - now) / 60_000).toInt()
            val minsTxt = when { d.cancelled -> ""; mins <= 0 -> "teraz"; else -> "$mins min" }
            val right = w - m
            p.textAlign = Paint.Align.RIGHT
            val blink = mins <= 0 && (now / 500) % 2 == 0L
            if (!blink) c.drawText(minsTxt, right, base, p)
            val mw = p.measureText("00 min") + u * 0.03f
            p.textAlign = Paint.Align.LEFT
            var dir = d.direction
            while (dir.isNotEmpty() && p.measureText(dir) > right - mw - dx) dir = dir.dropLast(1)
            c.drawText(dir, dx, base, p)
            if (d.platform.isNotEmpty()) { p.textSize = rh * 0.26f; p.color = Color.argb(170, Color.red(fg), Color.green(fg), Color.blue(fg)); c.drawText("peron ${d.platform}", dx, base + rh * 0.3f, p) }
        }
        p.textAlign = Paint.Align.CENTER; p.textSize = u * 0.028f; p.color = Color.argb(120, 255, 255, 255)
        c.drawText("Dane: ${Transit.source.ifEmpty { "Deutsche Bahn / Transitous" }} · odświeżanie co 30 s · iX AI Software", w / 2, h - m * 0.5f, p)
        if (running) postInvalidateDelayed(250)
    }
}

/** Pogoda na ekranie DK2: animowana ikona, temperatura, opis, Księżyc. */
class WeatherView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val t0 = System.nanoTime()
    private var running = false
    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; Sky.refresh(context); postInvalidateOnAnimation() }
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val u = min(w, h)
        val t = (System.nanoTime() - t0) / 1e9f
        c.drawColor(if (Sky.isDay) Color.rgb(10, 22, 44) else Color.rgb(4, 6, 14))
        Sky.drawWeather(c, RectF(w * 0.04f, h * 0.1f, w * 0.48f, h * 0.9f), t)
        p.typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL); p.textAlign = Paint.Align.LEFT
        p.textSize = u * 0.32f
        c.drawText(if (Sky.temp.isNaN()) "--°" else "%.0f°".format(Sky.temp), w * 0.52f, h * 0.48f, p)
        p.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); p.textSize = u * 0.07f
        c.drawText(Sky.place, w * 0.53f, h * 0.18f, p)
        p.textSize = u * 0.06f; p.color = Color.argb(220, 220, 230, 245)
        c.drawText(Sky.describe(), w * 0.53f, h * 0.62f, p)
        p.textSize = u * 0.05f
        val extra = buildString {
            if (!Sky.feels.isNaN()) append("odczuwalna %.0f°  ".format(Sky.feels))
            if (Sky.humidity >= 0) append("wilg. ${Sky.humidity}%")
        }
        c.drawText(extra, w * 0.53f, h * 0.74f, p)
        if (!Sky.wind.isNaN()) c.drawText("wiatr %.0f km/h".format(Sky.wind), w * 0.53f, h * 0.84f, p)
        val ph = Sky.moonPhase()
        Sky.moon(c, w * 0.9f, h * 0.18f, u * 0.07f, ph)
        p.color = Color.WHITE
        if (running) postInvalidateOnAnimation()
    }
}
