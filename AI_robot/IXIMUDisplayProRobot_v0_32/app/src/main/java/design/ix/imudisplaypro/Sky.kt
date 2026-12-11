package design.ix.imudisplaypro

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.location.Geocoder
import android.location.LocationManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pogoda (Open-Meteo, bez klucza), faza Księżyca i pozycje planet (liczone lokalnie)
 * + rysowanie animowanych widżetów. Domyślnie Hamburg. — iX AI Software
 */
object Sky {
    // ---------------------------------------------------------------- lokalizacja
    @Volatile var lat = 53.5511
    @Volatile var lon = 9.9937
    @Volatile var place = "Hamburg"
    @Volatile var useGps = false

    @SuppressLint("MissingPermission")
    fun updateLocation(c: Context, force: Boolean = false) {
        if (!useGps && !force) { lat = 53.5511; lon = 9.9937; place = "Hamburg"; return }
        try {
            if (c.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
            val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val loc = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
                .mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (_: Exception) { null } }.maxByOrNull { it.time } ?: return
            lat = loc.latitude; lon = loc.longitude
            try {
                @Suppress("DEPRECATION")
                val a = Geocoder(c, Locale("pl", "PL")).getFromLocation(lat, lon, 1)
                a?.firstOrNull()?.let { place = it.locality ?: it.subAdminArea ?: it.adminArea ?: place }
            } catch (_: Exception) {}
        } catch (_: Exception) {}
    }

    // ---------------------------------------------------------------- pogoda
    @Volatile var temp = Float.NaN
    @Volatile var feels = Float.NaN
    @Volatile var humidity = -1
    @Volatile var wind = Float.NaN
    @Volatile var code = -1
    @Volatile var isDay = true
    @Volatile var updated = 0L
    @Volatile var status = "brak danych"
    private var fetching = false

    fun refresh(c: Context, force: Boolean = false) {
        if (fetching) return
        if (!force && System.currentTimeMillis() - updated < 15 * 60_000L && updated > 0) return
        fetching = true
        Thread {
            try {
                updateLocation(c)
                val url = URL(String.format(Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,is_day&timezone=auto",
                    lat, lon))
                val j = JSONObject(get(url)).getJSONObject("current")
                temp = j.optDouble("temperature_2m", Double.NaN).toFloat()
                feels = j.optDouble("apparent_temperature", Double.NaN).toFloat()
                humidity = j.optInt("relative_humidity_2m", -1)
                wind = j.optDouble("wind_speed_10m", Double.NaN).toFloat()
                code = j.optInt("weather_code", -1)
                isDay = j.optInt("is_day", 1) == 1
                updated = System.currentTimeMillis()
                status = "ok"
                HmdBus.log("Pogoda: $place %.1f°C, kod $code".format(temp))
            } catch (e: Exception) { status = "błąd: ${e.message}"; HmdBus.log("Pogoda: $status") }
            fetching = false
        }.start()
    }

    fun get(u: URL): String {
        val cn = u.openConnection() as HttpURLConnection
        cn.connectTimeout = 8000; cn.readTimeout = 10000
        cn.setRequestProperty("User-Agent", "IX-IMU-Display-Pro/0.6 (iX AI Software)")
        try {
            if (cn.responseCode !in 200..299) throw Exception("HTTP ${cn.responseCode}")
            return cn.inputStream.bufferedReader().use { it.readText() }
        } finally { cn.disconnect() }
    }

    /** Rodzaj pogody z kodu WMO: 0 słońce, 1 częściowe chmury, 2 chmury, 3 mgła, 4 mżawka/deszcz, 5 śnieg, 6 burza. */
    fun kind(): Int = when (code) {
        0 -> 0; 1, 2 -> 1; 3 -> 2; 45, 48 -> 3
        in 51..67, in 80..82 -> 4; in 71..77, 85, 86 -> 5; in 95..99 -> 6; else -> if (code < 0) 1 else 2
    }

    fun describe(): String = when (code) {
        0 -> "bezchmurnie"; 1 -> "przeważnie słonecznie"; 2 -> "częściowe zachmurzenie"; 3 -> "pochmurno"
        45, 48 -> "mgła"; 51, 53, 55 -> "mżawka"; 56, 57 -> "marznąca mżawka"; 61, 63 -> "deszcz"; 65 -> "ulewa"
        66, 67 -> "marznący deszcz"; 71, 73 -> "śnieg"; 75 -> "intensywny śnieg"; 77 -> "ziarna śniegu"
        80, 81 -> "przelotny deszcz"; 82 -> "ulewne przelotne opady"; 85, 86 -> "przelotny śnieg"
        95 -> "burza"; 96, 99 -> "burza z gradem"; else -> "brak danych"
    }

    // ---------------------------------------------------------------- Księżyc

    /** Faza Księżyca 0..1 (0 = nów, 0.5 = pełnia). */
    fun moonPhase(ms: Long = System.currentTimeMillis()): Double {
        val days = (ms - 947182440000L) / 86_400_000.0      // nów: 2000-01-06 18:14 UTC
        val p = (days / 29.530588853) % 1.0
        return if (p < 0) p + 1 else p
    }

    fun moonIllum(p: Double) = (1 - cos(2 * PI * p)) / 2

    fun moonName(p: Double) = when {
        p < 0.03 || p > 0.97 -> "nów"; p < 0.22 -> "przybywa (sierp)"; p < 0.28 -> "pierwsza kwadra"
        p < 0.47 -> "przybywa (garb)"; p < 0.53 -> "pełnia"; p < 0.72 -> "ubywa (garb)"; p < 0.78 -> "ostatnia kwadra"
        else -> "ubywa (sierp)"
    }

    // ---------------------------------------------------------------- planety (średnie długości heliocentryczne)

    val PLANETS = listOf("Merkury", "Wenus", "Ziemia", "Mars", "Jowisz", "Saturn", "Uran", "Neptun")
    private val L0 = doubleArrayOf(252.25084, 181.97973, 100.46435, 355.45332, 34.40438, 49.94432, 313.23218, 304.88003)
    private val RATE = doubleArrayOf(4.09233880, 1.60213047, 0.98560910, 0.52403304, 0.08308676, 0.03346063, 0.01173129, 0.00598172)
    val AU = doubleArrayOf(0.387, 0.723, 1.0, 1.524, 5.203, 9.537, 19.19, 30.07)
    val PCOL = intArrayOf(0xFFB0A090.toInt(), 0xFFE8C878.toInt(), 0xFF4A90E2.toInt(), 0xFFE05A3A.toInt(), 0xFFD8B080.toInt(), 0xFFE6D2A0.toInt(), 0xFF8FD8E0.toInt(), 0xFF4A6AE0.toInt())

    /** Długość heliocentryczna planety w stopniach (przybliżenie, dokładność kilku stopni). */
    fun planetLon(i: Int, ms: Long = System.currentTimeMillis()): Double {
        val d = (ms - 946728000000L) / 86_400_000.0            // dni od J2000.0
        val l = (L0[i] + RATE[i] * d) % 360.0
        return if (l < 0) l + 360 else l
    }

    // ---------------------------------------------------------------- rysowanie widżetów

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val path = Path()

    /** Animowana ikona pogody w prostokącie r. */
    fun drawWeather(c: Canvas, r: RectF, t: Float) {
        val k = kind()
        val cx = r.centerX(); val cy = r.centerY(); val u = min(r.width(), r.height())
        c.save(); c.clipRect(r)
        // słońce / księżyc
        if (k <= 1) {
            if (isDay) {
                val sx = if (k == 0) cx else cx - u * 0.15f; val sy = if (k == 0) cy else cy - u * 0.12f
                stroke.color = Color.rgb(255, 200, 60); stroke.strokeWidth = u * 0.035f
                for (i in 0 until 10) {
                    val a = i * PI.toFloat() / 5 + t * 0.6f
                    val r1 = u * 0.24f; val r2 = u * (0.31f + 0.03f * sin(t * 3 + i))
                    c.drawLine(sx + cos(a) * r1, sy + sin(a) * r1, sx + cos(a) * r2, sy + sin(a) * r2, stroke)
                }
                fill.shader = RadialGradient(sx - u * 0.05f, sy - u * 0.05f, u * 0.2f, Color.rgb(255, 245, 180), Color.rgb(255, 170, 30), Shader.TileMode.CLAMP)
                c.drawCircle(sx, sy, u * 0.18f, fill); fill.shader = null
            } else {
                for (i in 0 until 8) {
                    val a = (sin(t * 2 + i * 1.7f) + 1) / 2
                    fill.color = Color.argb((80 + 170 * a).toInt(), 255, 255, 255)
                    c.drawCircle(r.left + r.width() * ((i * 37 % 100) / 100f), r.top + r.height() * ((i * 53 % 60) / 100f), u * 0.012f, fill)
                }
                moon(c, cx - u * 0.1f, cy - u * 0.08f, u * 0.17f, moonPhase())
            }
        }
        // chmury
        if (k in 1..6 && k != 3) {
            val dark = k >= 4
            val drift = sin(t * 0.5f) * u * 0.04f
            cloud(c, cx + u * 0.05f + drift, cy + u * 0.02f, u * 0.3f, if (dark) Color.rgb(120, 130, 145) else Color.rgb(235, 240, 248))
            if (k == 2 || dark) cloud(c, cx - u * 0.16f - drift * 0.6f, cy - u * 0.1f, u * 0.22f, if (dark) Color.rgb(90, 98, 112) else Color.rgb(200, 208, 220))
        }
        // opady
        if (k == 4) {
            stroke.color = Color.rgb(110, 180, 255); stroke.strokeWidth = u * 0.02f
            for (i in 0 until 9) {
                val p = ((t * 1.6f + i * 0.37f) % 1f)
                val x = cx - u * 0.25f + i * u * 0.06f; val y = cy + u * 0.12f + p * u * 0.3f
                c.drawLine(x, y, x - u * 0.02f, y + u * 0.06f, stroke)
            }
        }
        if (k == 5) {
            fill.color = Color.WHITE
            for (i in 0 until 10) {
                val p = ((t * 0.5f + i * 0.31f) % 1f)
                val x = cx - u * 0.28f + i * u * 0.06f + sin(t * 2 + i) * u * 0.02f; val y = cy + u * 0.1f + p * u * 0.32f
                c.drawCircle(x, y, u * 0.018f, fill)
            }
        }
        if (k == 6 && (t * 1.3f % 3f) < 0.2f) {
            fill.color = Color.rgb(255, 235, 120)
            path.reset(); path.moveTo(cx, cy + u * 0.08f); path.lineTo(cx - u * 0.06f, cy + u * 0.24f); path.lineTo(cx + u * 0.01f, cy + u * 0.22f)
            path.lineTo(cx - u * 0.04f, cy + u * 0.38f); path.lineTo(cx + u * 0.08f, cy + u * 0.18f); path.lineTo(cx + u * 0.01f, cy + u * 0.2f); path.close()
            c.drawPath(path, fill)
        }
        if (k == 3) {
            stroke.color = Color.argb(170, 210, 215, 225); stroke.strokeWidth = u * 0.04f
            for (i in 0 until 4) {
                val y = cy - u * 0.18f + i * u * 0.12f; val dx = sin(t * 0.7f + i) * u * 0.06f
                c.drawLine(cx - u * 0.3f + dx, y, cx + u * 0.3f + dx, y, stroke)
            }
        }
        c.restore()
    }

    private fun cloud(c: Canvas, x: Float, y: Float, w: Float, col: Int) {
        fill.shader = LinearGradient(0f, y - w * 0.4f, 0f, y + w * 0.3f, Color.argb(255, Color.red(col), Color.green(col), Color.blue(col)),
            Color.argb(255, Color.red(col) * 3 / 4, Color.green(col) * 3 / 4, Color.blue(col) * 3 / 4), Shader.TileMode.CLAMP)
        c.drawCircle(x - w * 0.25f, y, w * 0.22f, fill)
        c.drawCircle(x + w * 0.05f, y - w * 0.12f, w * 0.3f, fill)
        c.drawCircle(x + w * 0.32f, y + w * 0.02f, w * 0.2f, fill)
        c.drawRoundRect(RectF(x - w * 0.45f, y, x + w * 0.52f, y + w * 0.22f), w * 0.11f, w * 0.11f, fill)
        fill.shader = null
    }

    /** Tarcza Księżyca z terminatorem. */
    fun moon(c: Canvas, cx: Float, cy: Float, r: Float, phase: Double) {
        fill.shader = RadialGradient(cx - r * 0.3f, cy - r * 0.3f, r * 1.3f, Color.rgb(250, 248, 235), Color.rgb(170, 168, 160), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill); fill.shader = null
        // kratery
        fill.color = Color.argb(45, 60, 60, 70)
        c.drawCircle(cx - r * 0.3f, cy - r * 0.2f, r * 0.18f, fill); c.drawCircle(cx + r * 0.25f, cy + r * 0.3f, r * 0.13f, fill)
        c.drawCircle(cx + r * 0.1f, cy - r * 0.45f, r * 0.08f, fill)
        // cień: część nieoświetlona
        val p = phase
        val waxing = p < 0.5
        val k = cos(2 * PI * p).toFloat()      // 1 nów … -1 pełnia
        path.reset()
        // półkole w cieniu
        val oval = RectF(cx - r, cy - r, cx + r, cy + r)
        if (waxing) path.arcTo(oval, 90f, 180f) else path.arcTo(oval, -90f, 180f)
        // terminator (elipsa o półosi |k|*r)
        val tw = abs(k) * r
        val term = RectF(cx - tw, cy - r, cx + tw, cy + r)
        if (waxing) path.arcTo(term, 270f, if (k > 0) 180f else -180f) else path.arcTo(term, 90f, if (k > 0) 180f else -180f)
        path.close()
        fill.color = Color.argb(215, 10, 12, 18)
        c.drawPath(path, fill)
    }

    /** Mały układ planet (widok z góry) w prostokącie r. */
    fun drawPlanets(c: Canvas, r: RectF, t: Float, labels: Boolean) {
        val cx = r.centerX(); val cy = r.centerY(); val R = min(r.width(), r.height()) * 0.46f
        fill.shader = RadialGradient(cx, cy, R * 0.12f, intArrayOf(Color.WHITE, Color.rgb(255, 200, 60), Color.TRANSPARENT), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, R * 0.12f, fill); fill.shader = null
        val now = System.currentTimeMillis()
        val lab = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(200, 220, 230, 245); textSize = R * 0.09f; textAlign = Paint.Align.CENTER }
        for (i in PLANETS.indices) {
            val rr = R * (0.18f + 0.82f * (sqrt(AU[i]) / sqrt(30.07)).toFloat())
            stroke.color = Color.argb(45, 200, 210, 230); stroke.strokeWidth = 1.2f
            c.drawCircle(cx, cy, rr, stroke)
            val a = Math.toRadians(planetLon(i, now)).toFloat()
            val x = cx + cos(a) * rr; val y = cy - sin(a) * rr
            fill.color = PCOL[i]
            c.drawCircle(x, y, R * (if (i == 4 || i == 5) 0.045f else 0.032f), fill)
            if (i == 5) { stroke.color = Color.argb(180, 230, 210, 160); stroke.strokeWidth = 1.5f; c.drawOval(RectF(x - R * 0.08f, y - R * 0.025f, x + R * 0.08f, y + R * 0.025f), stroke) }
            if (labels) c.drawText(PLANETS[i], x, y - R * 0.06f, lab)
        }
    }

    @Suppress("unused") private fun unused(x: Double) = floor(x)
}
