package design.ix.imudisplaypro

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Brzuch robota — korpus od frontu na pełnym ekranie telefonu w stacji. iX AI Software.
 * Płyty pancerza, kratki, kable, moduły LCD (zegar, wskaźniki), paski LED, reaktor w 4 stylach,
 * wyświetlacz komunikatów, metalowe klawisze 3D. Ustawienia: przytrzymaj logo IX 2 s.
 */
class BellyActivity : Activity() {

    private var presentation: StagePresentation? = null
    private var faceTracker: FaceTracker? = null
    private lateinit var dm: DisplayManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.BLACK; window.navigationBarColor = Color.BLACK
        // pokazuj nad ekranem blokady i rysuj aż pod aparat (bez czarnego paska u góry)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        StageBus.init(this); RobotBus.init(this)
        dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        // v0.20: brzuch + szybki panel robota (przycisk ROBOT w rogu)
        setContentView(android.widget.FrameLayout(this).apply {
            addView(BellyView(this@BellyActivity))
            addView(RobotPanel(this@BellyActivity))
        })
        RobotX.autoConnect(this)
        immersive()
        window.decorView.postDelayed({ SoundFx.play(SoundFx.STARTUP) }, 700)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive() }

    private fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
        }
    }

    override fun onStart() {
        super.onStart()
        dm.registerDisplayListener(dl, null)
        updatePresentation()
        if ((RobotBus.s.gaze == 2 || VisionCfg.on || FaceId.enrolled() || FaceId.learning > 0) && checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED)
            faceTracker = FaceTracker(this).also { it.start() }
    }

    // v0.26: czytnik NFC (karta przy brzuchu)
    override fun onResume() { super.onResume(); NfcHelp.enable(this) }
    override fun onPause() { NfcHelp.disable(this); super.onPause() }

    // v0.24: pilot Bluetooth → emocje robota
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        RobotRemote.onKey(event, Prefs(this)) || super.dispatchKeyEvent(event)

    override fun onStop() {
        dm.unregisterDisplayListener(dl)
        presentation?.dismiss(); presentation = null
        faceTracker?.stop(); faceTracker = null
        super.onStop()
    }

    private val dl = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) { window.decorView.postDelayed({ updatePresentation() }, 500) }
        override fun onDisplayRemoved(id: Int) = updatePresentation()
        override fun onDisplayChanged(id: Int) {}
    }

    /** Zapas: gdy usługa nie wyświetla oczu na DK2 (brak zgody na nakładkę), robi to brzuch. */
    private fun updatePresentation() {
        val d = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull()
        val canOverlay = Build.VERSION.SDK_INT >= 26 && android.provider.Settings.canDrawOverlays(this)
        val want = d != null && Prefs(this).mode == 0 && !StageBus.shownByService && !(canOverlay && Dk2Service.isRunning)
        if (!want) { presentation?.dismiss(); presentation = null; return }
        if (presentation == null) try { presentation = StagePresentation(this, d!!).also { it.show() } } catch (_: Exception) {}
    }
}

class BellyView(private val act: Activity) : View(act) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = Color.WHITE }
    private val lcdFont = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    private val logo: Bitmap? = BitmapFactory.decodeResource(resources, R.drawable.ix_logo_metal)
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val clock = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val secs = SimpleDateFormat("ss", Locale.getDefault())
    private val date = SimpleDateFormat("EEE d.MM", Locale("pl", "PL"))
    private val t0 = System.nanoTime()
    private var running = false
    private val path = Path()

    // układ
    private var bg: Bitmap? = null
    private val lcdL = RectF(); private val lcdR = RectF(); private val ticker = RectF(); private val deck = RectF()
    private val core = RectF(); private val logoRect = RectF()
    private val ledL = RectF(); private val ledR = RectF()
    private val mouthR = RectF(); private val wWeather = RectF(); private val wMoon = RectF(); private val wPlanets = RectF()

    // klawisze
    private class Key(val label: String, val emo: Int, val st: Int, val action: Int) { val r = RectF(); var pressed = false }
    private val keys = listOf(
        Key("SPOKÓJ", 0, -1, 0), Key("RADOŚĆ", 1, -1, 0), Key("SMUTEK", 2, -1, 0), Key("ZŁOŚĆ", 3, -1, 0), Key("WOW", 4, -1, 0),
        Key("X MÓW", -1, -1, 4),
        Key("SEN", -1, -1, 6), Key("MUZYKA", -1, -1, 7), Key("ODJAZDY", -1, -1, 2),
        Key("POGODA", -1, -1, 3), Key("WZROK", -1, -1, 9), Key("X WŁ/WYŁ", -1, -1, 5))
    private var pressedKey: Key? = null
    private var scanOn = false        // v0.36: skaner „co widzi robot” na brzuchu
    private var lockDownAt = 0L

    // dotyk korpusu
    private var downT = 0L; private var downX = 0f; private var downY = 0f; private var moved = 0f
    private val taps = ArrayDeque<Long>()
    private var lastStroke = 0L
    private var holding = false; private var holdStart = 0L
    private var sliding = false
    private var ringing = false; private var ringMoved = 0f

    // plazma
    private val bolts = ArrayList<FloatArray>()
    private var boltT = 0L

    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; postInvalidateOnAnimation() }
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        layoutParts(w.toFloat(), h.toFloat())
        rebuildStatic()
    }

    private fun rebuildStatic() {
        val w = width; val h = height
        builtTheme = themeIdx(); th = THEMES[builtTheme]
        skinStyle = skinIdx()
        bg?.recycle(); bg = null
        if (w <= 0 || h <= 0) return
        layoutParts(w.toFloat(), h.toFloat())
        sk = null
        if (skinStyle == Skins.BOOM) {
            Skins.init(context)
            val src = Skins.bmp(R.drawable.skin_c_belly)
            if (src != null) {
                sS = w / Boom.BW; sOy = (h - Boom.BH * sS) / 2f
                bg = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                    val cv = Canvas(it); cv.drawColor(Color.BLACK)
                    cv.drawBitmap(src, null, RectF(0f, sOy, w.toFloat(), sOy + Boom.BH * sS), bmp)
                }
                fun m(r: RectF, d: RectF) { d.set(r.left * sS, r.top * sS + sOy, r.right * sS, r.bottom * sS + sOy) }
                m(Boom.CLOCK, lcdL); m(Boom.STATUS, lcdR); m(Boom.TICKER, ticker)
                val cx = Boom.CORE_C[0]; val cy = Boom.CORE_C[1]
                m(RectF(cx - 360f, cy - 360f, cx + 360f, cy + 360f), core)
                m(RectF(cx - 98f, cy - 98f, cx + 98f, cy + 98f), logoRect)
                for ((i, k) in keys.withIndex()) m(Boom.keyRect(i), k.r)
                m(RectF(30f, 1990f, 1170f, 2510f), deck)
                for (r in listOf(wWeather, wMoon, wPlanets, mouthR)) r.set(-10f, -10f, -9f, -9f)
                return
            }
        }
        if (skinStyle >= 0 && skinStyle != Skins.BOOM) {
            Skins.init(context)
            val L = Skins.belly(skinStyle)
            val src = Skins.bmp(L.res)
            if (src != null) {
                sk = L
                sS = w / Skins.BW; sOy = (h - Skins.BH * sS) / 2f
                bg = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                    val cv = Canvas(it); cv.drawColor(Color.BLACK)
                    cv.drawBitmap(src, null, RectF(0f, sOy, w.toFloat(), sOy + Skins.BH * sS), bmp)
                }
                fun m(r: RectF, d: RectF) { d.set(r.left * sS, r.top * sS + sOy, r.right * sS, r.bottom * sS + sOy) }
                m(L.clock, lcdL); m(L.status, lcdR); m(L.ticker, ticker); m(L.weather, wWeather); m(L.moon, wMoon); m(L.planets, wPlanets)
                m(RectF(L.top.left + 30, L.top.top + 22, L.top.right - 30, L.top.bottom - 22), mouthR)
                m(L.core, core)
                for ((i, k) in keys.withIndex()) if (i < L.keys.size) m(L.keys[i], k.r)
                m(RectF(L.ledX[0], 729f, L.ledX[1], 729f + 15 * 52.4f + 42f), ledL)
                m(RectF(L.ledX[2], 729f, L.ledX[3], 729f + 15 * 52.4f + 42f), ledR)
                if (skinStyle == Skins.HUD) m(RectF(600f, 1385f, 744f, 1460f), logoRect) else m(RectF(560f, 1030f, 782f, 1254f), logoRect)
                return
            }
        }
        bg = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { drawStatic(Canvas(it), w.toFloat(), h.toFloat()) }
    }

    // ------------------------------------------------------------------ skórki obrazowe (HUD / Humanoid)
    private var skinStyle = -1
    private var sk: Skins.BellyLayout? = null
    private var sS = 1f; private var sOy = 0f
    private fun skinIdx(): Int {
        val s = RobotBus.s
        return when (s.bellyStyle) {
            0 -> if (s.bellyMatch && Skins.isSkin(s.style)) s.style else -1
            6 -> Skins.HUD; 7 -> Skins.HUMANOID; 8 -> Skins.BOOM; else -> -1
        }
    }

    private fun skinLed(c: Canvas, left: Boolean, v: Float, col: Int, fromTop: Boolean) {
        val L = sk ?: return
        val x0 = (if (left) L.ledX[0] else L.ledX[2]) * sS; val x1 = (if (left) L.ledX[1] else L.ledX[3]) * sS
        for (i in 0 until 16) {
            val f = (i + 0.5f) / 16
            val on = if (fromTop) f <= v else (1f - f) <= v
            val y0 = (729f + i * 52.4f) * sS + sOy; val y1 = y0 + 42f * sS
            val rr = 8f * sS
            if (on) {
                fill.color = withA(col, 70); c.drawRoundRect(RectF(x0 - 5 * sS, y0 - 5 * sS, x1 + 5 * sS, y1 + 5 * sS), rr * 1.6f, rr * 1.6f, fill)
                fill.shader = LinearGradient(0f, y0, 0f, y1, Color.argb(255, (Color.red(col) + 255) / 2, (Color.green(col) + 255) / 2, (Color.blue(col) + 255) / 2), col, Shader.TileMode.CLAMP)
                c.drawRoundRect(RectF(x0, y0, x1, y1), rr, rr, fill); fill.shader = null
            } else {
                fill.color = L.unlit; c.drawRoundRect(RectF(x0, y0, x1, y1), rr, rr, fill)
                fill.color = Color.argb(40, 255, 255, 255); c.drawRoundRect(RectF(x0 + 3, y0 + 2, x1 - 3, y0 + (y1 - y0) * 0.35f), rr, rr, fill)
            }
        }
    }

    private fun skinKey(c: Canvas, k: Key, col: Int) {
        val active = (k.emo >= 0 && k.emo == RobotBus.s.emotion && RobotBus.s.state == 0) || (k.st >= 0 && RobotBus.s.state == k.st && k.st != 0) ||
            (k.action == 4 && Ai.active) || (k.action == 5 && AiConfig.enabled) || (k.action == 6 && RobotBus.s.state == RobotBus.ST_SLEEP) || (k.action == 7 && Music.playing) || (k.action == 8 && LockBus.locked) || (k.action == 9 && Vision.locked())
        val r = k.r
        val face = RectF(r.left + 8 * sS, r.top + 8 * sS, r.right - 8 * sS, r.bottom - 26 * sS)
        val rad = 24f * sS
        if (active) {
            fill.color = withA(col, 46); c.drawRoundRect(face, rad, rad, fill)
            stroke.shader = null; stroke.color = withA(col, 200); stroke.strokeWidth = 3f * sS; c.drawRoundRect(face, rad, rad, stroke)
            stroke.color = withA(col, 60); stroke.strokeWidth = 12f * sS; c.drawRoundRect(face, rad, rad, stroke)
        }
        // dioda u góry klawisza
        val pill = RectF(r.left + 52 * sS, r.top + 34 * sS, r.left + 126 * sS, r.top + 48 * sS)
        if (active) {
            fill.color = withA(col, 90); c.drawRoundRect(RectF(pill.left - 8 * sS, pill.top - 8 * sS, pill.right + 8 * sS, pill.bottom + 8 * sS), 14 * sS, 14 * sS, fill)
            fill.color = Color.argb(255, (Color.red(col) + 255) / 2, (Color.green(col) + 255) / 2, (Color.blue(col) + 255) / 2)
            c.drawRoundRect(pill, 7 * sS, 7 * sS, fill)
        }
        if (k.pressed) { fill.color = Color.argb(70, 0, 0, 0); c.drawRoundRect(face, rad, rad, fill) }
        // napis
        val dy = if (k.pressed) 4f * sS else 0f
        text.typeface = lcdFont; text.textAlign = Paint.Align.CENTER
        text.textSize = 52f * sS
        val lw = text.measureText(k.label)
        if (lw > face.width() * 0.88f) text.textSize *= face.width() * 0.88f / lw
        val ty = r.top + 118 * sS + text.textSize * 0.35f + dy
        text.color = Color.argb(150, 0, 0, 0); c.drawText(k.label, r.centerX() + 2 * sS, ty + 3 * sS, text)
        text.color = if (active) Color.WHITE else Color.argb(235, 214, 220, 228)
        c.drawText(k.label, r.centerX(), ty, text)
        text.typeface = Typeface.DEFAULT
    }

    // ------------------------------------------------------------------ Boombox: brzuch odtwarzacza
    private var pbg: Bitmap? = null
    private var pS = 1f; private var pOy = 0f
    private var wasPlayer = false

    private fun drawPlayer(c: Canvas) {
        val w = width; val h = height
        if (w <= 0 || h <= 0) return
        if (pbg == null || pbg?.width != w || pbg?.height != h) {
            Skins.init(context)
            val src = Skins.bmp(R.drawable.skin_p_belly)
            if (src == null) { drawBelly(c); return }
            pbg?.recycle()
            pS = w / Boom.PW; pOy = (h - Boom.PH * pS) / 2f
            pbg = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                val cv = Canvas(it); cv.drawColor(Color.BLACK)
                cv.drawBitmap(src, null, RectF(0f, pOy, w.toFloat(), pOy + Boom.PH * pS), bmp)
            }
        }
        if (!wasPlayer) {
            wasPlayer = true
            fun m(r: RectF, d: RectF) { d.set(r.left * pS, r.top * pS + pOy, r.right * pS, r.bottom * pS + pOy) }
            for ((i, k) in keys.withIndex()) m(Boom.pKeyRect(i), k.r)
            m(RectF(597f - 300f, 1027f - 300f, 597f + 300f, 1027f + 300f), core)
            m(RectF(597f - 110f, 1027f - 110f, 597f + 110f, 1027f + 110f), logoRect)
            for (r in listOf(lcdL, lcdR, ticker, wWeather, wMoon, wPlanets, mouthR)) r.set(-10f, -10f, -9f, -9f)
            m(RectF(30f, 1990f, 1165f, 2510f), deck)
        }
        val t = (System.nanoTime() - t0) / 1e9f
        pbg?.let { c.drawBitmap(it, 0f, 0f, null) }
        val col = RobotBus.coreColor()
        val state = RobotBus.effectiveState(); val emotion = RobotBus.effectiveEmotion()
        c.save(); c.translate(0f, pOy); c.scale(pS, pS)
        Boom.drawPlayer(c, t, state, emotion, col, RobotBus.mouthLevel(t))
        c.restore()
        val keep = sS; sS = pS
        for (k in keys) boomKey(c, k, col)
        sS = keep
        if (holding) {
            val pp = ((System.currentTimeMillis() - holdStart) / 2000f).coerceIn(0f, 1f)
            stroke.shader = null; stroke.color = Color.WHITE; stroke.strokeWidth = w * 0.012f
            val R = logoRect.width() / 2 * 1.3f
            c.drawArc(RectF(logoRect.centerX() - R, logoRect.centerY() - R, logoRect.centerX() + R, logoRect.centerY() + R), -90f, 360f * pp, false, stroke)
            if (pp >= 1f) { holding = false; act.startActivity(Intent(act, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) }
        }
        if (RobotBus.speechVisible()) {
            text.typeface = lcdFont; text.textAlign = Paint.Align.CENTER; text.textSize = w * 0.032f; text.color = Color.WHITE
            fill.color = Color.argb(170, 0, 0, 0)
            val y = deck.top - w * 0.03f
            val tw = text.measureText(RobotBus.speech.take(60))
            c.drawRoundRect(RectF(w / 2f - tw / 2 - 20, y - text.textSize, w / 2f + tw / 2 + 20, y + text.textSize * 0.4f), 18f, 18f, fill)
            c.drawText(RobotBus.speech.take(60), w / 2f, y, text)
            text.typeface = Typeface.DEFAULT
        }
        if (MiniBus.bellyRunning()) miniRun.drawRun(c, w.toFloat(), deck.top - w * 0.01f, w * 0.3f, t, col)
        if (Notif.onBelly) Notif.draw(c, w.toFloat(), h.toFloat(), Notif.posBelly, w * 0.075f, col)
    }

    private fun boomKey(c: Canvas, k: Key, col: Int) {
        val active = (k.emo >= 0 && k.emo == RobotBus.s.emotion && RobotBus.s.state == 0) || (k.st >= 0 && RobotBus.s.state == k.st && k.st != 0) ||
            (k.action == 4 && Ai.active) || (k.action == 5 && AiConfig.enabled) || (k.action == 6 && RobotBus.s.state == RobotBus.ST_SLEEP) || (k.action == 7 && Music.playing) || (k.action == 8 && LockBus.locked) || (k.action == 9 && Vision.locked())
        val r = k.r
        val face = RectF(r.left + 4 * sS, r.top + 4 * sS, r.right - 4 * sS, r.bottom - 10 * sS)
        val rad = 20f * sS
        if (active) {
            fill.color = withA(col, 40); c.drawRoundRect(face, rad, rad, fill)
            stroke.shader = null; stroke.color = withA(col, 210); stroke.strokeWidth = 3f * sS; c.drawRoundRect(face, rad, rad, stroke)
            stroke.color = withA(col, 60); stroke.strokeWidth = 12f * sS; c.drawRoundRect(face, rad, rad, stroke)
            val pill = RectF(r.centerX() - 27 * sS, r.top + 16 * sS, r.centerX() + 27 * sS, r.top + 30 * sS)
            fill.color = withA(col, 90); c.drawRoundRect(RectF(pill.left - 7 * sS, pill.top - 7 * sS, pill.right + 7 * sS, pill.bottom + 7 * sS), 12 * sS, 12 * sS, fill)
            fill.color = lighten(col, 0.5f); c.drawRoundRect(pill, 7 * sS, 7 * sS, fill)
        }
        if (k.pressed) { fill.color = Color.argb(80, 0, 0, 0); c.drawRoundRect(face, rad, rad, fill) }
        val dy = if (k.pressed) 4f * sS else 0f
        text.typeface = lcdFont; text.textAlign = Paint.Align.CENTER
        text.textSize = 40f * sS
        val lw = text.measureText(k.label)
        if (lw > face.width() * 0.86f) text.textSize *= face.width() * 0.86f / lw
        val ty = r.top + 104 * sS + text.textSize * 0.35f + dy
        text.color = Color.argb(160, 0, 0, 0); c.drawText(k.label, r.centerX() + 2 * sS, ty + 3 * sS, text)
        text.color = if (active) Color.WHITE else Color.argb(240, 226, 230, 236)
        c.drawText(k.label, r.centerX(), ty, text)
        text.typeface = Typeface.DEFAULT
    }

    private var turb = 0f
    private val miniRun = MiniScene()
    private var lastSkinT = 0f

    // ------------------------------------------------------------------ motywy brzucha (dopasowane do stylu twarzy 3D)

    private class Theme(
        val bg: IntArray, val plateHi: Int, val plateMid: Int, val plateLo: Int, val edge: Int, val frame: IntArray,
        val keyTop: IntArray, val keyBase: IntArray, val keyText: Int, val label: Int, val brand: String, val core: Int)

    private companion object {
        private fun rgb(r: Int, g: Int, b: Int) = Color.rgb(r, g, b)
        private val THEMES = arrayOf(
            // 0: domyślny (Cyber iX / Robot LED)
            Theme(intArrayOf(rgb(30, 34, 42), rgb(12, 14, 18), rgb(22, 25, 31)), rgb(78, 84, 94), rgb(36, 40, 47), rgb(58, 62, 70), rgb(235, 240, 248),
                intArrayOf(rgb(120, 126, 136), rgb(48, 52, 60), rgb(30, 33, 38)), intArrayOf(rgb(96, 102, 112), rgb(52, 56, 64), rgb(40, 43, 50)),
                intArrayOf(rgb(34, 37, 43), rgb(10, 11, 14)), Color.argb(220, 225, 230, 238), Color.argb(120, 200, 210, 225), "iX AI SOFTWARE · IX-01", -1),
            // 1: Obiektyw — grafit i aluminium
            Theme(intArrayOf(rgb(28, 29, 32), rgb(10, 10, 12), rgb(20, 21, 24)), rgb(168, 172, 178), rgb(96, 100, 106), rgb(138, 142, 148), rgb(250, 252, 255),
                intArrayOf(rgb(200, 204, 210), rgb(110, 114, 120), rgb(70, 72, 78)), intArrayOf(rgb(190, 194, 200), rgb(140, 144, 150), rgb(110, 114, 120)),
                intArrayOf(rgb(70, 72, 78), rgb(30, 31, 34)), Color.argb(230, 20, 22, 26), Color.argb(150, 220, 224, 230), "iX OPTICS · X-01 · f/1.4", 1),
            // 2: Pixar — biały plastik, pastele
            Theme(intArrayOf(rgb(222, 226, 234), rgb(186, 192, 204), rgb(206, 212, 222)), rgb(250, 251, 253), rgb(214, 218, 226), rgb(236, 238, 242), rgb(255, 255, 255),
                intArrayOf(rgb(245, 246, 248), rgb(200, 205, 214), rgb(170, 176, 188)), intArrayOf(rgb(255, 255, 255), rgb(232, 235, 240), rgb(212, 216, 224)),
                intArrayOf(rgb(170, 176, 188), rgb(120, 126, 138)), Color.argb(230, 40, 48, 64), Color.argb(170, 70, 80, 100), "iX AI SOFTWARE · X", 0),
            // 3: Hologram — ciemne szkło i neon
            Theme(intArrayOf(rgb(6, 10, 20), rgb(0, 2, 6), rgb(4, 8, 16)), rgb(34, 52, 80), rgb(10, 16, 30), rgb(22, 34, 56), rgb(120, 220, 255),
                intArrayOf(rgb(60, 120, 170), rgb(16, 28, 48), rgb(8, 14, 26)), intArrayOf(rgb(40, 64, 96), rgb(18, 28, 46), rgb(12, 20, 34)),
                intArrayOf(rgb(10, 18, 30), rgb(2, 4, 8)), Color.argb(230, 170, 230, 255), Color.argb(150, 120, 210, 255), "iX HOLO-SYSTEM · X", 2),
            // 4: Ludzkie — ciepły mat
            Theme(intArrayOf(rgb(58, 46, 40), rgb(28, 22, 20), rgb(44, 35, 30)), rgb(150, 120, 102), rgb(92, 72, 62), rgb(122, 98, 84), rgb(255, 236, 220),
                intArrayOf(rgb(170, 140, 120), rgb(96, 76, 64), rgb(62, 48, 40)), intArrayOf(rgb(200, 172, 150), rgb(150, 124, 106), rgb(120, 98, 84)),
                intArrayOf(rgb(80, 62, 52), rgb(36, 28, 24)), Color.argb(230, 40, 28, 22), Color.argb(150, 240, 220, 200), "iX AI SOFTWARE · X", 3)
        )
    }

    private var builtTheme = 0
    private var th = THEMES[0]
    private fun themeIdx(): Int {
        val s = RobotBus.s
        return when (s.bellyStyle) {
            0 -> if (s.bellyMatch && s.style in Face3D.FIRST..Face3D.FIRST + 3) (s.style - Face3D.FIRST + 1).coerceIn(1, 4) else 0
            in 2..5 -> s.bellyStyle - 1
            else -> 0
        }
    }
    private fun coreStyleEff(): Int = if (th.core >= 0) th.core else RobotBus.s.coreStyle
    private fun sc(c: Int, k: Float) = Color.rgb((Color.red(c) * k).toInt().coerceIn(0, 255), (Color.green(c) * k).toInt().coerceIn(0, 255), (Color.blue(c) * k).toInt().coerceIn(0, 255))

    private fun layoutParts(w: Float, h: Float) {
        val u = w
        val m = u * 0.06f
        mouthR.set(w * 0.2f, h * 0.012f, w * 0.8f, h * 0.012f + u * 0.11f)
        lcdL.set(m, mouthR.bottom + u * 0.05f, w * 0.5f - u * 0.02f, mouthR.bottom + u * 0.05f + u * 0.2f)
        lcdR.set(w * 0.5f + u * 0.02f, lcdL.top, w - m, lcdL.bottom)
        val R = min(w * 0.31f, h * 0.15f)
        val cy = lcdL.bottom + u * 0.07f + R
        core.set(w / 2 - R, cy - R, w / 2 + R, cy + R)
        ledL.set(m * 0.9f, core.top, m * 0.9f + u * 0.035f, core.bottom)
        ledR.set(w - m * 0.9f - u * 0.035f, core.top, w - m * 0.9f, core.bottom)
        ticker.set(m, core.bottom + u * 0.08f, w - m, core.bottom + u * 0.08f + u * 0.11f)
        val ww = (w - m * 2 - u * 0.04f) / 3f; val wy = ticker.bottom + u * 0.035f; val wh = u * 0.27f
        wWeather.set(m, wy, m + ww, wy + wh)
        wMoon.set(wWeather.right + u * 0.02f, wy, wWeather.right + u * 0.02f + ww, wy + wh)
        wPlanets.set(wMoon.right + u * 0.02f, wy, w - m, wy + wh)
        deck.set(m * 0.6f, wPlanets.bottom + u * 0.035f, w - m * 0.6f, h - h * 0.02f)
        // klawisze: 2 rzędy po 6
        val pad = u * 0.022f
        val kw = (deck.width() - pad * 7) / 6f
        val kh = ((deck.height() - pad * 3) / 2f).coerceAtMost(u * 0.2f)
        val top = deck.top + (deck.height() - (kh * 2 + pad)) / 2f
        for ((i, k) in keys.withIndex()) {
            val row = i / 6; val col = i % 6
            val x = deck.left + pad + col * (kw + pad); val y = top + row * (kh + pad)
            k.r.set(x, y, x + kw, y + kh)
        }
    }

    // ------------------------------------------------------------------ statyczny korpus (raz)

    private fun drawStatic(c: Canvas, w: Float, h: Float) {
        val u = w
        fill.shader = LinearGradient(0f, 0f, w, h, th.bg, null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, fill); fill.shader = null
        // ramiona / górne płyty
        plate(c, Path().apply { moveTo(0f, 0f); lineTo(w * 0.32f, 0f); lineTo(w * 0.22f, h * 0.035f); lineTo(0f, h * 0.06f); close() }, 0.9f)
        plate(c, Path().apply { moveTo(w, 0f); lineTo(w * 0.68f, 0f); lineTo(w * 0.78f, h * 0.035f); lineTo(w, h * 0.06f); close() }, 0.9f)
        // szyja z kablami
        val nk = RectF(w * 0.36f, 0f, w * 0.64f, h * 0.03f)
        fill.shader = LinearGradient(nk.left, 0f, nk.right, 0f, intArrayOf(Color.rgb(50, 54, 62), Color.rgb(110, 116, 126), Color.rgb(50, 54, 62)), null, Shader.TileMode.CLAMP)
        c.drawRoundRect(nk, u * 0.02f, u * 0.02f, fill); fill.shader = null
        // płyty piersiowe po bokach reaktora
        val pl = Path().apply {
            moveTo(0f, h * 0.075f); lineTo(core.left - u * 0.06f, lcdL.bottom + u * 0.04f); lineTo(core.left - u * 0.02f, core.centerY())
            lineTo(core.left - u * 0.06f, ticker.top - u * 0.03f); lineTo(0f, ticker.top + u * 0.02f); close()
        }
        val pr = Path().apply {
            moveTo(w, h * 0.075f); lineTo(core.right + u * 0.06f, lcdL.bottom + u * 0.04f); lineTo(core.right + u * 0.02f, core.centerY())
            lineTo(core.right + u * 0.06f, ticker.top - u * 0.03f); lineTo(w, ticker.top + u * 0.02f); close()
        }
        plate(c, pl, 1f); plate(c, pr, 1f)
        // kratki wentylacyjne na płytach
        for (side in 0..1) {
            for (k in 0 until 6) {
                val y = core.top + core.height() * 0.15f + k * u * 0.035f
                val x0 = if (side == 0) u * 0.1f else w - u * 0.1f - u * 0.13f
                val r = RectF(x0, y, x0 + u * 0.13f, y + u * 0.014f)
                fill.color = Color.rgb(5, 6, 8); c.drawRoundRect(r, u * 0.007f, u * 0.007f, fill)
                stroke.color = Color.argb(60, 200, 210, 225); stroke.strokeWidth = 1.2f
                c.drawLine(r.left + 2, r.bottom + 1.5f, r.right - 2, r.bottom + 1.5f, stroke)
            }
        }
        // kable z szyi do reaktora
        for ((i, x) in listOf(w * 0.42f, w * 0.58f).withIndex()) {
            stroke.shader = null; stroke.color = Color.rgb(25, 27, 32); stroke.strokeWidth = u * 0.028f
            path.reset(); path.moveTo(x, nk.bottom)
            path.cubicTo(x + (if (i == 0) -u * 0.18f else u * 0.18f), lcdL.bottom * 0.7f, x, core.top - u * 0.05f, w / 2 + (if (i == 0) -u * 0.1f else u * 0.1f), core.top + u * 0.02f)
            c.drawPath(path, stroke)
            stroke.color = Color.argb(70, 160, 170, 185); stroke.strokeWidth = u * 0.006f
            c.drawPath(path, stroke)
        }
        // obudowa reaktora (wnęka)
        val R = core.width() / 2
        fill.shader = RadialGradient(core.centerX(), core.centerY(), R * 1.18f, intArrayOf(Color.rgb(4, 5, 7), Color.rgb(28, 31, 37), Color.rgb(70, 75, 84)), floatArrayOf(0.8f, 0.93f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(core.centerX(), core.centerY(), R * 1.18f, fill); fill.shader = null
        for (k in 0 until 8) {
            val a = k * PI.toFloat() / 4 + PI.toFloat() / 8
            bolt(c, core.centerX() + cos(a) * R * 1.1f, core.centerY() + sin(a) * R * 1.1f, u * 0.013f)
        }
        // moduły LCD, wyświetlacz komunikatów, widżety, usta, pulpit klawiszy
        for (r in listOf(lcdL, lcdR, ticker, wWeather, wMoon, wPlanets)) recess(c, r, u * 0.025f)
        recess(c, RectF(mouthR.left - u * 0.02f, mouthR.top - u * 0.01f, mouthR.right + u * 0.02f, mouthR.bottom + u * 0.01f), u * 0.04f)
        text.typeface = lcdFont; text.textSize = u * 0.022f; text.color = th.label
        c.drawText("POGODA", wWeather.centerX(), wWeather.bottom + u * 0.026f, text)
        c.drawText("KSIĘŻYC", wMoon.centerX(), wMoon.bottom + u * 0.026f, text)
        c.drawText("PLANETY", wPlanets.centerX(), wPlanets.bottom + u * 0.026f, text)
        recess(c, deck, u * 0.04f)
        // paski LED (obudowy)
        for (r in listOf(ledL, ledR)) recess(c, RectF(r.left - 4, r.top - 4, r.right + 4, r.bottom + 4), u * 0.012f)
        // podpis na płycie
        text.typeface = lcdFont; text.textSize = u * 0.026f; text.color = th.label
        c.drawText(th.brand, w / 2, ticker.top - u * 0.025f, text)
        // śruby narożne
        for ((x, y) in listOf(u * 0.04f to h * 0.09f, w - u * 0.04f to h * 0.09f, u * 0.04f to h * 0.97f, w - u * 0.04f to h * 0.97f)) bolt(c, x, y, u * 0.016f)
    }

    /** Płyta pancerza z miękkim cieniem, gradientem metalu, fazą i odbiciem światła na krawędzi. */
    private fun plate(c: Canvas, p: Path, k: Float) {
        val b = RectF(); p.computeBounds(b, true)
        // miękki cień pod płytą (rysowane na bitmapie programowo, więc rozmycie działa)
        fill.maskFilter = BlurMaskFilter(width * 0.025f, BlurMaskFilter.Blur.NORMAL)
        fill.color = Color.argb(200, 0, 0, 0)
        c.save(); c.translate(width * 0.01f, width * 0.018f); c.drawPath(p, fill); c.restore()
        fill.maskFilter = null
        fill.shader = LinearGradient(b.left, b.top, b.right, b.bottom,
            intArrayOf(sc(th.plateHi, k), th.plateMid, sc(th.plateLo, k)), null, Shader.TileMode.CLAMP)
        c.drawPath(p, fill); fill.shader = null
        // faza: jasna górna krawędź, ciemna dolna
        stroke.shader = LinearGradient(b.left, b.top, b.left, b.bottom, (th.edge and 0xFFFFFF) or (200 shl 24), (th.edge and 0xFFFFFF) or (40 shl 24), Shader.TileMode.CLAMP)
        stroke.strokeWidth = 3f; c.drawPath(p, stroke); stroke.shader = null
        // połysk (miękkie światło z góry)
        c.save(); c.clipPath(p)
        fill.shader = RadialGradient(b.centerX(), b.top, b.width() * 0.9f, Color.argb(55, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(b, fill); fill.shader = null
        c.restore()
    }

    private fun bolt(c: Canvas, x: Float, y: Float, r: Float) {
        fill.shader = RadialGradient(x - r * 0.3f, y - r * 0.3f, r * 1.3f, Color.rgb(170, 176, 186), Color.rgb(40, 43, 50), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, fill); fill.shader = null
        stroke.color = Color.argb(160, 20, 22, 26); stroke.strokeWidth = r * 0.25f
        c.drawLine(x - r * 0.55f, y, x + r * 0.55f, y, stroke)
    }

    /** Wnęka w pancerzu (ekran / pulpit) z wewnętrznym cieniem i metalową ramką. */
    private fun recess(c: Canvas, r: RectF, rad: Float) {
        // ramka (wypukła) z miękkim cieniem
        val fr = RectF(r.left - rad * 0.35f, r.top - rad * 0.35f, r.right + rad * 0.35f, r.bottom + rad * 0.35f)
        fill.maskFilter = BlurMaskFilter(rad * 0.6f, BlurMaskFilter.Blur.NORMAL); fill.color = Color.argb(180, 0, 0, 0)
        c.drawRoundRect(RectF(fr.left, fr.top + rad * 0.3f, fr.right, fr.bottom + rad * 0.3f), rad * 1.3f, rad * 1.3f, fill); fill.maskFilter = null
        fill.shader = LinearGradient(0f, fr.top, 0f, fr.bottom, th.frame, null, Shader.TileMode.CLAMP)
        c.drawRoundRect(fr, rad * 1.3f, rad * 1.3f, fill); fill.shader = null
        fill.color = Color.rgb(4, 6, 9); c.drawRoundRect(r, rad, rad, fill)
        fill.shader = LinearGradient(0f, r.top, 0f, r.top + r.height() * 0.25f, Color.argb(140, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRoundRect(r, rad, rad, fill); fill.shader = null
        stroke.color = Color.argb(110, 150, 160, 175); stroke.strokeWidth = 2f
        c.drawRoundRect(RectF(r.left - 2, r.top - 2, r.right + 2, r.bottom + 2), rad + 2, rad + 2, stroke)
    }

    // ------------------------------------------------------------------ klatka

    private var batCache = -1 to false
    private var batT = 0L

    override fun onDraw(c: Canvas) {
        val w0 = width.toFloat(); val h0 = height.toFloat()
        val t0s = (System.nanoTime() - t0) / 1e9f
        LockBus.checkAuto()
        when {
            SleepBus.showClock() -> ClockArt.draw(c, w0, h0, t0s, RobotBus.color())
            Tape.bellyOn() && skinIdx() == Skins.BOOM -> drawPlayer(c)
            Tape.bellyOn() -> Tape.drawBelly(c, w0, h0, t0s)
            else -> { if (wasPlayer) { wasPlayer = false; rebuildStatic() }; drawBelly(c) }
        }
        if (MusicList.visible) MusicList.draw(c, w0, h0, t0s, RobotBus.color())
        if (scanOn) ScanArt.draw(c, w0, h0, t0s, RobotBus.color())
        if (LockBus.showOverlay()) LockBus.draw(c, w0, h0, t0s, RobotBus.color())
        if (Photo.active()) Photo.draw(c, w0, h0)
        if (running) postInvalidateOnAnimation()
    }

    private fun drawBelly(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val u = w
        val t = (System.nanoTime() - t0) / 1e9f
        if (themeIdx() != builtTheme || skinIdx() != skinStyle) rebuildStatic()
        bg?.let { c.drawBitmap(it, 0f, 0f, null) }
        val col = RobotBus.coreColor()
        val state = RobotBus.effectiveState()
        val emotion = RobotBus.effectiveEmotion()
        val rate = when {
            state == RobotBus.ST_SLEEP -> 0.25f; state == RobotBus.ST_PAIN || emotion == 3 -> 3f
            state == RobotBus.ST_LAUGH -> 2.6f; emotion == 1 -> 1.4f; emotion == 2 -> 0.5f; emotion == 4 -> 2f; else -> 0.8f
        }
        val pulse = 0.5f + 0.5f * sin(t * rate * 2f * PI.toFloat())

        // LCD lewy: zegar
        val now = Date()
        lcdText(c, clock.format(now), lcdL.centerX(), lcdL.top + lcdL.height() * 0.62f, lcdL.height() * 0.5f, col)
        text.textSize = lcdL.height() * 0.17f; text.color = withA(col, 170)
        c.drawText(date.format(now).uppercase() + "  :" + secs.format(now), lcdL.centerX(), lcdL.bottom - lcdL.height() * 0.1f, text)

        // LCD prawy: bateria, temperatura, DK2, ruch
        if (System.currentTimeMillis() - batT > 5000) { batT = System.currentTimeMillis(); batCache = battery() }
        val lx = lcdR.left + lcdR.width() * 0.08f; val lw = lcdR.width() * 0.84f
        text.textAlign = Paint.Align.LEFT; text.typeface = lcdFont
        text.textSize = lcdR.height() * 0.15f; text.color = withA(col, 190)
        val rowH = lcdR.height() / 4f
        c.drawText("ENERGIA ${if (batCache.first >= 0) "${batCache.first}%" else "?"}${if (batCache.second) " ⚡" else ""}", lx, lcdR.top + rowH * 0.85f, text)
        bar(c, lx, lcdR.top + rowH * 1.05f, lw, rowH * 0.28f, (batCache.first.coerceAtLeast(0)) / 100f, if (batCache.first in 0..15) Color.rgb(255, 69, 58) else col, 12)
        c.drawText("TEMP ${if (Imu.samples > 0) "%.0f°C".format(Imu.temp) else "--"}", lx, lcdR.top + rowH * 2.15f, text)
        c.drawText("RUCH", lx + lw * 0.52f, lcdR.top + rowH * 2.15f, text)
        bar(c, lx + lw * 0.52f, lcdR.top + rowH * 2.35f, lw * 0.48f, rowH * 0.22f, (Imu.shakeLevel / 3f).coerceIn(0f, 1f), col, 8)
        val awake = HmdBus.state.awake
        fill.color = if (awake) Color.rgb(52, 199, 89) else Color.rgb(255, 149, 0)
        c.drawCircle(lx + rowH * 0.12f, lcdR.top + rowH * 3.35f, rowH * 0.13f, fill)
        c.drawText(if (awake) "OCZY DK2 · POŁĄCZONE" else "OCZY DK2 · BRAK", lx + rowH * 0.35f, lcdR.top + rowH * 3.5f, text)
        text.textAlign = Paint.Align.CENTER; text.typeface = Typeface.DEFAULT

        // paski LED po bokach: energia (lewy) i ruch (prawy)
        val skin = sk
        val boom = skinStyle == Skins.BOOM && bg != null
        if (boom) {
            c.save(); c.translate(0f, sOy); c.scale(sS, sS)
            Boom.drawBelly(c, t, state, emotion, col, RobotBus.mouthLevel(t), pulse)
            c.restore()
        } else if (skin != null) {
            skinLed(c, true, 0.25f + 0.75f * pulse, col, false)
            skinLed(c, false, (Imu.shakeLevel / 2.5f + abs(sin(t * 0.7f)) * 0.15f).coerceIn(0.05f, 1f), col, true)
            val dt = (t - lastSkinT).coerceIn(0f, 0.1f); lastSkinT = t
            turb += dt * 120f * rate
            val cyc = t % 4.2f
            val blink = if (state == RobotBus.ST_SLEEP) 0.08f else if (cyc < 0.16f) 1f - sin(cyc / 0.16f * PI.toFloat()) * 0.92f else 1f
            Skins.bmp(skin.res)?.let { b ->
                c.save(); c.translate(0f, sOy); c.scale(sS, sS)
                Skins.drawCore(c, b, skinStyle, t, turb, pulse, blink, col)
                Skins.drawBellyFx(c, skinStyle, skin, t, state, emotion, col, RobotBus.mouthLevel(t))
                c.restore()
            }
        } else {
        ledBar(c, ledL, 0.25f + 0.75f * pulse, col, t, false)
        ledBar(c, ledR, (Imu.shakeLevel / 2.5f + abs(sin(t * 0.7f)) * 0.15f).coerceIn(0.05f, 1f), col, t, true)
        }

        // reaktor
        if (skin == null && !boom) when (coreStyleEff()) {
            1 -> coreIndustrial(c, t, pulse, col)
            2 -> corePlasma(c, t, pulse, col)
            3 -> coreTurbine(c, t, pulse, col, rate)
            else -> coreCyber(c, t, pulse, col, rate)
        }
        if (holding) {
            val p = ((System.currentTimeMillis() - holdStart) / 2000f).coerceIn(0f, 1f)
            stroke.shader = null; stroke.color = Color.WHITE; stroke.strokeWidth = u * 0.012f
            val R = core.width() / 2 * 1.14f
            c.drawArc(RectF(core.centerX() - R, core.centerY() - R, core.centerX() + R, core.centerY() + R), -90f, 360f * p, false, stroke)
            if (p >= 1f) { holding = false; act.startActivity(Intent(act, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) }
        }

        // wyświetlacz komunikatów (maszyna do pisania)
        val msg = if (RobotBus.speechVisible()) RobotBus.speech else
            "STAN: ${(if (state != RobotBus.ST_NONE) RobotBus.STATES[state] else "CZUWA").uppercase()}  ·  EMOCJA: ${RobotBus.EMOTIONS[emotion].uppercase()}"
        val shown = if (RobotBus.speechVisible()) {
            val n = (((System.currentTimeMillis() - RobotBus.speechStart) / 35L).toInt() + 1).coerceAtMost(msg.length)
            msg.take(n)
        } else msg
        text.typeface = lcdFont
        var ts = ticker.height() * 0.42f
        text.textSize = ts
        val mw = text.measureText(shown).coerceAtLeast(1f)
        if (mw > ticker.width() * 0.92f) { ts *= ticker.width() * 0.92f / mw; text.textSize = ts }
        lcdText(c, shown, ticker.centerX(), ticker.centerY() + ts * 0.35f, ts, if (RobotBus.speechVisible()) Color.WHITE else col)
        if (RobotBus.speechVisible() && (t * 2).toInt() % 2 == 0) {
            fill.color = col
            val cw = text.measureText(shown)
            c.drawRect(ticker.centerX() + cw / 2 + 6, ticker.centerY() - ts * 0.4f, ticker.centerX() + cw / 2 + 6 + ts * 0.45f, ticker.centerY() + ts * 0.4f, fill)
        }
        text.typeface = Typeface.DEFAULT

        // usta LED na górze brzucha
        if (RobotBus.s.mouthBelly && !boom) Mouth.draw(c, RectF(mouthR.left + u * 0.02f, mouthR.top + u * 0.012f, mouthR.right - u * 0.02f, mouthR.bottom - u * 0.012f), RobotBus.s.mouthStyle, t, col)

        // widżety: pogoda, Księżyc, planety
        Sky.refresh(context)
        if (!boom) {
        Sky.drawWeather(c, RectF(wWeather.left, wWeather.top, wWeather.right, wWeather.bottom - wWeather.height() * 0.3f), t)
        text.typeface = lcdFont; text.textAlign = Paint.Align.CENTER
        text.textSize = wWeather.height() * 0.17f; text.color = Color.WHITE
        c.drawText((if (Sky.temp.isNaN()) "--" else "%.0f".format(Sky.temp)) + "°C " + Sky.place.take(10), wWeather.centerX(), wWeather.bottom - wWeather.height() * 0.1f, text)
        val ph = Sky.moonPhase()
        Sky.moon(c, wMoon.centerX(), wMoon.top + wMoon.height() * 0.4f, wMoon.height() * 0.26f, ph)
        text.textSize = wMoon.height() * 0.13f; text.color = withA(col, 220)
        c.drawText(Sky.moonName(ph).uppercase().take(16), wMoon.centerX(), wMoon.bottom - wMoon.height() * 0.17f, text)
        text.textSize = wMoon.height() * 0.11f; text.color = Color.argb(170, 220, 228, 240)
        c.drawText("%.0f%% oświetl.".format(Sky.moonIllum(ph) * 100), wMoon.centerX(), wMoon.bottom - wMoon.height() * 0.05f, text)
        Sky.drawPlanets(c, RectF(wPlanets.left + 4, wPlanets.top + 4, wPlanets.right - 4, wPlanets.bottom - 4), t, false)
        }
        text.typeface = Typeface.DEFAULT

        // klawisze
        for (k in keys) if (boom) boomKey(c, k, col) else if (skin != null) skinKey(c, k, col) else key(c, k, col, emotion, state)

        // AI: podpis pod reaktorem
        if (Ai.active || Ai.status.startsWith("aktywacja")) {
            text.typeface = lcdFont; text.textAlign = Paint.Align.CENTER; text.textSize = u * 0.03f; text.color = Color.WHITE
            c.drawText("AI · " + Ai.status.uppercase(), core.centerX(), core.bottom + u * (if (boom) 0.01f else 0.04f), text)
            text.typeface = Typeface.DEFAULT
        }
        // Mini-X przebiega z oczu na brzuch
        if (MiniBus.bellyRunning()) miniRun.drawRun(c, w, deck.top - u * 0.01f, u * 0.3f, t, col)
        // pasek powiadomień
        if (Notif.onBelly) Notif.draw(c, w, h, Notif.posBelly, u * 0.075f, col)

        if (running) postInvalidateOnAnimation()
    }

    private fun lcdText(c: Canvas, s: String, x: Float, y: Float, size: Float, col: Int) {
        text.typeface = lcdFont; text.textSize = size
        text.color = withA(col, 70); c.drawText(s, x + 2, y + 2, text)   // poświata
        text.color = Color.argb(255, (Color.red(col) + 255) / 2, (Color.green(col) + 255) / 2, (Color.blue(col) + 255) / 2)
        c.drawText(s, x, y, text)
    }

    private fun bar(c: Canvas, x: Float, y: Float, w: Float, h: Float, v: Float, col: Int, n: Int) {
        val gap = w * 0.015f; val sw = (w - gap * (n - 1)) / n
        for (i in 0 until n) {
            fill.color = if ((i + 0.5f) / n <= v) col else Color.argb(40, 255, 255, 255)
            c.drawRect(x + i * (sw + gap), y, x + i * (sw + gap) + sw, y + h, fill)
        }
    }

    private fun ledBar(c: Canvas, r: RectF, v: Float, col: Int, t: Float, fromTop: Boolean) {
        val n = 16; val gap = r.height() * 0.012f; val sh = (r.height() - gap * (n - 1)) / n
        for (i in 0 until n) {
            val f = (i + 0.5f) / n
            val on = if (fromTop) f <= v else (1f - f) <= v
            fill.color = if (on) withA(col, 230) else Color.argb(35, 255, 255, 255)
            val y = r.top + i * (sh + gap)
            c.drawRoundRect(RectF(r.left, y, r.right, y + sh), sh * 0.3f, sh * 0.3f, fill)
        }
    }

    private fun key(c: Canvas, k: Key, col: Int, emotion: Int, state: Int) {
        val active = (k.emo >= 0 && k.emo == RobotBus.s.emotion && RobotBus.s.state == 0) || (k.st >= 0 && RobotBus.s.state == k.st && k.st != 0) ||
            (k.action == 4 && Ai.active) || (k.action == 5 && AiConfig.enabled) || (k.action == 6 && RobotBus.s.state == RobotBus.ST_SLEEP) || (k.action == 7 && Music.playing) || (k.action == 8 && LockBus.locked) || (k.action == 9 && Vision.locked())
        val depth = k.r.height() * 0.14f
        val r = RectF(k.r.left, k.r.top + (if (k.pressed) depth else 0f), k.r.right, k.r.bottom - depth + (if (k.pressed) depth else 0f))
        val rad = r.height() * 0.18f
        if (!k.pressed) {
            fill.shader = LinearGradient(0f, r.bottom, 0f, r.bottom + depth, th.keyBase[0], th.keyBase[1], Shader.TileMode.CLAMP)
            c.drawRoundRect(RectF(r.left, r.top + depth, r.right, r.bottom + depth), rad, rad, fill); fill.shader = null
        }
        fill.shader = LinearGradient(0f, r.top, 0f, r.bottom, th.keyTop, floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(r, rad, rad, fill); fill.shader = null
        stroke.color = Color.argb(110, 230, 236, 245); stroke.strokeWidth = 1.5f
        c.drawLine(r.left + rad, r.top + 1.5f, r.right - rad, r.top + 1.5f, stroke)
        // dioda w klawiszu
        fill.color = if (active) col else Color.argb(50, 255, 255, 255)
        c.drawRoundRect(RectF(r.left + r.width() * 0.3f, r.top + r.height() * 0.14f, r.right - r.width() * 0.3f, r.top + r.height() * 0.22f), 4f, 4f, fill)
        // połysk na górnej połowie klawisza
        fill.shader = LinearGradient(0f, r.top, 0f, r.centerY(), Color.argb(70, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(r.left + 3, r.top + 3, r.right - 3, r.centerY()), rad, rad, fill); fill.shader = null
        if (active) { fill.shader = RadialGradient(r.centerX(), r.top + r.height() * 0.18f, r.width() * 0.5f, withA(col, 90), Color.TRANSPARENT, Shader.TileMode.CLAMP); c.drawRoundRect(r, rad, rad, fill); fill.shader = null }
        text.typeface = lcdFont; text.textSize = r.height() * 0.26f
        val lw = text.measureText(k.label)
        if (lw > r.width() * 0.84f) text.textSize *= r.width() * 0.84f / lw
        text.color = Color.argb(160, 0, 0, 0)
        c.drawText(k.label, r.centerX(), r.top + r.height() * 0.68f + 2f, text)
        text.color = if (active) (if (Color.red(th.keyText) < 128) Color.BLACK else Color.WHITE) else th.keyText
        c.drawText(k.label, r.centerX(), r.top + r.height() * 0.68f, text)
        text.typeface = Typeface.DEFAULT
    }

    // ------------------------------------------------------------------ reaktory

    /** Cyber iX: metaliczny pierścień, wirujące segmenty, podziałka, jądro z logo. */
    private fun coreCyber(c: Canvas, t: Float, pulse: Float, col: Int, rate: Float) {
        val cx = core.centerX(); val cy = core.centerY(); val R = core.width() / 2
        glow(c, cx, cy, R * 1.5f, col, (70 + 80 * pulse).toInt())
        fill.shader = SweepGradient(cx, cy, intArrayOf(Color.rgb(220, 224, 230), Color.rgb(80, 86, 96), Color.rgb(200, 205, 212), Color.rgb(60, 64, 72), Color.rgb(220, 224, 230)), null)
        c.drawCircle(cx, cy, R, fill); fill.shader = null
        fill.color = Color.rgb(8, 10, 14); c.drawCircle(cx, cy, R * 0.88f, fill)
        stroke.shader = null
        stroke.color = withA(col, 120); stroke.strokeWidth = R * 0.012f
        for (k in 0 until 60) {
            val a = k * PI.toFloat() / 30; val l = if (k % 5 == 0) 0.08f else 0.04f
            c.drawLine(cx + cos(a) * R * 0.86f, cy + sin(a) * R * 0.86f, cx + cos(a) * R * (0.86f - l), cy + sin(a) * R * (0.86f - l), stroke)
        }
        stroke.color = col; stroke.strokeWidth = R * 0.06f
        val rr = RectF(cx - R * 0.68f, cy - R * 0.68f, cx + R * 0.68f, cy + R * 0.68f)
        val rot = t * 40f * rate
        for (k in 0 until 6) c.drawArc(rr, rot + k * 60f, 38f, false, stroke)
        stroke.color = withA(col, 140); stroke.strokeWidth = R * 0.025f
        val rr2 = RectF(cx - R * 0.54f, cy - R * 0.54f, cx + R * 0.54f, cy + R * 0.54f)
        for (k in 0 until 3) c.drawArc(rr2, -rot * 1.5f + k * 120f, 80f, false, stroke)
        fill.shader = RadialGradient(cx, cy, R * 0.46f, intArrayOf(Color.WHITE, col, withA(col, 0)), floatArrayOf(0f, 0.4f + 0.2f * pulse, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, R * 0.46f, fill); fill.shader = null
        glass(c, cx, cy, R * 0.88f)
        drawLogo(c, cx, cy, R * 0.56f)
    }

    /** Przemysłowy: kapsuła z okienkiem, świecące cewki, miedziane klamry, rury. */
    private fun coreIndustrial(c: Canvas, t: Float, pulse: Float, col: Int) {
        val cx = core.centerX(); val cy = core.centerY(); val R = core.width() / 2
        val cap = RectF(cx - R * 0.62f, cy - R * 1.0f, cx + R * 0.62f, cy + R * 1.0f)
        glow(c, cx, cy, R * 1.3f, col, (50 + 60 * pulse).toInt())
        // rury po bokach
        for (sgn in listOf(-1f, 1f)) {
            stroke.shader = LinearGradient(cx + sgn * R * 0.8f - R * 0.06f, 0f, cx + sgn * R * 0.8f + R * 0.06f, 0f,
                intArrayOf(Color.rgb(40, 42, 48), Color.rgb(140, 146, 156), Color.rgb(40, 42, 48)), null, Shader.TileMode.CLAMP)
            stroke.strokeWidth = R * 0.1f
            c.drawLine(cx + sgn * R * 0.8f, cy - R * 0.85f, cx + sgn * R * 0.8f, cy + R * 0.85f, stroke)
            stroke.shader = null
        }
        // korpus kapsuły
        fill.shader = LinearGradient(cap.left, 0f, cap.right, 0f, intArrayOf(Color.rgb(28, 30, 35), Color.rgb(78, 82, 92), Color.rgb(36, 38, 44), Color.rgb(20, 22, 26)), floatArrayOf(0f, 0.35f, 0.7f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(cap, R * 0.3f, R * 0.3f, fill); fill.shader = null
        // okienko z cewkami
        val win = RectF(cx - R * 0.48f, cy - R * 0.5f, cx + R * 0.48f, cy + R * 0.5f)
        fill.color = Color.rgb(3, 6, 12); c.drawRoundRect(win, R * 0.12f, R * 0.12f, fill)
        c.save(); c.clipRect(win)
        fill.shader = RadialGradient(cx, cy, R * 0.55f, intArrayOf(withA(col, 220), withA(col, 60), Color.TRANSPARENT), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(win, fill); fill.shader = null
        for (side in listOf(-1f, 1f)) {
            val ccx = cx + side * R * 0.2f
            for (k in 0 until 7) {
                val phase = (sin(t * 4f - k * 0.7f) + 1f) / 2f
                stroke.color = withA(lighten(col, 0.4f * phase), (120 + 135 * phase).toInt()); stroke.strokeWidth = R * 0.03f
                val rw = R * (0.12f + k * 0.035f); val rh = R * (0.38f - k * 0.02f)
                c.drawOval(RectF(ccx - rw * 0.5f, cy - rh, ccx + rw * 0.5f, cy + rh), stroke)
            }
        }
        // iskra w środku
        fill.shader = RadialGradient(cx, cy, R * 0.16f, intArrayOf(Color.WHITE, withA(col, 0)), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, R * 0.16f * (0.8f + 0.4f * pulse), fill); fill.shader = null
        c.restore()
        // pionowa belka środkowa
        fill.shader = LinearGradient(cx - R * 0.05f, 0f, cx + R * 0.05f, 0f, intArrayOf(Color.rgb(30, 32, 36), Color.rgb(120, 126, 136), Color.rgb(30, 32, 36)), null, Shader.TileMode.CLAMP)
        c.drawRect(cx - R * 0.04f, cap.top, cx + R * 0.04f, cap.bottom, fill); fill.shader = null
        // miedziane klamry
        val copper = intArrayOf(Color.rgb(196, 110, 58), Color.rgb(120, 58, 26), Color.rgb(170, 92, 46))
        for (sgn in listOf(-1f, 1f)) for (vy in listOf(-1f, 1f)) {
            path.reset()
            val x0 = cx + sgn * R * 0.5f
            path.moveTo(x0, cy + vy * R * 0.95f); path.lineTo(x0 + sgn * R * 0.42f, cy + vy * R * 0.62f)
            path.lineTo(x0 + sgn * R * 0.42f, cy + vy * R * 0.18f); path.lineTo(x0 + sgn * R * 0.3f, cy + vy * R * 0.12f)
            path.lineTo(x0 + sgn * R * 0.3f, cy + vy * R * 0.55f); path.lineTo(x0, cy + vy * R * 0.78f); path.close()
            fill.shader = LinearGradient(x0, cy - R, x0 + sgn * R * 0.4f, cy + R, copper, null, Shader.TileMode.CLAMP)
            c.drawPath(path, fill); fill.shader = null
            stroke.color = Color.argb(140, 255, 190, 140); stroke.strokeWidth = 1.5f; c.drawPath(path, stroke)
            bolt(c, x0 + sgn * R * 0.36f, cy + vy * R * 0.5f, R * 0.035f)
        }
        // pokrywy
        for (vy in listOf(-1f, 1f)) {
            val lid = RectF(cx - R * 0.5f, cy + vy * R * 1.0f - R * 0.08f, cx + R * 0.5f, cy + vy * R * 1.0f + R * 0.08f)
            fill.shader = LinearGradient(0f, lid.top, 0f, lid.bottom, intArrayOf(Color.rgb(120, 126, 136), Color.rgb(40, 43, 50)), null, Shader.TileMode.CLAMP)
            c.drawRoundRect(lid, R * 0.04f, R * 0.04f, fill); fill.shader = null
        }
        glassRect(c, win)
        drawLogo(c, cx, cy + R * 0.75f, R * 0.32f)
    }

    /** Plazma: świecąca kula z siecią wyładowań i błyskawicami do pierścienia. */
    private fun corePlasma(c: Canvas, t: Float, pulse: Float, col: Int) {
        val cx = core.centerX(); val cy = core.centerY(); val R = core.width() / 2
        // pierścień z wspornikami
        stroke.shader = SweepGradient(cx, cy, intArrayOf(Color.rgb(150, 156, 166), Color.rgb(50, 54, 62), Color.rgb(130, 136, 146), Color.rgb(40, 44, 50), Color.rgb(150, 156, 166)), null)
        stroke.strokeWidth = R * 0.08f
        c.drawCircle(cx, cy, R * 0.96f, stroke); stroke.shader = null
        val anchors = (0 until 8).map { k -> val a = k * PI.toFloat() / 4; floatArrayOf(cx + cos(a) * R * 0.96f, cy + sin(a) * R * 0.96f) }
        for (a in anchors) {
            fill.color = Color.rgb(60, 64, 72); c.drawCircle(a[0], a[1], R * 0.06f, fill)
            fill.color = withA(col, (150 + 100 * pulse).toInt()); c.drawCircle(a[0], a[1], R * 0.025f, fill)
        }
        // kula
        val sr = R * 0.58f * (0.96f + 0.06f * pulse)
        glow(c, cx, cy, R * 1.2f, col, (90 + 90 * pulse).toInt())
        fill.shader = RadialGradient(cx, cy, sr, intArrayOf(Color.WHITE, lighten(col, 0.5f), col, withA(col, 120)), floatArrayOf(0f, 0.25f, 0.75f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, sr, fill); fill.shader = null
        // nowe wyładowania co ~90 ms
        val now = System.currentTimeMillis()
        if (now - boltT > 90) {
            boltT = now; bolts.clear()
            // sieć na powierzchni
            repeat(14) { bolts.add(zigzag(cx, cy, sr * 0.2f + Random.nextFloat() * sr * 0.7f, sr * 0.95f, 5, sr * 0.08f)) }
            // błyskawice do pierścienia
            repeat(3) {
                val a = anchors[Random.nextInt(anchors.size)]
                bolts.add(line(cx, cy, a[0], a[1], 9, R * 0.06f))
            }
        }
        for ((i, b) in bolts.withIndex()) {
            val strong = i >= bolts.size - 3
            stroke.color = if (strong) Color.WHITE else withA(lighten(col, 0.6f), 200)
            stroke.strokeWidth = if (strong) R * 0.012f else R * 0.008f
            path.reset(); path.moveTo(b[0], b[1])
            var k = 2; while (k < b.size) { path.lineTo(b[k], b[k + 1]); k += 2 }
            c.drawPath(path, stroke)
            if (strong) { stroke.color = withA(col, 90); stroke.strokeWidth = R * 0.04f; c.drawPath(path, stroke) }
        }
        glass(c, cx, cy, sr)
        drawLogo(c, cx, cy, R * 0.36f)
    }

    private fun zigzag(cx: Float, cy: Float, r0: Float, rMax: Float, n: Int, j: Float): FloatArray {
        val a = Random.nextFloat() * 2f * PI.toFloat(); val a2 = a + (Random.nextFloat() - 0.5f) * 1.2f
        val x0 = cx + cos(a) * r0; val y0 = cy + sin(a) * r0
        val r1 = (r0 + rMax * 0.35f).coerceAtMost(rMax)
        return line(x0, y0, cx + cos(a2) * r1, cy + sin(a2) * r1, n, j)
    }

    private fun line(x0: Float, y0: Float, x1: Float, y1: Float, n: Int, j: Float): FloatArray {
        val out = FloatArray((n + 1) * 2)
        for (i in 0..n) {
            val f = i / n.toFloat()
            val jit = if (i == 0 || i == n) 0f else 1f
            out[i * 2] = x0 + (x1 - x0) * f + (Random.nextFloat() - 0.5f) * j * 2 * jit
            out[i * 2 + 1] = y0 + (y1 - y0) * f + (Random.nextFloat() - 0.5f) * j * 2 * jit
        }
        return out
    }

    /** Turbina: obudowa z żebrami, wirujące łopatki, promienie światła, gorący rdzeń. */
    private fun coreTurbine(c: Canvas, t: Float, pulse: Float, col: Int, rate: Float) {
        val cx = core.centerX(); val cy = core.centerY(); val R = core.width() / 2
        fill.shader = RadialGradient(cx, cy, R, intArrayOf(Color.rgb(10, 14, 22), Color.rgb(24, 30, 42), Color.rgb(60, 66, 78)), floatArrayOf(0f, 0.8f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, R, fill); fill.shader = null
        // żebra obudowy (powoli obracane)
        stroke.color = Color.rgb(70, 78, 92); stroke.strokeWidth = R * 0.03f
        val rot0 = t * 6f
        for (k in 0 until 24) {
            val a = (k * 15f + rot0) * PI.toFloat() / 180f
            c.drawLine(cx + cos(a) * R * 0.78f, cy + sin(a) * R * 0.78f, cx + cos(a) * R * 0.97f, cy + sin(a) * R * 0.97f, stroke)
        }
        // promienie światła
        for (k in 0 until 36) {
            val a = k * 10f * PI.toFloat() / 180f + t * 0.3f
            val len = R * (0.55f + 0.2f * abs(sin(t * 2f + k * 1.7f)))
            stroke.color = withA(lighten(col, 0.3f), (60 + 90 * abs(sin(t * 3f + k))).toInt()); stroke.strokeWidth = R * 0.012f
            c.drawLine(cx + cos(a) * R * 0.2f, cy + sin(a) * R * 0.2f, cx + cos(a) * len, cy + sin(a) * len, stroke)
        }
        // łopatki
        val blades = 14; val rot = t * 120f * rate
        fill.color = Color.argb(200, 30, 36, 48)
        for (k in 0 until blades) {
            val a = (rot + k * 360f / blades) * PI.toFloat() / 180f
            val a2 = a + 0.16f
            path.reset()
            path.moveTo(cx + cos(a) * R * 0.25f, cy + sin(a) * R * 0.25f)
            path.lineTo(cx + cos(a + 0.25f) * R * 0.72f, cy + sin(a + 0.25f) * R * 0.72f)
            path.lineTo(cx + cos(a2 + 0.25f) * R * 0.72f, cy + sin(a2 + 0.25f) * R * 0.72f)
            path.lineTo(cx + cos(a2) * R * 0.25f, cy + sin(a2) * R * 0.25f); path.close()
            c.drawPath(path, fill)
        }
        stroke.color = withA(col, 200); stroke.strokeWidth = R * 0.02f
        c.drawCircle(cx, cy, R * 0.74f, stroke)
        // gorący rdzeń (pomarańczowy, kolor emocji na obrzeżu)
        val hot = Color.rgb(255, 150, 40)
        fill.shader = RadialGradient(cx, cy, R * 0.32f, intArrayOf(Color.WHITE, Color.rgb(255, 210, 120), hot, withA(col, 0)), floatArrayOf(0f, 0.25f + 0.1f * pulse, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, R * 0.32f, fill); fill.shader = null
        for (k in 0 until 12) {
            val a = k * 30f * PI.toFloat() / 180f - t * 1.5f
            fill.color = withA(lighten(col, 0.5f), 220)
            c.drawCircle(cx + cos(a) * R * 0.86f, cy + sin(a) * R * 0.86f, R * 0.018f, fill)
        }
        glass(c, cx, cy, R * 0.97f)
        drawLogo(c, cx, cy, R * 0.34f)
    }

    private fun glow(c: Canvas, cx: Float, cy: Float, r: Float, col: Int, a: Int) {
        fill.shader = RadialGradient(cx, cy, r, intArrayOf(withA(col, a), withA(col, a / 4), Color.TRANSPARENT), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill); fill.shader = null
    }

    /** Odblask szkła — głębia. */
    private fun glass(c: Canvas, cx: Float, cy: Float, r: Float) {
        fill.shader = LinearGradient(cx - r, cy - r, cx, cy, Color.argb(60, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), 180f, 90f, true, fill); fill.shader = null
    }

    private fun glassRect(c: Canvas, r: RectF) {
        fill.shader = LinearGradient(r.left, r.top, r.centerX(), r.centerY(), Color.argb(55, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRoundRect(r, r.width() * 0.1f, r.width() * 0.1f, fill); fill.shader = null
    }

    private fun drawLogo(c: Canvas, cx: Float, cy: Float, w: Float) {
        val b = logo ?: return
        val h = w * b.height / b.width
        logoRect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        c.drawBitmap(b, null, logoRect, bmp)
    }

    // ------------------------------------------------------------------ dotyk

    override fun onTouchEvent(e: MotionEvent): Boolean {
        LockBus.touched()
        if (LockBus.showOverlay()) {
            // v0.36: awaryjne odblokowanie – przytrzymaj 3 s (gdy twarz nie zostaje rozpoznana)
            if (e.actionMasked == MotionEvent.ACTION_DOWN) lockDownAt = System.currentTimeMillis()
            if (e.actionMasked == MotionEvent.ACTION_UP && LockBus.locked) {
                if (System.currentTimeMillis() - lockDownAt > 3000) { LockBus.unlock() }
                else if (LockBus.phase == LockBus.IDLE) LockBus.scan()
            }
            return true
        }
        if (scanOn) { if (e.actionMasked == MotionEvent.ACTION_UP) { scanOn = false; SoundFx.play(SoundFx.CLICK) }; return true }
        if (MusicList.visible) return MusicList.touch(e, context)
        if (SleepBus.showClock()) {
            if (e.actionMasked == MotionEvent.ACTION_UP) { if (SleepBus.ringing) SleepBus.stopAlarm() else { SleepBus.wake(); RobotBus.say("Dzień dobry!", 1500) } }
            return true
        }
        if (Tape.bellyOn()) {
            if (skinIdx() != Skins.BOOM) return Tape.touch(e, context)
            if (Boom.playerTouch(e, e.x / pS, (e.y - pOy) / pS, pS, context)) return true
        }
        val w = width.toFloat(); val h = height.toFloat()
        val now = System.currentTimeMillis()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downT = now; downX = e.x; downY = e.y; moved = 0f
                if (skinStyle == Skins.BOOM && Boom.sliderTouch(e.x / sS, (e.y - sOy) / sS)) { sliding = true; return true }
                if (skinStyle == Skins.BOOM) {
                    val ix = e.x / sS; val iy = (e.y - sOy) / sS
                    val z = Boom.ringZone(ix, iy, Boom.CORE_C[0], Boom.CORE_C[1], 280f, 362f, 105f)
                    if (z > 0) { ringing = true; ringMoved = 0f; downT = now; Boom.ringStart(z, ix, iy, Boom.CORE_C[0], Boom.CORE_C[1]); return true }
                }
                pressedKey = keys.firstOrNull { it.r.contains(e.x, e.y) }?.also { it.pressed = true }
                if (pressedKey == null && wWeather.contains(e.x, e.y)) { pressKey(keys[8]); return true }
                if (pressedKey == null && wMoon.contains(e.x, e.y)) {
                    val p = Sky.moonPhase(); RobotBus.say("Księżyc: ${Sky.moonName(p)}, %.0f%%".format(Sky.moonIllum(p) * 100), 3000); SoundFx.play(SoundFx.BEEP); return true
                }
                if (pressedKey == null && wPlanets.contains(e.x, e.y)) { RobotBus.say("Planety krążą wokół Słońca — widok z góry", 3000); SoundFx.play(SoundFx.BEEP); return true }
                if (pressedKey == null) {
                    val grow = RectF(logoRect.left - 30, logoRect.top - 30, logoRect.right + 30, logoRect.bottom + 30)
                    holding = grow.contains(e.x, e.y); if (holding) holdStart = now
                    RobotBus.lookAtTouch(e.x / w * 2f - 1f, 0.4f + 0.6f * (e.y / h))
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (pressedKey == null) { holding = false; RobotBus.onTickle() }
            MotionEvent.ACTION_MOVE -> if (ringing) { ringMoved += abs(e.x - downX) + abs(e.y - downY); downX = e.x; downY = e.y; Boom.ringMove(e.x / sS, (e.y - sOy) / sS, Boom.CORE_C[0], Boom.CORE_C[1], false) } else if (sliding) { Boom.sliderTouch(e.x / sS, (e.y - sOy) / sS) } else if (pressedKey == null) {
                moved += abs(e.x - downX) + abs(e.y - downY); downX = e.x; downY = e.y
                if (holding && moved > w * 0.05f) holding = false
                RobotBus.lookAtTouch(e.x / w * 2f - 1f, 0.4f + 0.6f * (e.y / h))
                if (!holding && moved > w * 0.6f && now - lastStroke > 1500) { lastStroke = now; RobotBus.onStroke() }
            }
            MotionEvent.ACTION_UP -> {
                if (sliding) { sliding = false; SoundFx.play(SoundFx.CLICK); return true }
                if (ringing) { ringing = false; Boom.ringEnd(); if (ringMoved < w * 0.03f && now - downT < 350 && AiConfig.enabled) Ai.toggle(); return true }
                val k = pressedKey
                if (k != null) {
                    k.pressed = false; pressedKey = null
                    if (k.r.contains(e.x, e.y)) pressKey(k)
                } else {
                    val wasHolding = holding; holding = false
                    if (!wasHolding && now - downT < 300 && moved < w * 0.04f) {
                        if (core.contains(e.x, e.y) && AiConfig.enabled) { Ai.toggle(); return true }
                        if (lcdL.contains(e.x, e.y)) { Notif.showBar(); SoundFx.play(SoundFx.CLICK); return true }
                        if (lcdR.contains(e.x, e.y)) { if (MiniBus.active()) MiniBus.dismiss() else MiniBus.summon(); SoundFx.play(SoundFx.CLICK); return true }
                        taps.addLast(now)
                        while (taps.isNotEmpty() && now - taps.first() > 1200) taps.removeFirst()
                        if (taps.size >= 3) { taps.clear(); RobotBus.onTickle() } else RobotBus.onPoke()
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> { if (ringing) { ringing = false; Boom.ringEnd() }; sliding = false; holding = false; pressedKey?.pressed = false; pressedKey = null }
        }
        return true
    }

    private fun pressKey(k: Key) {
        SoundFx.play(SoundFx.CLICK)
        val s = RobotBus.s
        when {
            k.action == 4 -> {
                if (!AiConfig.enabled) { RobotBus.say("Asystent X jest wyłączony — naciśnij X WŁ/WYŁ", 2500); return }
                Ai.toggle()
            }
            k.action == 5 -> {
                AiConfig.enabled = !AiConfig.enabled; AiConfig.save()
                if (!AiConfig.enabled) { Ai.stop(); RobotBus.say("Asystent X wyłączony", 2000); SoundFx.play(SoundFx.SLEEP, 0.6f) }
                else { RobotBus.say("Asystent X włączony — naciśnij X MÓW", 2500); SoundFx.play(SoundFx.WAKE, 0.6f) }
            }
            k.action == 1 -> { Imu.center(); RobotBus.say("Wyśrodkowano", 1200); SoundFx.play(SoundFx.SERVO, 0.7f) }
            k.action == 6 -> {
                if (s.state == RobotBus.ST_SLEEP) { SleepBus.wake(); RobotBus.say("Jestem!", 1500); RobotCtl.playEmo(RobotCtl.EMO_POBUDKA) }
                else { s.state = RobotBus.ST_SLEEP; RobotBus.changed(); SleepBus.sleeping = true; RobotBus.say("Dobranoc…", 1500); RobotCtl.playEmo(RobotCtl.EMO_SEN) }
            }
            k.action == 7 -> {
                Tape.closedOnBelly = false
                if (Music.active()) Music.toggle()
                else { if (Music.tracks.isEmpty()) Music.scan(context); if (Music.tracks.isNotEmpty()) Music.playAll() else Music.favorites.firstOrNull()?.let { Music.playRadio(it) } }
            }
            k.action == 8 -> LockBus.lock()
            k.action == 9 -> {   // v0.36: co widzi robot – skaner na brzuchu (dotknij, by zamknąć) i na oczach
                scanOn = true; SoundFx.play(SoundFx.SCAN, 0.6f)
                if (!VisionCfg.on) RobotBus.say("Wzrok wyłączony – włącz w menu Wzrok robota", 2500)
                else { RobotBus.showOnDk2(11, VisionCfg.dk2Sec * 1000L); RobotBus.say(Vision.describe(), 4000) }
            }
            k.action == 2 -> { RobotBus.showOnDk2(9, 30_000); RobotBus.say("Odjazdy: ${Transit.stop.name}", 2500) }
            k.action == 3 -> { RobotBus.showOnDk2(10, 20_000); RobotBus.say(if (Sky.temp.isNaN()) "Pogoda: ładuję…" else "${Sky.place}: %.0f°, ${Sky.describe()}".format(Sky.temp), 3000) }
            k.emo >= 0 -> {
                s.emotion = k.emo; s.state = 0; RobotBus.changed(); RobotBus.say(RobotBus.EMOTIONS[k.emo], 1200)
                // v0.20: twarz + ruch głowy (SPOKÓJ = wyprostuj)
                when (k.emo) { 0 -> if (RobotCtl.connected()) RobotCtl.straighten(Prefs(context)); 1 -> RobotCtl.playEmo(0); 2 -> RobotCtl.playEmo(3); 3 -> RobotCtl.playEmo(4); 4 -> RobotCtl.playEmo(2) }
            }
            k.st >= 0 -> {
                s.state = k.st; RobotBus.changed()
                RobotBus.say(when (k.st) { RobotBus.ST_SLEEP -> "Dobranoc…"; RobotBus.ST_SCAN -> "Skanuję otoczenie"; RobotBus.ST_THINK -> "Hmm… myślę"; else -> "Jestem!" }, 1500)
            }
        }
    }

    private fun battery(): Pair<Int, Boolean> {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val l = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val p = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        return l to p
    }

    private fun withA(c: Int, a: Int) = Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
    private fun lighten(c: Int, f: Float) = Color.rgb(
        (Color.red(c) + (255 - Color.red(c)) * f).toInt().coerceIn(0, 255), (Color.green(c) + (255 - Color.green(c)) * f).toInt().coerceIn(0, 255),
        (Color.blue(c) + (255 - Color.blue(c)) * f).toInt().coerceIn(0, 255))
    @Suppress("unused") private fun unused(x: Float) = sqrt(x)
}
