package design.ix.imudisplaypro

import android.graphics.Bitmap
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
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Skórka „Boombox” (żółty magnetofon) — iX AI Software.
 * Twarz DK2: cała głowa porusza się (siatka), szpule-oczy kręcą się niezależnie (przy muzyce jak taśma),
 * piasty patrzą, migawki mrugają, usta-equalizer, mini-VU, IX, klepsydry, diody, wskaźniki VU w tle.
 * Brzuch: turbina, pierścień, paski LED, equalizer, suwaki, diody.
 */
object Boom {
    const val FW = 2576f; const val FH = 1439f
    const val BW = 1200f; const val BH = 2576f

    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val add = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { if (Build.VERSION.SDK_INT >= 29) blendMode = BlendMode.PLUS }
    private val addF = Paint(Paint.ANTI_ALIAS_FLAG).apply { if (Build.VERSION.SDK_INT >= 29) blendMode = BlendMode.PLUS }
    private val clip = Path()
    private val src = Rect()
    private val dst = RectF()
    private const val PI_F = 3.14159265f

    private fun wA(c: Int, a: Int) = Skins.withA(c, a)
    private fun isCyan(c: Int) = abs(Color.red(c) - 120) < 70 && Color.green(c) > 170 && Color.blue(c) > 200

    // ================================================================== TWARZ

    private const val HX0 = 300; private const val HY0 = 110; private const val HW = 1980; private const val HH = 1210
    private var head: Bitmap? = null; private var headSrc: Bitmap? = null
    private val EYE = arrayOf(floatArrayOf(962f, 550f), floatArrayOf(1562f, 552f))
    private const val R_OUT = 204f; private const val R_IN = 118f

    // obroty szpul: zewnętrzny pierścień i piasta, każda z własną prędkością
    private val aOut = FloatArray(2); private val aIn = FloatArray(2)
    private val vOut = FloatArray(2); private val vIn = FloatArray(2)
    private val tOut = floatArrayOf(8f, -5f); private val tIn = floatArrayOf(-22f, 30f)
    private var nextPick = 0f
    private var lastT = 0f
    private val mouthH = FloatArray(6)
    private val vu = FloatArray(2)
    private var rnd = 12345

    private fun rand(): Float { rnd = rnd * 1103515245 + 12345; return ((rnd ushr 8) and 0xFFFF) / 65535f }

    private val dTmp = FloatArray(2)
    /** Przesunięcie punktu przez ruch głowy (waga zanika do brzegów obszaru — bez szwów). */
    private fun disp(x: Float, y: Float): FloatArray {
        val cx = 1288f; val cy = 640f
        val u = ((x - cx) / 900f).coerceIn(-1.3f, 1.3f); val v = ((y - cy) / 560f).coerceIn(-1.3f, 1.3f)
        val ex = (min(x - HX0, HX0 + HW - x) / 150f).coerceIn(0f, 1f)
        val ey = (min(y - HY0, HY0 + HH - y) / 120f).coerceIn(0f, 1f)
        val wgt = ex * ey
        val hx = Skins.hx * 0.55f; val hy = Skins.hy * 0.5f
        var dx = hx * (1f - 0.35f * u * u - 0.25f * u * (if (hx >= 0f) 1f else -1f))
        var dy = hy * (1f - 0.3f * v * v)
        val a = Skins.hr * 0.6f * (PI_F / 180f)
        val px = 1288f; val py = 1250f
        val rx = x - px; val ry = y - py
        dx += rx * cos(a) - ry * sin(a) - rx
        dy += rx * sin(a) + ry * cos(a) - ry
        dx += (x - cx) * (Skins.hs - 1f) * 0.6f; dy += (y - cy) * (Skins.hs - 1f) * 0.6f
        dTmp[0] = dx * wgt; dTmp[1] = dy * wgt
        return dTmp
    }

    fun drawFace(c: Canvas, w: Float, h: Float, t: Float, fr: Face3D.Frame, state: Int, emotion: Int, col: Int) {
        val plate = Skins.bmp(R.drawable.skin_c_face) ?: return
        Skins.updateHead(t, fr, state, emotion)
        val dt = (t - lastT).coerceIn(0.001f, 0.05f); lastT = t
        val sc = max(w / FW, h / FH) * (RobotBus.s.eyeSize.coerceIn(40, 160) / 100f)
        val cxI = FW / 2 - RobotBus.s.eyeX / 100f * FW
        val cyI = FH / 2 - RobotBus.s.eyeY / 100f * FH
        val mood = Skins.moodColor(state, emotion, col)
        val lvlSpeech = fr.level
        val music = Music.playing
        c.save()
        c.translate(w / 2, h / 2); c.scale(sc, sc); c.translate(-cxI, -cyI)
        // 1) tło i ramka panelu — na stałe
        c.drawBitmap(plate, 0f, 0f, p)
        background(c, t, dt, lvlSpeech, music, mood)
        // 2) głowa: siatka z płynnym ruchem
        if (headSrc !== plate) { headSrc = plate; head = Bitmap.createBitmap(plate, HX0, HY0, HW, HH) }
        val hb = head!!
        val mw = 26; val mh = 16
        val v = FloatArray((mw + 1) * (mh + 1) * 2)
        var k = 0
        for (j in 0..mh) for (i in 0..mw) {
            val x = HX0 + i * HW / mw.toFloat(); val y = HY0 + j * HH / mh.toFloat()
            val d = disp(x, y)
            v[k++] = x + d[0]; v[k++] = y + d[1]
        }
        c.drawBitmapMesh(hb, mw, mh, v, 0, null, 0, p)
        // 3) szpule-oczy
        spinUpdate(t, dt, state, music)
        for (i in 0..1) reel(c, plate, i, t, fr, state, emotion, mood)
        // 4) usta-equalizer, nos (IX, klepsydry), panel dolny, diody
        mouth(c, t, dt, fr, state, emotion, music)
        features(c, plate, t, lvlSpeech, state, music, mood)
        c.restore()
    }

    private fun spinUpdate(t: Float, dt: Float, state: Int, music: Boolean) {
        if (t > nextPick) {
            nextPick = t + 1.8f + rand() * 3.5f
            for (i in 0..1) {
                tOut[i] = (rand() - 0.5f) * 30f
                tIn[i] = (rand() - 0.5f) * 110f
                if (rand() < 0.2f) tIn[i] = 0f
            }
        }
        for (i in 0..1) {
            var to = tOut[i]; var ti = tIn[i]
            when {
                music -> {
                    // jak taśma: obie szpule w tę samą stronę, lewa zwalnia, prawa przyspiesza z postępem
                    val pr = Music.progress()
                    val base = 75f + 520f * abs(Music.seekDir.toFloat())
                    val dir = if (Music.seekDir < 0) -1f else 1f
                    val sp = base * dir * (if (i == 0) 1.25f - 0.5f * pr else 0.75f + 0.5f * pr)
                    to = sp; ti = sp
                }
                Music.paused -> { to = 0f; ti = 0f }
                state == RobotBus.ST_SLEEP -> { to = 2f; ti = 3f }
                state == RobotBus.ST_LISTEN -> { ti = 160f * (if (i == 0) 1f else -1f) }
                state == RobotBus.ST_THINK -> { ti = sin(t * 2.5f + i) * 220f; to = -ti * 0.2f }
                state == RobotBus.ST_SPEAK -> { ti *= 1.6f }
            }
            val kk = if (music) 4f else 1.6f
            vOut[i] += (to - vOut[i]) * (kk * dt).coerceAtMost(1f)
            vIn[i] += (ti - vIn[i]) * (kk * dt).coerceAtMost(1f)
            aOut[i] = (aOut[i] + vOut[i] * dt) % 360f
            aIn[i] = if (music) aOut[i] else (aIn[i] + vIn[i] * dt) % 360f
        }
    }

    private fun reel(c: Canvas, plate: Bitmap, i: Int, t: Float, fr: Face3D.Frame, state: Int, emotion: Int, mood: Int) {
        val sx = EYE[i][0]; val sy = EYE[i][1]
        val d = disp(sx, sy)
        val ex = sx + d[0]; val ey = sy + d[1]
        val gi = min(i, fr.n - 1)
        val gx = fr.gx[gi]; val gy = fr.gy[gi]
        val open = if (state == RobotBus.ST_PAIN) 0f else fr.eo[gi].coerceIn(0f, 1.2f)
        // zewnętrzny pierścień zębaty
        c.save()
        clip.reset(); clip.addCircle(ex, ey, R_OUT, Path.Direction.CW); c.clipPath(clip)
        c.rotate(aOut[i] + Skins.hr * 0.6f, ex, ey)
        src.set((sx - R_OUT - 4).toInt(), (sy - R_OUT - 4).toInt(), (sx + R_OUT + 4).toInt(), (sy + R_OUT + 4).toInt())
        dst.set(ex - R_OUT - 4, ey - R_OUT - 4, ex + R_OUT + 4, ey + R_OUT + 4)
        c.drawBitmap(plate, src, dst, p)
        c.restore()
        // piasta (źrenica): patrzy, kręci się niezależnie, zoom wg emocji
        val ox = gx * 26f; val oy = gy * 18f
        val zoom = (if (emotion == 4) 1.12f else if (state == RobotBus.ST_LISTEN) 1.06f else if (emotion == 3) 0.9f else 1f) + 0.02f * sin(t * 1.7f + i)
        c.save()
        clip.reset(); clip.addCircle(ex + ox, ey + oy, R_IN, Path.Direction.CW); c.clipPath(clip)
        c.rotate(aIn[i], ex + ox, ey + oy)
        val rr = R_IN + 6
        src.set((sx - rr).toInt(), (sy - rr).toInt(), (sx + rr).toInt(), (sy + rr).toInt())
        dst.set(ex + ox - rr * zoom, ey + oy - rr * zoom, ex + ox + rr * zoom, ey + oy + rr * zoom)
        c.drawBitmap(plate, src, dst, p)
        c.restore()
        // świecenie pierścienia w kolorze nastroju
        val pulse = when (state) {
            RobotBus.ST_LISTEN -> 0.6f + 0.4f * sin(t * 6f)
            RobotBus.ST_SPEAK -> 0.35f + 0.65f * fr.level
            RobotBus.ST_SLEEP -> 0.05f
            else -> 0.25f + 0.12f * sin(t * 1.6f + i)
        } + (if (Music.playing) Music.level * 0.6f else 0f)
        val gcol = if (i == 1 && isCyan(mood)) Color.rgb(255, 210, 120) else mood
        st.strokeCap = Paint.Cap.BUTT
        addF.style = Paint.Style.STROKE; addF.strokeWidth = 18f
        addF.color = wA(gcol, (120 * pulse.coerceIn(0f, 1.2f)).toInt())
        c.drawCircle(ex + ox, ey + oy, 104f * zoom, addF)
        addF.style = Paint.Style.FILL
        addF.shader = RadialGradient(ex + ox, ey + oy, 95f, wA(gcol, (70 * pulse).toInt().coerceAtMost(255)), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(ex + ox, ey + oy, 95f, addF); addF.shader = null
        if (!isCyan(mood)) {
            f.color = wA(mood, 40); c.drawCircle(ex + ox, ey + oy, R_IN * zoom, f)
        }
        // migawki (mrugnięcie / sen / ból)
        if (open < 0.98f) {
            c.save()
            clip.reset(); clip.addCircle(ex, ey, R_OUT - 2, Path.Direction.CW); c.clipPath(clip)
            c.rotate(fr.upperTilt * (if (i == 0) 1f else -1f) * 16f, ex, ey)
            val gap = (R_OUT - 10) * open
            val topY = ey - gap; val botY = ey + gap
            f.shader = LinearGradient(0f, ey - R_OUT, 0f, topY, Color.rgb(28, 32, 38), Color.rgb(66, 72, 80), Shader.TileMode.CLAMP)
            c.drawRect(ex - R_OUT, ey - R_OUT, ex + R_OUT, topY, f)
            f.shader = LinearGradient(0f, botY, 0f, ey + R_OUT, Color.rgb(66, 72, 80), Color.rgb(28, 32, 38), Shader.TileMode.CLAMP)
            c.drawRect(ex - R_OUT, botY, ex + R_OUT, ey + R_OUT, f); f.shader = null
            f.color = Color.rgb(232, 190, 30)                 // żółte krawędzie migawek
            c.drawRect(ex - R_OUT, topY - 9f, ex + R_OUT, topY, f); c.drawRect(ex - R_OUT, botY, ex + R_OUT, botY + 9f, f)
            st.color = wA(mood, 220); st.strokeWidth = 4f
            c.drawLine(ex - R_OUT, topY + 2f, ex + R_OUT, topY + 2f, st); c.drawLine(ex - R_OUT, botY - 2f, ex + R_OUT, botY - 2f, st)
            c.restore()
        }
        if (fr.lowerLift > 0.05f && open > 0.1f) {                 // uśmiech oczami
            c.save(); clip.reset(); clip.addCircle(ex, ey, R_OUT - 2, Path.Direction.CW); c.clipPath(clip)
            val lift = fr.lowerLift * R_OUT * 0.8f
            f.color = Color.rgb(36, 40, 46); c.drawOval(RectF(ex - R_OUT * 1.5f, ey + R_OUT - lift, ex + R_OUT * 1.5f, ey + R_OUT * 3f - lift), f)
            c.restore()
        }
    }

    private fun mouth(c: Canvas, t: Float, dt: Float, fr: Face3D.Frame, state: Int, emotion: Int, music: Boolean) {
        val seg = Skins.bmp(R.drawable.skin_c_seg) ?: return
        val lvl = fr.level
        for (col in 0 until 6) {
            val u = (col - 2.5f) / 2.5f
            var target = when {
                state == RobotBus.ST_SLEEP -> 0.14f + 0.05f * sin(t * 1.2f + col)
                lvl > 0.01f || state == RobotBus.ST_SPEAK -> (0.18f + lvl * 1.2f * (0.5f + 0.5f * abs(sin(t * 11f + col * 1.7f) * sin(t * 3.7f + col))))
                music -> { val b = Music.bands; ((b[col] + b[col + 1]) * 0.5f * 1.4f).coerceIn(0.05f, 1f) }
                state == RobotBus.ST_THINK -> 0.2f + 0.6f * ((sin(t * 5f - col * 0.9f) + 1f) / 2f)
                state == RobotBus.ST_LAUGH -> 0.5f + 0.5f * abs(sin(t * 14f + col))
                emotion == 1 -> 0.3f + 0.55f * u * u + 0.05f * sin(t * 3f + col)       // uśmiech
                emotion == 2 -> 0.55f - 0.4f * u * u                                    // smutek
                emotion == 3 -> 0.35f + 0.5f * abs(sin(t * 23f + col * 2.3f))          // złość
                emotion == 4 -> 0.9f - 0.25f * u * u                                    // wow
                else -> 0.22f + 0.12f * sin(t * 2f - col * 0.6f)
            }
            target = target.coerceIn(0f, 1f)
            val k = if (target > mouthH[col]) 18f else 5f
            mouthH[col] += (target - mouthH[col]) * (k * dt).coerceAtMost(1f)
        }
        val d = disp(1266f, 1040f); val dx = d[0]; val dy = d[1]
        val sw = seg.width; val sh = seg.height / 7
        for (col in 0 until 6) {
            val n = (mouthH[col] * 8f + 0.4f).toInt().coerceIn(0, 8)
            val x = 949f + col * 108.6f
            for (r in 0 until n) {
                val row = 6 - r
                val y = 958f + row * 26.3f
                val sp = max(row, 0)
                src.set(0, sp * sh, sw, sp * sh + sh)
                dst.set(x - 5f + dx, y - 5f + dy, x - 5f + sw + dx, y - 5f + sh + dy)
                c.drawBitmap(seg, src, dst, p)
                if (Build.VERSION.SDK_INT >= 29) { add.alpha = 90; c.drawBitmap(seg, src, dst, add) }
            }
        }
    }

    private fun bright(c: Canvas, plate: Bitmap, l: Int, tp: Int, r: Int, b: Int, a: Float) {
        if (Build.VERSION.SDK_INT < 29 || a <= 0.01f) return
        val d = disp((l + r) / 2f, (tp + b) / 2f)
        src.set(l, tp, r, b); dst.set(l + d[0], tp + d[1], r + d[0], b + d[1])
        add.alpha = (a.coerceIn(0f, 1f) * 255).toInt(); c.drawBitmap(plate, src, dst, add)
    }

    private fun glow(c: Canvas, x: Float, y: Float, r: Float, col: Int, a: Float, follow: Boolean = true) {
        var px = x; var py = y
        if (follow) { val d = disp(x, y); px += d[0]; py += d[1] }
        addF.shader = RadialGradient(px, py, r, wA(col, (255 * a.coerceIn(0f, 1f)).toInt()), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(px, py, r, addF); addF.shader = null
    }

    private fun features(c: Canvas, plate: Bitmap, t: Float, lvl: Float, state: Int, music: Boolean, mood: Int) {
        val ml = if (music) Music.level else lvl
        // IX: pulsuje, przy myśleniu migocze
        val ix = when (state) {
            RobotBus.ST_THINK -> if ((t * 9f).toInt() % 3 == 0) 0.9f else 0.2f
            RobotBus.ST_SLEEP -> 0f
            else -> 0.18f + 0.18f * sin(t * 2f) + ml * 0.5f
        }
        bright(c, plate, 1188, 250, 1330, 345, ix)
        // klepsydry (nos): świecą z mową / muzyką
        val hg = 0.15f + 0.15f * sin(t * 3f) + ml * 0.9f + (if (state == RobotBus.ST_LISTEN) 0.4f * (0.5f + 0.5f * sin(t * 7f)) else 0f)
        bright(c, plate, 1195, 395, 1322, 452, hg)
        bright(c, plate, 1195, 655, 1322, 705, hg * 0.9f)
        // mini-VU w nosie
        val d = disp(1260f, 810f)
        for (side in 0..1) {
            val x0 = (if (side == 0) 1209f else 1289f) + d[0]
            val v = if (music) (if (side == 0) Music.levelL else Music.levelR) else (lvl * (0.7f + 0.3f * sin(t * 9f + side))).coerceIn(0f, 1f)
            val n = (v.coerceIn(0f, 1f) * 8 + 0.5f).toInt()
            for (k in 0 until 8) {
                val y = 834f - k * 8.2f + d[1]
                val on = k < n
                val cc = if (side == 1 && k >= 5) Color.rgb(255, 110, 120) else if (k >= 6) Color.rgb(255, 170, 60) else Color.rgb(255, 225, 90)
                f.color = if (on) cc else Color.argb(80, 60, 60, 50)
                c.drawRoundRect(x0, y - 5f, x0 + 24f, y, 1.5f, 1.5f, f)
            }
        }
        // Bluetooth: miga przy muzyce
        bright(c, plate, 985, 835, 1150, 888, if (music) 0.25f + 0.25f * sin(t * 4f) else 0.05f)
        // fala obok IX na panelu
        val dw = disp(1520f, 858f)
        st.strokeCap = Paint.Cap.ROUND; st.strokeWidth = 3f
        for (k in 0 until 16) {
            val x = 1468f + k * 7.5f + dw[0]
            val a = (0.15f + ml * 1.1f) * (0.4f + 0.6f * abs(sin(t * 8f + k * 0.8f)))
            val hh = (4f + 26f * a).coerceAtMost(28f)
            st.color = Color.argb((60 + 150 * a).toInt().coerceAtMost(220), 220, 228, 236)
            c.drawLine(x, 858f - hh + dw[1], x, 858f + hh + dw[1], st)
        }
        // diody w narożnikach głowy
        val leds = arrayOf(floatArrayOf(453f, 293f), floatArrayOf(531f, 290f), floatArrayOf(578f, 290f), floatArrayOf(1853f, 290f), floatArrayOf(1898f, 290f), floatArrayOf(1967f, 295f))
        val lc = intArrayOf(Color.rgb(255, 170, 50), Color.rgb(80, 230, 255), Color.rgb(255, 80, 150), Color.rgb(255, 80, 150), Color.rgb(80, 230, 255), Color.rgb(255, 170, 50))
        for ((k, e) in leds.withIndex()) {
            val a = when {
                state == RobotBus.ST_SLEEP -> if (k == 1 || k == 4) 0.3f + 0.3f * sin(t * 1.2f) else 0f
                music -> if (((t * 4f).toInt() + k) % 3 == 0) 0.9f else 0.25f
                else -> 0.3f + 0.35f * sin(t * (1.3f + k * 0.37f) + k)
            }
            glow(c, e[0], e[1], 26f, lc[k], a)
        }
        // boczne diody cyjan na dole głowy
        for ((k, e) in arrayOf(floatArrayOf(582f, 1090f), floatArrayOf(1948f, 1092f)).withIndex())
            glow(c, e[0], e[1], 34f, mood, 0.35f + 0.35f * sin(t * 2.4f + k * 3f) + ml * 0.4f)
        if (state == RobotBus.ST_LISTEN) for (k in 0..2) {          // fale nasłuchu wokół szpul
            val q = (t * 0.8f + k / 3f) % 1f
            st.color = wA(mood, (150 * (1 - q)).toInt()); st.strokeWidth = 5f
            for (e in EYE) { val dd = disp(e[0], e[1]); c.drawCircle(e[0] + dd[0], e[1] + dd[1], 220f + q * 70f, st) }
        }
    }

    /** Tło (nieruchome): wskaźniki VU, paski LED, PLAY. */
    private fun background(c: Canvas, t: Float, dt: Float, lvl: Float, music: Boolean, mood: Int) {
        for (s in 0..1) {
            val target = if (music) (if (s == 0) Music.levelL else Music.levelR) * 1.3f
                else (lvl * 1.2f + 0.08f + 0.05f * sin(t * (1.1f + s * 0.4f)))
            val k = if (target > vu[s]) 14f else 3f
            vu[s] += (target.coerceIn(0f, 1.05f) - vu[s]) * (k * dt).coerceAtMost(1f)
        }
        // lewy VU (pionowy): oś (252,302), -42°..+47° od pionu
        needle(c, 252f, 302f, 94f, (-90f - 42f + 89f * vu[0]))
        // prawy VU (obrócony): oś (2262,265), -48°..+49° od poziomu
        needle(c, 2262f, 265f, 94f, (-48f + 97f * vu[1]))
        // lewy pasek LED poziomy (18 komórek)
        val nL = (vu[0] * 18f + 0.5f).toInt()
        for (k in 0 until 18) {
            val x = 149f + k * 11.6f
            if (k < nL) {
                val cc = if (k > 14) Color.rgb(255, 90, 140) else if (k > 10) Color.rgb(255, 210, 80) else Color.rgb(90, 220, 255)
                f.color = cc; c.drawRoundRect(x, 339f, x + 7.5f, 353f, 1.5f, 1.5f, f)
                glow(c, x + 4f, 346f, 12f, cc, 0.35f, false)
            }
        }
        f.color = Color.argb(200, 90, 200, 230)
        c.drawRoundRect(149f, 361f, 149f + 206f * (0.2f + 0.8f * vu[0]).coerceAtMost(1f), 371f, 4f, 4f, f)
        // prawy pasek pionowy (18 komórek) + słupek cyjan
        val nR = (vu[1] * 18f + 0.5f).toInt()
        for (k in 0 until 18) {
            val y = 380f - k * 12.4f
            if (k < nR) {
                val cc = if (k > 14) Color.rgb(255, 80, 120) else if (k > 10) Color.rgb(255, 170, 60) else Color.rgb(90, 220, 255)
                f.color = cc; c.drawRect(2185f, y - 8f, 2200f, y, f)
            }
        }
        f.color = Color.argb(190, 110, 190, 215)
        val hb = 225f * (0.15f + 0.85f * vu[1]).coerceAtMost(1f)
        c.drawRect(2154f, 385f - hb, 2169f, 385f, f)
        // PLAY / pauza w prawym dolnym rogu
        if (music || Music.paused) {
            val a = if (Music.paused) (if ((t * 2f).toInt() % 2 == 0) 0.9f else 0.1f) else 0.5f + 0.4f * sin(t * 3f)
            glow(c, 2342f, 1100f, 46f, Color.rgb(255, 220, 90), a * 0.6f, false)
        }
    }

    private fun needle(c: Canvas, px: Float, py: Float, len: Float, deg: Float) {
        val a = deg * PI_F / 180f
        val x = px + cos(a) * len; val y = py + sin(a) * len
        st.strokeCap = Paint.Cap.ROUND
        st.color = Color.argb(70, 0, 0, 0); st.strokeWidth = 4f; c.drawLine(px + 2f, py + 3f, x + 2f, y + 3f, st)
        st.color = Color.rgb(200, 50, 40); st.strokeWidth = 2.6f; c.drawLine(px, py, x, y, st)
    }

    // ================================================================== BRZUCH (współrzędne obrazu 1200×2576)

    val CORE_C = floatArrayOf(599f, 1025f)
    val CLOCK = RectF(92f, 345f, 560f, 555f)
    val STATUS = RectF(646f, 345f, 1110f, 555f)
    val TICKER = RectF(250f, 150f, 955f, 250f)
    val SLIDER_L = RectF(40f, 1680f, 120f, 1895f)
    val SLIDER_R = RectF(1078f, 1680f, 1158f, 1895f)
    fun keyRect(i: Int): RectF {
        val col = i % 6; val row = i / 6
        val x = 73f + col * 180f; val y = if (row == 0) 2060f else 2295f
        return RectF(x, y, x + 147f, y + 192f)
    }

    private val bH = FloatArray(6)
    private var bLast = 0f
    private var turb = 0f; private var ring = 0f; private var turbV = 0f

    fun drawBelly(c: Canvas, t: Float, state: Int, emotion: Int, col: Int, level: Float, pulse: Float) {
        val plate = Skins.bmp(R.drawable.skin_c_belly) ?: return
        val dt = (t - bLast).coerceIn(0f, 0.1f); bLast = t
        val mood = Skins.moodColor(state, emotion, col)
        val music = Music.playing
        val ml = if (music) Music.level else level
        // turbina: prędkość wg stanu, muzyki, mowy
        val target = when {
            state == RobotBus.ST_SLEEP -> 20f
            music -> 260f + Music.level * 700f
            state == RobotBus.ST_PAIN || emotion == 3 -> 620f
            state == RobotBus.ST_LAUGH -> 480f
            state == RobotBus.ST_THINK || state == RobotBus.ST_LISTEN -> 360f
            state == RobotBus.ST_SPEAK -> 180f + level * 500f
            emotion == 1 -> 200f; emotion == 2 -> 50f; emotion == 4 -> 400f
            else -> 110f
        }
        turbV += (target - turbV) * (1.5f * dt).coerceAtMost(1f)
        if (userZone != 2) turb = (turb + (turbV + turbUser) * dt) % 360f
        if (userZone != 1) ring = (ring - (turbV * 0.45f + 25f) * dt + ringUser * dt) % 360f
        turbUser *= (1f - 1.2f * dt).coerceIn(0f, 1f); ringUser *= (1f - 1.6f * dt).coerceIn(0f, 1f)
        val cx = CORE_C[0]; val cy = CORE_C[1]
        // pierścień segmentów (obrót przeciwny)
        c.save()
        clip.reset(); clip.fillType = Path.FillType.EVEN_ODD
        clip.addCircle(cx, cy, 352f, Path.Direction.CW); clip.addCircle(cx, cy, 284f, Path.Direction.CW)
        c.clipPath(clip); clip.fillType = Path.FillType.WINDING
        c.rotate(ring, cx, cy)
        src.set((cx - 356).toInt(), (cy - 356).toInt(), (cx + 356).toInt(), (cy + 356).toInt()); dst.set(cx - 356, cy - 356, cx + 356, cy + 356)
        c.drawBitmap(plate, src, dst, p)
        c.restore()
        // łopatki
        c.save()
        clip.reset(); clip.addCircle(cx, cy, 273f, Path.Direction.CW); c.clipPath(clip)
        c.rotate(turb, cx, cy)
        src.set((cx - 278).toInt(), (cy - 278).toInt(), (cx + 278).toInt(), (cy + 278).toInt()); dst.set(cx - 278, cy - 278, cx + 278, cy + 278)
        c.drawBitmap(plate, src, dst, p)
        // rozmycie ruchu przy dużej prędkości
        if (abs(turbV) > 250f) { p.alpha = ((abs(turbV) - 250f) / 6f).toInt().coerceIn(0, 110); c.rotate(-turbV * 0.012f, cx, cy); c.drawBitmap(plate, src, dst, p); p.alpha = 255 }
        c.restore()
        // niebieski pierścień świecący
        addF.style = Paint.Style.STROKE; addF.strokeWidth = 12f
        addF.color = wA(mood, (70 + 150 * (0.4f * pulse + ml)).toInt().coerceAtMost(240)); c.drawCircle(cx, cy, 279f, addF)
        addF.style = Paint.Style.FILL
        // pościg świateł po pierścieniu segmentów
        for (k in 0 until 4) {
            val a = (ring * 3f + k * 90f + t * 40f) * PI_F / 180f
            glow0(c, cx + cos(a) * 318f, cy + sin(a) * 318f, 30f, mood, 0.6f)
        }
        // piasta + błysk
        Skins.bmp(R.drawable.skin_c_hub)?.let { c.drawBitmap(it, cx - it.width / 2f, cy - it.height / 2f, p) }
        st.strokeCap = Paint.Cap.ROUND; st.color = Color.argb(110, 255, 240, 210); st.strokeWidth = 8f
        c.drawArc(RectF(cx - 78f, cy - 78f, cx + 78f, cy + 78f), (t * 50f) % 360f, 35f, false, st)
        // paski LED po bokach
        Skins.bmp(R.drawable.skin_c_led)?.let { led ->
            val vl = (0.25f + 0.55f * pulse + ml * 0.4f).coerceIn(0.05f, 1f)
            val vr = (Imu.shakeLevel / 2.5f + abs(sin(t * 0.7f)) * 0.15f + (if (music) Music.levelR * 0.8f else 0f)).coerceIn(0.05f, 1f)
            for (side in 0..1) {
                val v = if (side == 0) vl else vr
                for (k in 0 until 16) {
                    val fK = (k + 0.5f) / 16f
                    val on = if (side == 0) (1f - fK) <= v else fK <= v
                    if (!on) continue
                    val y = 652f + k * 47.29f; val x = if (side == 0) 64f else 1092f
                    c.drawBitmap(led, x, y, p)
                    if (!isCyan(mood)) { f.color = wA(mood, 110); c.drawRoundRect(x + 4f, y + 2f, x + 42f, y + 30f, 7f, 7f, f) }
                    glow0(c, x + 23f, y + 16f, 34f, mood, 0.25f)
                }
            }
        }
        // equalizer
        Skins.bmp(R.drawable.skin_c_bseg)?.let { seg ->
            for (k in 0 until 6) {
                val u = (k - 2.5f) / 2.5f
                val tg = when {
                    state == RobotBus.ST_SLEEP -> 0.14f + 0.05f * sin(t + k)
                    music -> ((Music.bands[k] + Music.bands[k + 1]) * 0.7f).coerceIn(0.05f, 1f)
                    level > 0.01f -> 0.15f + level * 1.2f * (0.5f + 0.5f * abs(sin(t * 10f + k * 1.9f)))
                    emotion == 1 -> 0.3f + 0.55f * u * u
                    emotion == 2 -> 0.55f - 0.4f * u * u
                    emotion == 3 -> 0.35f + 0.5f * abs(sin(t * 23f + k * 2.3f))
                    emotion == 4 -> 0.9f - 0.25f * u * u
                    else -> 0.25f + 0.15f * sin(t * 2.2f - k * 0.7f)
                }.coerceIn(0f, 1f)
                bH[k] += (tg - bH[k]) * ((if (tg > bH[k]) 18f else 5f) * dt).coerceAtMost(1f)
                val n = (bH[k] * 8f + 0.4f).toInt().coerceIn(0, 8)
                val sw = seg.width; val sh = seg.height / 7
                val x = 318f + k * 96.6f
                for (r in 0 until n) {
                    val row = 6 - r; val y = 1617f + row * 25.8f
                    val sp = max(row, 0)
                    src.set(0, sp * sh, sw, sp * sh + sh); dst.set(x - 4f, y - 5f, x - 4f + sw, y - 5f + sh)
                    c.drawBitmap(seg, src, dst, p)
                    if (Build.VERSION.SDK_INT >= 29) { add.alpha = 80; c.drawBitmap(seg, src, dst, add) }
                }
            }
        }
        // suwaki: lewy = głośność, prawy = bas (dotykowe)
        slider(c, 80f, Music.volume(), mood)
        slider(c, 1118f, if (music) (Music.bassLevel * 0.5f + Music.levelR * 0.5f) else Music.bassLevel, mood)
        // diody na dole
        glow0(c, 258f, 1897f, 36f, mood, 0.35f + 0.35f * sin(t * 2.2f) + ml * 0.4f)
        glow0(c, 945f, 1897f, 36f, mood, 0.35f + 0.35f * sin(t * 2.2f + 3f) + ml * 0.4f)
    }

    private fun slider(c: Canvas, cx: Float, v: Float, mood: Int) {
        val n = (v.coerceIn(0f, 1f) * 20f + 0.5f).toInt()
        for (k in 0 until 20) {
            if (k >= n) continue
            val y = 1876f - k * 8.7f
            f.color = if (isCyan(mood)) Color.rgb(140, 230, 250) else mood
            c.drawRect(cx - 10f, y - 1.5f, cx + 10f, y + 1.5f, f)
        }
        glow0(c, cx, 1876f - n * 4.3f, 20f + n * 2f, mood, 0.25f)
        val hy = 1876f - (v.coerceIn(0f, 1f) * 20f) * 8.7f
        f.color = Color.rgb(255, 196, 120); c.drawRoundRect(cx - 16f, hy - 2.5f, cx + 16f, hy + 2.5f, 2f, 2f, f)
        glow0(c, cx, hy, 22f, Color.rgb(255, 170, 80), 0.5f)
    }

    private fun glow0(c: Canvas, x: Float, y: Float, r: Float, col: Int, a: Float) {
        addF.shader = RadialGradient(x, y, r, wA(col, (255 * a.coerceIn(0f, 1f)).toInt()), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, addF); addF.shader = null
    }

    /** Dotyk suwaka (współrzędne obrazu). Zwraca true, gdy obsłużony. */
    fun sliderTouch(x: Float, y: Float): Boolean {
        val v = ((1876f - y) / (20f * 8.7f)).coerceIn(0f, 1f)
        if (SLIDER_L.contains(x, y) || SLIDER_R.contains(x, y)) Haptic.detent(if (x < 600f) 600 else 601, v, 20)
        if (SLIDER_L.contains(x, y)) { Music.setVolume(v); return true }
        if (SLIDER_R.contains(x, y)) { Music.bassLevel = v; Music.applyEq(); return true }
        return false
    }

    // ================================================================== BRZUCH — TRYB ODTWARZACZA (obraz 1193×2576)

    const val PW = 1193f; const val PH = 2576f
    fun pKeyRect(i: Int): RectF {
        val col = i % 6; val row = i / 6
        val x = 68f + col * 181.3f; val y = if (row == 0) 2062f else 2293f
        return RectF(x, y, x + 150f, y + 192f)
    }
    // gałki: x, y, promień
    private val PK = arrayOf(floatArrayOf(292f, 201f, 47f), floatArrayOf(448f, 201f, 47f), floatArrayOf(548f, 204f, 23f), floatArrayOf(640f, 204f, 23f),
        floatArrayOf(731f, 201f, 47f), floatArrayOf(887f, 201f, 47f), floatArrayOf(281f, 1918f, 27f), floatArrayOf(389f, 1918f, 27f))
    private val FX = floatArrayOf(540f, 602f, 650f, 713f, 775f, 839f, 904f)
    private const val F_TOP = 1700f; private const val F_BOT = 1815f
    private val pvu = FloatArray(4)
    private val pSm = FloatArray(4)
    private var ffAng = 0f; private var pLast = 0f; private var pTurb = 0f; private var pTurbV = 0f; private var pRing = 0f

    // ---- obracanie pierścieni palcem (brzuch Boombox i odtwarzacz)
    private var userZone = 0; private var turbUser = 0f; private var ringUser = 0f
    private var lastAng = 0f; private var lastAngT = 0L; private var accum = 0f
    /** zone: 1 = pierścień, 2 = łopatki. Współrzędne obrazu, cx/cy = środek turbiny. */
    fun ringStart(zone: Int, x: Float, y: Float, cx: Float, cy: Float) {
        userZone = zone; lastAng = Math.toDegrees(kotlin.math.atan2((y - cy).toDouble(), (x - cx).toDouble())).toFloat(); lastAngT = System.currentTimeMillis()
        Haptic.tick()
    }
    fun ringMove(x: Float, y: Float, cx: Float, cy: Float, player: Boolean) {
        if (userZone == 0) return
        val a = Math.toDegrees(kotlin.math.atan2((y - cy).toDouble(), (x - cx).toDouble())).toFloat()
        var d = a - lastAng; if (d > 180f) d -= 360f; if (d < -180f) d += 360f
        val now = System.currentTimeMillis(); val dtt = ((now - lastAngT) / 1000f).coerceAtLeast(0.008f)
        lastAng = a; lastAngT = now
        if (userZone == 1) { if (player) pRing += d else ring += d; ringUser = ringUser * 0.5f + d / dtt * 0.5f }
        else { if (player) pTurb += d else turb += d; turbUser = turbUser * 0.5f + d / dtt * 0.5f }
        accum += d
        Haptic.detent(400 + userZone, accum / 360f, if (userZone == 1) 30 else 18)
    }
    fun ringEnd() { userZone = 0; turbUser = turbUser.coerceIn(-1500f, 1500f); ringUser = ringUser.coerceIn(-900f, 900f) }
    fun ringZone(x: Float, y: Float, cx: Float, cy: Float, rIn: Float, rOut: Float, hub: Float): Int {
        val d = kotlin.math.hypot(x - cx, y - cy)
        return when { d in rIn..rOut -> 1; d in hub..rIn -> 2; else -> 0 }
    }
    private var pressedId = -1; private var pressedAt = 0L

    private fun knobVal(k: Int): Float = when (k) {
        0 -> if (Music.mode == Music.RADIO && Music.favorites.isNotEmpty()) Music.favorites.indexOfFirst { it.url == Music.station?.url }.coerceAtLeast(0) / (Music.favorites.size - 1).coerceAtLeast(1).toFloat() else Music.progress()
        4, 7 -> Music.trebleLevel
        5 -> Music.volume()
        6 -> Music.bassLevel
        else -> 0.5f
    }

    private fun spin(c: Canvas, b: Bitmap, x: Float, y: Float, r: Float, deg: Float, down: Boolean) {
        c.save()
        clip.reset(); clip.addCircle(x, y, r, Path.Direction.CW); c.clipPath(clip)
        c.rotate(deg, x, y)
        val sc = if (down) 0.96f else 1f
        src.set((x - r - 2).toInt(), (y - r - 2).toInt(), (x + r + 2).toInt(), (y + r + 2).toInt())
        dst.set(x - (r + 2) * sc, y - (r + 2) * sc, x + (r + 2) * sc, y + (r + 2) * sc)
        c.drawBitmap(b, src, dst, p)
        c.restore()
        // znacznik położenia (świecąca kreska)
        val a = (deg - 90f) * PI_F / 180f
        st.strokeCap = Paint.Cap.ROUND; st.strokeWidth = if (r > 30f) 5f else 3f
        st.color = Color.argb(210, 255, 236, 180)
        c.drawLine(x + cos(a) * r * 0.45f, y + sin(a) * r * 0.45f, x + cos(a) * r * 0.82f, y + sin(a) * r * 0.82f, st)
        if (down) { f.color = Color.argb(60, 0, 0, 0); c.drawCircle(x, y, r, f) }
    }

    private fun sprite(c: Canvas, id: Int, cx: Float, cy: Float) {
        val b = Skins.bmp(id) ?: return
        c.drawBitmap(b, cx - b.width / 2f, cy - b.height / 2f, p)
    }

    fun drawPlayer(c: Canvas, t: Float, state: Int, emotion: Int, col: Int, level: Float) {
        val plate = Skins.bmp(R.drawable.skin_p_belly) ?: return
        val dt = (t - pLast).coerceIn(0f, 0.1f); pLast = t
        val mood = Skins.moodColor(state, emotion, col)
        val music = Music.playing
        val ml = if (music) Music.level else level
        val now = System.currentTimeMillis()
        // poziomy: VU (L, P, bas, sopran)
        val tg = floatArrayOf(
            if (music) Music.levelL * 1.3f else level, if (music) Music.levelR * 1.3f else level * 0.9f,
            if (music) (Music.bands[0] + Music.bands[1]) * 0.8f else level * 0.8f, if (music) (Music.bands[5] + Music.bands[6]) * 0.9f else level * 0.6f)
        for (i in 0..3) { val k = if (tg[i] > pvu[i]) 14f else 3f; pvu[i] += (tg[i].coerceIn(0f, 1.05f) - pvu[i]) * (k * dt).coerceAtMost(1f) }
        // --- turbina
        val target = when { state == RobotBus.ST_SLEEP -> 20f; music -> 300f + Music.level * 700f; Music.paused -> 0f; else -> 120f }
        pTurbV += (target - pTurbV) * (1.5f * dt).coerceAtMost(1f)
        if (userZone != 2) pTurb = (pTurb + (pTurbV + turbUser) * dt) % 360f
        if (userZone != 1) pRing = (pRing - (pTurbV * 0.4f + 25f) * dt + ringUser * dt) % 360f
        turbUser *= (1f - 1.2f * dt).coerceIn(0f, 1f); ringUser *= (1f - 1.6f * dt).coerceIn(0f, 1f)
        // mosiężny pierścień z uchwytami — obrót przeciwny
        c.save(); clip.reset(); clip.fillType = Path.FillType.EVEN_ODD
        clip.addCircle(597f, 1027f, 330f, Path.Direction.CW); clip.addCircle(597f, 1027f, 266f, Path.Direction.CW)
        c.clipPath(clip); clip.fillType = Path.FillType.WINDING
        c.rotate(pRing, 597f, 1027f)
        src.set(597 - 334, 1027 - 334, 597 + 334, 1027 + 334); dst.set(263f, 693f, 931f, 1361f)
        c.drawBitmap(plate, src, dst, p)
        c.restore()
        c.save(); clip.reset(); clip.addCircle(597f, 1027f, 266f, Path.Direction.CW); c.clipPath(clip)
        c.rotate(pTurb, 597f, 1027f)
        src.set(597 - 270, 1027 - 270, 597 + 270, 1027 + 270); dst.set(327f, 757f, 867f, 1297f)
        c.drawBitmap(plate, src, dst, p)
        if (abs(pTurbV) > 250f) { p.alpha = ((abs(pTurbV) - 250f) / 6f).toInt().coerceIn(0, 110); c.rotate(-pTurbV * 0.012f, 597f, 1027f); c.drawBitmap(plate, src, dst, p); p.alpha = 255 }
        c.restore()
        addF.style = Paint.Style.STROKE; addF.strokeWidth = 10f
        addF.color = wA(mood, (60 + 160 * ml).toInt().coerceAtMost(220)); c.drawCircle(597f, 1027f, 268f, addF); addF.style = Paint.Style.FILL
        sprite(c, R.drawable.skin_p_hub, 597f, 1027f)
        st.color = Color.argb(110, 255, 240, 210); st.strokeWidth = 8f; st.strokeCap = Paint.Cap.ROUND
        c.drawArc(RectF(597f - 88f, 1027f - 88f, 597f + 88f, 1027f + 88f), (t * 50f) % 360f, 35f, false, st)
        for ((k, e) in arrayOf(floatArrayOf(252f, 950f), floatArrayOf(945f, 962f), floatArrayOf(505f, 1370f), floatArrayOf(535f, 1378f)).withIndex())
            glow0(c, e[0], e[1], 22f, mood, 0.35f + 0.35f * sin(t * 3f + k * 1.7f) + ml * 0.4f)
        // --- gałki górne
        if (Music.seekDir != 0) ffAng += Music.seekDir * 500f * dt else if (music) ffAng += 30f * dt
        val held = now - pressedAt < 220
        spin(c, plate, PK[0][0], PK[0][1], PK[0][2], knobVal(0) * 280f - 140f, held && pressedId == 0)
        spin(c, plate, PK[1][0], PK[1][1], PK[1][2], ffAng, held && pressedId == 1)
        spin(c, plate, PK[2][0], PK[2][1], PK[2][2], 0f, (held && pressedId == 2) || Music.paused)
        spin(c, plate, PK[3][0], PK[3][1], PK[3][2], 0f, held && pressedId == 3)
        spin(c, plate, PK[4][0], PK[4][1], PK[4][2], (Music.trebleLevel - 0.5f) * 280f, held && pressedId == 4)
        spin(c, plate, PK[5][0], PK[5][1], PK[5][2], (Music.volume() - 0.5f) * 280f, held && pressedId == 5)
        spin(c, plate, PK[6][0], PK[6][1], PK[6][2], (Music.bassLevel - 0.5f) * 280f, held && pressedId == 6)
        spin(c, plate, PK[7][0], PK[7][1], PK[7][2], (Music.trebleLevel - 0.5f) * 280f, held && pressedId == 7)
        glow0(c, PK[2][0], PK[2][1] - 38f, 14f, if (Music.paused) Color.rgb(255, 170, 60) else Color.rgb(90, 230, 120), if (music || Music.paused) 0.8f else 0.2f)
        // --- skala radia: wskazówka
        val q = knobVal(0).coerceIn(0f, 1f)
        val nx = 428f + q * 414f
        f.color = Color.argb(80, 0, 0, 0); c.drawRect(nx - 2f, 306f, nx + 6f, 440f, f)
        f.color = Color.rgb(230, 90, 40); c.drawRect(nx - 3f, 302f, nx + 3f, 438f, f)
        glow0(c, nx, 370f, 34f, Color.rgb(255, 120, 50), 0.35f + 0.3f * ml)
        // IX na skali
        if (Build.VERSION.SDK_INT >= 29) { src.set(862, 318, 992, 418); dst.set(862f, 318f, 992f, 418f); add.alpha = ((0.15f + 0.25f * sin(t * 2f) + ml * 0.5f).coerceIn(0f, 1f) * 255).toInt(); c.drawBitmap(plate, src, dst, add) }
        // tytuł / stacja na skali (przewijany)
        val pos = Music.position() / 1000; val dur = Music.duration() / 1000
        val info = if (Music.mode == Music.RADIO) "RADIO · ${Music.status.uppercase()}" else "%d:%02d / %d:%02d · %s".format(pos / 60, pos % 60, dur / 60, dur % 60, Music.status.uppercase())
        val title = Music.title().ifBlank { "iX AI SOFTWARE" }.uppercase() + "  ·  " + info
        txt.textSize = 22f; txt.color = Color.argb(220, 140, 230, 255); txt.textAlign = Paint.Align.LEFT
        val tw = txt.measureText("$title   •   ")
        c.save(); c.clipRect(430f, 418f, 846f, 440f)
        val off = (t * 60f) % tw
        c.drawText("$title   •   $title   •   $title", 432f - off, 437f, txt)
        c.restore()
        // --- wskaźniki VU
        vuNeedle(c, 502f, 575f, 80f, pvu[0], -42f, 46f)
        vuNeedle(c, 882f, 575f, 80f, pvu[1], -42f, 46f)
        vuNeedle(c, 608f, 1660f, 70f, pvu[2], -46f, 48f)
        vuNeedle(c, 833f, 1660f, 70f, pvu[3], -46f, 48f)
        // --- suwaki
        sprite(c, R.drawable.skin_p_h0, 232f, 545f - Music.volume() * 185f)
        sprite(c, R.drawable.skin_p_h1, 324f, 545f - Music.bassLevel * 185f)
        for (i in 0..1) { val v = pvu[i].coerceIn(0f, 1f); pSm[i] += (v - pSm[i]) * (8f * dt).coerceAtMost(1f) }
        sprite(c, R.drawable.skin_p_h2, 317f, 1795f - pSm[0] * 180f)
        sprite(c, R.drawable.skin_p_h3, 408f, 1795f - pSm[1] * 180f)
        // świecące tory (poziom)
        for ((k, x) in floatArrayOf(232f, 324f, 317f, 408f).withIndex()) {
            val v = if (k < 2) pvu[k] else pSm[k - 2]
            val y0 = if (k < 2) 548f else 1800f; val hh = if (k < 2) 190f else 185f
            addF.color = Color.argb((50 + 120 * v).toInt().coerceAtMost(200), if (k % 2 == 0) 80 else 255, if (k % 2 == 0) 200 else 90, if (k % 2 == 0) 255 else 160)
            c.drawRect(x - 4f, y0 - hh * v.coerceIn(0f, 1f), x + 4f, y0, addF)
        }
        // --- equalizer 7 suwaków
        for (i in 0 until 7) {
            val v = if (i < 6) Music.eqLevels[i] else Music.trebleLevel
            val y = F_BOT - v * (F_BOT - F_TOP)
            val band = if (music) Music.bands[i.coerceAtMost(7)] else 0f
            glow0(c, FX[i], y, 26f + band * 20f, mood, 0.2f + band * 0.8f)
            Skins.bmp(FID[i])?.let { b -> c.drawBitmap(b, FX[i] - b.width / 2f, y - b.height / 2f, p) }
        }
        // mini-EQ (górny i dolny) — świecące słupki
        for (k in 0 until 6) {
            val v = if (music) Music.bands[k] else level * (0.5f + 0.5f * sin(t * 6f + k))
            addF.color = wA(mood, (90 + 140 * v).toInt().coerceAtMost(230))
            val x = 649f + k * 19.5f; c.drawRect(x - 2f, 553f - 50f * v.coerceIn(0f, 1f), x + 2f, 553f, addF)
        }
        for (k in 0 until 13) {
            val v = if (music) Music.bands[(k * 8) / 13] else level * (0.5f + 0.5f * sin(t * 7f + k))
            addF.color = Color.argb((80 + 150 * v).toInt().coerceAtMost(230), 255, 230, 150)
            val x = 532f + k * 11.6f; c.drawRect(x - 1.5f, 1946f - 52f * v.coerceIn(0f, 1f), x + 1.5f, 1946f, addF)
        }
        // pasek LED
        val n = (ml * 1.3f * 16f + 0.5f).toInt().coerceIn(0, 16)
        for (k in 0 until 16) {
            if (k >= n) continue
            val x = 757f + k * 11.6f
            f.color = if (k > 12) Color.rgb(255, 70, 60) else if (k > 9) Color.rgb(255, 200, 60) else Color.rgb(90, 240, 110)
            c.drawRect(x, 1860f, x + 8f, 1876f, f)
        }
        // gniazda: MIC świeci, gdy X słucha
        if (Ai.active) glow0(c, 778f, 1922f, 30f, mood, 0.6f + 0.3f * sin(t * 6f))
        glow0(c, 922f, 1922f, 24f, if (Music.mode == Music.RADIO) Color.rgb(255, 140, 60) else Color.rgb(90, 200, 255), 0.3f)
    }

    private val FID = intArrayOf(R.drawable.skin_p_f0, R.drawable.skin_p_f1, R.drawable.skin_p_f2, R.drawable.skin_p_f3, R.drawable.skin_p_f4, R.drawable.skin_p_f5, R.drawable.skin_p_f6)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD) }

    private fun vuNeedle(c: Canvas, px: Float, py: Float, len: Float, v: Float, a0: Float, a1: Float) {
        val deg = -90f + a0 + (a1 - a0) * v.coerceIn(0f, 1.05f)
        needle(c, px, py, len, deg)
    }

    // ---- dotyk odtwarzacza (współrzędne obrazu)
    private var drag = -1; private var dragY0 = 0f; private var dragV0 = 0f; private var dragMoved = 0f; private var downAt = 0L; private var ffAcc = 0f

    private fun hit(x: Float, y: Float): Int {
        for ((k, kn) in PK.withIndex()) if (kotlin.math.hypot(x - kn[0], y - kn[1]) < kn[2] * 1.25f) return k          // 0..7 gałki
        if (abs(x - 232f) < 34f && y in 335f..570f) return 20
        if (abs(x - 324f) < 34f && y in 335f..570f) return 21
        for (i in 0 until 7) if (abs(x - FX[i]) < 28f && y in 1685f..1830f) return 30 + i
        if (x in 860f..1000f && y in 310f..425f) return 40          // IX → menu muzyki
        if (x in 395f..860f && y in 295f..445f) return 41           // skala
        if (kotlin.math.hypot(x - 778f, y - 1922f) < 30f) return 42 // MIC
        if (kotlin.math.hypot(x - 850f, y - 1922f) < 30f) return 43 // PHONES
        if (kotlin.math.hypot(x - 922f, y - 1922f) < 30f) return 44 // AUX
        if (x in 1100f..1170f && y in 495f..620f) return 45          // kratka → schowaj odtwarzacz
        when (ringZone(x, y, 597f, 1027f, 268f, 335f, 118f)) { 1 -> return 50; 2 -> return 51 }
        return -1
    }

    private fun dragValue(id: Int): Float = when (id) {
        0 -> knobVal(0); 4, 7 -> Music.trebleLevel; 5, 20 -> Music.volume(); 6, 21 -> Music.bassLevel
        in 30..35 -> Music.eqLevels[id - 30]; 36 -> Music.trebleLevel; else -> 0f
    }

    private fun setDrag(id: Int, v0: Float) {
        val v = v0.coerceIn(0f, 1f)
        Haptic.detent(500 + id, v, 20)
        when (id) {
            4, 7, 36 -> { Music.trebleLevel = v; Music.applyEq() }
            5, 20 -> Music.setVolume(v)
            6, 21 -> { Music.bassLevel = v; Music.applyEq() }
            in 30..35 -> { Music.eqLevels[id - 30] = v; Music.applyEq() }
        }
    }

    /** Zwraca true, gdy dotyk dotyczy elementu odtwarzacza. */
    fun playerTouch(e: android.view.MotionEvent, x: Float, y: Float, scale: Float, ctx: android.content.Context): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                drag = hit(x, y); if (drag < 0) return false
                dragY0 = e.y; dragV0 = dragValue(drag); dragMoved = 0f; downAt = System.currentTimeMillis(); ffAcc = 0f
                pressedId = drag; pressedAt = downAt
                if (drag == 50 || drag == 51) ringStart(drag - 49, x, y, 597f, 1027f)
                if (drag == 20 || drag == 21) setDrag(drag, (545f - y) / 185f)
                if (drag in 30..36) setDrag(drag, (F_BOT - y) / (F_BOT - F_TOP))
                return true
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (drag < 0) return false
                val dy = (dragY0 - e.y) / scale
                dragMoved = max(dragMoved, abs(dy))
                pressedAt = System.currentTimeMillis()
                when (drag) {
                    50, 51 -> ringMove(x, y, 597f, 1027f, true)
                    20, 21 -> setDrag(drag, (545f - y) / 185f)
                    in 30..36 -> setDrag(drag, (F_BOT - y) / (F_BOT - F_TOP))
                    1 -> { val step = dy - ffAcc; if (abs(step) > 40f) { ffAcc = dy; if (Music.mode == Music.RADIO) { if (step > 0) Music.next() else Music.prev() } else Music.skip(if (step > 0) 10 else -10) } }
                    0, 4, 5, 6, 7 -> if (drag != 0) setDrag(drag, dragV0 + dy / 260f)
                }
                return true
            }
            android.view.MotionEvent.ACTION_UP -> {
                if (drag < 0) return false
                val id = drag; drag = -1
                val tap = dragMoved < 14f
                val dy = (dragY0 - e.y) / scale
                if (id == 50 || id == 51) { ringEnd(); if (tap && AiConfig.enabled) Ai.toggle(); return true }
                SoundFx.play(SoundFx.CLICK)
                when (id) {
                    0 -> if (tap) Music.next() else {
                        val v = (dragV0 + dy / 260f).coerceIn(0f, 1f)
                        if (Music.mode == Music.RADIO && Music.favorites.isNotEmpty()) Music.playRadio(Music.favorites[(v * (Music.favorites.size - 1) + 0.5f).toInt()])
                        else Music.seek((v * Music.duration()).toInt())
                    }
                    1 -> if (tap) { if (Music.mode == Music.RADIO) Music.next() else Music.skip(15) }
                    2 -> if (System.currentTimeMillis() - downAt > 700) Music.stop() else Music.toggle()
                    3 -> Music.next()
                    40 -> MusicList.open(ctx, MusicList.TRACKS)
                    41 -> MusicList.open(ctx, MusicList.FAV)
                    42 -> if (AiConfig.enabled) Ai.toggle() else RobotBus.say("Asystent X jest wyłączony", 2000)
                    43 -> MusicList.open(ctx, MusicList.TRACKS)
                    44 -> if (Music.mode == Music.RADIO) { if (Music.tracks.isEmpty()) Music.scan(ctx); if (Music.tracks.isNotEmpty()) Music.playAll() } else Music.favorites.firstOrNull()?.let { Music.playRadio(it) }
                    45 -> { Tape.closedOnBelly = true; SoundFx.play(SoundFx.SERVO, 0.5f) }
                }
                return true
            }
            android.view.MotionEvent.ACTION_CANCEL -> { ringEnd(); val had = drag >= 0; drag = -1; return had }
        }
        return drag >= 0
    }
}
