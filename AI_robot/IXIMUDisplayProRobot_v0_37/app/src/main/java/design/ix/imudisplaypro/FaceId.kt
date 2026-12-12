package design.ix.imudisplaypro

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * Rozpoznawanie właściciela (offline, bez bibliotek): wycinek twarzy 64×64 → histogramy LBP (4×4 komórki)
 * → porównanie z nauczonymi próbkami. To wygoda i zabawa, nie zabezpieczenie (zdjęcie może je oszukać). — iX AI Software
 */
object FaceId {
    private const val SAMPLES = 10
    private val samples = ArrayList<FloatArray>()
    @Volatile var learning = 0            // ile próbek jeszcze zebrać
    @Volatile var verifying = false
    /** v0.36: Face ID zbiera próbki (nauka albo skan) – wtedy działa też stary wykrywacz twarzy. */
    fun busy() = learning > 0 || verifying
    private val probe = ArrayList<FloatArray>()
    @Volatile var lastFaceAt = 0L
    var strict = 150                       // % progu (więcej = łagodniej)
    private var thr = 0f
    private var ctx: Context? = null
    private val main = Handler(Looper.getMainLooper())

    fun init(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext
        val sp = c.getSharedPreferences("ix_face", Context.MODE_PRIVATE)
        strict = sp.getInt("strict", 150)
        val n = sp.getInt("n", 0)
        for (i in 0 until n) sp.getString("s$i", null)?.let { samples.add(decode(it)) }
        thr = sp.getFloat("thr", 0f)
    }

    fun enrolled() = samples.size >= 4
    fun count() = samples.size

    fun startLearning() { samples.clear(); learning = SAMPLES; LockBus.msg("Patrz w aparat — uczę się twarzy…") }

    fun forget() { samples.clear(); thr = 0f; save() }

    private fun save() {
        val e = ctx?.getSharedPreferences("ix_face", Context.MODE_PRIVATE)?.edit() ?: return
        e.clear().putInt("n", samples.size).putFloat("thr", thr).putInt("strict", strict)
        samples.forEachIndexed { i, s -> e.putString("s$i", encode(s)) }
        e.apply()
    }

    fun saveStrict() { ctx?.getSharedPreferences("ix_face", Context.MODE_PRIVATE)?.edit()?.putInt("strict", strict)?.apply() }

    /** Wywoływane przez FaceTracker dla każdej wykrytej twarzy (obraz w odcieniach szarości). */
    fun onFace(gray: Bitmap, midX: Float, midY: Float, eyeDist: Float) {
        lastFaceAt = System.currentTimeMillis()
        if (learning <= 0 && !verifying) return
        val d = descriptor(gray, midX, midY, eyeDist) ?: return
        if (learning > 0) {
            samples.add(d); learning--
            if (learning == 0) {
                // próg z rozrzutu własnych próbek
                var sum = 0f; var n = 0
                for (i in samples.indices) for (j in i + 1 until samples.size) { sum += chi(samples[i], samples[j]); n++ }
                thr = if (n > 0) sum / n else 1f
                save()
                main.post { LockBus.msg("Twarz zapamiętana ✓ (${samples.size} próbek)"); SoundFx.play(SoundFx.INFO) }
            }
        } else if (verifying) synchronized(probe) { probe.add(d) }
    }

    fun beginVerify() { synchronized(probe) { probe.clear() }; verifying = true }

    /** Wynik: 1 właściciel, 0 obcy, -1 brak twarzy. */
    fun endVerify(): Int {
        verifying = false
        val p = synchronized(probe) { ArrayList(probe) }
        if (p.isEmpty() || samples.isEmpty()) return -1
        val ds = p.map { q -> samples.minOf { chi(q, it) } }.sorted()
        val med = ds[ds.size / 2]
        val limit = thr * strict / 100f
        HmdBus.log("FaceID: odległość %.3f, próg %.3f".format(med, limit))
        return if (med <= limit) 1 else 0
    }

    // ---- deskryptor LBP
    private val px = IntArray(64 * 64)
    private fun descriptor(g: Bitmap, mx: Float, my: Float, ed: Float): FloatArray? {
        val side = (ed * 2.4f).toInt()
        val x0 = (mx - side / 2f).toInt(); val y0 = (my - side * 0.38f).toInt()
        if (side < 24 || x0 < 0 || y0 < 0 || x0 + side > g.width || y0 + side > g.height) return null
        val crop = Bitmap.createScaledBitmap(Bitmap.createBitmap(g, x0, y0, side, side), 64, 64, true)
        crop.getPixels(px, 0, 64, 0, 0, 64, 64)
        val lum = IntArray(64 * 64) { Color.red(px[it]) }
        // wyrównanie histogramu (odporność na światło)
        val hist = IntArray(256); lum.forEach { hist[it]++ }
        val cdf = IntArray(256); var acc = 0
        for (i in 0..255) { acc += hist[i]; cdf[i] = acc }
        for (i in lum.indices) lum[i] = cdf[lum[i]] * 255 / lum.size
        val out = FloatArray(16 * 59)
        for (y in 1 until 63) for (x in 1 until 63) {
            val c = lum[y * 64 + x]
            var code = 0; var bit = 0
            for ((dx, dy) in NB) { if (lum[(y + dy) * 64 + x + dx] >= c) code = code or (1 shl bit); bit++ }
            val cell = (y * 4 / 64) * 4 + (x * 4 / 64)
            out[cell * 59 + UNI[code]] += 1f
        }
        for (cell in 0 until 16) { var s = 0f; for (k in 0 until 59) s += out[cell * 59 + k]; if (s > 0) for (k in 0 until 59) out[cell * 59 + k] /= s }
        crop.recycle()
        return out
    }

    private val NB = arrayOf(-1 to -1, 0 to -1, 1 to -1, 1 to 0, 1 to 1, 0 to 1, -1 to 1, -1 to 0)
    private val UNI = IntArray(256).also { t ->
        var idx = 0
        for (i in 0 until 256) {
            var tr = 0; for (b in 0 until 8) if (((i shr b) and 1) != ((i shr ((b + 1) % 8)) and 1)) tr++
            t[i] = if (tr <= 2) idx++ else 58
        }
    }

    private fun chi(a: FloatArray, b: FloatArray): Float { var s = 0f; for (i in a.indices) { val p = a[i] + b[i]; if (p > 0f) { val d = a[i] - b[i]; s += d * d / p } }; return s / 16f }

    private fun encode(a: FloatArray): String { val bb = ByteBuffer.allocate(a.size * 4).order(ByteOrder.LITTLE_ENDIAN); a.forEach { bb.putFloat(it) }; return Base64.encodeToString(bb.array(), Base64.NO_WRAP) }
    private fun decode(s: String): FloatArray { val bb = ByteBuffer.wrap(Base64.decode(s, Base64.NO_WRAP)).order(ByteOrder.LITTLE_ENDIAN); return FloatArray(bb.remaining() / 4) { bb.float } }
}

/** Blokada robota twarzą: skan od dołu do góry, potem „WŁAŚCICIEL” albo „OBCY / NIEZNANY”. */
object LockBus {
    const val IDLE = 0; const val SCAN = 1; const val OWNER = 2; const val STRANGER = 3; const val NOFACE = 4
    @Volatile var locked = false
    @Volatile var phase = IDLE
    @Volatile var phaseAt = 0L
    @Volatile var note = ""; @Volatile var noteAt = 0L
    var autoMin = 0                        // automatyczna blokada po N min bez dotyku brzucha (0 = wył.)
    @Volatile var lastTouch = System.currentTimeMillis()
    private val main = Handler(Looper.getMainLooper())

    fun msg(t: String) { note = t; noteAt = System.currentTimeMillis(); RobotBus.say(t, 3000) }

    fun lock() {
        if (!FaceId.enrolled()) { msg("Najpierw naucz robota swojej twarzy (Ustawienia → Twarz i blokada)"); return }
        locked = true; phase = IDLE; phaseAt = System.currentTimeMillis()
        SoundFx.play(SoundFx.SERVO, 0.6f); RobotBus.say("Zablokowano. Pokaż twarz, aby odblokować.", 3000)
    }

    /** Skan twarzy (do odblokowania albo pytanie „kim jestem?”). */
    fun scan(onDone: ((Int) -> Unit)? = null) {
        if (phase == SCAN) return
        phase = SCAN; phaseAt = System.currentTimeMillis()
        FaceId.beginVerify(); SoundFx.play(SoundFx.SCAN, 0.7f)
        main.postDelayed({
            val r = FaceId.endVerify()
            phase = when (r) { 1 -> OWNER; 0 -> STRANGER; else -> NOFACE }; phaseAt = System.currentTimeMillis()
            when (r) {
                1 -> { SoundFx.play(SoundFx.WAKE); RobotBus.flashEmotion(1, 3000); RobotBus.say("Witaj, właścicielu!", 2500); main.postDelayed({ locked = false; phase = IDLE }, 1600) }
                0 -> { SoundFx.play(SoundFx.ALERT); RobotBus.flashEmotion(3, 3000); RobotBus.say("Obcy! Nie znam cię.", 2500); main.postDelayed({ phase = IDLE }, 2500) }
                else -> { RobotBus.say("Nie widzę twarzy", 2000); main.postDelayed({ phase = IDLE }, 1800) }
            }
            onDone?.invoke(r)
        }, 2600)
    }

    fun touched() { lastTouch = System.currentTimeMillis() }
    /** v0.36: odblokowanie bez twarzy (przytrzymanie 3 s, przycisk w menu, „odblokuj się”). */
    fun unlock() { locked = false; phase = IDLE; SoundFx.play(SoundFx.WAKE, 0.6f); RobotBus.say("Odblokowano", 1500) }
    fun checkAuto() { if (!locked && autoMin > 0 && FaceId.enrolled() && System.currentTimeMillis() - lastTouch > autoMin * 60_000L) lock() }

    // ---- grafika blokady / skanu (wspólna dla brzucha i oczu)
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) }
    private val path = Path()

    fun showOverlay() = locked || phase != IDLE

    fun draw(c: Canvas, w: Float, h: Float, t: Float, col: Int) {
        val now = System.currentTimeMillis()
        val k = ((now - phaseAt) / 2600f).coerceIn(0f, 1f)
        val res = when (phase) { OWNER -> Color.rgb(80, 255, 150); STRANGER -> Color.rgb(255, 70, 60); else -> col }
        f.color = Color.argb(locked.let { if (it) 235 else 170 }, 3, 6, 12); c.drawRect(0f, 0f, w, h, f)
        val fw = min(w, h) * 0.42f; val fh = fw * 1.3f
        val cx = w / 2; val cy = h * 0.45f
        val box = RectF(cx - fw / 2, cy - fh / 2, cx + fw / 2, cy + fh / 2)
        // narożniki ramki
        st.color = res; st.strokeWidth = fw * 0.02f
        val L = fw * 0.16f
        for ((x, y, sx, sy) in listOf(Quad(box.left, box.top, 1f, 1f), Quad(box.right, box.top, -1f, 1f), Quad(box.left, box.bottom, 1f, -1f), Quad(box.right, box.bottom, -1f, -1f))) {
            c.drawLine(x, y, x + sx * L, y, st); c.drawLine(x, y, x, y + sy * L, st)
        }
        // siatka twarzy (owal, oczy, nos, usta)
        st.strokeWidth = fw * 0.006f; st.color = Color.argb(150, Color.red(res), Color.green(res), Color.blue(res))
        val ov = RectF(cx - fw * 0.34f, cy - fh * 0.38f, cx + fw * 0.34f, cy + fh * 0.4f)
        c.drawOval(ov, st)
        for (j in 1..5) { val yy = ov.top + ov.height() * j / 6f; val ww = ov.width() / 2 * kotlin.math.sqrt(1f - ((yy - ov.centerY()) / (ov.height() / 2)).let { it * it }); c.drawLine(cx - ww, yy, cx + ww, yy, st) }
        for (j in -2..2) { path.reset(); path.moveTo(cx + j * fw * 0.12f, ov.top + 4); path.quadTo(cx + j * fw * 0.17f, cy, cx + j * fw * 0.12f, ov.bottom - 4); c.drawPath(path, st) }
        c.drawOval(RectF(cx - fw * 0.2f, cy - fh * 0.12f, cx - fw * 0.06f, cy - fh * 0.06f), st)
        c.drawOval(RectF(cx + fw * 0.06f, cy - fh * 0.12f, cx + fw * 0.2f, cy - fh * 0.06f), st)
        c.drawLine(cx, cy - fh * 0.05f, cx - fw * 0.03f, cy + fh * 0.08f, st)
        c.drawArc(RectF(cx - fw * 0.13f, cy + fh * 0.1f, cx + fw * 0.13f, cy + fh * 0.2f), 20f, 140f, false, st)
        if (phase == SCAN) {
            // linia skanu od dołu do góry
            val y = box.bottom - box.height() * k
            f.shader = LinearGradient(0f, y, 0f, y + fh * 0.18f, Color.argb(160, Color.red(col), Color.green(col), Color.blue(col)), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRect(box.left, y, box.right, (y + fh * 0.18f).coerceAtMost(box.bottom), f); f.shader = null
            st.color = Color.WHITE; st.strokeWidth = fw * 0.012f; c.drawLine(box.left, y, box.right, y, st)
            for (q in 0 until 14) { val px = box.left + ((q * 0.37f + t * 0.9f) % 1f) * box.width(); f.color = col; c.drawCircle(px, y + sin(t * 9f + q) * 4f, fw * 0.008f, f) }
        }
        txt.textSize = min(w, h) * 0.07f; txt.color = res
        val title = when (phase) {
            SCAN -> "SKANOWANIE ${(k * 100).toInt()}%"
            OWNER -> "WŁAŚCICIEL ✓"
            STRANGER -> "OBCY · NIEZNANY"
            NOFACE -> "BRAK TWARZY"
            else -> if (locked) "ZABLOKOWANY" else ""
        }
        c.drawText(title, w / 2, box.bottom + min(w, h) * 0.11f, txt)
        if (phase == IDLE && locked) {
            txt.textSize = min(w, h) * 0.04f; txt.color = Color.argb((150 + 100 * sin(t * 3f)).toInt().coerceIn(0, 255), 220, 230, 245)
            c.drawText("Dotknij i spójrz w aparat telefonu", w / 2, box.bottom + min(w, h) * 0.18f, txt)
        }
        if (phase == STRANGER && (t * 6).toInt() % 2 == 0) { f.color = Color.argb(40, 255, 0, 0); c.drawRect(0f, 0f, w, h, f) }
    }
    private data class Quad(val a: Float, val b: Float, val c: Float, val d: Float)
}

/** Zdjęcie przednim aparatem (odliczanie 3-2-1, błysk), zapis do Obrazy/iX AI Software. */
object Photo {
    @Volatile var countdownAt = 0L
    @Volatile var flashAt = 0L
    private val main = Handler(Looper.getMainLooper())

    fun active() = System.currentTimeMillis() - countdownAt < 3600 || System.currentTimeMillis() - flashAt < 500

    fun take(c: Context, front: Boolean = true) {
        if (c.checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) { RobotBus.say("Brak zgody na aparat", 2000); return }
        countdownAt = System.currentTimeMillis()
        RobotBus.say("Uśmiech! 3… 2… 1…", 3000)
        main.postDelayed({ capture(c.applicationContext, front) }, 3000)
    }

    @SuppressLint("MissingPermission")
    private fun capture(c: Context, front: Boolean) {
        FaceTracker.current?.stop()
        val cm = c.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val want = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == want } ?: return
        val ch = cm.getCameraCharacteristics(id)
        val sizes = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(ImageFormat.JPEG) ?: return
        val size = sizes.filter { it.width <= 4000 }.maxByOrNull { it.width * it.height } ?: sizes[0]
        val orient = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val th = HandlerThread("iX-Photo").also { it.start() }; val h = Handler(th.looper)
        val jpeg = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 1)
        val prev = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 2)
        prev.setOnImageAvailableListener({ r -> try { r.acquireLatestImage()?.close() } catch (_: Exception) {} }, h)
        fun done(dev: CameraDevice?) {
            try { dev?.close() } catch (_: Exception) {}
            jpeg.close(); prev.close(); th.quitSafely()
            main.postDelayed({ FaceTracker.current?.start() }, 400)
        }
        jpeg.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            val buf = img.planes[0].buffer; val bytes = ByteArray(buf.remaining()); buf.get(bytes); img.close()
            save(c, bytes)
        }, h)
        try {
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) {
                    @Suppress("DEPRECATION")
                    d.createCaptureSession(listOf(jpeg.surface, prev.surface), object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            try {
                                val pr = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(prev.surface) }
                                s.setRepeatingRequest(pr.build(), null, h)
                                h.postDelayed({
                                    try {
                                        val cr = d.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                            addTarget(jpeg.surface); set(CaptureRequest.JPEG_ORIENTATION, orient); set(CaptureRequest.JPEG_QUALITY, 95.toByte())
                                        }
                                        flashAt = System.currentTimeMillis()
                                        s.capture(cr.build(), object : CameraCaptureSession.CaptureCallback() {
                                            override fun onCaptureCompleted(ss: CameraCaptureSession, req: CaptureRequest, res: android.hardware.camera2.TotalCaptureResult) { h.postDelayed({ done(d) }, 600) }
                                        }, h)
                                    } catch (e: Exception) { HmdBus.log("Zdjęcie: ${e.message}"); done(d) }
                                }, 900)
                            } catch (e: Exception) { HmdBus.log("Zdjęcie: ${e.message}"); done(d) }
                        }
                        override fun onConfigureFailed(s: CameraCaptureSession) { done(d) }
                    }, h)
                }
                override fun onDisconnected(d: CameraDevice) { done(d) }
                override fun onError(d: CameraDevice, e: Int) { HmdBus.log("Zdjęcie: aparat błąd $e"); done(d) }
            }, h)
        } catch (e: Exception) { HmdBus.log("Zdjęcie: ${e.message}"); done(null) }
    }

    private fun save(c: Context, bytes: ByteArray) {
        try {
            val name = "X_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".jpg"
            if (Build.VERSION.SDK_INT >= 29) {
                val v = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/iX AI Software")
                }
                val uri = c.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return
                c.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            }
            main.post { RobotBus.say("Zdjęcie zapisane 📷", 2500); SoundFx.play(SoundFx.LENS_START, 0.7f) }
        } catch (e: Exception) { HmdBus.log("Zdjęcie: ${e.message}") }
    }

    fun draw(c: Canvas, w: Float, h: Float) {
        val now = System.currentTimeMillis()
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD; color = Color.WHITE; textSize = min(w, h) * 0.4f }
        val left = 3 - ((now - countdownAt) / 1000).toInt()
        if (left in 1..3) { p.alpha = (255 * (1f - ((now - countdownAt) % 1000) / 1000f)).toInt(); c.drawText("$left", w / 2, h / 2 + p.textSize * 0.35f, p) }
        val fl = now - flashAt
        if (fl in 0..450) { c.drawColor(Color.argb((255 * (1f - fl / 450f)).toInt(), 255, 255, 255)) }
    }
    @Suppress("unused") private fun unused(x: Float) = abs(x)
}
