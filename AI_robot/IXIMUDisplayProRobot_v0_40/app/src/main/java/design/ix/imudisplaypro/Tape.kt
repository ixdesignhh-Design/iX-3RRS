package design.ix.imudisplaypro

import android.content.Context
import android.content.Intent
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
import android.graphics.Typeface
import android.os.Build
import android.view.MotionEvent
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Magnetofon iX: przy muzyce zamiast twarzy (DK2) i jako deck na brzuchu (telefon).
 * Szpule się kręcą, suwaki i wskazówki VU chodzą z muzyką, ekran IX mruga, a na brzuchu
 * wszystkie klawisze, gałki i suwaki działają. — iX AI Software
 */
object Tape {
    /** W odtwarzaczu (aplikacja): FLEE zamyka ekran zamiast chować deck z brzucha. */
    var onClose: (() -> Unit)? = null
    @Volatile var closedOnBelly = false          // deck schowany (FLEE) — wraca przy następnym utworze
    private var lastTitle = ""

    fun faceOn() = RobotBus.s.tapeFace && Music.active() && RobotBus.s.style != Skins.BOOM
    fun bellyOn(): Boolean {
        if (!Music.active()) { closedOnBelly = false; return false }
        val t = Music.title(); if (t != lastTitle) { lastTitle = t; closedOnBelly = false }
        return RobotBus.s.tapeBelly && !closedOnBelly
    }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) }
    private val add = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { if (Build.VERSION.SDK_INT >= 29) blendMode = BlendMode.PLUS }
    private val clip = Path()
    private val src = Rect(); private val dst = RectF()
    private var reel = 0f; private var lastT = 0f
    private val sm = FloatArray(20)              // wygładzone wartości suwaków
    private var vuL = 0f; private var vuR = 0f

    private fun bmp(id: Int): Bitmap? = Skins.bmp(id)

    private fun step(t: Float): Float {
        val dt = (t - lastT).coerceIn(0f, 0.05f); lastT = t
        val sp = when { Music.seekDir != 0 -> Music.seekDir * 900f; Music.playing -> 170f; Music.preparing -> 40f; else -> 0f }
        reel += dt * sp
        // wskazówki kołyszą się w rytm muzyki i głosu X
        val voice = RobotBus.mouthLevel(t)
        val tl = maxOf(Music.levelL * 1.25f, voice * (0.85f + 0.15f * kotlin.math.sin(t * 9f))).coerceAtMost(1f)
        val tr = maxOf(Music.levelR * 1.25f, voice * (0.85f + 0.15f * kotlin.math.sin(t * 7.3f + 1f))).coerceAtMost(1f)
        vuL += (tl - vuL) * (if (tl > vuL) 0.5f else 0.12f)
        vuR += (tr - vuR) * (if (tr > vuR) 0.5f else 0.12f)
        return dt
    }

    private fun smooth(i: Int, v: Float, k: Float = 0.25f): Float { sm[i] += (v - sm[i]) * k; return sm[i] }

    private fun spinCrop(c: Canvas, b: Bitmap, cx: Float, cy: Float, r: Float, deg: Float) {
        c.save(); clip.reset(); clip.addCircle(cx, cy, r, Path.Direction.CW); c.clipPath(clip)
        c.rotate(deg, cx, cy)
        src.set((cx - r - 3).toInt(), (cy - r - 3).toInt(), (cx + r + 3).toInt(), (cy + r + 3).toInt())
        dst.set(cx - r - 3, cy - r - 3, cx + r + 3, cy + r + 3)
        c.drawBitmap(b, src, dst, p); c.restore()
    }

    private fun knob(c: Canvas, x: Float, y: Float, w: Float, h: Float, y0: Float, y1: Float, v: Float, id: Int) {
        val b = bmp(id) ?: return
        val top = y0 + (1f - v.coerceIn(0f, 1f)) * (y1 - y0 - h)
        f.color = Color.argb(70, 0, 0, 0); c.drawRoundRect(x + 3, top + 6, x + w + 3, top + h + 6, 6f, 6f, f)
        dst.set(x, top, x + w, top + h); c.drawBitmap(b, null, dst, p)
    }

    private fun needle(c: Canvas, px: Float, py: Float, len: Float, v: Float) {
        val a = Math.toRadians((-48.0 + 96.0 * v.coerceIn(0f, 1.05f))).toFloat()
        st.color = Color.argb(60, 0, 0, 0); st.strokeWidth = len * 0.03f
        c.drawLine(px + sin(a) * len * 0.2f + 3, py - cos(a) * len * 0.2f + 3, px + sin(a) * len + 3, py - cos(a) * len + 3, st)
        st.color = Color.rgb(196, 40, 30); st.strokeWidth = len * 0.025f
        c.drawLine(px + sin(a) * len * 0.2f, py - cos(a) * len * 0.2f, px + sin(a) * len, py - cos(a) * len, st)
    }

    private fun dial(c: Canvas, x0: Float, x1: Float, y0: Float, y1: Float) {
        val pos = if (Music.mode == Music.RADIO) {
            val i = Music.favorites.indexOfFirst { it.url == Music.station?.url || it.name == Music.station?.name }.coerceAtLeast(0)
            (i + 0.5f) / Music.favorites.size.coerceAtLeast(1)
        } else Music.progress()
        val x = x0 + (x1 - x0) * smooth(19, pos, 0.08f)
        f.shader = LinearGradient(x - 14, 0f, x + 14, 0f, intArrayOf(Color.TRANSPARENT, Color.argb(120, 255, 90, 40), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        c.drawRect(x - 14, y0, x + 14, y1, f); f.shader = null
        f.color = Color.rgb(220, 70, 40); c.drawRoundRect(x - 5, y0, x + 5, y1, 4f, 4f, f)
        f.color = Color.rgb(200, 60, 35); c.drawCircle(x, y0 + 4, 9f, f); c.drawCircle(x, y1 - 4, 9f, f)
    }

    private fun ledMeter(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, n: Int, v: Float) {
        val sw = (x1 - x0) / n
        for (i in 0 until n) {
            val on = (i + 0.5f) / n <= v
            val col = when { i < n * 0.6f -> Color.rgb(90, 240, 90); i < n * 0.8f -> Color.rgb(245, 220, 60); else -> Color.rgb(240, 60, 50) }
            f.color = if (on) col else Color.argb(220, 30, 34, 30)
            c.drawRoundRect(x0 + i * sw + 2, y0, x0 + (i + 1) * sw - 2, y1, 2f, 2f, f)
            if (on) { f.color = Color.argb(70, Color.red(col), Color.green(col), Color.blue(col)); c.drawRoundRect(x0 + i * sw - 2, y0 - 4, x0 + (i + 1) * sw + 2, y1 + 4, 4f, 4f, f) }
        }
    }

    private fun ixBlink(c: Canvas, b: Bitmap, r: RectF, t: Float) {
        val beat = (Music.level * 1.4f).coerceAtMost(1f)
        val flick = if ((t * 3.3f).toInt() % 7 == 0) 0.6f else 0f
        if (Build.VERSION.SDK_INT >= 29) {
            add.alpha = ((0.15f + 0.55f * beat + flick) * 255).toInt().coerceIn(0, 255)
            src.set(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()); c.drawBitmap(b, src, r, add)
        }
        if ((t * 2.1f).toInt() % 11 == 0 && Music.playing) { f.color = Color.argb(90, 0, 0, 0); c.drawRect(r, f) }
    }

    private fun pressKey(c: Canvas, r: RectF, glow: Boolean) {
        f.shader = LinearGradient(0f, r.top, 0f, r.bottom, Color.argb(110, 0, 0, 0), Color.argb(30, 0, 0, 0), Shader.TileMode.CLAMP)
        c.drawRoundRect(r, 8f, 8f, f); f.shader = null
        if (glow) { f.color = Color.argb(70, 255, 240, 120); c.drawRoundRect(RectF(r.left + r.width() * 0.15f, r.top + r.height() * 0.2f, r.right - r.width() * 0.15f, r.top + r.height() * 0.6f), 6f, 6f, f) }
    }

    private fun label(c: Canvas, r: RectF, size: Float) {
        f.color = Color.rgb(212, 214, 216); c.drawRect(r, f)
        txt.textSize = size; txt.color = Color.rgb(30, 32, 36); txt.textAlign = Paint.Align.LEFT
        var t = Music.title(); val a = Music.artist()
        if (a.isNotBlank()) t = "$a — $t"
        c.save(); c.clipRect(r)
        val w = txt.measureText(t)
        val off = if (w > r.width()) ((lastT * 60f) % (w + 80f)) else 0f
        c.drawText(t, r.left + 6 - off, r.centerY() + size * 0.35f, txt)
        if (w > r.width()) c.drawText(t, r.left + 6 - off + w + 80f, r.centerY() + size * 0.35f, txt)
        c.restore()
    }

    // ================================================================== DK2

    private val FK_FACE = intArrayOf(R.drawable.skin_tape_face_fk0, R.drawable.skin_tape_face_fk1, R.drawable.skin_tape_face_fk2, R.drawable.skin_tape_face_fk3,
        R.drawable.skin_tape_face_fk4, R.drawable.skin_tape_face_fk5, R.drawable.skin_tape_face_fk6, R.drawable.skin_tape_face_fk7, R.drawable.skin_tape_face_fk8,
        R.drawable.skin_tape_face_fk9, R.drawable.skin_tape_face_fk10, R.drawable.skin_tape_face_fk11, R.drawable.skin_tape_face_fk12, R.drawable.skin_tape_face_fk13, R.drawable.skin_tape_face_fk14)
    private val FR_FACE = arrayOf(floatArrayOf(1513f, 684f, 1568f, 760f, 500f, 945f), floatArrayOf(1652f, 634f, 1710f, 708f, 500f, 945f),
        floatArrayOf(1793f, 733f, 1842f, 805f, 690f, 1000f), floatArrayOf(1897f, 773f, 1946f, 845f, 690f, 1000f), floatArrayOf(2001f, 817f, 2050f, 889f, 690f, 1000f),
        floatArrayOf(2108f, 820f, 2158f, 892f, 690f, 1000f), floatArrayOf(2219f, 788f, 2269f, 860f, 690f, 1000f),
        floatArrayOf(1777f, 1158f, 1797f, 1192f, 1125f, 1252f), floatArrayOf(1803f, 1172f, 1823f, 1206f, 1125f, 1252f), floatArrayOf(1829f, 1180f, 1849f, 1214f, 1125f, 1252f),
        floatArrayOf(1855f, 1182f, 1875f, 1216f, 1125f, 1252f), floatArrayOf(1881f, 1176f, 1901f, 1210f, 1125f, 1252f), floatArrayOf(1907f, 1165f, 1927f, 1199f, 1125f, 1252f),
        floatArrayOf(1933f, 1158f, 1953f, 1192f, 1125f, 1252f), floatArrayOf(1959f, 1148f, 1979f, 1182f, 1125f, 1252f))

    fun drawFace(c: Canvas, w: Float, h: Float, t: Float) {
        val b = bmp(R.drawable.skin_tape_face) ?: return
        step(t)
        val W = 2576f; val H = 1438f
        val sc = min(w / W, h / H) * (RobotBus.s.eyeSize.coerceIn(40, 200) / 100f)
        c.drawColor(Color.rgb(10, 14, 22))
        c.save()
        c.translate(w / 2 + RobotBus.s.eyeX / 100f * w, h / 2 + RobotBus.s.eyeY / 100f * h); c.scale(sc, sc); c.translate(-W / 2, -H / 2)
        c.drawBitmap(b, 0f, 0f, p)
        spinCrop(c, b, 637f, 717f, 104f, reel); spinCrop(c, b, 1037f, 717f, 104f, reel)
        dial(c, 1090f, 1890f, 180f, 378f)
        ixBlink(c, b, RectF(665f, 225f, 962f, 345f), t)
        label(c, RectF(722f, 524f, 1130f, 574f), 34f)
        // suwaki
        for (i in FR_FACE.indices) {
            val r = FR_FACE[i]
            val v = when (i) {
                0 -> smooth(i, Music.volume())
                1 -> smooth(i, 0.25f + Music.level * 0.8f)
                in 2..6 -> smooth(i, 0.3f + Music.bands[i - 1] * 0.7f + Music.eqLevels[i - 2] * 0.2f - 0.1f)
                else -> smooth(i, 0.2f + Music.bands[(i - 7).coerceIn(0, 7)] * 0.8f, 0.35f)
            }
            knob(c, r[0], 0f, r[2] - r[0], r[3] - r[1], r[4], r[5], v, FK_FACE[i])
        }
        needle(c, 1886f, 596f, 92f, vuL); needle(c, 2166f, 596f, 92f, vuR)
        ledMeter(c, 2030f, 1076f, 2280f, 1098f, 17, Music.level * 1.3f)
        // gałki
        spinCrop(c, b, 2245f, 285f, 58f, (Music.volume() - 0.5f) * 260f)
        spinCrop(c, b, 2076f, 285f, 58f, sm[19] * 300f - 150f)
        spinCrop(c, b, 1518f, 1185f, 50f, (Music.bassLevel - 0.5f) * 260f)
        spinCrop(c, b, 1678f, 1185f, 50f, (Music.trebleLevel - 0.5f) * 260f)
        // klawisze magnetofonu
        val keys = floatArrayOf(415f, 555f, 695f, 838f, 975f, 1115f)
        val down = when { Music.seekDir > 0 -> 2; Music.seekDir < 0 -> 4; Music.paused -> 5; Music.playing || Music.preparing -> 0; else -> 1 }
        pressKey(c, RectF(keys[down], 1118f, keys[down] + 133f, 1232f), true)
        f.color = Color.argb((120 + 120 * sin(t * 4f)).toInt().coerceIn(0, 255), 80, 230, 255); c.drawRoundRect(290f, 1196f, 335f, 1206f, 4f, 4f, f)
        c.restore()
    }

    // ================================================================== BRZUCH

    private val FK_B = intArrayOf(R.drawable.skin_tape_belly_fk0, R.drawable.skin_tape_belly_fk1, R.drawable.skin_tape_belly_fk2, R.drawable.skin_tape_belly_fk3,
        R.drawable.skin_tape_belly_fk4, R.drawable.skin_tape_belly_fk5, R.drawable.skin_tape_belly_fk6, R.drawable.skin_tape_belly_fk7)
    private val FR_B = arrayOf(floatArrayOf(174f, 1808f, 238f, 1903f, 1610f, 2075f), floatArrayOf(352f, 1742f, 415f, 1838f, 1610f, 2075f),
        floatArrayOf(577f, 1850f, 636f, 1932f, 1800f, 2125f), floatArrayOf(711f, 1950f, 770f, 2032f, 1800f, 2125f), floatArrayOf(793f, 1895f, 852f, 1977f, 1800f, 2125f),
        floatArrayOf(928f, 1945f, 987f, 2027f, 1800f, 2125f), floatArrayOf(1064f, 1950f, 1123f, 2032f, 1800f, 2125f), floatArrayOf(1201f, 1912f, 1260f, 1994f, 1800f, 2125f))
    private val KEYS_B = arrayOf(RectF(275f, 1300f, 415f, 1440f), RectF(425f, 1300f, 565f, 1440f), RectF(575f, 1300f, 712f, 1440f),
        RectF(727f, 1300f, 862f, 1440f), RectF(875f, 1300f, 1012f, 1440f), RectF(1025f, 1300f, 1160f, 1440f))
    // gałki: x, y, r
    private val KNOBS_B = arrayOf(floatArrayOf(205f, 212f, 64f), floatArrayOf(408f, 212f, 64f), floatArrayOf(563f, 213f, 32f), floatArrayOf(683f, 213f, 32f),
        floatArrayOf(830f, 212f, 64f), floatArrayOf(1033f, 212f, 64f), floatArrayOf(1235f, 212f, 64f), floatArrayOf(212f, 2340f, 58f), floatArrayOf(405f, 2340f, 58f))
    private const val BW = 1438f; private const val BH = 2576f
    private var bsx = 1f; private var bsy = 1f
    private const val CX0 = 105f; private const val CY0 = 80f; private const val CW = 1225f; private const val CH = 2420f
    private var pressed = -1; private var pressedAt = 0L

    fun drawBelly(c: Canvas, w: Float, h: Float, t: Float) {
        val b = bmp(R.drawable.skin_tape_belly) ?: return
        step(t)
        // pełny ekran: wycinek panelu rozciągnięty na cały brzuch (bez ramek)
        bsx = w / CW; bsy = h / CH
        c.save(); c.scale(bsx, bsy); c.translate(-CX0, -CY0)
        c.drawBitmap(b, 0f, 0f, p)
        spinCrop(c, b, 497f, 893f, 104f, reel); spinCrop(c, b, 932f, 893f, 104f, reel)
        dial(c, 345f, 1010f, 335f, 530f)
        ixBlink(c, b, RectF(1045f, 350f, 1305f, 510f), t)
        label(c, RectF(598f, 690f, 1040f, 742f), 32f)
        for (i in FR_B.indices) {
            val r = FR_B[i]
            val v = when (i) {
                0 -> smooth(i, Music.volume())
                1 -> smooth(i, Music.bassLevel)
                else -> smooth(i, Music.eqLevels[i - 2] + (Music.bands[(i - 1).coerceIn(0, 7)] - 0.3f) * 0.08f)
            }
            knob(c, r[0], 0f, r[2] - r[0], r[3] - r[1], r[4], r[5], v, FK_B[i])
        }
        needle(c, 722f, 1714f, 118f, vuL); needle(c, 1122f, 1714f, 118f, vuR)
        ledMeter(c, 980f, 2220f, 1282f, 2244f, 14, Music.level * 1.3f)
        // gałki obracane wg wartości
        spinCrop(c, b, 1033f, 212f, 62f, (Music.volume() - 0.5f) * 260f)
        spinCrop(c, b, 1235f, 212f, 62f, (Music.volume() - 0.5f) * 260f)
        spinCrop(c, b, 830f, 212f, 62f, (Music.trebleLevel - 0.5f) * 260f)
        spinCrop(c, b, 205f, 212f, 62f, sm[19] * 300f - 150f)
        spinCrop(c, b, 212f, 2340f, 56f, (Music.bassLevel - 0.5f) * 260f)
        spinCrop(c, b, 405f, 2340f, 56f, (Music.trebleLevel - 0.5f) * 260f)
        val down = when { System.currentTimeMillis() - pressedAt < 220 && pressed in 0..5 -> pressed; Music.seekDir > 0 -> 2; Music.seekDir < 0 -> 4; Music.paused -> 5; Music.playing || Music.preparing -> 0; else -> 1 }
        pressKey(c, KEYS_B[down], true)
        f.color = Color.argb((120 + 120 * sin(t * 4f)).toInt().coerceIn(0, 255), 80, 230, 255); c.drawRoundRect(138f, 1393f, 186f, 1403f, 4f, 4f, f)
        // status
        txt.textAlign = Paint.Align.CENTER; txt.textSize = 30f; txt.color = Color.rgb(60, 52, 10)
        val pos = Music.position() / 1000; val dur = Music.duration() / 1000
        val info = if (Music.mode == Music.RADIO) "RADIO · ${Music.status.uppercase()}" else "%d:%02d / %d:%02d · %s".format(pos / 60, pos % 60, dur / 60, dur % 60, Music.status.uppercase())
        txt.textAlign = Paint.Align.RIGHT; txt.textSize = 28f
        c.drawText(info, 1295f, 1482f, txt)
        c.restore()
    }

    // ---- dotyk
    private var drag = -1          // 0..7 suwak, 100+k gałka
    private var dragY = 0f; private var dragV = 0f

    fun touch(e: MotionEvent, ctx: Context): Boolean {
        val x = e.x / bsx + CX0; val y = e.y / bsy + CY0
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                drag = -1
                for (i in FR_B.indices) { val r = FR_B[i]; if (x in r[0] - 30..r[2] + 30 && y in r[4] - 20..r[5] + 20) { drag = i; setFader(i, y); return true } }
                for ((k, kn) in KNOBS_B.withIndex()) if (dist(x, y, kn[0], kn[1]) < kn[2] * 1.2f) {
                    drag = 100 + k; dragY = e.y; dragV = knobValue(k)
                    return true
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (drag in FR_B.indices) setFader(drag, y)
                else if (drag >= 100) setKnob(drag - 100, (dragV + (dragY - e.y) / (300f * bsy)).coerceIn(0f, 1f))
                return true
            }
            MotionEvent.ACTION_UP -> {
                val wasDrag = drag; drag = -1
                if (wasDrag >= 100 && abs(dragY - e.y) < 12f) tapKnob(wasDrag - 100)
                if (wasDrag != -1) return true
                for ((i, r) in KEYS_B.withIndex()) if (r.contains(x, y)) { pressed = i; pressedAt = System.currentTimeMillis(); SoundFx.play(SoundFx.CLICK); key(i); return true }
                if (x in 230f..1240f && y in 600f..1250f) { Music.toggle(); SoundFx.play(SoundFx.CLICK); return true }
                if (x in 1045f..1305f && y in 350f..510f) { ctx.startActivity(Intent(ctx, MainActivity::class.java).putExtra("cat", 10).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true }
                if (x in 130f..1015f && y in 335f..530f) { MusicList.open(ctx, MusicList.FAV); return true }     // skala → stacje
                if (x in 255f..1185f && y in 660f..790f) { MusicList.open(ctx, MusicList.TRACKS); return true }  // etykieta kasety → playlista
                if (x in 120f..200f && y in 1310f..1420f) { SoundFx.play(SoundFx.SERVO, 0.5f); val cb = onClose; if (cb != null) cb() else closedOnBelly = true; return true }
                if (x in 600f..840f && y in 1445f..1510f) {
                    if (Music.mode == Music.RADIO) { if (Music.tracks.isEmpty()) Music.scan(ctx); Music.playAll() } else Music.favorites.firstOrNull()?.let { Music.playRadio(it) }
                    return true
                }
            }
        }
        return true
    }

    private fun dist(a: Float, b: Float, c: Float, d: Float) = kotlin.math.hypot(a - c, b - d)

    private fun setFader(i: Int, y: Float) {
        val r = FR_B[i]; val h = r[3] - r[1]
        val v = (1f - (y - h / 2 - r[4]) / (r[5] - r[4] - h)).coerceIn(0f, 1f)
        Haptic.detent(200 + i, v, 20)
        when (i) { 0 -> Music.setVolume(v); 1 -> { Music.bassLevel = v; Music.applyEq() }; else -> { Music.eqLevels[i - 2] = v; Music.applyEq() } }
        sm[i] = v
    }

    private fun knobValue(k: Int) = when (k) { 4, 8 -> Music.trebleLevel; 7 -> Music.bassLevel; 0 -> sm[19]; else -> Music.volume() }
    private fun setKnob(k: Int, v: Float) {
        Haptic.detent(300 + k, v, 24)
        when (k) { 4, 8 -> { Music.trebleLevel = v; Music.applyEq() }; 7 -> { Music.bassLevel = v; Music.applyEq() }; 5, 6 -> Music.setVolume(v); else -> {} }
    }
    private fun tapKnob(k: Int) {
        SoundFx.play(SoundFx.CLICK)
        when (k) { 0 -> Music.next(); 1 -> Music.next(); 2 -> Music.stop(); 3 -> Music.next() }
    }

    private fun key(i: Int) {
        when (i) {
            0 -> Music.resume()
            1 -> Music.stop()
            2 -> if (Music.mode == Music.RADIO) Music.next() else Music.skip(15)
            3 -> Music.prev()
            4 -> if (Music.mode == Music.RADIO) Music.prev() else Music.skip(-15)
            5 -> Music.toggle()
        }
    }

    @Suppress("unused") private fun unused() = max(1, 2)
}
