package design.ix.imudisplaypro

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Skórki obrazowe (1:1 z projektów użytkownika) — iX AI Software.
 * Twarz na DK2 i brzuch w telefonie z gotowych grafik; ruch dodawany na żywo:
 * HUD Obiektyw: przesuwane soczewki, migawki, brwi, usta-equalizer, poświaty.
 * Humanoid: tęczówki, powieki, brwi i usta przez deformację siatki (mesh), poświaty LED.
 */
object Skins {
    const val HUD = 6
    const val HUMANOID = 7
    const val BOOM = 8
    val NAMES = listOf("HUD Obiektyw", "Humanoid", "Boombox")
    fun isSkin(style: Int) = style == HUD || style == HUMANOID || style == BOOM

    // wymiary źródeł
    const val FW = 2688f; const val FH = 1512f      // twarz DK2
    const val BW = 1344f; const val BH = 2884f      // brzuch

    private var ctx: Context? = null
    private val cache = HashMap<Int, Bitmap>()
    fun init(c: Context) { if (ctx == null) ctx = c.applicationContext }

    @Synchronized fun bmp(id: Int): Bitmap? {
        cache[id]?.let { return it }
        val c = ctx ?: return null
        return try {
            val o = BitmapFactory.Options().apply { inScaled = false; inPreferredConfig = Bitmap.Config.ARGB_8888 }
            BitmapFactory.decodeResource(c.resources, id, o)?.also { cache[id] = it }
        } catch (e: OutOfMemoryError) { HmdBus.log("Skórka: brak pamięci"); null }
    }

    /** Zwolnij bitmapy nieużywanej skórki. */
    @Synchronized fun trim(style: Int) {
        val keep = HashSet<Int>()
        val bs = RobotBus.s.bellyStyle
        val belly = if (bs == 6) HUD else if (bs == 7) HUMANOID else if (bs == 8) BOOM else if (bs == 0) style else -1
        if (style == HUD) keep += listOf(R.drawable.skin_a_face, R.drawable.skin_a_led, R.drawable.skin_a_brow_l, R.drawable.skin_a_brow_r, R.drawable.skin_a_bg, R.drawable.skin_a_layer)
        if (style == HUMANOID) keep += listOf(R.drawable.skin_b_face, R.drawable.skin_b_led, R.drawable.skin_b_bg, R.drawable.skin_b_head)
        if (style == BOOM) keep += listOf(R.drawable.skin_c_face, R.drawable.skin_c_seg)
        if (belly == BOOM) keep += listOf(R.drawable.skin_c_belly, R.drawable.skin_c_bseg, R.drawable.skin_c_led, R.drawable.skin_c_hub)
        if (belly == BOOM) keep += listOf(R.drawable.skin_p_belly, R.drawable.skin_p_hub, R.drawable.skin_p_h0, R.drawable.skin_p_h1, R.drawable.skin_p_h2, R.drawable.skin_p_h3,
            R.drawable.skin_p_f0, R.drawable.skin_p_f1, R.drawable.skin_p_f2, R.drawable.skin_p_f3, R.drawable.skin_p_f4, R.drawable.skin_p_f5, R.drawable.skin_p_f6)
        if (belly == HUD) keep += listOf(R.drawable.skin_a_belly, R.drawable.skin_a_belly_led)
        if (belly == HUMANOID) keep += listOf(R.drawable.skin_b_belly, R.drawable.skin_b_belly_led, R.drawable.skin_b_hub)
        val it = cache.entries.iterator()
        while (it.hasNext()) { val e = it.next(); if (e.key !in keep) it.remove() }
        if (style != HUMANOID) subB.clear()
    }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val add = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { if (Build.VERSION.SDK_INT >= 29) blendMode = BlendMode.PLUS }
    private val clip = Path()
    private val src = Rect()
    private val dst = RectF()

    // ================================================================== TWARZ (DK2)

    // „głowa”: sprężynowy ruch całej twarzy (rozglądanie, kiwanie, przechył, oddech)
    var hx = 0f; private set
    var hy = 0f; private set
    var hr = 0f; private set
    var hs = 1f; private set
    private var vhx = 0f; private var vhy = 0f; private var vhr = 0f; private var vhs = 0f
    private var lastT = 0f
    private var microT = 0f; private var microBrow = 0f; private var microSmile = 0f; private var microTilt = 0f
    private var microUntil = 0f

    private fun spring(x: Float, v: Float, target: Float, dt: Float, k: Float = 60f, d: Float = 11f): Pair<Float, Float> {
        val nv = v + ((target - x) * k - v * d) * dt
        return (x + nv * dt) to nv
    }

    /** Kolor LED wg emocji / stanu (inaczej kolor robota). */
    fun moodColor(state: Int, emotion: Int, col: Int): Int = when {
        state == RobotBus.ST_PAIN || state == RobotBus.ST_ERROR || emotion == 3 -> Color.rgb(255, 64, 52)
        state == RobotBus.ST_SLEEP -> Color.rgb(60, 90, 200)
        state == RobotBus.ST_THINK -> Color.rgb(170, 130, 255)
        state == RobotBus.ST_LAUGH || emotion == 1 -> Color.rgb(80, 255, 170)
        emotion == 2 -> Color.rgb(70, 110, 255)
        emotion == 4 -> Color.rgb(235, 245, 255)
        state == RobotBus.ST_HOT -> Color.rgb(255, 150, 40)
        else -> col
    }

    private fun isCyan(c: Int) = abs(Color.red(c) - 120) < 70 && Color.green(c) > 170 && Color.blue(c) > 200

    private val tintP = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var tintCol = 0; private var tintK = -1f
    /** Farba przebarwiająca obraz LED na zadany kolor (jasność zachowana). */
    private fun tint(col: Int, k: Float = 1.35f): Paint {
        if (col != tintCol || k != tintK) {
            tintCol = col; tintK = k
            val r = Color.red(col) / 255f * k; val g = Color.green(col) / 255f * k; val b = Color.blue(col) / 255f * k
            tintP.colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(floatArrayOf(
                0.3f * r, 0.59f * r, 0.11f * r, 0f, 0f,
                0.3f * g, 0.59f * g, 0.11f * g, 0f, 0f,
                0.3f * b, 0.59f * b, 0.11f * b, 0f, 0f,
                0f, 0f, 0f, 1f, 0f)))
        }
        return tintP
    }

    fun updateHead(t: Float, fr: Face3D.Frame, state: Int, emotion: Int) {
        val dt = (t - lastT).coerceIn(0.001f, 0.05f); lastT = t
        val gx = (fr.gx[0] + fr.gx[(fr.n - 1).coerceAtLeast(0)]) / 2f
        val gy = (fr.gy[0] + fr.gy[(fr.n - 1).coerceAtLeast(0)]) / 2f
        // mikroekspresje co kilka sekund
        if (t > microUntil) {
            microUntil = t + 2.5f + (t * 7.3f % 3.1f)
            val r = (t * 13.7f) % 1f
            microBrow = if (r < 0.3f) 0.25f else 0f
            microSmile = if (r in 0.3f..0.45f) 0.35f else 0f
            microTilt = if (r in 0.45f..0.7f) (if (r < 0.57f) 3f else -3f) else 0f
            microT = t
        }
        val fade = (1f - (t - microT) / 1.6f).coerceIn(0f, 1f)
        // głowa żyje: powolne rozglądanie się + podążanie za wzrokiem
        var tx = gx * 55f + sin(t * 0.37f) * 16f + sin(t * 0.13f) * 12f
        var ty = gy * 30f + sin(t * 0.29f) * 8f
        var tr = microTilt * fade + (if (state == RobotBus.ST_LISTEN) 5f else 0f) + (if (state == RobotBus.ST_THINK) -4f else 0f) + sin(t * 0.23f) * 2.2f
        var ts = 1f
        when {
            state == RobotBus.ST_SLEEP -> { ty += 40f; tr += 3f; ts = 0.985f }
            state == RobotBus.ST_LAUGH -> { ty += sin(t * 18f) * 10f }
            emotion == 1 -> { ty += sin(t * 5f) * 5f }
            emotion == 2 -> { ty += 26f; ts = 0.99f }
            emotion == 3 -> { ts = 1.035f; tx += sin(t * 31f) * 2f }
            emotion == 4 -> { ty -= 18f; ts = 0.975f }
        }
        if (state == RobotBus.ST_SPEAK || fr.level > 0.02f) ty += sin(t * 7f) * 6f * fr.level
        // IMU: twarz (warstwa) trzyma pozycję w przestrzeni, ramki stoją
        if (Imu.samples > 0 && RobotBus.s.imuMode > 0 && (RobotBus.s.imuMode != 3 || RobotBus.s.jetPupils)) {   // v0.26: fizyka oczu (bez obracania twarzy jak myśliwiec)
            val g = RobotBus.s.imuGain.coerceIn(0, 200) / 100f
            tx += fr.imuX * 90f * g; ty += fr.imuY * 60f * g
        }
        val breath = sin(t * 1.25f) * 0.006f
        spring(hx, vhx, tx, dt).let { hx = it.first; vhx = it.second }
        spring(hy, vhy, ty, dt).let { hy = it.first; vhy = it.second }
        spring(hr, vhr, tr, dt, 40f, 9f).let { hr = it.first; vhr = it.second }
        spring(hs, vhs, ts + breath, dt, 50f, 10f).let { hs = it.first; vhs = it.second }
    }

    /** Rysuje twarz skórki, dopasowaną „na wypełnienie” (obraz wycentrowany). */
    fun drawFace(c: Canvas, w: Float, h: Float, t: Float, style: Int, fr: Face3D.Frame, state: Int, emotion: Int, col: Int) {
        if (style == BOOM) { Boom.drawFace(c, w, h, t, fr, state, emotion, col); return }
        val base = bmp(if (style == HUD) R.drawable.skin_a_face else R.drawable.skin_b_face) ?: return
        updateHead(t, fr, state, emotion)
        val fx0: Float; val fx1: Float
        if (style == HUD) { fx0 = 560f; fx1 = 2128f } else { fx0 = 780f; fx1 = 1908f }
        val focusW = fx1 - fx0
        val sc = max(w / focusW, h / FH) * 1.04f * (RobotBus.s.eyeSize.coerceIn(40, 160) / 100f)
        val cxImg = (fx0 + fx1) / 2 - RobotBus.s.eyeX / 100f * focusW
        val cyImg = (if (style == HUD) 800f else 760f) - RobotBus.s.eyeY / 100f * FH
        c.save()
        c.translate(w / 2, h / 2); c.scale(sc, sc); c.translate(-cxImg, -cyImg)
        val mood = moodColor(state, emotion, col)
        if (style == HUD) hudFace(c, base, t, fr, state, emotion, mood) else humanFace(c, base, t, fr, state, emotion, mood)
        c.restore()
    }

    // ------------------------------------------------------------------ HUD Obiektyw

    private val HUD_EYE = arrayOf(floatArrayOf(960f, 685f), floatArrayOf(1728f, 685f))
    private const val HUD_R = 146f
    private val CYAN = Color.rgb(143, 238, 253)
    private val BAR_TOP = floatArrayOf(1102f, 1091f, 1083f, 1074f, 1064f, 1058f, 1066f, 1071f, 1066f, 1058f, 1064f, 1074f, 1083f, 1091f, 1101f)
    private val BAR_BOT = floatArrayOf(1155f, 1171f, 1184f, 1198f, 1210f, 1218f, 1222f, 1229f, 1223f, 1219f, 1210f, 1199f, 1184f, 1172f, 1155f)
    private val ann = Path()
    private val DATA = arrayOf(floatArrayOf(496f, 454f, 600f, 490f), floatArrayOf(2070f, 370f, 2184f, 416f), floatArrayOf(2040f, 952f, 2150f, 1000f), floatArrayOf(540f, 956f, 636f, 1000f))

    private fun hudFace(c: Canvas, base: Bitmap, t: Float, fr: Face3D.Frame, state: Int, emotion: Int, mood: Int) {
        val led = bmp(R.drawable.skin_a_led)
        val recolor = !isCyan(mood)
        // 1) tło i ramki — na stałe (bez IMU)
        val plate = bmp(R.drawable.skin_a_bg)
        c.drawBitmap(plate ?: base, 0f, 0f, p)
        // 2) cała twarz (obszar zaznaczony) jako jedna ruchoma warstwa: głowa, IMU, oddech
        c.save()
        c.translate(hx, hy); c.rotate(hr, 1344f, 760f); c.scale(hs, hs, 1344f, 760f)
        bmp(R.drawable.skin_a_layer)?.let { c.drawBitmap(it, 357f, 188f, p) } ?: c.drawBitmap(base, 0f, 0f, p)
        if (led != null) {
            c.save()
            clip.reset()
            for (e in HUD_EYE) clip.addCircle(e[0], e[1], 330f, Path.Direction.CW)
            clip.addRect(1040f, 990f, 1650f, 1270f, Path.Direction.CW)
            c.clipPath(clip)
            if (recolor) c.drawBitmap(led, 0f, 0f, tint(mood))
            val pulse = 0.25f + 0.25f * sin(t * 2.2f) + (if (state == RobotBus.ST_LISTEN) 0.12f else 0f)
            if (Build.VERSION.SDK_INT >= 29) { add.alpha = (pulse * 150).toInt(); add.colorFilter = if (recolor) tint(mood).colorFilter else null; c.drawBitmap(led, 0f, 0f, add); add.colorFilter = null }
            c.restore()
        }

        // wnętrza soczewek, brwi, usta, łuki — w tej samej warstwie
        c.save()
        for (i in 0..1) {
            val ex = HUD_EYE[i][0]; val ey = HUD_EYE[i][1]
            val gi = min(i, fr.n - 1)
            val gx = fr.gx[gi]; val gy = fr.gy[gi]
            val open = if (state == RobotBus.ST_PAIN) 0f else fr.eo[gi].coerceIn(0f, 1.2f)
            val side = if (i == 0) 1f else -1f
            val ox = gx * 16f; val oy = gy * 11f
            // pierścień środkowy: wolny obrót przeciwny
            c.save()
            ann.reset(); ann.fillType = Path.FillType.EVEN_ODD
            ann.addCircle(ex, ey, 205f, Path.Direction.CW); ann.addCircle(ex, ey, 140f, Path.Direction.CW)
            c.clipPath(ann)
            c.rotate(-t * 9f * side, ex, ey)
            src.set((ex - 210).toInt(), (ey - 210).toInt(), (ex + 210).toInt(), (ey + 210).toInt())
            dst.set(ex - 210, ey - 210, ex + 210, ey + 210)
            c.drawBitmap(base, src, dst, p)
            if (led != null && recolor) c.drawBitmap(led, src, dst, tint(mood))
            c.restore()
            // szkło: obrót ostrości, zoom (przysłona), kolor wg emocji
            val zoom = (if (emotion == 4) 1.14f else if (state == RobotBus.ST_LISTEN) 1.07f else if (emotion == 3) 0.92f else 1f) +
                0.025f * sin(t * 1.7f + i)
            c.save()
            clip.reset(); clip.addCircle(ex + ox * 0.4f, ey + oy * 0.4f, HUD_R - 6, Path.Direction.CW); c.clipPath(clip)
            c.rotate(t * 14f * side + gx * 25f, ex + ox, ey + oy)
            val rr = 178f
            src.set((ex - rr).toInt(), (ey - rr).toInt(), (ex + rr).toInt(), (ey + rr).toInt())
            dst.set(ex - rr * zoom + ox, ey - rr * zoom + oy, ex + rr * zoom + ox, ey + rr * zoom + oy)
            c.drawBitmap(base, src, dst, p)
            if (led != null && recolor) c.drawBitmap(led, src, dst, tint(mood, 1.6f))
            c.restore()
            c.save()
            clip.reset(); clip.addCircle(ex + ox * 0.4f, ey + oy * 0.4f, HUD_R - 6, Path.Direction.CW); c.clipPath(clip)
            val pulse = when (state) {
                RobotBus.ST_LISTEN -> 0.5f + 0.1f * sin(t * 2.5f)
                RobotBus.ST_SPEAK -> 0.4f + 0.6f * fr.level
                RobotBus.ST_SLEEP -> 0f
                else -> 0.3f + 0.12f * sin(t * 1.5f)
            }
            f.shader = RadialGradient(ex + ox * 1.3f, ey + oy * 1.3f, 80f, withA(mood, (220 * pulse).toInt()), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawCircle(ex + ox * 1.3f, ey + oy * 1.3f, 80f, f); f.shader = null
            // migawki
            if (open < 0.98f) {
                c.rotate(fr.upperTilt * side * 18f, ex, ey)
                val gap = (HUD_R - 6) * open
                val topY = ey - 8f - gap * 1.05f + (if (open < 0.04f) 8f else 0f)
                val botY = ey - 8f + gap * 0.95f + (if (open < 0.04f) 8f else 0f)
                f.shader = LinearGradient(0f, ey - HUD_R, 0f, topY, Color.rgb(22, 30, 38), Color.rgb(50, 62, 74), Shader.TileMode.CLAMP)
                c.drawRect(ex - HUD_R - 30, ey - HUD_R - 40, ex + HUD_R + 30, topY, f)
                f.shader = LinearGradient(0f, botY, 0f, ey + HUD_R, Color.rgb(50, 62, 74), Color.rgb(22, 30, 38), Shader.TileMode.CLAMP)
                c.drawRect(ex - HUD_R - 30, botY, ex + HUD_R + 30, ey + HUD_R + 40, f); f.shader = null
                st.color = withA(mood, 230); st.strokeWidth = 4f
                c.drawLine(ex - HUD_R, topY, ex + HUD_R, topY, st); c.drawLine(ex - HUD_R, botY, ex + HUD_R, botY, st)
            }
            if (fr.lowerLift > 0.05f && open > 0.1f) {
                val lift = fr.lowerLift * HUD_R * 0.9f
                val ov = RectF(ex - HUD_R * 1.4f, ey + HUD_R * 0.95f - lift, ex + HUD_R * 1.4f, ey + HUD_R * 3f - lift)
                f.color = Color.rgb(30, 40, 50); c.drawOval(ov, f)
                st.color = withA(mood, 220); st.strokeWidth = 4f; c.drawArc(ov, 200f, 140f, false, st)
            }
            c.restore()
            // obracające się łuki HUD wokół oka
            val spd = when (state) { RobotBus.ST_THINK -> 90f; RobotBus.ST_LISTEN -> 60f; RobotBus.ST_SLEEP -> 4f; else -> 18f }
            st.strokeCap = Paint.Cap.BUTT
            for (k in 0..2) {
                val rad = 318f + k * 16f
                st.color = withA(mood, 150 - k * 35); st.strokeWidth = 5f - k
                val a0 = (t * spd * (if (k % 2 == 0) 1f else -1.4f) * side + k * 77f + i * 40f) % 360f
                val box = RectF(ex + ox * 0.3f - rad, ey + oy * 0.3f - rad, ex + ox * 0.3f + rad, ey + oy * 0.3f + rad)
                c.drawArc(box, a0, 38f + k * 12f, false, st)
                c.drawArc(box, a0 + 180f, 22f, false, st)
            }
            st.strokeCap = Paint.Cap.ROUND
            // v0.26: bez rozchodzących się pierścieni przy słuchaniu
        }
        // brwi i usta
        val lift = -fr.browLift * 60f - (if (emotion == 4) 22f else 0f) - microBrow * 40f * (1f - ((t - microT) / 1.6f).coerceIn(0f, 1f))
        val bob = sin(t * 1.3f) * 3f
        brow(c, R.drawable.skin_a_brow_l, 899f, 337f, 1060f, 410f, fr.browTilt * 16f + hr * 0.5f, lift + bob, mood)
        brow(c, R.drawable.skin_a_brow_r, 1477f, 337f, 1628f, 410f, -fr.browTilt * 16f + hr * 0.5f, lift + bob, mood)
        // usta
        if (RobotBus.s.mouthDk2) hudMouth(c, t, fr, state, emotion, mood)   // v0.39: wyłączone usta = brak ust
        c.restore()
        c.restore()
    }

    private fun brow(c: Canvas, id: Int, x: Float, y: Float, pivX: Float, pivY: Float, deg: Float, dy: Float, mood: Int) {
        val b = bmp(id) ?: return
        c.save(); c.translate(0f, dy); c.rotate(deg, pivX, pivY)
        c.drawBitmap(b, x, y, if (isCyan(mood)) p else tint(mood, 1.5f))
        c.restore()
    }

    private fun hudMouth(c: Canvas, t: Float, fr: Face3D.Frame, state: Int, emotion: Int, col: Int) {
        val lvl = fr.level
        val speaking = lvl > 0.01f || state == RobotBus.ST_SPEAK
        val sad = emotion == 2; val angry = emotion == 3; val wow = emotion == 4
        val happy = emotion == 1 || state == RobotBus.ST_LAUGH
        val midU = 1123f; val midL = 1133f
        val spread = if (wow) 18f else 0f
        st.color = withA(col, 230); st.strokeWidth = 9f
        c.drawLine(1112f, 1092f, 1158f, 1110f, st); c.drawLine(1576f, 1092f, 1530f, 1110f, st)
        for (i in 0 until 15) {
            val x = 1179f + i * 23.43f
            var up = midU - BAR_TOP[i]; var dn = BAR_BOT[i] - midL
            if (sad) { up = (100f - up).coerceAtLeast(14f); dn = (128f - dn * 0.8f).coerceAtLeast(14f) }
            var k = if (happy) 1.12f else if (angry) 0.55f else 1f
            if (speaking) k *= (0.3f + 1.05f * lvl * (0.55f + 0.45f * sin(t * 13f + i * 1.9f) * sin(t * 4.3f + i)))
            else k *= 0.86f + 0.14f * sin(t * 2.2f - i * 0.45f)          // spokojna fala oddechu
            if (state == RobotBus.ST_SLEEP) k = 0.25f + 0.05f * sin(t + i)
            if (state == RobotBus.ST_THINK) k *= 0.5f + 0.5f * ((sin(t * 5f - i * 0.6f) + 1f) / 2f)
            up = (up * k).coerceAtLeast(10f); dn = (dn * k).coerceAtLeast(10f)
            bar(c, x, midU - spread - up, midU - spread, col, true)
            bar(c, x, midL + spread, midL + spread + dn, col, false)
        }
    }

    private fun bar(c: Canvas, x: Float, y0: Float, y1: Float, col: Int, upper: Boolean) {
        val hw = 7.5f
        f.color = withA(col, 40); c.drawRoundRect(x - hw - 6, y0 - 6, x + hw + 6, y1 + 6, 10f, 10f, f)
        f.color = withA(col, 55); c.drawRoundRect(x - hw, y0, x + hw, y1, 5f, 5f, f)
        st.color = withA(col, 235); st.strokeWidth = 2.6f; st.strokeCap = Paint.Cap.BUTT
        c.drawRoundRect(x - hw, y0, x + hw, y1, 5f, 5f, st); st.strokeCap = Paint.Cap.ROUND
        val len = y1 - y0
        val segH = (len * 0.28f).coerceIn(6f, 22f)
        f.color = withA(col, 250)
        val a = if (upper) y1 - len * 0.55f else y0 + len * 0.27f
        c.drawRoundRect(x - hw + 3.5f, a, x + hw - 3.5f, a + segH, 3f, 3f, f)
        f.color = withA(Color.WHITE, 150)
        c.drawRoundRect(x - 1.5f, a + 2f, x + 1.5f, a + segH - 2f, 1.5f, 1.5f, f)
    }

    // ------------------------------------------------------------------ Humanoid

    private val HUM_EYE = arrayOf(floatArrayOf(1173f, 707f), floatArrayOf(1513f, 707f))
    private const val EA = 80f; private const val EB = 34f
    private val subB = HashMap<String, Bitmap>()
    private const val HX0 = 860; private const val HY0 = 170; private const val HW = 970; private const val HH = 1170

    private fun sub(base: Bitmap, key: String, x: Int, y: Int, w: Int, h: Int): Bitmap =
        subB.getOrPut(key) { Bitmap.createBitmap(base, x, y, w, h) }

    /** Przesunięcie punktu twarzy przez ruch głowy (obrót, kiwanie, przechył, oddech). */
    private val dTmp = FloatArray(2)
    private fun headDisp(x: Float, y: Float): FloatArray {
        val cx = 1344f; val cy = 720f
        val u = ((x - cx) / 470f).coerceIn(-1.3f, 1.3f); val v = ((y - cy) / 560f).coerceIn(-1.3f, 1.3f)
        // waga: 1 w środku głowy, 0 na krawędzi obszaru
        val ex = ((min(x - HX0, HX0 + HW - x)) / 90f).coerceIn(0f, 1f)
        val ey = 0.35f + 0.65f * ((min(y - HY0, HY0 + HH - y)) / 110f).coerceIn(0f, 1f)
        val wgt = ex * ey
        // obrót głowy w bok: środek przesuwa się bardziej niż boki (wypukłość)
        // obrót: bliższa strona przesuwa się bardziej, dalsza się „chowa” (perspektywa)
        var dx = hx * (0.85f - 0.45f * u * u - 0.3f * u * (if (hx >= 0f) 1f else -1f))
        var dy = hy * (1f - 0.35f * v * v) * 0.9f
        // przechył wokół szyi
        val a = hr * (PI_F / 180f) * (1f - ((y - HY0) / HH).coerceIn(0f, 1f) * 0.85f)
        val px = 1344f; val py = 1250f
        val rx = x - px; val ry = y - py
        dx += rx * kotlin.math.cos(a) - ry * kotlin.math.sin(a) - rx
        dy += rx * kotlin.math.sin(a) + ry * kotlin.math.cos(a) - ry
        // oddech / skala
        dx += (x - px) * (hs - 1f); dy += (y - py) * (hs - 1f)
        dTmp[0] = dx * wgt; dTmp[1] = dy * wgt
        return dTmp
    }

    private fun humanFace(c: Canvas, base: Bitmap, t: Float, fr: Face3D.Frame, state: Int, emotion: Int, mood: Int) {
        // tło i ramki na stałe (wersja bez głowy), głowa jako osobna warstwa
        val plate = bmp(R.drawable.skin_b_bg)
        c.drawBitmap(plate ?: base, 0f, 0f, p)
        val head = bmp(R.drawable.skin_b_head) ?: sub(base, "head", HX0, HY0, HW, HH)
        val mw = 20; val mh = 24
        val v = FloatArray((mw + 1) * (mh + 1) * 2)
        var k = 0
        for (j in 0..mh) for (i in 0..mw) {
            val x = HX0 + i * HW / mw.toFloat(); val y = HY0 + j * HH / mh.toFloat()
            val d = headDisp(x, y)
            v[k++] = x + d[0]; v[k++] = y + d[1]
        }
        c.drawBitmapMesh(head, mw, mh, v, 0, null, 0, p)
        // LED: kolor wg emocji i pulsowanie (przez tę samą siatkę)
        bmp(R.drawable.skin_b_led)?.let { led ->
            val lh = sub(led, "headled", HX0, HY0, HW, HH)
            val recolor = !isCyan(mood)
            if (recolor) c.drawBitmapMesh(lh, mw, mh, v, 0, null, 0, tint(mood, 1.4f))
            val pulse = when (state) { RobotBus.ST_LISTEN -> 0.6f + 0.4f * sin(t * 6f); RobotBus.ST_SPEAK -> 0.3f + 0.7f * fr.level; else -> 0.2f + 0.15f * sin(t * 1.6f) }
            if (Build.VERSION.SDK_INT >= 29) { add.alpha = (pulse * 200).toInt(); add.colorFilter = if (recolor) tint(mood, 1.4f).colorFilter else null; c.drawBitmapMesh(lh, mw, mh, v, 0, null, 0, add); add.colorFilter = null }
        }
        // brwi
        val mb = microBrow * (1f - ((t - microT) / 1.6f).coerceIn(0f, 1f))
        browMesh(c, base, "bl", 1015, 530, 290, 140, fr.browLift + mb, fr.browTilt, 1f, t, state, mood)
        browMesh(c, base, "br", 1385, 530, 290, 140, fr.browLift + mb * 0.6f, fr.browTilt, -1f, t, state, mood)
        for (i in 0..1) {
            val d = headDisp(HUM_EYE[i][0], HUM_EYE[i][1])
            val ex = HUM_EYE[i][0] + d[0]; val ey = HUM_EYE[i][1] + d[1]
            val sxp = HUM_EYE[i][0]; val syp = HUM_EYE[i][1]
            val gi = min(i, fr.n - 1)
            val gx = fr.gx[gi]; val gy = fr.gy[gi]
            val side = if (i == 0) 1f else -1f
            val open = if (state == RobotBus.ST_PAIN) 0f else fr.eo[gi].coerceIn(0f, 1.15f)
            c.save()
            c.rotate(hr * 0.9f, ex, ey)
            clip.reset(); clip.addOval(RectF(ex - EA * 0.93f, ey - EB * 0.95f, ex + EA * 0.93f, ey + EB * 0.95f), Path.Direction.CW); c.clipPath(clip)
            val zoom = (if (emotion == 4) 1.1f else if (emotion == 3) 0.94f else 1f) + 0.02f * sin(t * 1.9f + i)
            val ox = gx * 10f; val oy = gy * 5f
            src.set((sxp - 110).toInt(), (syp - 60).toInt(), (sxp + 110).toInt(), (syp + 60).toInt())
            dst.set(ex - 110 * zoom + ox, ey - 60 * zoom + oy, ex + 110 * zoom + ox, ey + 60 * zoom + oy)
            c.drawBitmap(base, src, dst, p)
            bmp(R.drawable.skin_b_led)?.let { led -> if (!isCyan(mood)) c.drawBitmap(led, src, dst, tint(mood, 1.6f)) }
            val pulse = when (state) {
                RobotBus.ST_LISTEN -> 0.45f + 0.1f * sin(t * 2.5f)
                RobotBus.ST_SPEAK -> 0.4f + 0.6f * fr.level
                RobotBus.ST_SLEEP -> 0f
                else -> 0.25f + 0.1f * sin(t * 1.4f)
            }
            f.shader = RadialGradient(ex + 2 + ox, ey - 3 + oy, 36f, withA(mood, (230 * pulse).toInt()), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawCircle(ex + 2 + ox, ey - 3 + oy, 36f, f); f.shader = null
            c.restore()
            // powieka górna
            val cover = (1f - open.coerceAtMost(1f))
            if (cover > 0.02f || fr.upperTilt != 0f) {
                c.save()
                c.rotate(hr * 0.9f, ex, ey)
                clip.reset(); clip.addOval(RectF(ex - EA - 4, ey - EB - 5, ex + EA + 4, ey + EB + 5), Path.Direction.CW); c.clipPath(clip)
                c.rotate(fr.upperTilt * side * 16f, ex, ey)
                val lidY = ey - EB - 5 + (2 * EB + 10) * cover + abs(fr.upperTilt) * 10f
                val sh = 70
                src.set((sxp - EA - 30).toInt(), (syp - EB - 38).toInt(), (sxp + EA + 30).toInt(), (syp - EB - 8).toInt())
                dst.set(ex - EA - 30, lidY - sh, ex + EA + 30, lidY)
                c.drawBitmap(base, src, dst, p)
                f.color = Color.rgb(205, 214, 224); c.drawRect(ex - EA - 30, lidY - sh - 200, ex + EA + 30, lidY - sh, f)
                f.shader = LinearGradient(0f, lidY - 2, 0f, lidY + 10, Color.argb(170, 40, 50, 64), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                c.drawRect(ex - EA - 30, lidY - 2, ex + EA + 30, lidY + 10, f); f.shader = null
                st.color = Color.argb(160, 255, 255, 255); st.strokeWidth = 2f
                c.drawLine(ex - EA, lidY - 4, ex + EA, lidY - 4, st)
                c.restore()
            }
            if (fr.lowerLift > 0.05f) {
                c.save()
                clip.reset(); clip.addOval(RectF(ex - EA - 4, ey - EB - 5, ex + EA + 4, ey + EB + 5), Path.Direction.CW); c.clipPath(clip)
                val lift = fr.lowerLift * EB * 1.1f
                val top = ey + EB + 5 - lift
                src.set((sxp - EA - 30).toInt(), (syp + EB + 6).toInt(), (sxp + EA + 30).toInt(), (syp + EB + 66).toInt())
                dst.set(ex - EA - 30, top, ex + EA + 30, top + 60)
                c.drawBitmap(base, src, dst, p)
                c.restore()
            }
        }
        mouthMesh(c, base, fr, state, emotion, t)
    }

    private fun browMesh(c: Canvas, base: Bitmap, key: String, x0: Int, y0: Int, w: Int, h: Int, lift: Float, tilt: Float, side: Float, t: Float, state: Int, mood: Int) {
        val b = sub(base, key, x0, y0, w, h)
        val mw = 12; val mh = 10
        val v = FloatArray((mw + 1) * (mh + 1) * 2)
        val bandTop = 565f - y0; val bandBot = 632f - y0
        val bcx = w / 2f
        var k = 0
        for (j in 0..mh) for (i in 0..mw) {
            val x = i * w / mw.toFloat(); val y = j * h / mh.toFloat()
            val wy = when { y < bandTop -> y / bandTop; y > bandBot -> (h - y) / (h - bandBot); else -> 1f }.coerceIn(0f, 1f)
            val wx = (min(x, w - x) / 30f).coerceIn(0f, 1f)
            val u = ((x - bcx) / (w / 2f)).coerceIn(-1f, 1f)
            val dy = (-lift * 26f + tilt * side * u * 18f + sin(t * 1.3f) * 1.5f) * wy * wx
            val d = headDisp(x0 + x, y0 + y)
            v[k++] = x0 + x + d[0]; v[k++] = y0 + y + dy + d[1]
        }
        c.drawBitmapMesh(b, mw, mh, v, 0, null, 0, p)
        bmp(R.drawable.skin_b_led)?.let { led ->
            val lb = sub(led, key + "led", x0, y0, w, h)
            val recolor = !isCyan(mood)
            if (recolor) c.drawBitmapMesh(lb, mw, mh, v, 0, null, 0, tint(mood, 1.5f))
            val a = when (state) { RobotBus.ST_LISTEN -> 0.5f + 0.5f * sin(t * 6f); RobotBus.ST_SPEAK -> 0.4f; else -> 0.15f + 0.1f * sin(t * 1.3f) }
            if (Build.VERSION.SDK_INT >= 29) { add.alpha = (a * 220).toInt(); add.colorFilter = if (recolor) tint(mood, 1.5f).colorFilter else null; c.drawBitmapMesh(lb, mw, mh, v, 0, null, 0, add); add.colorFilter = null }
        }
    }

    private fun mouthMesh(c: Canvas, base: Bitmap, fr: Face3D.Frame, state: Int, emotion: Int, t: Float) {
        val x0 = 1170; val y0 = 950; val w = 350; val h = 240           // usta + broda (szczęka opada przy mowie)
        val b = sub(base, "mouth", x0, y0, w, h)
        val mw = 24; val mh = 48
        val v = FloatArray((mw + 1) * (mh + 1) * 2)
        val open = (fr.level * 26f + fr.wow * 22f).coerceAtMost(32f)
        val ms = microSmile * (1f - ((t - microT) / 1.6f).coerceIn(0f, 1f))
        val smile = when { state == RobotBus.ST_LAUGH -> 1.3f; emotion == 1 -> 1f; emotion == 2 -> -0.8f; emotion == 3 -> -0.35f; else -> 0.05f * sin(t * 0.7f) } + ms
        val asym = if (ms > 0.05f) 0.6f else 0f
        val crease = 1020f
        var k = 0
        for (j in 0..mh) for (i in 0..mw) {
            val x = x0 + i * w / mw.toFloat(); val y = y0 + j * h / mh.toFloat()
            val u = ((x - 1345f) / 135f).coerceIn(-1.2f, 1.2f)
            val env = (1f - u * u).coerceAtLeast(0f)
            val hf = (min(x - x0, x0 + w - x) / 30f).coerceIn(0f, 1f)
            val bf = ((y0 + h - y) / 40f).coerceIn(0f, 1f)
            var dy = 0f; var dx = 0f
            dy += when {
                y >= crease + 5 -> open * (0.55f + 0.45f * env) * (if (y < 1075f) 1f else ((y0 + h - y) / (y0 + h - 1075f)).coerceIn(0f, 1f))
                y <= crease - 5 -> -open * 0.2f * env * ((y - y0) / (crease - 5 - y0)).coerceIn(0f, 1f)
                else -> open * 0.4f * env
            }
            val vf = (1f - abs(y - crease) / 70f).coerceIn(0f, 1f)
            val sm = smile * (if (u > 0) 1f + asym else 1f - asym * 0.7f)
            dy += -sm * 13f * u * u * vf
            dx += sm * 5f * u * vf
            val d = headDisp(x, y)
            v[k++] = x + dx * hf + d[0]; v[k++] = y + dy * hf * bf + d[1]
        }
        c.drawBitmapMesh(b, mw, mh, v, 0, null, 0, p)
    }

    private const val PI_F = 3.14159265f

    // ================================================================== BRZUCH (dane układu)

    class BellyLayout(
        val res: Int, val top: RectF, val clock: RectF, val status: RectF, val ticker: RectF,
        val weather: RectF, val moon: RectF, val planets: RectF, val keys: List<RectF>, val core: RectF,
        val ledX: FloatArray, val unlit: Int, val coreKind: Int)

    private val KEYS = listOf(76f to 2300f, 279f to 2300f, 482f to 2300f, 685f to 2300f, 888f to 2300f, 1091f to 2300f,
        76f to 2564f, 279f to 2564f, 482f to 2564f, 685f to 2564f, 888f to 2564f, 1091f to 2564f)

    fun belly(style: Int): BellyLayout = BellyLayout(
        if (style == HUD) R.drawable.skin_a_belly else R.drawable.skin_b_belly,
        RectF(250f, 140f, 1095f, 300f), RectF(85f, 368f, 645f, 632f), RectF(705f, 368f, 1262f, 632f), RectF(88f, 1674f, 1258f, 1804f),
        RectF(88f, 1862f, 455f, 2222f), RectF(492f, 1862f, 858f, 2222f), RectF(895f, 1862f, 1262f, 2222f),
        KEYS.map { (x, y) -> RectF(x, y, x + 178f, y + 236f) },
        if (style == HUD) RectF(671f - 262f, 1141f - 262f, 671f + 262f, 1141f + 262f) else RectF(671f - 301f, 1142f - 301f, 671f + 301f, 1142f + 301f),
        floatArrayOf(74f, 118f, 1226f, 1269f),
        if (style == HUD) Color.rgb(50, 70, 84) else Color.rgb(70, 92, 106),
        if (style == HUD) 0 else 1)

    /** Rdzeń brzucha: turbina (Humanoid) albo plazma (HUD). Współrzędne obrazu brzucha. */
    fun drawCore(c: Canvas, base: Bitmap, style: Int, t: Float, angle: Float, pulse: Float, blink: Float, col: Int) {
        if (style == HUMANOID) {
            val cx = 671f; val cy = 1142f; val r = 294f
            c.save()
            clip.reset(); clip.addCircle(cx, cy, r, Path.Direction.CW); c.clipPath(clip)
            c.rotate(angle, cx, cy)
            src.set((cx - r - 4).toInt(), (cy - r - 4).toInt(), (cx + r + 4).toInt(), (cy + r + 4).toInt())
            dst.set(cx - r - 4, cy - r - 4, cx + r + 4, cy + r + 4)
            c.drawBitmap(base, src, dst, p)
            c.restore()
            // pierścień świetlny (poświata)
            st.color = withA(col, (90 + 120 * pulse).toInt()); st.strokeWidth = 10f
            c.drawCircle(cx, cy, 301f, st)
            bmp(R.drawable.skin_b_hub)?.let { c.drawBitmap(it, cx - 126f, cy - 126f, p) }
        } else {
            val cx = 671f; val cy = 1141f; val r = 250f
            c.save()
            clip.reset(); clip.addCircle(cx, cy, r, Path.Direction.CW); c.clipPath(clip)
            // mrugnięcie plazmowych oczu: ściśnięcie w pionie
            f.color = Color.rgb(4, 10, 16); c.drawCircle(cx, cy, r, f)
            c.save(); c.scale(1f + 0.02f * sin(t * 3f), blink.coerceIn(0.05f, 1f) * (1f + 0.015f * sin(t * 2.3f)), cx, cy)
            src.set((cx - r).toInt(), (cy - r).toInt(), (cx + r).toInt(), (cy + r).toInt())
            dst.set(cx - r, cy - r, cx + r, cy + r)
            c.drawBitmap(base, src, dst, p)
            if (Build.VERSION.SDK_INT >= 29) { add.alpha = (40 + 110 * pulse).toInt(); c.drawBitmap(base, src, dst, add) }
            c.restore()
            c.restore()
        }
    }

    private val bolts = ArrayList<FloatArray>()
    private var boltT = 0f

    /** Efekty żywego brzucha (współrzędne obrazu brzucha): LED w kolorze nastroju, odblaski szkła, pierścienie, wyładowania. */
    fun drawBellyFx(c: Canvas, style: Int, L: BellyLayout, t: Float, state: Int, emotion: Int, col: Int, level: Float) {
        val mood = moodColor(state, emotion, col)
        val recolor = !isCyan(mood)
        bmp(if (style == HUD) R.drawable.skin_a_belly_led else R.drawable.skin_b_belly_led)?.let { led ->
            // tylko „twarz” brzucha (rdzeń) — ramki i panele na stałe
            c.save(); clip.reset(); clip.addCircle(L.core.centerX(), L.core.centerY(), L.core.width() / 2f + 110f, Path.Direction.CW); c.clipPath(clip)
            if (recolor) c.drawBitmap(led, 0f, 0f, tint(mood, 1.4f))
            val pulse = 0.25f + 0.25f * sin(t * 2.4f) + (if (state == RobotBus.ST_LISTEN) 0.4f else 0f) + level * 0.5f
            if (Build.VERSION.SDK_INT >= 29) { add.alpha = (pulse.coerceIn(0f, 1f) * 170).toInt(); add.colorFilter = if (recolor) tint(mood, 1.4f).colorFilter else null; c.drawBitmap(led, 0f, 0f, add); add.colorFilter = null }
            c.restore()
        }
        val spd = when (state) { RobotBus.ST_SLEEP -> 0.2f; RobotBus.ST_THINK, RobotBus.ST_LISTEN -> 2.2f; RobotBus.ST_SPEAK -> 1.5f + level * 2f; else -> 1f }
        if (style == HUMANOID) {
            val cx = 671f; val cy = 1142f
            // pościg świateł po pierścieniu
            for (k in 0 until 6) {
                val a = (t * 70f * spd + k * 60f) * PI_F / 180f
                val x = cx + kotlin.math.cos(a) * 301f; val y = cy + kotlin.math.sin(a) * 301f
                f.shader = RadialGradient(x, y, 34f, withA(mood, 230), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                c.drawCircle(x, y, 34f, f); f.shader = null
            }
            // błysk na miedzianej piaście
            st.strokeCap = Paint.Cap.ROUND
            st.color = Color.argb(110, 255, 240, 210); st.strokeWidth = 10f
            val g = (t * 40f) % 360f
            c.drawArc(RectF(cx - 104f, cy - 104f, cx + 104f, cy + 104f), g, 40f, false, st)
        } else {
            val cx = 671f; val cy = 1141f
            // obracający się pierścień segmentów wokół szkła
            st.strokeCap = Paint.Cap.BUTT
            for (ring in 0..1) {
                val rad = 268f + ring * 14f
                st.color = withA(mood, if (ring == 0) 200 else 120); st.strokeWidth = if (ring == 0) 6f else 3f
                val box = RectF(cx - rad, cy - rad, cx + rad, cy + rad)
                val a0 = t * 30f * spd * (if (ring == 0) 1f else -1.6f)
                for (k in 0 until 12) c.drawArc(box, a0 + k * 30f, if (ring == 0) 16f else 8f, false, st)
            }
            st.strokeCap = Paint.Cap.ROUND
            // wyładowania z plazmowych oczu
            if (t - boltT > 0.09f) {
                boltT = t; bolts.clear()
                val n = 2 + (level * 4).toInt()
                for (k in 0 until n) {
                    val left = (k % 2 == 0)
                    val sx = if (left) 591f - 40f else 761f + 40f
                    val ex2 = if (left) cx - 245f else cx + 245f
                    val ey2 = cy + (((t * 97f + k * 31f) % 1f) - 0.5f) * 140f
                    val pts = FloatArray(18)
                    for (j in 0..8) {
                        val q = j / 8f
                        pts[j * 2] = sx + (ex2 - sx) * q
                        pts[j * 2 + 1] = cy + (ey2 - cy) * q + (if (j in 1..7) (((t * 1000f + j * 37f + k * 11f) % 23f) - 11.5f) * 2.2f else 0f)
                    }
                    bolts.add(pts)
                }
            }
            if (state != RobotBus.ST_SLEEP) for (pts in bolts) {
                for (pass in 0..1) {
                    st.color = if (pass == 0) withA(mood, 70) else withA(Color.WHITE, 210); st.strokeWidth = if (pass == 0) 9f else 2.2f
                    for (j in 0 until 8) c.drawLine(pts[j * 2], pts[j * 2 + 1], pts[j * 2 + 2], pts[j * 2 + 3], st)
                }
            }
        }
    }

    fun withA(c: Int, a: Int) = Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
}
