package design.ix.imudisplaypro

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// =====================================================================================
// Myśliwiec 3D sterowany orientacją IMU — iX AI Software
// =====================================================================================

object JetModel {
    // wierzchołki: x (skrzydła), y (góra), z (przód)
    val v = arrayOf(
        floatArrayOf(0f, 0f, 3.2f),                                                             // 0 nos
        floatArrayOf(0f, 0.38f, 0.6f), floatArrayOf(0.36f, 0f, 0.6f), floatArrayOf(0f, -0.3f, 0.6f), floatArrayOf(-0.36f, 0f, 0.6f), // 1-4 przód
        floatArrayOf(0f, 0.32f, -2.2f), floatArrayOf(0.3f, 0f, -2.2f), floatArrayOf(0f, -0.26f, -2.2f), floatArrayOf(-0.3f, 0f, -2.2f), // 5-8 tył
        floatArrayOf(0f, 0f, -2.7f),                                                            // 9 dysza
        // prawe skrzydło 10-13, lewe 14-17
        floatArrayOf(0.32f, 0f, 0.7f), floatArrayOf(2.7f, -0.05f, -1.15f), floatArrayOf(2.7f, -0.05f, -1.6f), floatArrayOf(0.3f, 0f, -1.5f),
        floatArrayOf(-0.32f, 0f, 0.7f), floatArrayOf(-2.7f, -0.05f, -1.15f), floatArrayOf(-2.7f, -0.05f, -1.6f), floatArrayOf(-0.3f, 0f, -1.5f),
        // usterzenie poziome 18-21 / 22-25
        floatArrayOf(0.28f, 0f, -1.8f), floatArrayOf(1.2f, 0f, -2.45f), floatArrayOf(1.2f, 0f, -2.7f), floatArrayOf(0.28f, 0f, -2.55f),
        floatArrayOf(-0.28f, 0f, -1.8f), floatArrayOf(-1.2f, 0f, -2.45f), floatArrayOf(-1.2f, 0f, -2.7f), floatArrayOf(-0.28f, 0f, -2.55f),
        // statecznik pionowy 26-29
        floatArrayOf(0f, 0.3f, -1.5f), floatArrayOf(0f, 1.35f, -2.35f), floatArrayOf(0f, 1.35f, -2.65f), floatArrayOf(0f, 0.3f, -2.5f),
        // kabina 30-33
        floatArrayOf(-0.2f, 0.3f, 1.3f), floatArrayOf(0.2f, 0.3f, 1.3f), floatArrayOf(0f, 0.62f, 0.4f), floatArrayOf(0f, 0.36f, -0.5f)
    )
    private val BODY = Color.rgb(170, 176, 184)
    private val WING = Color.rgb(120, 126, 134)
    private val FIN = Color.rgb(64, 156, 255)
    private val GLASS = Color.rgb(60, 200, 255)
    private val NOZZLE = Color.rgb(255, 120, 40)
    // trójkąty: a, b, c, kolor
    val t: Array<IntArray> = arrayOf(
        intArrayOf(0, 1, 2, BODY), intArrayOf(0, 2, 3, BODY), intArrayOf(0, 3, 4, BODY), intArrayOf(0, 4, 1, BODY),
        intArrayOf(1, 5, 6, BODY), intArrayOf(1, 6, 2, BODY), intArrayOf(2, 6, 7, BODY), intArrayOf(2, 7, 3, BODY),
        intArrayOf(3, 7, 8, BODY), intArrayOf(3, 8, 4, BODY), intArrayOf(4, 8, 5, BODY), intArrayOf(4, 5, 1, BODY),
        intArrayOf(9, 5, 6, NOZZLE), intArrayOf(9, 6, 7, NOZZLE), intArrayOf(9, 7, 8, NOZZLE), intArrayOf(9, 8, 5, NOZZLE),
        intArrayOf(10, 11, 12, WING), intArrayOf(10, 12, 13, WING), intArrayOf(14, 15, 16, WING), intArrayOf(14, 16, 17, WING),
        intArrayOf(18, 19, 20, WING), intArrayOf(18, 20, 21, WING), intArrayOf(22, 23, 24, WING), intArrayOf(22, 24, 25, WING),
        intArrayOf(26, 27, 28, FIN), intArrayOf(26, 28, 29, FIN),
        intArrayOf(30, 31, 32, GLASS), intArrayOf(30, 32, 33, GLASS), intArrayOf(31, 32, 33, GLASS)
    )
}

/** Rysuje myśliwca obróconego zgodnie z IMU, sztuczny horyzont i kąty. */
class JetView(ctx: Context, private val compact: Boolean) : View(ctx) {
    private val qr = FloatArray(4)
    private val eul = FloatArray(3)
    private val m = FloatArray(9)
    private val pv = Array(JetModel.v.size) { FloatArray(3) }
    private val sx = FloatArray(JetModel.v.size)
    private val sy = FloatArray(JetModel.v.size)
    private val order = IntArray(JetModel.t.size)
    private val depth = FloatArray(JetModel.t.size)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val path = Path()
    private var running = false

    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; postInvalidateOnAnimation() }
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val u = min(w, h)
        Imu.relative(qr); Imu.euler(eul)
        // tło + horyzont
        fill.shader = LinearGradient(0f, 0f, 0f, h, Color.rgb(10, 24, 48), Color.rgb(4, 6, 10), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, fill); fill.shader = null
        c.save()
        c.translate(w / 2, h / 2)
        c.rotate(-eul[2])
        val py = eul[1] / 45f * h * 0.5f
        line.color = Color.argb(150, 120, 200, 255); line.strokeWidth = u * 0.006f
        c.drawLine(-w * 2, py, w * 2, py, line)
        line.color = Color.argb(60, 255, 255, 255); line.strokeWidth = u * 0.003f
        for (k in -4..4) if (k != 0) { val yy = py + k * h * 0.11f; c.drawLine(-u * 0.12f, yy, u * 0.12f, yy, line) }
        c.restore()

        // macierz z kwaternionu (układ IMU: z = pion) → układ modelu (y = pion)
        val qw = qr[0]; val qx = qr[1]; val qy = qr[2]; val qz = qr[3]
        m[0] = 1 - 2 * (qy * qy + qz * qz); m[1] = 2 * (qx * qy - qz * qw); m[2] = 2 * (qx * qz + qy * qw)
        m[3] = 2 * (qx * qy + qz * qw); m[4] = 1 - 2 * (qx * qx + qz * qz); m[5] = 2 * (qy * qz - qx * qw)
        m[6] = 2 * (qx * qz - qy * qw); m[7] = 2 * (qy * qz + qx * qw); m[8] = 1 - 2 * (qx * qx + qy * qy)
        val dist = 9f; val f = u * 1.25f
        val view = Math.toRadians(18.0) // kamera lekko z góry
        val cv = cos(view).toFloat(); val sv = sin(view).toFloat()
        for (i in JetModel.v.indices) {
            val p = JetModel.v[i]
            // model (x, y, z) → IMU (x, z, y)
            val ix = p[0]; val iy = p[2]; val iz = p[1]
            val rx = m[0] * ix + m[1] * iy + m[2] * iz
            val ry = m[3] * ix + m[4] * iy + m[5] * iz
            val rz = m[6] * ix + m[7] * iy + m[8] * iz
            // IMU → model: x = rx, y = rz, z = ry
            var x = rx; var y = rz; var z = ry
            // widok z tyłu i z góry
            val y2 = y * cv - z * sv; val z2 = y * sv + z * cv
            y = y2; z = z2
            pv[i][0] = x; pv[i][1] = y; pv[i][2] = z
            val d = (z + dist).coerceAtLeast(0.5f)
            sx[i] = w / 2 + x * f / d
            sy[i] = h / 2 + h * 0.05f - y * f / d
        }
        for (k in JetModel.t.indices) {
            val tr = JetModel.t[k]
            depth[k] = pv[tr[0]][2] + pv[tr[1]][2] + pv[tr[2]][2]
            order[k] = k
        }
        val sorted = order.sortedByDescending { depth[it] }
        for (k in sorted) {
            val tr = JetModel.t[k]
            val a = pv[tr[0]]; val b = pv[tr[1]]; val cc = pv[tr[2]]
            val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]
            val vx = cc[0] - a[0]; val vy = cc[1] - a[1]; val vz = cc[2] - a[2]
            val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
            val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
            val light = abs((nx * 0.3f + ny * 0.85f - nz * 0.4f) / nl)
            val shade = 0.35f + 0.65f * light
            val col = tr[3]
            fill.color = Color.rgb((Color.red(col) * shade).toInt().coerceIn(0, 255),
                (Color.green(col) * shade).toInt().coerceIn(0, 255), (Color.blue(col) * shade).toInt().coerceIn(0, 255))
            path.reset()
            path.moveTo(sx[tr[0]], sy[tr[0]]); path.lineTo(sx[tr[1]], sy[tr[1]]); path.lineTo(sx[tr[2]], sy[tr[2]]); path.close()
            c.drawPath(path, fill)
        }
        // kąty
        text.textSize = u * (if (compact) 0.065f else 0.05f); text.textAlign = Paint.Align.LEFT
        text.color = Color.argb(220, 255, 255, 255)
        val m0 = u * 0.04f
        c.drawText("Odchylenie %+.0f°".format(eul[0]), m0, m0 + text.textSize, text)
        c.drawText("Pochylenie %+.0f°".format(eul[1]), m0, m0 + text.textSize * 2.2f, text)
        c.drawText("Przechył %+.0f°".format(eul[2]), m0, m0 + text.textSize * 3.4f, text)
        if (Imu.samples == 0L) {
            text.textAlign = Paint.Align.CENTER; text.color = Color.rgb(255, 200, 80)
            c.drawText("Brak danych IMU — włącz budzenie DK2", w / 2, h - m0, text)
        }
        if (running) postInvalidateOnAnimation()
    }
}

// =====================================================================================
// Panorama 360° (zdjęcie equirectangular) — rozglądanie się ruchem gogli
// =====================================================================================

class PanoramaView(ctx: Context) : View(ctx) {
    private var bmp: Bitmap? = null
    private var loadedUri: String? = null
    private val eul = FloatArray(3)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER }
    private var shader: Any? = null   // RuntimeShader (API 33+)
    private var running = false
    var fovDeg = 90f

    private val agsl = """
        uniform shader img;
        uniform float2 imgSize;
        uniform float2 viewSize;
        uniform float yaw;
        uniform float pitch;
        uniform float fov;
        half4 main(float2 p) {
            float2 uv = (p - viewSize * 0.5) / (viewSize.y * 0.5);
            float f = 1.0 / tan(fov * 0.5);
            float3 d = normalize(float3(uv.x, -uv.y, f));
            float cp = cos(pitch); float sp = sin(pitch);
            d = float3(d.x, d.y * cp + d.z * sp, -d.y * sp + d.z * cp);
            float cy = cos(yaw); float sy = sin(yaw);
            d = float3(d.x * cy + d.z * sy, d.y, -d.x * sy + d.z * cy);
            float lon = atan(d.x, d.z);
            float lat = asin(clamp(d.y, -1.0, 1.0));
            float2 t = float2((lon / 6.2831853 + 0.5) * imgSize.x, (0.5 - lat / 3.14159265) * imgSize.y);
            t.x = mod(t.x, imgSize.x);
            t.y = clamp(t.y, 0.5, imgSize.y - 0.5);
            return img.eval(t);
        }
    """.trimIndent()

    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; postInvalidateOnAnimation() }
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }

    private fun ensure() {
        val u = StageBus.s.panoUri
        if (u == loadedUri) return
        loadedUri = u; bmp = null; shader = null
        if (u == null) return
        Thread {
            val b = decodeUri(context, Uri.parse(u), 4096)
            post { bmp = b; shader = null; invalidate() }
        }.start()
    }

    override fun onDraw(c: Canvas) {
        ensure()
        val w = width.toFloat(); val h = height.toFloat()
        c.drawColor(Color.BLACK)
        val b = bmp
        if (b == null) {
            text.textSize = min(w, h) * 0.06f
            c.drawText(if (StageBus.s.panoUri == null) "Wybierz zdjęcie 360° w aplikacji" else "Wczytywanie…", w / 2, h / 2, text)
        } else {
            Imu.euler(eul)
            val yaw = Math.toRadians(eul[0].toDouble()).toFloat()
            val pitch = Math.toRadians(eul[1].toDouble()).toFloat()
            if (Build.VERSION.SDK_INT >= 33) {
                var rs = shader as RuntimeShader?
                if (rs == null) {
                    rs = RuntimeShader(agsl)
                    rs.setInputShader("img", BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP))
                    rs.setFloatUniform("imgSize", b.width.toFloat(), b.height.toFloat())
                    shader = rs
                }
                rs.setFloatUniform("viewSize", w, h)
                rs.setFloatUniform("yaw", -yaw)
                rs.setFloatUniform("pitch", pitch)
                rs.setFloatUniform("fov", Math.toRadians(fovDeg.toDouble()).toFloat())
                paint.shader = rs
                c.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
            } else {
                // starsze Androidy: przesuwanie wycinka panoramy
                val vh = b.height * (fovDeg / 180f); val vw = vh * w / h
                val cx = ((-eul[0] / 360f + 0.5f) * b.width)
                val cy = ((0.5f - eul[1] / 180f) * b.height)
                val src = android.graphics.Rect((cx - vw / 2).toInt(), (cy - vh / 2).toInt(), (cx + vw / 2).toInt(), (cy + vh / 2).toInt())
                c.drawBitmap(b, src, RectF(0f, 0f, w, h), paint)
            }
        }
        if (running) postInvalidateOnAnimation()
    }
}

// =====================================================================================
// Tekst na ekranie DK2
// =====================================================================================

class TextSourceView(ctx: Context, private val fixed: String? = null) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        c.drawColor(Color.BLACK)
        val s = StageBus.s
        val lines = (fixed ?: s.text).split("\n")
        p.color = if (fixed != null) Color.argb(200, 255, 255, 255) else StageBus.TEXT_COLORS[s.textColor.coerceIn(0, StageBus.TEXT_COLORS.size - 1)]
        // rozmiar: dopasuj do szerokości i wysokości
        var size = h / lines.size * (if (fixed != null) 0.12f else s.textSize / 100f)
        p.textSize = size
        val widest = lines.maxOf { p.measureText(it) }.coerceAtLeast(1f)
        if (widest > w * 0.92f) { size *= w * 0.92f / widest; p.textSize = size }
        val total = lines.size * size * 1.15f
        var y = h / 2 - total / 2 + size
        for (l in lines) { c.drawText(l, w / 2, y, p); y += size * 1.15f }
    }
}

// =====================================================================================
// Nakładki: celownik, siatka, zegar, bateria + menu sterowane przechyleniem
// =====================================================================================

class OverlayLayer(ctx: Context, private val onDk2: Boolean) : View(ctx) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val clock = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val eul = FloatArray(3)
    private var running = false

    // menu przechyleniem
    var menuSel = 0
    private var armed = true
    private var lastMove = 0L
    private var nodPhase = 0
    private var nodT = 0L
    private var baseline = 0f
    private var visibleUntil = 0L

    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; menuSel = StageBus.s.source; postInvalidateOnAnimation() }
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }

    private fun battery(): Int = try {
        (context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    } catch (_: Exception) { -1 }

    override fun onDraw(c: Canvas) {
        val s = StageBus.s
        val w = width.toFloat(); val h = height.toFloat(); val u = min(w, h)
        if (s.ovGrid) {
            line.color = Color.argb(110, 255, 255, 255); line.strokeWidth = u * 0.003f
            for (i in 1..2) { c.drawLine(w * i / 3, 0f, w * i / 3, h, line); c.drawLine(0f, h * i / 3, w, h * i / 3, line) }
        }
        if (s.ovCrosshair) {
            line.color = Color.argb(220, 64, 196, 255); line.strokeWidth = u * 0.006f
            val r = u * 0.05f
            c.drawCircle(w / 2, h / 2, r, line)
            c.drawLine(w / 2 - r * 2, h / 2, w / 2 - r * 0.5f, h / 2, line); c.drawLine(w / 2 + r * 0.5f, h / 2, w / 2 + r * 2, h / 2, line)
            c.drawLine(w / 2, h / 2 - r * 2, w / 2, h / 2 - r * 0.5f, line); c.drawLine(w / 2, h / 2 + r * 0.5f, w / 2, h / 2 + r * 2, line)
        }
        text.textSize = u * 0.05f
        if (s.ovClock) {
            text.textAlign = Paint.Align.RIGHT
            pill(c, clock.format(Date()), w - u * 0.04f, u * 0.04f + text.textSize, Paint.Align.RIGHT)
        }
        if (s.ovBattery) {
            val b = battery()
            pill(c, if (b >= 0) "🔋 $b%" else "🔋 ?", u * 0.04f, u * 0.04f + text.textSize, Paint.Align.LEFT)
        }
        if (s.tiltMenu && onDk2) tiltMenu(c, w, h, u)
        if (running && (s.tiltMenu || s.ovClock || s.ovBattery)) postInvalidateOnAnimation()
    }

    private fun pill(c: Canvas, t: String, x: Float, y: Float, align: Paint.Align) {
        text.textAlign = align
        val tw = text.measureText(t); val pad = text.textSize * 0.35f
        val l = if (align == Paint.Align.RIGHT) x - tw - pad else x - pad
        fill.color = Color.argb(140, 0, 0, 0)
        c.drawRoundRect(RectF(l, y - text.textSize - pad * 0.3f, l + tw + pad * 2, y + pad), pad, pad, fill)
        text.color = Color.WHITE
        c.drawText(t, x, y, text)
    }

    /** Przechyl w lewo/prawo = wybór, kiwnięcie głową/urządzeniem w dół i z powrotem = zatwierdzenie. */
    private fun tiltMenu(c: Canvas, w: Float, h: Float, u: Float) {
        val now = System.currentTimeMillis()
        Imu.euler(eul)
        val roll = eul[2]; val pitch = eul[1]
        val n = StageBus.SOURCES_SHORT.size
        if (armed && abs(roll) > 18f) {
            menuSel = (menuSel + (if (roll > 0) 1 else -1) + n) % n
            armed = false; lastMove = now; visibleUntil = now + 4000
        } else if (!armed && abs(roll) < 8f) armed = true
        // kiwnięcie
        when (nodPhase) {
            0 -> { baseline = baseline * 0.98f + pitch * 0.02f; if (pitch - baseline < -14f) { nodPhase = 1; nodT = now } }
            1 -> if (pitch - baseline > -5f) {
                if (now - nodT < 900 && now < visibleUntil) {
                    StageBus.s.source = menuSel; StageBus.changed()
                    visibleUntil = now + 1500
                }
                nodPhase = 0
            } else if (now - nodT > 1500) nodPhase = 0
        }
        if (now > visibleUntil && abs(roll) < 8f) {
            // ukryte menu: mała podpowiedź
            text.textAlign = Paint.Align.CENTER; text.textSize = u * 0.035f; text.color = Color.argb(120, 255, 255, 255)
            c.drawText("Przechyl, aby otworzyć menu", w / 2, h - u * 0.04f, text)
            return
        }
        if (now > visibleUntil) visibleUntil = now + 4000
        val tileW = w * 0.8f / 3; val tileH = u * 0.16f
        val cy = h - tileH * 0.9f
        fill.color = Color.argb(150, 0, 0, 0)
        c.drawRoundRect(RectF(w * 0.05f, cy - tileH * 0.8f, w * 0.95f, cy + tileH * 0.8f), u * 0.04f, u * 0.04f, fill)
        for (k in -1..1) {
            val idx = (menuSel + k + n) % n
            val cx = w / 2 + k * tileW
            val r = RectF(cx - tileW * 0.45f, cy - tileH / 2, cx + tileW * 0.45f, cy + tileH / 2)
            fill.color = if (k == 0) Color.argb(230, 64, 156, 255) else Color.argb(80, 255, 255, 255)
            c.drawRoundRect(r, u * 0.03f, u * 0.03f, fill)
            text.textAlign = Paint.Align.CENTER; text.color = Color.WHITE; text.textSize = u * (if (k == 0) 0.055f else 0.042f)
            c.drawText(StageBus.SOURCES_SHORT[idx], cx, cy + text.textSize * 0.35f, text)
        }
        text.textSize = u * 0.03f; text.color = Color.argb(170, 255, 255, 255)
        c.drawText("◀ przechyl ▶   ·   kiwnij, aby wybrać", w / 2, cy - tileH * 0.6f, text)
    }
}

// =====================================================================================
// Widoki IMU w telefonie: wykres, poziomica, kompas
// =====================================================================================

class ChartView(ctx: Context, private val gyroChart: Boolean) : View(ctx) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 28f }
    private val colors = intArrayOf(Color.rgb(255, 69, 58), Color.rgb(52, 199, 89), Color.rgb(64, 156, 255))
    private val path = Path()
    private var running = false
    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; postInvalidateOnAnimation() }
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        line.color = Color.argb(50, 255, 255, 255); line.strokeWidth = 1f
        c.drawLine(0f, h / 2, w, h / 2, line)
        val range = if (gyroChart) 4f else 20f  // rad/s lub m/s²
        val data = if (gyroChart) Imu.histGyro else Imu.histAcc
        val start = Imu.histPos
        line.strokeWidth = 3f
        for (k in 0..2) {
            path.reset()
            for (i in 0 until Imu.HIST) {
                val v = data[k][(start + i) % Imu.HIST]
                val x = w * i / (Imu.HIST - 1)
                val y = h / 2 - (v / range).coerceIn(-1f, 1f) * h / 2 * 0.95f
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            line.color = colors[k]; c.drawPath(path, line)
        }
        text.color = Color.argb(170, 255, 255, 255)
        text.textSize = h * 0.11f
        c.drawText(if (gyroChart) "Żyroskop (rad/s)  X Y Z" else "Akcelerometr (m/s²)  X Y Z", 8f, text.textSize + 4f, text)
        if (running) postInvalidateOnAnimation()
    }
}

class LevelView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = FloatArray(2)
    private var running = false
    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; postInvalidateOnAnimation() }
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = min(w, h) * 0.42f
        val cx = w / 2; val cy = h / 2 - h * 0.06f
        Imu.tilt(t)
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = Color.argb(120, 255, 255, 255)
        c.drawCircle(cx, cy, r, p); c.drawCircle(cx, cy, r * 0.25f, p)
        c.drawLine(cx - r, cy, cx + r, cy, p); c.drawLine(cx, cy - r, cx, cy + r, p)
        val bx = cx + (t[1] / 30f).coerceIn(-1f, 1f) * r * 0.85f
        val by = cy + (t[0] / 30f).coerceIn(-1f, 1f) * r * 0.85f
        val level = abs(t[0]) < 1f && abs(t[1]) < 1f
        p.style = Paint.Style.FILL; p.color = if (level) Color.rgb(52, 199, 89) else Color.rgb(255, 214, 10)
        c.drawCircle(bx, by, r * 0.16f, p)
        p.textAlign = Paint.Align.CENTER; p.textSize = h * 0.09f; p.color = Color.WHITE
        c.drawText("%+.1f° / %+.1f°".format(t[0], t[1]), cx, h - h * 0.02f, p)
        if (running) postInvalidateOnAnimation()
    }
}

class CompassView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val e = FloatArray(3)
    private var running = false
    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; postInvalidateOnAnimation() }
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = min(w, h) * 0.42f
        val cx = w / 2; val cy = h / 2 - h * 0.06f
        val heading: Float
        val label: String
        if (Imu.hasMag) {
            heading = Math.toDegrees(atan2(Imu.mag[1].toDouble(), Imu.mag[0].toDouble())).toFloat().let { (it + 360f) % 360f }
            label = "%.0f°".format(heading)
        } else {
            Imu.euler(e); heading = (-e[0] + 360f) % 360f
            label = "%.0f° (względny)".format(heading)
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = Color.argb(120, 255, 255, 255)
        c.drawCircle(cx, cy, r, p)
        c.save(); c.rotate(-heading, cx, cy)
        p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER; p.textSize = r * 0.28f
        val dirs = listOf("N", "E", "S", "W")
        for (i in 0..3) {
            p.color = if (i == 0) Color.rgb(255, 69, 58) else Color.WHITE
            val a = Math.toRadians(i * 90.0)
            c.drawText(dirs[i], cx + (sin(a) * r * 0.72f).toFloat(), cy - (cos(a) * r * 0.72f).toFloat() + p.textSize * 0.35f, p)
        }
        c.restore()
        p.color = Color.rgb(64, 156, 255)
        val tri = Path().apply { moveTo(cx, cy - r * 1.02f); lineTo(cx - r * 0.1f, cy - r * 0.8f); lineTo(cx + r * 0.1f, cy - r * 0.8f); close() }
        c.drawPath(tri, p)
        p.textSize = h * 0.09f; p.color = Color.WHITE
        c.drawText(label, cx, h - h * 0.02f, p)
        if (running) postInvalidateOnAnimation()
    }
}

// =====================================================================================

/** Bezpieczne wczytanie obrazu z Uri, pomniejszonego do maxSize. */
fun decodeUri(ctx: Context, uri: Uri, maxSize: Int): Bitmap? = try {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
    var sample = 1
    while (o.outWidth / sample > maxSize || o.outHeight / sample > maxSize) sample *= 2
    ctx.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    }
} catch (e: Exception) { HmdBus.log("Obraz: błąd ${e.message}"); null }
