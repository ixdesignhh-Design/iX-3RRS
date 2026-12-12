package design.ix.imudisplaypro

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Animowane oczy robota — iX AI Software.
 * Style 2D: Cyber iX, Robot LED; style 3D (GPU) rysuje Face3D. Emocje i stany z RobotBus, mruganie,
 * rozglądanie, patrzenie wg IMU / twarzy / dotyku brzucha, kalibracja położenia i rozmiaru,
 * odbijanie oczu po mocnym uderzeniu. Wszystkie efekty rysowane w środku gałek.
 */
class EyesView(ctx: Context, private val preview: Boolean) : View(ctx) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }
    private val path = Path()
    private val logo: Bitmap? = BitmapFactory.decodeResource(resources, R.drawable.ix_logo_metal)
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private var running = false

    private val t0 = System.nanoTime()
    private var lastFrame = 0L
    private val tmp = FloatArray(3)
    private val eul = FloatArray(3)

    /** Stan jednego oka (niezależne mruganie, ruch, odbijanie). */
    private class Eye {
        var nextBlink = 0L; var blinkStart = -1L; var doubleBlink = false
        var gx = 0f; var gy = 0f; var vgx = 0f; var vgy = 0f       // sprężynowe patrzenie
        var open = 1f
        var x = 0f; var y = 0f; var vx = 0f; var vy = 0f; var spin = 0f; var vspin = 0f
        var flying = false
        var sc = 1f                 // skala oka (zmniejsza się w locie)
        var jitterX = 0f; var jitterY = 0f; var nextJitter = 0L
    }
    private val eyes = arrayOf(Eye(), Eye())
    private var seenBlink = 0
    // v0.26: fizyka oczu z IMU (wspólna dla obu oczu): pozycja, prędkość, wolne tło (powrót do środka)
    private var phX = 0f; private var phY = 0f; private var phVX = 0f; private var phVY = 0f
    private var slYaw = Float.NaN; private var slPit = 0f; private var slRol = 0f
    private var msX = 0f; private var msY = 0f; private var msNext = 0L        // mikroruchy źrenic
    // v0.36: „Myśliwiec” – cały obraz trzyma się świata (HUD): przesuw, horyzont, przechył w zakręcie, zbliżenie
    private val jet = Jet()
    private class Jet {
        var on = false
        var refYaw = 0f; var refPit = 0f; var refRol = 0f      // wolne odniesienie (powrót do środka)
        var hYaw = 0f; var hPit = 0f; var hRol = 0f             // po martwej strefie
        var pYaw = 0f; var pPit = 0f; var pRol = 0f             // poprzednia klatka (prędkość)
        var rYaw = 0f; var rPit = 0f; var rRol = 0f             // prędkość kątowa °/s (wygładzona)
        var x = 0f; var y = 0f; var rot = 0f; var zoom = 1f       // stan sprężyn
        var vx = 0f; var vy = 0f; var vrot = 0f; var vzoom = 0f
        fun reset() { on = false; x = 0f; y = 0f; rot = 0f; zoom = 1f; vx = 0f; vy = 0f; vrot = 0f; vzoom = 0f; rYaw = 0f; rPit = 0f; rRol = 0f }
    }
    private val jetEul = FloatArray(3)
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

    private fun wrap(a: Float): Float { var d = a; while (d > 180f) d -= 360f; while (d < -180f) d += 360f; return d }
    private fun dead(raw: Float, held: Float, dz: Float): Float { val d = wrap(raw - held); return if (abs(d) <= dz) held else wrap(held + d - (if (d > 0) dz else -dz)) }
    /** sprężyna 2. rzędu: zwraca nową prędkość; pozycję liczy wołający */
    private fun spring(pos: Float, vel: Float, target: Float, k: Float, c: Float, dt: Float) = vel + ((target - pos) * k - vel * c) * dt

    /** v0.36: jedna klatka fizyki Myśliwca. w/h – ekran. */
    private fun jetStep(s: RobotSettings, w: Float, h: Float, dt: Float) {
        if (s.imuMode != 3 || Imu.samples <= 0) {   // wyłączony – miękko wróć na środek
            jet.x *= 0.85f; jet.y *= 0.85f; jet.rot *= 0.85f; jet.zoom += (1f - jet.zoom) * 0.15f
            jet.vx = 0f; jet.vy = 0f; jet.vrot = 0f; jet.vzoom = 0f; jet.on = false; return
        }
        Imu.euler(jetEul)
        val yaw = jetEul[0]; val pit = jetEul[1]; val rol = jetEul[2]
        if (!jet.on) {
            jet.on = true
            jet.refYaw = yaw; jet.refPit = pit; jet.refRol = rol; jet.hYaw = yaw; jet.hPit = pit; jet.hRol = rol
            jet.pYaw = yaw; jet.pPit = pit; jet.pRol = rol
        }
        // martwa strefa (drgania silników / ręki) – z histerezą, bez skoków
        val dz = s.jetDead.coerceIn(0, 50) / 10f
        jet.hYaw = dead(yaw, jet.hYaw, dz); jet.hPit = dead(pit, jet.hPit, dz); jet.hRol = dead(rol, jet.hRol, dz)
        // prędkość kątowa (do przewidywania i przechyłu w zakręcie)
        val kr = (dt / 0.045f).coerceAtMost(1f)
        jet.rYaw += (wrap(jet.hYaw - jet.pYaw) / dt - jet.rYaw) * kr
        jet.rPit += (wrap(jet.hPit - jet.pPit) / dt - jet.rPit) * kr
        jet.rRol += (wrap(jet.hRol - jet.pRol) / dt - jet.rRol) * kr
        jet.pYaw = jet.hYaw; jet.pPit = jet.hPit; jet.pRol = jet.hRol
        // powrót do środka: odniesienie wolno dogania głowę (0 = trzyma pozycję)
        val ret = s.jetReturn.coerceIn(0, 100)
        if (ret > 0) {
            val tau = 0.4f + (100 - ret) / 100f * 14f
            val k = (dt / tau).coerceAtMost(1f)
            jet.refYaw = wrap(jet.refYaw + wrap(jet.hYaw - jet.refYaw) * k)
            jet.refPit += wrap(jet.hPit - jet.refPit) * k; jet.refRol += wrap(jet.hRol - jet.refRol) * k
        }
        // przewidywanie: kąt + prędkość × czas (kompensuje opóźnienie USB i ekranu)
        val lead = s.jetLead.coerceIn(0, 150) / 1000f
        val dYaw = wrap(jet.hYaw - jet.refYaw) + jet.rYaw * lead
        val dPit = wrap(jet.hPit - jet.refPit) + jet.rPit * lead
        val dRol = wrap(jet.hRol - jet.refRol) + jet.rRol * lead
        // cele: obraz przesuwa się przeciwnie do ruchu głowy (stoi w świecie), DK2 ~90° pola widzenia
        val pxDeg = w / 90f
        val inv = if (s.imuInv) -1f else 1f; val invY = if (s.jetInvY) -1f else 1f
        fun soft(v: Float, lim: Float) = lim * kotlin.math.tanh(v / lim)
        val tx = soft(-dYaw * pxDeg * s.jetYaw.coerceIn(0, 250) / 100f * inv, w * 0.42f)
        val ty = soft(-dPit * pxDeg * s.jetPitch.coerceIn(0, 250) / 100f * invY, h * 0.42f)
        val bank = (-jet.rYaw * 0.09f * s.jetBank.coerceIn(0, 200) / 100f * inv).coerceIn(-28f, 28f)
        val trot = soft(-dRol * s.jetLevel.coerceIn(0, 150) / 100f + bank, 50f)
        val tz = (1f + (dPit / 30f) * s.jetZoom.coerceIn(0, 100) / 100f * 0.35f * invY).coerceIn(0.75f, 1.4f)
        // sprężyny: bezwładność → sztywność, dobicie → tłumienie
        val k = 260f - s.jetInert.coerceIn(0, 100) * 2.3f
        val zeta = (1.05f - s.jetSpring.coerceIn(0, 100) * 0.0085f).coerceIn(0.18f, 1.05f)
        val c = 2f * zeta * kotlin.math.sqrt(k)
        jet.vx = spring(jet.x, jet.vx, tx, k, c, dt); jet.x += jet.vx * dt
        jet.vy = spring(jet.y, jet.vy, ty, k, c, dt); jet.y += jet.vy * dt
        jet.vrot = spring(jet.rot, jet.vrot, trot, k * 0.8f, c * 0.9f, dt); jet.rot += jet.vrot * dt
        jet.vzoom = spring(jet.zoom, jet.vzoom, tz, k * 0.6f, c * 0.8f, dt); jet.zoom += jet.vzoom * dt
    }

    /** v0.36: przekształcenie całej twarzy (po fizyce). */
    private fun jetApply(c: Canvas, s: RobotSettings, w: Float, h: Float) {
        if (abs(jet.x) < 0.3f && abs(jet.y) < 0.3f && abs(jet.rot) < 0.05f && abs(jet.zoom - 1f) < 0.002f) return
        val cx = w / 2; val cy = h / 2
        c.translate(jet.x, jet.y)
        c.rotate(jet.rot, cx, cy)
        c.scale(jet.zoom, jet.zoom, cx, cy)
        // przeciążenie: oczy spłaszczają się wzdłuż ruchu
        val g = s.jetG.coerceIn(0, 100) / 100f
        val sp = kotlin.math.hypot(jet.vx, jet.vy) / w
        if (g > 0f && sp > 0.05f) {
            val a = Math.toDegrees(kotlin.math.atan2(jet.vy, jet.vx).toDouble()).toFloat() - jet.rot
            val q = (sp * 0.35f * g).coerceAtMost(0.28f)
            c.rotate(a, cx, cy); c.scale(1f + q, 1f - q * 0.7f, cx, cy); c.rotate(-a, cx, cy)
        }
    }

    /** v0.36: smuga za oczami przy szybkim ruchu (jak dopalacz). */
    private fun jetTrail(c: Canvas, s: RobotSettings, w: Float, xs: FloatArray, y: Float, n: Int, r: Float, col: Int) {
        val tr = s.jetTrail.coerceIn(0, 100) / 100f
        if (s.imuMode != 3 || tr <= 0f) return
        val sp = kotlin.math.hypot(jet.vx, jet.vy)
        if (sp < w * 0.25f) return
        val len = (sp * 0.09f * tr).coerceAtMost(r * 3.2f)
        val ux = -jet.vx / sp; val uy = -jet.vy / sp
        // ruch w układzie twarzy (obraz jest obrócony o jet.rot)
        val a = Math.toRadians(-jet.rot.toDouble()); val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
        val lx = ux * ca - uy * sa; val ly = ux * sa + uy * ca
        val alpha = ((sp / w - 0.25f) * 220f * tr).coerceIn(0f, 150f).toInt()
        for (i in 0 until n) {
            val x0 = xs[i]; val x1 = x0 + lx * len; val y1 = y + ly * len
            trailPaint.shader = LinearGradient(x0, y, x1, y1, Color.argb(alpha, Color.red(col), Color.green(col), Color.blue(col)), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            trailPaint.strokeWidth = r * 1.5f
            c.drawLine(x0, y, x1, y1, trailPaint)
        }
        trailPaint.shader = null
    }
    private var pupilMod = 1f
    private val f3 = Face3D.Frame()
    private val r3 = FloatArray(2)
    private val pain3 = BooleanArray(2)
    private val mini = MiniScene()
    private var seenBounce = -1

    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; seenBounce = RobotBus.bounceSeq; postInvalidateOnAnimation() }
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }

    private fun time() = (System.nanoTime() - t0) / 1e9f

    // ------------------------------------------------------------------ wygląd wg emocji i stanu

    private class Look(
        var open: Float = 1f,       // otwarcie 0..1.2
        var upperTilt: Float = 0f,  // + = wewnętrzny róg niżej (złość), − = smutek
        var lowerLift: Float = 0f,  // „uśmiechnięte” oko
        var pupil: Float = 1f,
        var browLift: Float = 0f,   // brwi: uniesienie
        var browTilt: Float = 0f,   // brwi: + złość (wewn. w dół), − smutek
        var scale: Float = 1f
    )

    private fun look(emotion: Int, state: Int): Look {
        val l = Look()
        // v0.26: wyraźniejsze emocje (było „robi się czerwony, ale nie wygląda na złego”)
        when (emotion) {
            1 -> { l.lowerLift = 0.62f; l.open = 0.86f; l.browLift = 0.24f; l.pupil = 1.12f; l.scale = 1.04f }                 // radość: oczy-półksiężyce
            2 -> { l.upperTilt = -0.62f; l.open = 0.6f; l.pupil = 1.12f; l.browTilt = -0.75f; l.browLift = 0.2f; l.scale = 0.96f }   // smutek: opadnięte kąciki, duże źrenice
            3 -> { l.upperTilt = 0.85f; l.open = 0.56f; l.pupil = 0.6f; l.browTilt = 0.95f; l.browLift = -0.32f; l.lowerLift = 0.2f }   // złość: „V”, zmrużone, małe źrenice
            4 -> { l.open = 1.26f; l.pupil = 0.58f; l.browLift = 0.6f; l.scale = 1.12f }                                       // zdziwienie
        }
        val k = (RobotBus.s.emoStrength.coerceIn(0, 160) / 100f)
        if (k != 1f) {   // wyrazistość: skaluj odchylenie od neutralnej twarzy
            l.open = 1f + (l.open - 1f) * k; l.upperTilt *= k; l.lowerLift *= k; l.pupil = 1f + (l.pupil - 1f) * k
            l.browLift *= k; l.browTilt *= k; l.scale = 1f + (l.scale - 1f) * k
        }
        when (state) {
            RobotBus.ST_SLEEP -> { l.open = 0.03f; l.browLift = -0.05f }
            RobotBus.ST_TIRED -> { l.open = 0.42f; l.upperTilt = -0.15f; l.browTilt = -0.15f }
            RobotBus.ST_LISTEN -> { l.open = 1.08f; l.pupil = 1.15f; l.browLift = 0.15f }
            RobotBus.ST_HOT -> { l.open = 0.7f; l.upperTilt = -0.2f; l.browTilt = -0.2f }
            RobotBus.ST_THINK -> { l.open = 0.85f; l.browTilt = 0.15f; l.browLift = 0.1f }
            RobotBus.ST_CHARGING -> { l.open = 0.6f }
            RobotBus.ST_LAUGH -> { l.lowerLift = 0.6f; l.open = 0.9f; l.browLift = 0.2f }
            RobotBus.ST_PAIN -> { l.open = 0.0f; l.browTilt = 0.5f }
        }
        return l
    }

    // ------------------------------------------------------------------ klatka

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val t = time()
        when {
            // zegar z budzikiem w trybie snu
            SleepBus.showClock() -> { ClockArt.draw(c, w, h, t, RobotBus.color()); lastFrame = System.currentTimeMillis() }
            // Mini-X zastępuje twarz
            MiniBus.active() -> { mini.draw(c, w, h, t, RobotBus.color()); lastFrame = System.currentTimeMillis() }
            // magnetofon przy muzyce
            Tape.faceOn() -> { Tape.drawFace(c, w, h, t); lastFrame = System.currentTimeMillis() }
            else -> drawFace(c, w, h)
        }
        if (LockBus.showOverlay() && !preview) LockBus.draw(c, w, h, t, RobotBus.color())
        if (Photo.active()) Photo.draw(c, w, h)
        if (running) postInvalidateOnAnimation()
    }

    private fun drawFace(c: Canvas, w: Float, h: Float) {
        val now = System.currentTimeMillis()
        val dt = if (lastFrame == 0L) 0.016f else ((now - lastFrame) / 1000f).coerceIn(0.001f, 0.05f)
        lastFrame = now
        val t = time()
        val s = RobotBus.s
        val state = RobotBus.effectiveState()
        val emotion = RobotBus.effectiveEmotion()
        val col = RobotBus.color()
        c.drawColor(Color.BLACK)

        // ---- układ i kalibracja
        val two = s.eyes == 2
        val size = s.eyeSize.coerceIn(40, 160) / 100f
        val l = look(emotion, state)
        var r = (if (two) min(w / 4.6f, h / 2.6f) else min(w, h) * 0.36f) * size * l.scale
        val baseX = w / 2 + s.eyeX / 100f * w
        var baseY = h / 2 + s.eyeY / 100f * h
        val gap = s.eyeGap.coerceIn(20, 80) / 100f * w * (if (emotion == 3) 0.93f else if (emotion == 2) 1.03f else 1f)   // v0.26: złość – oczy bliżej
        // emocje „ciałem”: radość podskakuje, złość drży
        if (emotion == 1 || state == RobotBus.ST_LAUGH) baseY += sin(t * (if (state == RobotBus.ST_LAUGH) 22f else 6f)) * r * (if (state == RobotBus.ST_LAUGH) 0.05f else 0.025f)
        var shakeX = 0f
        if (emotion == 3 || state == RobotBus.ST_PAIN) shakeX = (Random.nextFloat() - 0.5f) * r * 0.05f
        if (emotion == 3) baseY += r * 0.06f   // v0.26: złość – „spode łba”
        if (state == RobotBus.ST_ERROR && Random.nextFloat() < 0.25f) shakeX = (Random.nextFloat() - 0.5f) * r * 0.15f
        val n = if (two) 2 else 1
        val homeX = if (two) floatArrayOf(baseX - gap / 2, baseX + gap / 2) else floatArrayOf(baseX)

        // ---- kierunek patrzenia (wspólny cel)
        when {
            RobotBus.touchActive() -> { tmp[0] = RobotBus.touchX; tmp[1] = RobotBus.touchY }
            state == RobotBus.ST_SCAN -> { tmp[0] = sin(t * 2.2f) * 0.9f; tmp[1] = 0f }
            state == RobotBus.ST_THINK -> { tmp[0] = 0.55f; tmp[1] = -0.6f }
            state == RobotBus.ST_SLEEP -> { tmp[0] = 0f; tmp[1] = 0.2f }
            RobotBus.faceActive() -> { tmp[0] = RobotBus.faceX; tmp[1] = RobotBus.faceY }
            s.gaze == 1 && Imu.samples > 0 -> { Imu.faceEuler(eul); tmp[0] = (-eul[0] / 35f).coerceIn(-1f, 1f); tmp[1] = (eul[1] / 30f).coerceIn(-1f, 1f) }
            else -> RobotBus.autoGaze(tmp)
        }

        // v0.26: emocje kierują wzrokiem (gdy nie patrzy na człowieka): smutek w dół, złość spode łba
        if (!RobotBus.faceActive() && !RobotBus.touchActive()) {
            if (emotion == 2) tmp[1] = (tmp[1] * 0.4f + 0.45f)
            if (emotion == 3) tmp[1] = (tmp[1] * 0.5f + 0.18f)
        }
        // v0.26: OCZY Z IMU – fizyka zamiast „myśliwca” (koniec obracania całego obrazu)
        //  Żywe: przy przechyle/obrocie oczy uciekają PRZECIWNIE (trzymają spojrzenie), spóźniają się, dobijają i wracają.
        //  Kulki: źrenice zsuwają się w stronę niższego boku jak kulki (grawitacja), odbijają od krawędzi.
        var imuRoll = 0f
        jetStep(s, w, h, dt)
        if (s.imuMode > 0 && (s.imuMode != 3 || s.jetPupils) && Imu.samples > 0) {
            Imu.faceEuler(eul)
            val g = s.imuGain.coerceIn(0, 200) / 100f
            val inv = if (s.imuInv) -1f else 1f
            if (slYaw.isNaN()) { slYaw = eul[0]; slPit = eul[1]; slRol = eul[2] }
            val ks = (dt / 1.6f).coerceAtMost(1f)
            var dy = eul[0] - slYaw; if (dy > 180f) dy -= 360f; if (dy < -180f) dy += 360f
            slYaw += dy * ks; slPit += (eul[1] - slPit) * ks; slRol += (eul[2] - slRol) * ks
            val tx: Float; val ty: Float
            if (s.imuMode == 1 || s.imuMode == 3) { tx = (-dy / 30f - (eul[2] - slRol) / 25f) * g * inv; ty = ((eul[1] - slPit) / 25f) * g }
            else { tx = (eul[2] / 28f) * g * 1.4f * inv; ty = (-eul[1] / 28f) * g * 1.4f }
            val k = 30f + (100 - s.imuInert.coerceIn(0, 100)) * 1.2f
            val zeta = (1.0f - s.imuSpring.coerceIn(0, 100) * 0.008f).coerceIn(0.15f, 1f)
            val cdmp = 2f * zeta * kotlin.math.sqrt(k)
            phVX += ((tx - phX) * k - phVX * cdmp) * dt; phX += phVX * dt
            phVY += ((ty - phY) * k - phVY * cdmp) * dt; phY += phVY * dt
            val m = kotlin.math.hypot(phX, phY)
            if (m > 1f) {   // krawędź oka: odbicie
                val nx = phX / m; val ny = phY / m; phX = nx; phY = ny
                val vn = phVX * nx + phVY * ny
                if (vn > 0) { val e = 1f + s.imuSpring.coerceIn(0, 100) / 100f * 0.8f; phVX -= e * vn * nx; phVY -= e * vn * ny }
            }
            if (!RobotBus.touchActive() && state != RobotBus.ST_SCAN && state != RobotBus.ST_THINK) {
                tmp[0] = (tmp[0] * 0.5f + phX).coerceIn(-1.2f, 1.2f); tmp[1] = (tmp[1] * 0.5f + phY).coerceIn(-1.2f, 1.2f)
            }
        } else { phX *= 0.9f; phY *= 0.9f; phVX = 0f; phVY = 0f; slYaw = Float.NaN }
        // v0.26: mikroruchy źrenic (żywe oko nigdy nie stoi idealnie)
        if (s.microSacc) {
            if (now > msNext) { msNext = now + 250 + Random.nextLong(700); msX = (Random.nextFloat() - 0.5f) * 0.06f; msY = (Random.nextFloat() - 0.5f) * 0.045f }
            tmp[0] += msX; tmp[1] += msY
        } else { msX = 0f; msY = 0f }
        // v0.26: źrenice – ciemno większe, zaciekawienie (twarz, słuchanie) większe
        val lux = PhoneSense.lux
        val pm = (if (lux in 0f..5f) 1.15f else if (lux > 400f) 0.9f else 1f) * (if (RobotBus.faceActive() || state == RobotBus.ST_LISTEN) 1.08f else 1f)
        pupilMod += (pm - pupilMod) * (dt * 2f).coerceAtMost(1f)
        l.pupil *= pupilMod
        val anyFlying = eyes[0].flying || eyes[1].flying
        val useSkin = Skins.isSkin(s.style)
        val use3D = !useSkin && Face3D.is3D(s.style) && Face3D.error.isEmpty()
        c.save()
        if (!anyFlying) jetApply(c, s, w, h)   // v0.36: Myśliwiec – cały obraz
        if (!anyFlying && !useSkin && s.imuMode != 3) { c.translate(phX * r * 0.18f, phY * r * 0.12f) }   // v0.26: lekki ruch całych oczu z fizyką
        if (!anyFlying && !useSkin) jetTrail(c, s, w, homeX, baseY, n, r, col)

        // ---- odbijanie po uderzeniu
        if (RobotBus.bounceSeq != seenBounce) {
            seenBounce = RobotBus.bounceSeq
            val speed = (RobotBus.bounceForce * 70f).coerceIn(900f, 4200f) * (min(w, h) / 1000f)
            for (i in 0 until n) {
                val e = eyes[i]
                e.x = homeX[i]; e.y = baseY
                val a = Random.nextFloat() * 2f * PI.toFloat()
                e.vx = cos(a) * speed; e.vy = sin(a) * speed
                e.vspin = (Random.nextFloat() - 0.5f) * 1400f
                e.flying = true
            }
        }
        val flyingNow = now < RobotBus.bounceUntil

        for (i in 0 until n) {
            val e = eyes[i]
            // sprężynowe patrzenie (+ drobne niezależne ruchy przy 2 oczach)
            var tx = tmp[0]; var ty = tmp[1]
            if (two && s.independent) {
                if (now > e.nextJitter) { e.nextJitter = now + 300 + Random.nextLong(900); e.jitterX = (Random.nextFloat() - 0.5f) * 0.08f; e.jitterY = (Random.nextFloat() - 0.5f) * 0.06f }
                tx += e.jitterX; ty += e.jitterY
            }
            val kSpring = 140f; val damp = 18f
            e.vgx += ((tx - e.gx) * kSpring - e.vgx * damp) * dt; e.gx += e.vgx * dt
            e.vgy += ((ty - e.gy) * kSpring - e.vgy * damp) * dt; e.gy += e.vgy * dt

            // mruganie (każde oko osobno; przy niezależnych oczach czasem puszcza oczko)
            if (s.autoBlink && state != RobotBus.ST_SLEEP) {
                if (e.nextBlink == 0L) e.nextBlink = now + 1500 + i * 30L
                if (i == 0 && RobotBus.blinkSeq != seenBlink) { seenBlink = RobotBus.blinkSeq; if (e.blinkStart < 0) e.nextBlink = now }   // v0.24
                if (e.blinkStart < 0 && now > e.nextBlink) {
                    e.blinkStart = now; e.doubleBlink = Random.nextFloat() < 0.15f
                    val wink = two && s.independent && Random.nextFloat() < 0.12f
                    if (two && !wink) { val o = eyes[1 - i]; if (o.blinkStart < 0) { o.blinkStart = now + (if (s.independent) Random.nextLong(40) else 0L); o.doubleBlink = e.doubleBlink } }
                }
            }
            var blink = 1f
            if (e.blinkStart >= 0) {
                // v0.26: zamykanie 75 ms, zamknięte 55 ms (widać na każdym ekranie, też w skórkach), otwieranie 130 ms
                val d = (now - e.blinkStart).toFloat()
                val slow = if (emotion == 2 || state == RobotBus.ST_TIRED) 1.6f else 1f
                val c1 = 75f * slow; val c2 = c1 + 55f * slow; val c3 = c2 + 130f * slow
                blink = when {
                    d < 0 -> 1f
                    d < c1 -> 1f - d / c1
                    d < c2 -> 0f
                    d < c3 -> (d - c2) / (c3 - c2)
                    else -> { if (e.doubleBlink) { e.doubleBlink = false; e.blinkStart = now + 60 } else { e.blinkStart = -1; e.nextBlink = now + ((2000 + Random.nextLong(4000)) * 100L / s.blinkRate.coerceIn(20, 300)) }; 1f }
                }.coerceIn(0f, 1f)
                blink = blink * blink * (3f - 2f * blink)   // miękkie wejście/wyjście
            }
            e.open += (l.open - e.open) * 0.25f
            // v0.26: powieka podąża za spojrzeniem (w dół – górna powieka opada, w górę – oko szerzej)
            val lid = if (s.lidFollow) (1f - e.gy.coerceAtLeast(0f) * 0.22f + (-e.gy).coerceAtLeast(0f) * 0.06f) else 1f
            val o = (e.open * blink * lid).coerceIn(0f, 1.2f)

            // pozycja: dom albo lot
            var cx: Float; var cy: Float
            e.sc += ((if (e.flying && flyingNow) 0.55f else 1f) - e.sc) * 0.18f
            val er = r * e.sc
            if (e.flying) {
                if (flyingNow) {
                    e.x += e.vx * dt; e.y += e.vy * dt; e.spin += e.vspin * dt
                    if (e.x - er < 0) { e.x = er; e.vx = abs(e.vx) * 0.9f }
                    if (e.x + er > w) { e.x = w - er; e.vx = -abs(e.vx) * 0.9f }
                    if (e.y - er < 0) { e.y = er; e.vy = abs(e.vy) * 0.9f }
                    if (e.y + er > h) { e.y = h - er; e.vy = -abs(e.vy) * 0.9f }
                    e.vx *= 0.998f; e.vy *= 0.998f; e.vspin *= 0.99f
                } else {
                    // powrót na miejsce
                    e.x += (homeX[i] - e.x) * 0.12f; e.y += (baseY - e.y) * 0.12f; e.spin *= 0.85f
                    if (abs(e.x - homeX[i]) < 1f && abs(e.y - baseY) < 1f) e.flying = false
                }
                cx = e.x; cy = e.y
            } else {
                // całe oczy przesuwają się za wzrokiem (mocniej przy śledzeniu twarzy)
                val ls = if (s.gaze == 2 && RobotBus.faceActive()) 0.6f * (s.faceGain / 250f).coerceIn(0.5f, 1.6f) else 0.22f
                cx = homeX[i] + shakeX + e.gx * r * ls
                cy = baseY + e.gy * r * ls * 0.55f
            }

            val side = if (!two) 1f else if (i == 0) 1f else -1f
            if (use3D || useSkin) {
                // twarz 3D / skórka: zbierz dane oka, narysuje je shader po pętli
                f3.ex[i] = cx; f3.ey[i] = cy; f3.gx[i] = e.gx; f3.gy[i] = e.gy; f3.side[i] = side
                f3.eo[i] = if (e.flying) 1f else o
                pain3[i] = state == RobotBus.ST_PAIN && !e.flying
                r3[i] = er
                f3.er[i] = if (pain3[i]) 0f else er
                continue
            }
            c.save()
            if (e.flying) c.rotate(e.spin, cx, cy)
            // przycięcie do gałki: powieki nie wystają poza oko (koniec „kwadratów” przy odbijaniu)
            c.clipPath(Path().apply { addCircle(cx, cy, er * 1.32f, Path.Direction.CW) })
            if (state == RobotBus.ST_PAIN && !e.flying) painEye(c, cx, cy, er, side, col)
            else drawEye(c, cx, cy, er, if (e.flying) 1f else o, l, side, col, state, t, e)
            c.restore()
            if (!e.flying) {
                drawEyeExtras(c, cx, cy, er, state, emotion, col, t, i)
                if (s.style != 0 || abs(l.browTilt) > 0.3f) drawBrow(c, cx, cy, er, l, side, col)   // v0.36: Cyber – brwi przy złości i smutku
            }
        }
        if (use3D || useSkin) {
            f3.n = n
            f3.upperTilt = l.upperTilt; f3.lowerLift = l.lowerLift; f3.pupil = l.pupil; f3.browTilt = l.browTilt; f3.browLift = l.browLift
            f3.brows = !anyFlying && state != RobotBus.ST_SLEEP
            val speaking = state == RobotBus.ST_SPEAK || Ai.voiceLevel > 0.01f || RobotBus.mouthLevel(t) > 0.01f
            f3.mouthOn = !anyFlying && s.mouthDk2   // v0.39: wyłączone = nigdy (wcześniej wracały przy każdej mowie)
            val mw = (if (two) gap + r * 1.2f else r * 2.0f).coerceAtMost(w * 0.8f)
            f3.mcx = baseX; f3.mcy = (baseY + r * 1.55f).coerceAtMost(h - r * 0.4f)
            f3.mhw = mw / 2; f3.mhh = r * 0.3f
            f3.level = RobotBus.mouthLevel(t)
            f3.smile = when { state == RobotBus.ST_LAUGH -> 1f; emotion == 1 -> 0.8f; emotion == 2 -> -0.7f; emotion == 3 -> -0.35f; else -> 0.15f }
            f3.wow = if (emotion == 4) 0.7f else 0f
            if (Imu.samples > 0) { Imu.faceEuler(eul); f3.imuX = (-eul[0] / 40f).coerceIn(-1f, 1f); f3.imuY = (eul[1] / 35f).coerceIn(-1f, 1f) } else { f3.imuX = 0f; f3.imuY = 0f }
            f3.imuRoll = 0f
            if (useSkin && s.imuMode > 0 && (s.imuMode != 3 || s.jetPupils)) { f3.imuX = phX * 0.6f; f3.imuY = phY * 0.6f }   // v0.26: skórki – fizyka oczu zamiast myśliwca
            if (useSkin) {
                c.drawColor(Color.BLACK)
                Skins.drawFace(c, w, h, t, s.style, f3, state, emotion, col)
            } else Face3D.draw(c, w, h, t, s.style, col, f3)
            if (!useSkin) for (i in 0 until n) {
                if (pain3[i]) painEye(c, f3.ex[i], f3.ey[i], r3[i], f3.side[i], col)
                if (!eyes[i].flying) drawEyeExtras(c, f3.ex[i], f3.ey[i], r3[i], state, emotion, col, t, i)
            }
        }
        if (!anyFlying && !useSkin) drawFaceExtras(c, w, h, baseX, baseY, r, state, col, t)
        // usta LED pod oczami (opcja)
        if (s.mouthDk2 && !anyFlying && !use3D && !useSkin) {
            val mw = (if (two) gap + r * 1.4f else r * 2.2f).coerceAtMost(w * 0.9f)
            val my = (baseY + r * 1.55f).coerceAtMost(h - r * 0.35f)
            Mouth.draw(c, RectF(baseX - mw / 2, my - r * 0.22f, baseX + mw / 2, my + r * 0.22f), s.mouthStyle, t, col)
        }
        c.restore()

        // małe logo IX (branding)
        if (!preview) logo?.let {
            val lh = min(w, h) * 0.045f; val lw = lh * it.width / it.height; val m = min(w, h) * 0.03f
            bmpPaint.alpha = 110
            c.drawBitmap(it, null, RectF(w - m - lw, h - m - lh, w - m, h - m), bmpPaint)
        }
        if (running) postInvalidateOnAnimation()
    }

    private fun drawEye(c: Canvas, cx: Float, cy: Float, r: Float, o: Float, l: Look, side: Float, col: Int, state: Int, t: Float, e: Eye) {
        val px = cx + e.gx * r * 0.38f
        val py = cy + e.gy * r * 0.30f
        val ps = l.pupil
        when (RobotBus.s.style) {
            1 -> ledEye(c, cx, cy, r, px, py, ps, col)
            else -> cyberEye(c, cx, cy, r, px, py, ps, col, t)   // 0 i awaryjnie dla 3D bez GPU
        }
        drawLids(c, cx, cy, r, o, l, side, col, false)
    }

    private fun drawLids(c: Canvas, cx: Float, cy: Float, r: Float, o: Float, l: Look, side: Float, col: Int, shadow: Boolean) {
        fill.shader = null; fill.color = Color.BLACK
        val ext = r * 1.6f
        val mid = cy + r * 0.1f
        val top = mid - r * 1.15f * o
        // v0.36: oko lewe (side = 1) ma kącik wewnętrzny po prawej; + upperTilt (złość) = kącik wewnętrzny NIŻEJ.
        //        Do 0.35 znak był odwrotny – złość wyglądała jak smutek i odwrotnie.
        val tilt = -l.upperTilt * r * side
        path.reset()
        path.moveTo(cx - ext, cy - ext * 2); path.lineTo(cx + ext, cy - ext * 2)
        path.lineTo(cx + ext, top - tilt); path.lineTo(cx - ext, top + tilt); path.close()
        c.drawPath(path, fill)
        // cień pod powieką — głębia
        if (shadow && o > 0.12f) {
            fill.shader = LinearGradient(cx, top, cx, top + r * 0.35f, Color.argb(150, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            path.reset()
            path.moveTo(cx - ext, top + tilt); path.lineTo(cx + ext, top - tilt)
            path.lineTo(cx + ext, top - tilt + r * 0.35f); path.lineTo(cx - ext, top + tilt + r * 0.35f); path.close()
            c.drawPath(path, fill)
            fill.shader = null; fill.color = Color.BLACK
        }
        val closeLow = mid + r * 0.95f * o
        c.drawRect(cx - ext, closeLow, cx + ext, cy + ext * 2, fill)
        if (l.lowerLift > 0f) {
            val lift = l.lowerLift * r
            c.drawOval(RectF(cx - r * 1.35f, cy + r * 1.05f - lift, cx + r * 1.35f, cy + r * 3.2f - lift), fill)
        }
        if (o < 0.12f) {
            stroke.color = col; stroke.strokeWidth = r * 0.07f
            c.drawArc(RectF(cx - r * 0.8f, mid - r * 0.35f, cx + r * 0.8f, mid + r * 0.35f), 20f, 140f, false, stroke)
        }
    }

    /** Ból: zaciśnięte oczy „> <”. */
    private fun painEye(c: Canvas, cx: Float, cy: Float, r: Float, side: Float, col: Int) {
        stroke.color = col; stroke.strokeWidth = r * 0.16f
        val d = r * 0.55f
        path.reset()
        path.moveTo(cx - d * side, cy - d * 0.7f); path.lineTo(cx + d * 0.6f * side, cy); path.lineTo(cx - d * side, cy + d * 0.7f)
        c.drawPath(path, stroke)
    }

    /** Brwi dla stylów LED / ludzkiego / kreskówkowego. */
    private fun drawBrow(c: Canvas, cx: Float, cy: Float, r: Float, l: Look, side: Float, col: Int) {
        val y = cy - r * 1.28f - l.browLift * r
        val inner = l.browTilt * r * 0.6f
        stroke.color = col
        stroke.strokeWidth = r * 0.11f
        path.reset()
        path.moveTo(cx - r * 0.75f * side, y - inner * 0.3f)
        path.quadTo(cx, y - r * 0.18f, cx + r * 0.75f * side, y + inner)
        c.drawPath(path, stroke)
    }

    // ---------------------------------------------------------------- style

    private fun cyberEye(c: Canvas, cx: Float, cy: Float, r: Float, px: Float, py: Float, ps: Float, col: Int, t: Float) {
        fill.shader = LinearGradient(cx - r, cy - r, cx + r, cy + r,
            intArrayOf(Color.rgb(235, 238, 242), Color.rgb(90, 96, 104), Color.rgb(210, 214, 220), Color.rgb(60, 64, 70)), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill)
        fill.shader = null; fill.color = Color.rgb(6, 8, 12)
        c.drawCircle(cx, cy, r * 0.86f, fill)
        val ir = r * 0.62f
        fill.shader = RadialGradient(px, py, ir, intArrayOf(lighten(col, 0.5f), col, darken(col, 0.25f)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(px, py, ir, fill)
        fill.shader = null
        stroke.color = withAlpha(lighten(col, 0.4f), 170); stroke.strokeWidth = r * 0.035f
        val a0 = (t * 90f) % 360f
        val ring = RectF(px - ir * 0.82f, py - ir * 0.82f, px + ir * 0.82f, py + ir * 0.82f)
        c.drawArc(ring, a0, 110f, false, stroke); c.drawArc(ring, a0 + 180f, 110f, false, stroke)
        val pr = ir * 0.42f * ps
        fill.color = Color.rgb(4, 6, 10)
        c.drawCircle(px, py, pr, fill)
        fill.color = withAlpha(col, 230)
        for (k in 0..2) {
            val x0 = px - pr * 0.55f + k * pr * 0.42f
            path.reset()
            path.moveTo(x0, py + pr * 0.45f); path.lineTo(x0 + pr * 0.18f, py + pr * 0.45f)
            path.lineTo(x0 + pr * 0.48f, py - pr * 0.45f); path.lineTo(x0 + pr * 0.30f, py - pr * 0.45f); path.close()
            c.drawPath(path, fill)
        }
        fill.color = Color.argb(170, 255, 255, 255)
        c.drawCircle(px - ir * 0.38f, py - ir * 0.4f, ir * 0.11f, fill)
    }

    /** Robot LED: okrągłe diody tylko wewnątrz kształtu oka, poświata, ciemniejsza źrenica. */
    private fun ledEye(c: Canvas, cx: Float, cy: Float, r: Float, px: Float, py: Float, ps: Float, col: Int) {
        fill.shader = RadialGradient(cx, cy, r * 1.4f, withAlpha(col, 70), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * 1.4f, fill); fill.shader = null
        val rr = RectF(cx - r * 0.95f, cy - r * 0.95f, cx + r * 0.95f, cy + r * 0.95f)
        val corner = r * 0.38f
        val step = r / 6.5f; val dot = step * 0.38f
        val pr = r * 0.34f * ps
        var y = rr.top + step / 2
        while (y < rr.bottom) {
            var x = rr.left + step / 2
            while (x < rr.right) {
                if (insideRound(x, y, rr, corner)) {
                    val inPupil = abs(x - px) < pr && abs(y - py) < pr
                    // jaśniejsze diody bliżej środka — „wypukłość”
                    val dd = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy)) / r
                    fill.color = if (inPupil) darken(col, 0.85f) else lighten(darken(col, dd * 0.35f), (1f - dd).coerceIn(0f, 1f) * 0.25f)
                    c.drawCircle(x, y, dot, fill)
                }
                x += step
            }
            y += step
        }
        // odblask z kilku diod
        fill.color = Color.argb(200, 255, 255, 255)
        c.drawCircle(px - pr * 0.6f, py - pr * 0.6f, dot * 0.9f, fill)
    }

    private fun insideRound(x: Float, y: Float, rr: RectF, cr: Float): Boolean {
        if (x < rr.left || x > rr.right || y < rr.top || y > rr.bottom) return false
        val qx = when { x < rr.left + cr -> rr.left + cr; x > rr.right - cr -> rr.right - cr; else -> x }
        val qy = when { y < rr.top + cr -> rr.top + cr; y > rr.bottom - cr -> rr.bottom - cr; else -> y }
        return (x - qx) * (x - qx) + (y - qy) * (y - qy) <= cr * cr
    }

    private fun drawEyeExtras(c: Canvas, cx: Float, cy: Float, r: Float, state: Int, emotion: Int, col: Int, t: Float, idx: Int) {
        fill.shader = null
        when (state) {
            RobotBus.ST_DIZZY -> {
                stroke.color = Color.WHITE; stroke.strokeWidth = r * 0.05f
                path.reset()
                for (i in 0..120) {
                    val a = i * 0.25f + t * 6f * (if (idx == 0) 1f else -1f)
                    val rad = i / 120f * r * 0.62f
                    val x = cx + cos(a) * rad; val y = cy + sin(a) * rad
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                c.drawPath(path, stroke)
            }
            RobotBus.ST_LISTEN -> { }   // v0.26: bez kolorowych pierścieni – słuchanie widać po oczach (szerzej, większe źrenice)
            RobotBus.ST_SCAN -> {
                val y = cy + r * 0.9f * sin(t * 2.4f)
                fill.shader = LinearGradient(0f, y - r * 0.12f, 0f, y + r * 0.12f,
                    intArrayOf(Color.TRANSPARENT, withAlpha(col, 170), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
                c.drawRect(cx - r * 1.1f, y - r * 0.12f, cx + r * 1.1f, y + r * 0.12f, fill)
                fill.shader = null
            }
            RobotBus.ST_HOT -> {
                fill.color = Color.rgb(90, 200, 255)
                val p = (t * 0.5f + idx * 0.4f) % 1f
                val x = cx + r * 0.95f; val y = cy - r * 0.8f + p * r * 1.2f; val d = r * 0.11f
                path.reset(); path.moveTo(x, y - d * 1.6f); path.quadTo(x + d, y, x, y + d); path.quadTo(x - d, y, x, y - d * 1.6f)
                c.drawPath(path, fill)
            }
            RobotBus.ST_SLEEP -> if (idx == 0) {
                text.color = withAlpha(col, 200)
                for (k in 0..2) {
                    val p = ((t * 0.4f + k / 3f) % 1f)
                    text.textSize = r * (0.22f + 0.1f * k)
                    text.alpha = (255 * (1f - p)).toInt()
                    c.drawText("Z", cx + r * 0.9f + p * r * 0.5f + k * r * 0.12f, cy - r * 0.6f - p * r * 0.8f, text)
                }
                text.alpha = 255
            }
        }
        // smutek: spływająca łza
        if (emotion == 2 && state == RobotBus.ST_NONE) {
            val p = ((t * 0.35f + idx * 0.5f) % 1f)
            if (p < 0.8f) {
                fill.color = Color.argb((230 * (1f - p / 0.8f)).toInt(), 120, 190, 255)
                val x = cx + r * 0.45f; val y = cy + r * 0.75f + p * r * 1.4f; val d = r * 0.1f
                path.reset(); path.moveTo(x, y - d * 1.8f); path.quadTo(x + d, y, x, y + d); path.quadTo(x - d, y, x, y - d * 1.8f)
                c.drawPath(path, fill)
            }
        }
    }

    /** Efekty wspólne (pod oczami): mowa, ładowanie, błąd, myślenie. */
    private fun drawFaceExtras(c: Canvas, w: Float, h: Float, bx: Float, by: Float, r: Float, state: Int, col: Int, t: Float) {
        val u = min(w, h)
        val y0 = (by + r * 1.35f).coerceAtMost(h - u * 0.06f)
        when (state) {
            RobotBus.ST_SPEAK -> {
                // jedne usta: gdy „Usta na DK2” są włączone, rysuje je już Mouth (bez dublowania);
                // w przeciwnym razie przy mowie pokaż te same usta w wybranym stylu, zsynchronizowane z głosem
                if (false) {   // v0.39: usta tylko z przełącznika „Usta na DK2” – wyłączone nie pojawiają się przy mowie
                    val mw = r * 2.2f
                    Mouth.draw(c, RectF(bx - mw / 2, y0 - r * 0.22f, bx + mw / 2, y0 + r * 0.22f), RobotBus.s.mouthStyle, t, col)
                }
            }
            RobotBus.ST_CHARGING -> {
                val bw = u * 0.22f; val bh = u * 0.09f; val x = bx - bw / 2; val y = y0 - bh / 2
                stroke.color = Color.WHITE; stroke.strokeWidth = u * 0.007f
                c.drawRoundRect(RectF(x, y, x + bw, y + bh), bh * 0.2f, bh * 0.2f, stroke)
                fill.color = Color.rgb(52, 199, 89)
                c.drawRect(x + bw * 0.06f, y + bh * 0.15f, x + bw * 0.06f + (bw * 0.88f) * ((t * 0.5f) % 1f), y + bh * 0.85f, fill)
                fill.color = Color.WHITE
                c.drawRect(x + bw, y + bh * 0.3f, x + bw + bw * 0.05f, y + bh * 0.7f, fill)
            }
            RobotBus.ST_ERROR -> {
                text.color = Color.rgb(255, 69, 58); text.textSize = u * 0.06f
                if ((t * 2).toInt() % 2 == 0) c.drawText("BŁĄD", bx, y0 + text.textSize * 0.35f, text)
            }
            RobotBus.ST_THINK -> {
                fill.color = col
                for (k in 0..2) {
                    val a = ((sin(t * 4f - k * 0.8f) + 1f) / 2f)
                    fill.alpha = (80 + 175 * a).toInt()
                    c.drawCircle(bx + (k - 1) * u * 0.055f, y0, u * 0.016f, fill)
                }
                fill.alpha = 255
            }
            RobotBus.ST_HOT -> {
                text.color = Color.rgb(255, 120, 80); text.textSize = u * 0.045f
                c.drawText("%.0f °C".format(Imu.temp), bx, y0 + text.textSize * 0.35f, text)
            }
        }
    }

    // ---------------------------------------------------------------- kolory

    private fun lighten(c: Int, f: Float) = Color.rgb(
        (Color.red(c) + (255 - Color.red(c)) * f).toInt(), (Color.green(c) + (255 - Color.green(c)) * f).toInt(), (Color.blue(c) + (255 - Color.blue(c)) * f).toInt())
    private fun darken(c: Int, f: Float) = Color.rgb((Color.red(c) * (1 - f)).toInt().coerceAtLeast(0), (Color.green(c) * (1 - f)).toInt().coerceAtLeast(0), (Color.blue(c) * (1 - f)).toInt().coerceAtLeast(0))
    private fun withAlpha(c: Int, a: Int) = Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
}
