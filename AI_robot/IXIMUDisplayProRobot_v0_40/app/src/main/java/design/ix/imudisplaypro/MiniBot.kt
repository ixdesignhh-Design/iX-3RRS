package design.ix.imudisplaypro

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Mini-robot X — mała wersja robota, która na zawołanie albo z powiadomieniem zastępuje twarz na DK2.
 * Chodzi, macha, reaguje na przechył (zsuwa się, przewraca, wstaje i otrzepuje), stuknięcie (skok),
 * potrząśnięcie (odbija się), przynosi ikonkę aplikacji (odbija się i obraca w 3D), a na koniec
 * przebiega na brzuch telefonu. — iX AI Software
 */
object MiniBus {
    @Volatile var until = 0L
    @Volatile var seq = 0                // nowa wizyta
    @Volatile var icon: Bitmap? = null
    @Volatile var label = ""
    @Volatile var bellyRunStart = 0L
    val notifyOn get() = RobotBus.s.miniNotify      // przynosi powiadomienia
    val visitSec get() = RobotBus.s.miniSec

    fun active() = System.currentTimeMillis() < until
    fun summon(sec: Int = visitSec) { icon = null; label = ""; until = System.currentTimeMillis() + sec * 1000L; seq++ }
    fun deliver(b: Bitmap?, text: String) {
        if (!notifyOn) return
        icon = b; label = text
        until = System.currentTimeMillis() + 14_000L; seq++
    }
    fun dismiss() { until = System.currentTimeMillis() + 2500 }
    fun bellyRunning() = System.currentTimeMillis() - bellyRunStart in 0..4200
}

class MiniScene {
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) }
    private val bp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val eul = FloatArray(3)

    // ---------------------------------------------------------------- szkielet (Verlet + „mięśnie”)
    // 0 głowa, 1 szyja, 2 klatka, 3 biodro, 4 L bark, 5 L łokieć, 6 L dłoń, 7 P bark, 8 P łokieć, 9 P dłoń,
    // 10 L kolano, 11 L stopa, 12 P kolano, 13 P stopa
    private val N = 14
    private val px = FloatArray(N); private val py = FloatArray(N)
    private val ox = FloatArray(N); private val oy = FloatArray(N)
    private val tx = FloatArray(N); private val ty = FloatArray(N)
    private val sticks = arrayOf(
        intArrayOf(0, 1), intArrayOf(1, 2), intArrayOf(2, 3), intArrayOf(1, 4), intArrayOf(1, 7), intArrayOf(4, 5), intArrayOf(5, 6),
        intArrayOf(7, 8), intArrayOf(8, 9), intArrayOf(3, 10), intArrayOf(10, 11), intArrayOf(3, 12), intArrayOf(12, 13),
        intArrayOf(4, 2), intArrayOf(7, 2), intArrayOf(4, 7), intArrayOf(4, 3), intArrayOf(7, 3), intArrayOf(0, 2), intArrayOf(10, 12))
    private val rest = FloatArray(sticks.size)
    private var muscle = 1f                 // 0 = bezwładna „szmaciana lalka”, 1 = stoi i chodzi
    private var knockT = 0f
    private var calmT = 0f

    private enum class M { ENTER, WALK, IDLE, WAVE, DROP, DOWN, DUST, EXIT }
    private var mode = M.ENTER
    private var modeT = 0f
    private var rootX = 0f; private var rootV = 0f
    private var face = 1f
    private var phase = 0f
    private var targetX = 0f
    private var seenSeq = -1
    private var lastTaps = 0
    private var lastT = 0f
    private var prevYaw = 0f; private var prevPitch = 0f; private var prevRoll = 0f; private var haveImu = false
    private var gxS = 0f; private var gyS = 1f
    private var S = 100f; private var W = 1f; private var H = 1f; private var FLOOR = 1f
    // ikonka
    private var ix = 0f; private var iy = 0f; private var ivx = 0f; private var ivy = 0f; private var iAng = 0f; private var iOn = false; private var iCarry = false

    private fun set(m: M) { mode = m; modeT = 0f }

    /** Pozycja docelowa (lokalnie: a w prawo, b w górę od punktu na podłodze pod biodrem). */
    private fun pose(t: Float) {
        val ux = -gxS; val uy = -gyS                // „góra” = przeciwnie do grawitacji
        val rx = -uy; val ry = ux                   // „prawo”
        val s = S
        val legL = s * 0.22f
        val walking = mode == M.WALK || mode == M.ENTER || mode == M.EXIT
        val d = face
        val breath = sin(t * 2.2f) * s * 0.006f
        fun put(i: Int, a: Float, b: Float) { tx[i] = rootX + rx * a + ux * b; ty[i] = FLOOR + ry * a + uy * b }
        val hipB = legL * 0.98f + (if (walking) abs(sin(phase)) * s * 0.025f else 0f) + breath
        put(3, 0f, hipB)
        put(2, d * s * 0.01f, hipB + s * 0.17f)
        put(1, d * s * 0.015f, hipB + s * 0.34f + breath)
        val look = if (walking) d * s * 0.03f else sin(t * 0.8f) * s * 0.02f
        put(0, look, hipB + s * 0.52f)
        for (k in 0..1) {
            val ph = phase + k * PI.toFloat()
            val sw = if (walking) sin(ph) else 0f
            val lift = if (walking) kotlin.math.max(0f, cos(ph)) * s * 0.05f else 0f
            val side = if (k == 0) -1f else 1f
            val fa = side * s * 0.06f + d * sw * s * 0.1f
            put(if (k == 0) 11 else 13, fa, lift)
            put(if (k == 0) 10 else 12, fa * 0.6f + d * s * 0.03f, hipB * 0.5f + lift * 0.5f)
            // ręce
            val sh = side * s * 0.19f
            put(if (k == 0) 4 else 7, sh, hipB + s * 0.3f)
            var ea = sh + side * s * 0.03f - d * sw * s * 0.05f; var eb = hipB + s * 0.18f
            var ha = sh + side * s * 0.04f - d * sw * s * 0.08f; var hb = hipB + s * 0.07f
            if (mode == M.WAVE && k == 1) { ea = sh + s * 0.1f; eb = hipB + s * 0.4f; ha = sh + s * 0.08f + sin(t * 14f) * s * 0.07f; hb = hipB + s * 0.52f }
            if (mode == M.DUST) { ea = side * s * 0.12f; eb = hipB + s * 0.15f; ha = side * s * 0.03f + sin(t * 28f + k) * s * 0.04f; hb = hipB + s * 0.1f }
            if (iCarry) { ea = sh + side * s * 0.02f; eb = hipB + s * 0.45f; ha = side * s * 0.05f; hb = hipB + s * 0.62f }
            put(if (k == 0) 5 else 8, ea, eb)
            put(if (k == 0) 6 else 9, ha, hb)
        }
    }

    private fun reset(t: Float) {
        pose(t)
        for (i in 0 until N) { px[i] = tx[i]; py[i] = ty[i]; ox[i] = tx[i]; oy[i] = ty[i] }
        for ((k, sk) in sticks.withIndex()) rest[k] = kotlin.math.hypot(tx[sk[0]] - tx[sk[1]], ty[sk[0]] - ty[sk[1]])
    }

    private fun knock(strength: Float) { muscle = (muscle - strength).coerceAtLeast(0f); knockT = 0f; calmT = 0f }

    fun draw(c: Canvas, w: Float, h: Float, t: Float, col: Int) {
        val dt = (t - lastT).coerceIn(0.001f, 0.04f); lastT = t
        W = w; H = h; S = min(w, h) * 0.30f; FLOOR = h * 0.88f
        if (MiniBus.seq != seenSeq) {
            seenSeq = MiniBus.seq
            face = if (Random.nextBoolean()) 1f else -1f
            iCarry = MiniBus.icon != null || MiniBus.label.isNotEmpty(); iOn = false
            rootX = if (face > 0) -S else w + S; rootV = 0f; muscle = 1f
            gxS = 0f; gyS = 1f
            targetX = if (iCarry) w * 0.5f else w * (0.3f + Random.nextFloat() * 0.4f)
            lastTaps = Imu.tapCount
            reset(t); set(M.ENTER)
        }
        modeT += dt
        // ---- IMU: kierunek grawitacji + siły bezwładności z obrotu głowy robota
        var inX = 0f; var inY = 0f
        if (Imu.samples > 0) {
            Imu.faceEuler(eul)
            val yaw = eul[0]; val pitch = eul[1]; val roll = eul[2]
            if (haveImu) {
                var dy = yaw - prevYaw; if (dy > 180) dy -= 360; if (dy < -180) dy += 360
                inX = (-dy / dt).coerceIn(-400f, 400f) * S * 0.012f
                inY = ((pitch - prevPitch) / dt).coerceIn(-400f, 400f) * S * 0.01f
                val rr = (roll - prevRoll) / dt
                inX += (-rr).coerceIn(-400f, 400f) * S * 0.004f
            }
            prevYaw = yaw; prevPitch = pitch; prevRoll = roll; haveImu = true
            val a = roll * PI.toFloat() / 180f
            val k = cos(pitch * PI.toFloat() / 180f).coerceIn(0.35f, 1f)
            gxS += (sin(a) - gxS) * 0.15f; gyS += (cos(a) * k - gyS) * 0.15f
        }
        val gl = kotlin.math.hypot(gxS, gyS).coerceAtLeast(0.2f)
        val tilt = kotlin.math.atan2(gxS, gyS) * 180f / PI.toFloat()
        // ---- reakcje
        if (Imu.tapCount != lastTaps) {
            lastTaps = Imu.tapCount
            val str = (Imu.lastTapStrength / 12f).coerceIn(0.4f, 2f)
            for (i in 0 until N) oy[i] = py[i] + S * 0.06f * str            // podrzut
            if (str > 1.2f) knock(0.8f)
            SoundFx.play(SoundFx.BOING, 0.5f, 1.4f)
        }
        if (Imu.shakeLevel > 2.6f) { knock(dt * 3f); for (i in 0 until N) { ox[i] -= (Random.nextFloat() - 0.5f) * S * 0.05f; oy[i] += Random.nextFloat() * S * 0.04f } }
        if (abs(tilt) > 30f) knock(dt * 2.5f)
        if (abs(inX) > S * 3f) knock(dt * 2f)
        // powrót sił
        val down = muscle < 0.6f
        if (abs(tilt) < 12f && Imu.shakeLevel < 1.2f) calmT += dt else calmT = 0f
        if (calmT > 0.9f) muscle = (muscle + dt * 0.9f).coerceAtMost(1f)
        if (down && mode != M.DOWN && mode != M.EXIT) { set(M.DOWN); SoundFx.play(SoundFx.OUCH, 0.5f) }
        if (mode == M.DOWN && muscle > 0.95f) { set(M.DUST); SoundFx.play(SoundFx.SERVO, 0.45f) }

        // ---- zachowanie (gdy stoi)
        val leaving = System.currentTimeMillis() > MiniBus.until - 2500 && mode != M.EXIT && mode != M.DOWN && mode != M.ENTER
        if (leaving) { set(M.EXIT); face = if (rootX < w / 2) -1f else 1f }
        var want = 0f
        when (mode) {
            M.ENTER -> {
                want = face * S * 2.0f
                if ((face > 0 && rootX >= targetX) || (face < 0 && rootX <= targetX)) {
                    if (iCarry) { iCarry = false; iOn = true; ix = px[0]; iy = py[0] - S * 0.25f; ivx = face * S * 0.6f; ivy = -h * 0.8f; iAng = 0f; set(M.DROP); SoundFx.play(SoundFx.INFO, 0.6f) }
                    else { set(M.WAVE); SoundFx.play(SoundFx.GIGGLE, 0.5f) }
                }
            }
            M.WALK -> { face = if (targetX > rootX) 1f else -1f; want = face * S * 1.1f; if (abs(targetX - rootX) < S * 0.08f) set(if (Random.nextFloat() < 0.35f) M.WAVE else M.IDLE) }
            M.IDLE -> if (modeT > 1.4f + (seenSeq % 3) * 0.4f) { targetX = S + Random.nextFloat() * (w - 2 * S); set(M.WALK) }
            M.WAVE -> if (modeT > 1.7f) set(M.IDLE)
            M.DROP -> if (modeT > 1.3f) set(M.IDLE)
            M.DUST -> if (modeT > 1.1f) set(M.IDLE)
            M.EXIT -> {
                want = face * S * 2.4f
                if (rootX < -S * 1.3f || rootX > w + S * 1.3f) { MiniBus.until = 0L; MiniBus.bellyRunStart = System.currentTimeMillis(); MiniBus.icon = null; MiniBus.label = "" }
            }
            M.DOWN -> {}
        }
        // poślizg po pochyłości + lokomocja (z bezwładnością)
        val slope = (gxS / gl)
        val slide = if (abs(tilt) > 8f) slope * S * 9f else 0f
        rootV += ((want - rootV) * 6f + slide + inX * 0.5f) * dt
        rootV *= (1f - dt * 1.5f)
        if (muscle > 0.6f) rootX += rootV * dt else rootX = px[3]
        if (mode != M.ENTER && mode != M.EXIT) {
            if (rootX < S * 0.35f) { rootX = S * 0.35f; rootV = abs(rootV) * 0.3f }
            if (rootX > w - S * 0.35f) { rootX = w - S * 0.35f; rootV = -abs(rootV) * 0.3f }
        }
        if (mode == M.WALK || mode == M.ENTER || mode == M.EXIT) phase += dt * (abs(rootV) / S * 6.5f + 2f)

        // ---- fizyka (2 kroki)
        pose(t)
        val G = h * 3.2f
        val sub = 2; val sdt = dt / sub
        val k = 0.22f * muscle * muscle
        for (step in 0 until sub) {
            for (i in 0 until N) {
                val vx = (px[i] - ox[i]) * 0.992f; val vy = (py[i] - oy[i]) * 0.992f
                ox[i] = px[i]; oy[i] = py[i]
                px[i] += vx + (gxS * G * (1f - muscle * 0.85f) + inX) * sdt * sdt
                py[i] += vy + (gyS * G * (1f - muscle * 0.85f) + inY) * sdt * sdt
                // mięśnie: przyciąganie do pozy
                px[i] += (tx[i] - px[i]) * k; py[i] += (ty[i] - py[i]) * k
            }
            for (it in 0 until 4) {
                for ((kk, sk) in sticks.withIndex()) {
                    val a = sk[0]; val b = sk[1]
                    val dx = px[b] - px[a]; val dy = py[b] - py[a]
                    val d = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
                    val diff = (d - rest[kk]) / d * 0.5f
                    px[a] += dx * diff; py[a] += dy * diff; px[b] -= dx * diff; py[b] -= dy * diff
                }
                for (i in 0 until N) {
                    if (py[i] > FLOOR) { py[i] = FLOOR; val vx = px[i] - ox[i]; ox[i] = px[i] - vx * 0.6f }
                    if (py[i] < S * 0.1f) py[i] = S * 0.1f
                    if (mode != M.ENTER && mode != M.EXIT) {
                        if (px[i] < 4f) { px[i] = 4f; ox[i] = px[i] + (px[i] - ox[i]) * 0.3f }
                        if (px[i] > w - 4f) { px[i] = w - 4f; ox[i] = px[i] + (px[i] - ox[i]) * 0.3f }
                    }
                }
            }
        }

        // ---- scena
        background(c, w, h, FLOOR, col, t)
        if (iOn) {
            ivx += (gxS * h * 2.6f + inX) * dt; ivy += (gyS * h * 2.6f + inY) * dt
            ix += ivx * dt; iy += ivy * dt
            val r = S * 0.28f
            if (iy > FLOOR - r) { iy = FLOOR - r; ivy = -abs(ivy) * 0.62f; ivx *= 0.9f; if (abs(ivy) < h * 0.12f) ivy = -h * 0.5f }
            if (ix < r) { ix = r; ivx = abs(ivx) * 0.7f }; if (ix > w - r) { ix = w - r; ivx = -abs(ivx) * 0.7f }
            // zderzenie z robotem (głowa i klatka)
            for (j in intArrayOf(0, 2)) {
                val dx = ix - px[j]; val dy = iy - py[j]; val d = kotlin.math.hypot(dx, dy)
                if (d < r + S * 0.16f && d > 0.1f) { val n = (r + S * 0.16f - d) / d; ix += dx * n; iy += dy * n; ivx += dx / d * S * 2f; ivy += dy / d * S * 2f; px[j] -= dx * n * 0.3f }
            }
            iAng += dt * (2.5f + abs(ivx) / S * 0.6f)
            drawIcon(c, ix, iy, r * 2f, iAng, col)
            if (MiniBus.label.isNotEmpty()) { txt.textSize = S * 0.15f; txt.color = Color.argb(230, 235, 242, 250); c.drawText(MiniBus.label.take(28), w / 2, h * 0.14f, txt) }
        }
        val cx = px[3]
        f.shader = RadialGradient(cx, FLOOR + S * 0.02f, S * 0.45f, Color.argb(140, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawOval(RectF(cx - S * 0.45f, FLOOR - S * 0.04f, cx + S * 0.45f, FLOOR + S * 0.08f), f); f.shader = null
        if (iCarry) drawIcon(c, px[0], py[0] - S * 0.3f, S * 0.4f, 0f, col)
        drawBot(c, t, col)
        if (mode == M.DUST) for (q in 0 until 10) {
            val a = q * 0.63f + t * 2f; val r = S * (0.25f + (modeT * 0.5f + q * 0.07f) % 0.5f)
            f.color = Color.argb((120 * (1f - (modeT / 1.1f).coerceIn(0f, 1f))).toInt(), 190, 200, 210)
            c.drawCircle(px[3] + cos(a) * r, FLOOR - S * 0.12f + sin(a) * r * 0.3f, S * 0.025f, f)
        }
    }

    private fun background(c: Canvas, w: Float, h: Float, floor: Float, col: Int, t: Float) {
        f.shader = LinearGradient(0f, 0f, 0f, h, Color.rgb(8, 14, 24), Color.rgb(2, 4, 8), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, f); f.shader = null
        st.strokeWidth = 1.5f
        for (k in 0 until 9) {
            val p = k / 8f
            st.color = Color.argb((90 * (1f - p * 0.6f)).toInt(), Color.red(col), Color.green(col), Color.blue(col))
            c.drawLine(0f, floor + (h - floor) * (p * p), w, floor + (h - floor) * (p * p), st)
        }
        for (k in -8..8) { st.color = Color.argb(60, Color.red(col), Color.green(col), Color.blue(col)); c.drawLine(w / 2 + k * w * 0.04f, floor, w / 2 + k * w * 0.16f, h, st) }
        f.shader = LinearGradient(0f, floor - h * 0.1f, 0f, floor, Color.TRANSPARENT, Color.argb(50, Color.red(col), Color.green(col), Color.blue(col)), Shader.TileMode.CLAMP)
        c.drawRect(0f, floor - h * 0.1f, w, floor, f); f.shader = null
        for (k in 0 until 18) {
            val x = ((k * 0.137f + t * 0.01f * (1 + k % 3)) % 1f) * w; val y = ((k * 0.291f) % 0.7f) * h
            f.color = Color.argb((40 + 40 * sin(t * 2f + k)).toInt().coerceIn(0, 255), 200, 230, 255); c.drawCircle(x, y, 1.6f + (k % 3), f)
        }
    }

    private fun drawIcon(c: Canvas, cx: Float, cy: Float, size: Float, ang: Float, col: Int) {
        val sx = cos(ang)
        c.save(); c.translate(cx, cy); c.rotate(sin(ang * 0.7f) * 12f); c.scale(if (abs(sx) < 0.06f) 0.06f else sx, 1f)
        val r = RectF(-size / 2, -size / 2, size / 2, size / 2)
        f.color = Color.rgb(40, 46, 56); c.drawRoundRect(RectF(r.left + 4, r.top + 6, r.right + 4, r.bottom + 6), size * 0.22f, size * 0.22f, f)
        val b = MiniBus.icon
        if (b != null && sx > 0) c.drawBitmap(b, null, r, bp)
        else {
            f.shader = LinearGradient(r.left, r.top, r.right, r.bottom, Color.rgb(70, 80, 96), Color.rgb(30, 36, 46), Shader.TileMode.CLAMP); c.drawRoundRect(r, size * 0.22f, size * 0.22f, f); f.shader = null
            txt.textSize = size * 0.5f; txt.color = col; c.drawText("!", 0f, size * 0.18f, txt)
        }
        f.shader = LinearGradient(r.left, r.top, r.right, r.centerY(), Color.argb((90 * abs(sx)).toInt(), 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRoundRect(r, size * 0.22f, size * 0.22f, f); f.shader = null
        c.restore()
    }

    private val metal = intArrayOf(Color.rgb(238, 242, 247), Color.rgb(178, 188, 200), Color.rgb(120, 130, 144))

    private fun limb(c: Canvas, a: Int, b: Int, cc: Int, wdt: Float) {
        st.strokeWidth = wdt
        st.shader = LinearGradient(px[a] - wdt, py[a], px[a] + wdt, py[a], metal[0], metal[2], Shader.TileMode.CLAMP)
        c.drawLine(px[a], py[a], px[b], py[b], st); c.drawLine(px[b], py[b], px[cc], py[cc], st)
        st.shader = null
        f.color = metal[2]; c.drawCircle(px[b], py[b], wdt * 0.55f, f)
    }

    /** Rysuje Mini-X z punktów szkieletu. */
    private fun drawBot(c: Canvas, t: Float, col: Int) {
        val s = S
        // nogi i stopy
        limb(c, 3, 10, 11, s * 0.07f); limb(c, 3, 12, 13, s * 0.07f)
        for (fo in intArrayOf(11, 13)) {
            val kn = if (fo == 11) 10 else 12
            val ang = kotlin.math.atan2(py[fo] - py[kn], px[fo] - px[kn]) * 180f / PI.toFloat() - 90f
            c.save(); c.rotate(ang, px[fo], py[fo])
            f.color = Color.rgb(60, 68, 80); c.drawRoundRect(RectF(px[fo] - s * 0.075f + face * s * 0.02f, py[fo] - s * 0.035f, px[fo] + s * 0.075f + face * s * 0.02f, py[fo] + s * 0.012f), s * 0.02f, s * 0.02f, f)
            c.restore()
        }
        // tułów — prostokąt wzdłuż osi szyja–biodro
        val bx = (px[1] + px[3]) / 2; val by = (py[1] + py[3]) / 2
        val bang = kotlin.math.atan2(px[1] - px[3], -(py[1] - py[3])) * 180f / PI.toFloat()
        val bodyH = kotlin.math.hypot(px[1] - px[3], py[1] - py[3]) * 1.02f
        val bodyW = s * 0.36f
        limb(c, 4, 5, 6, s * 0.06f)      // ręka za tułowiem
        c.save(); c.rotate(bang, bx, by)
        val body = RectF(bx - bodyW / 2, by - bodyH / 2, bx + bodyW / 2, by + bodyH / 2)
        f.shader = LinearGradient(body.left, body.top, body.right, body.bottom, metal, null, Shader.TileMode.CLAMP)
        c.drawRoundRect(body, s * 0.08f, s * 0.08f, f); f.shader = null
        st.strokeWidth = s * 0.008f; st.color = Color.argb(150, 255, 255, 255); c.drawRoundRect(body, s * 0.08f, s * 0.08f, st)
        val rc = body.centerY(); val rr = bodyW * 0.22f
        f.color = Color.rgb(20, 26, 34); c.drawCircle(bx, rc, rr * 1.2f, f)
        val pulse = 0.6f + 0.4f * sin(t * 4f)
        f.shader = RadialGradient(bx, rc, rr * 1.6f, intArrayOf(Color.WHITE, col, Color.TRANSPARENT), floatArrayOf(0f, 0.45f * pulse + 0.2f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(bx, rc, rr * 1.6f, f); f.shader = null
        txt.textSize = s * 0.05f; txt.color = Color.argb(150, 60, 70, 84); c.drawText("iX", bx, body.bottom - s * 0.025f, txt)
        c.restore()
        limb(c, 7, 8, 9, s * 0.06f)      // ręka przed tułowiem
        f.color = metal[1]; c.drawCircle(px[6], py[6], s * 0.04f, f); c.drawCircle(px[9], py[9], s * 0.04f, f)
        // głowa — obrót wg wektora szyja→głowa
        val hang = kotlin.math.atan2(px[0] - px[1], -(py[0] - py[1])) * 180f / PI.toFloat()
        val headH = s * 0.32f; val headW = s * 0.46f
        val hx = px[0]; val hy = py[0]
        st.strokeWidth = s * 0.06f; st.color = Color.rgb(70, 78, 90); c.drawLine(px[1], py[1], hx, hy, st)
        c.save(); c.rotate(hang, hx, hy)
        val head = RectF(hx - headW / 2, hy - headH / 2, hx + headW / 2, hy + headH / 2)
        f.shader = LinearGradient(head.left, head.top, head.right, head.bottom, metal, null, Shader.TileMode.CLAMP)
        c.drawRoundRect(head, headH * 0.42f, headH * 0.42f, f); f.shader = null
        val scr = RectF(head.left + headW * 0.1f, head.top + headH * 0.18f, head.right - headW * 0.1f, head.bottom - headH * 0.16f)
        f.color = Color.rgb(8, 12, 18); c.drawRoundRect(scr, headH * 0.28f, headH * 0.28f, f)
        val blink = if ((t % 3.4f) < 0.12f) 0.15f else 1f
        val look = (if (mode == M.WALK || mode == M.ENTER || mode == M.EXIT) face * headW * 0.06f else sin(t * 0.7f) * headW * 0.05f) + (px[0] - px[3]) * 0.05f
        val open = when { mode == M.DOWN -> 0.25f; mode == M.DUST -> 0.5f; else -> blink }
        for (k in -1..1 step 2) {
            val ex = hx + k * headW * 0.17f + look; val ey = scr.centerY()
            val er = headH * 0.15f
            f.shader = RadialGradient(ex, ey, er * 1.8f, Color.argb(160, Color.red(col), Color.green(col), Color.blue(col)), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawCircle(ex, ey, er * 1.8f, f); f.shader = null
            if (mode == M.DOWN && muscle < 0.3f) { st.color = col; st.strokeWidth = er * 0.35f; c.drawLine(ex - er, ey - er, ex + er, ey + er, st); c.drawLine(ex - er, ey + er, ex + er, ey - er, st) }
            else { f.color = col; c.drawOval(RectF(ex - er, ey - er * open, ex + er, ey + er * open), f); f.color = Color.WHITE; c.drawCircle(ex - er * 0.3f, ey - er * 0.3f * open, er * 0.25f, f) }
        }
        f.shader = LinearGradient(head.left, head.top, head.left, head.centerY(), Color.argb(120, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(head.left + 4, head.top + 3, head.right - 4, head.centerY()), headH * 0.4f, headH * 0.4f, f); f.shader = null
        // antena z bezwładnością
        val aw = (px[0] - ox[0]) * -1.5f
        st.strokeWidth = s * 0.015f; st.color = metal[1]
        c.drawLine(hx, head.top, hx + aw, head.top - s * 0.08f, st)
        f.color = col; c.drawCircle(hx + aw, head.top - s * 0.08f, s * 0.02f * (0.8f + 0.4f * pulse), f)
        c.restore()
    }

    /** Wersja na brzuch: Mini-X przebiega po dolnej krawędzi (współrzędne widoku brzucha). */
    fun drawRun(c: Canvas, w: Float, yFloor: Float, size: Float, t: Float, col: Int) {
        val p = ((System.currentTimeMillis() - MiniBus.bellyRunStart) / 4200f).coerceIn(0f, 1f)
        S = size; FLOOR = yFloor; face = 1f; mode = M.EXIT; phase = t * 13f; gxS = 0f; gyS = 1f; iCarry = false
        rootX = -size + (w + 2 * size) * p
        pose(t)
        for (i in 0 until N) { px[i] = tx[i]; py[i] = ty[i]; ox[i] = tx[i]; oy[i] = ty[i] }
        f.shader = RadialGradient(rootX, yFloor, size * 0.4f, Color.argb(120, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawOval(RectF(rootX - size * 0.4f, yFloor - size * 0.04f, rootX + size * 0.4f, yFloor + size * 0.06f), f); f.shader = null
        drawBot(c, t, col)
    }
}
