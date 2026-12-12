package design.ix.imudisplaypro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import kotlin.math.log10

/**
 * Silnik twarzy 3D (GPU, AGSL) — iX AI Software.
 * Style 3D: Obiektyw, Pixar, Hologram, Ludzkie. Każdy z własnym startem, dźwiękami i motywem brzucha.
 * Głębia: „okno 3D” (kamera śledzi głowę widza), paralaksa z IMU, światło otoczenia z czujnika telefonu.
 */
object Face3D {
    /** Indeksy w RobotBus.STYLES: 0 Cyber iX, 1 Robot LED (2D), 2..5 — style 3D. */
    const val FIRST = 2
    val NAMES = listOf("Obiektyw 3D", "Pixar 3D", "Hologram 3D", "Ludzkie 3D")
    val IRIS = listOf("Kolor robota", "Niebieski", "Zielony", "Brązowy", "Szary", "Bursztyn")
    private val IRIS_RGB = arrayOf(
        floatArrayOf(0f, 0f, 0f), floatArrayOf(0.25f, 0.55f, 0.95f), floatArrayOf(0.3f, 0.7f, 0.4f),
        floatArrayOf(0.45f, 0.27f, 0.12f), floatArrayOf(0.5f, 0.56f, 0.62f), floatArrayOf(0.95f, 0.62f, 0.15f))

    fun is3D(style: Int) = style in FIRST..FIRST + 3 && supported()
    fun supported() = Build.VERSION.SDK_INT >= 33

    @Volatile var error = ""
    private var src = ""
    private var shader: Any? = null
    private val paint = Paint()

    // animacja startu
    @Volatile private var introStart = 0L
    fun intro() { introStart = System.currentTimeMillis() }
    fun introProgress(): Float = if (introStart == 0L) 1f else ((System.currentTimeMillis() - introStart) / 1800f).coerceIn(0f, 1f)

    // światło otoczenia
    @Volatile var ambient = 0.7f
    private var lightOn = false
    private var sm: SensorManager? = null
    private val lightL = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val lux = e.values[0]
            val a = (log10(lux + 1f) / 3f).coerceIn(0f, 1f)
            ambient += (a - ambient) * 0.2f
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    fun init(c: Context) {
        if (src.isEmpty()) src = try { c.resources.openRawResource(R.raw.face3d).bufferedReader().use { it.readText() } } catch (e: Exception) { error = "brak shadera: ${e.message}"; "" }
        if (sm == null) sm = c.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        updateLight()
    }

    fun updateLight() {
        val m = sm ?: return
        val want = RobotBus.s.f3Ambient
        if (want && !lightOn) {
            m.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { m.registerListener(lightL, it, SensorManager.SENSOR_DELAY_NORMAL); lightOn = true }
        } else if (!want && lightOn) { m.unregisterListener(lightL); lightOn = false; ambient = 0.7f }
    }

    // wygładzony punkt widzenia (okno 3D + paralaksa)
    private var vx = 0f; private var vy = 0f

    /** Dane jednej klatki przygotowane przez EyesView. */
    class Frame {
        val ex = FloatArray(2); val ey = FloatArray(2); val er = FloatArray(2); val eo = FloatArray(2)
        val gx = FloatArray(2); val gy = FloatArray(2); val side = floatArrayOf(1f, -1f)
        var n = 1
        var upperTilt = 0f; var lowerLift = 0f; var pupil = 1f; var browTilt = 0f; var browLift = 0f
        var brows = true
        var mouthOn = false; var mcx = 0f; var mcy = 0f; var mhw = 0f; var mhh = 0f
        var level = 0f; var smile = 0f; var wow = 0f
        var imuX = 0f; var imuY = 0f; var imuRoll = 0f
    }

    private fun create(): Any? {
        if (shader != null || error.isNotEmpty() || src.isEmpty() || !supported()) return shader
        shader = try { RuntimeShader(src) } catch (e: Exception) { error = e.message ?: "błąd shadera"; HmdBus.log("Face3D: $error"); null }
        return shader
    }

    /** Rysuje twarz 3D na całym obszarze (w, h). Zwraca false, gdy GPU/shader niedostępne. */
    fun draw(c: Canvas, w: Float, h: Float, t: Float, style: Int, col: Int, f: Frame): Boolean {
        if (!supported()) return false
        val sh = create() as? RuntimeShader ?: return false
        return try { drawWith(sh, c, w, h, t, style, col, f); true }
        catch (e: Exception) { error = e.message ?: "błąd shadera"; HmdBus.log("Face3D: $error"); false }
    }

    private fun drawWith(sh: RuntimeShader, c: Canvas, w: Float, h: Float, t: Float, style: Int, col: Int, f: Frame) {
        val s = RobotBus.s
        // punkt widzenia: twarz widza (okno 3D) + ruch głowy robota (IMU)
        var tx = f.imuX * s.f3Parallax / 100f
        var ty = f.imuY * s.f3Parallax / 100f
        if (RobotBus.faceActive()) { tx += RobotBus.faceX; ty += RobotBus.faceY }
        vx += (tx.coerceIn(-1f, 1f) - vx) * 0.12f; vy += (ty.coerceIn(-1f, 1f) - vy) * 0.12f
        val irisIdx = s.f3Iris.coerceIn(0, IRIS_RGB.size - 1)
        val ir = if (irisIdx == 0) floatArrayOf(Color.red(col) / 255f, Color.green(col) / 255f, Color.blue(col) / 255f) else IRIS_RGB[irisIdx]
        sh.setFloatUniform("uRes", w, h)
        sh.setFloatUniform("uTime", t)
        sh.setFloatUniform("uStyle", (style - FIRST).toFloat())
        sh.setFloatUniform("uIntro", introProgress())
        sh.setFloatUniform("uCol", Color.red(col) / 255f, Color.green(col) / 255f, Color.blue(col) / 255f)
        sh.setFloatUniform("uIris", ir[0], ir[1], ir[2])
        sh.setFloatUniform("uE0", f.ex[0], f.ey[0], f.er[0], f.eo[0])
        if (f.n > 1) sh.setFloatUniform("uE1", f.ex[1], f.ey[1], f.er[1], f.eo[1]) else sh.setFloatUniform("uE1", 0f, 0f, 0f, 0f)
        sh.setFloatUniform("uGaze", f.gx[0], f.gy[0], f.gx[1], f.gy[1])
        sh.setFloatUniform("uLook", f.upperTilt, f.lowerLift, f.pupil, f.browTilt)
        sh.setFloatUniform("uMisc", f.browLift, f.side[0], f.side[1], if (f.brows) 1f else 0f)
        sh.setFloatUniform("uMouth", f.mcx, f.mcy, f.mhw, f.mhh)
        sh.setFloatUniform("uMouth2", f.level, f.smile, if (f.mouthOn) 1f else 0f, f.wow)
        sh.setFloatUniform("uView", vx, vy, s.f3Depth / 100f, s.f3Gloss / 100f)
        sh.setFloatUniform("uEnv", if (s.f3Ambient) ambient else 0.7f, s.f3Realism / 100f, 0f, 0f)
        paint.shader = sh
        c.drawRect(-w * 0.5f, -h * 0.5f, w * 1.5f, h * 1.5f, paint)
    }

    // ------------------------------------------------------------------ dźwięki stylu

    fun startSound(style: Int) {
        when (style - FIRST) {
            0 -> SoundFx.play(SoundFx.LENS_START)
            1 -> SoundFx.play(SoundFx.PIXAR_START)
            2 -> SoundFx.play(SoundFx.HOLO_START)
            3 -> SoundFx.play(SoundFx.HUMAN_START)
        }
    }

    fun emotionSound(style: Int) {
        when (style - FIRST) {
            0 -> SoundFx.play(SoundFx.LENS_EMO, 0.7f)
            1 -> SoundFx.play(SoundFx.PIXAR_EMO, 0.7f)
            2 -> SoundFx.play(SoundFx.HOLO_EMO, 0.7f)
            3 -> SoundFx.play(SoundFx.HUMAN_EMO, 0.6f)
        }
    }
}
