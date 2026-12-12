package design.ix.imudisplaypro

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.PointF
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.FaceDetector
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.WindowManager

/**
 * Śledzenie twarzy przednią kamerą telefonu (offline, bez bibliotek) — iX AI Software.
 * Mały obraz 320×240 → android.media.FaceDetector ~5 razy/s → RobotBus.faceX / faceY.
 */
class FaceTracker(private val ctx: Context) {
    companion object { @Volatile var current: FaceTracker? = null }

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var sensorOrientation = 270
    private var lastProcess = 0L
    @Volatile private var running = false

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        current = this
        if (ctx.checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            RobotBus.faceStatus = "brak zgody na aparat"; return
        }
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = try {
            cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT }
        } catch (_: Exception) { null }
        if (id == null) { RobotBus.faceStatus = "brak przedniego aparatu"; return }
        sensorOrientation = cm.getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
        running = true
        val t = HandlerThread("iX-Face").also { it.start() }; thread = t
        val h = Handler(t.looper); handler = h
        val r = ImageReader.newInstance(320, 240, ImageFormat.YUV_420_888, 2); reader = r
        r.setOnImageAvailableListener({ rd ->
            val img = try { rd.acquireLatestImage() } catch (_: Exception) { null } ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                // v0.36: z wzrokiem MediaPipe ~12 klatek/s, sam stary wykrywacz 5/s
                val period = if (VisionCfg.on && Vision.ready()) 80L else 200L
                if (now - lastProcess >= period) { lastProcess = now; process(img) }
            } catch (e: Exception) { RobotBus.faceStatus = "błąd: ${e.message}" }
            finally { img.close() }
        }, h)
        try {
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) {
                    if (!running) { d.close(); return }
                    device = d
                    @Suppress("DEPRECATION")
                    d.createCaptureSession(listOf(r.surface), object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            session = s
                            try {
                                val rb = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW); rb.addTarget(r.surface)
                                s.setRepeatingRequest(rb.build(), null, h)
                                RobotBus.faceStatus = "szukam twarzy…"
                            } catch (e: Exception) { RobotBus.faceStatus = "błąd: ${e.message}" }
                        }
                        override fun onConfigureFailed(s: CameraCaptureSession) { RobotBus.faceStatus = "błąd konfiguracji aparatu" }
                    }, h)
                }
                override fun onDisconnected(d: CameraDevice) { d.close(); RobotBus.faceStatus = "aparat zajęty" }
                override fun onError(d: CameraDevice, error: Int) { d.close(); RobotBus.faceStatus = "aparat: błąd $error" }
            }, h)
        } catch (e: Exception) { RobotBus.faceStatus = "błąd: ${e.message}"; stop() }
    }

    fun stop() {
        running = false
        try { session?.close() } catch (_: Exception) {}
        try { device?.close() } catch (_: Exception) {}
        try { reader?.close() } catch (_: Exception) {}
        session = null; device = null; reader = null
        thread?.quitSafely(); thread = null; handler = null
        RobotBus.faceStatus = "wyłączone"
    }

    private var pixels = IntArray(0)
    private val faces = arrayOfNulls<FaceDetector.Face>(1)
    private val mid = PointF()

    // v0.26: ruch w kadrze (ktoś przechodzi, nawet bez twarzy) – siatka 16×12 jasności, różnica klatek
    private val grid = FloatArray(16 * 12); private val gridPrev = FloatArray(16 * 12); private var gridOk = false

    private var color = IntArray(0)

    private fun process(img: android.media.Image) {
        val y = img.planes[0].buffer; val stride = img.planes[0].rowStride; val w = img.width; val h = img.height
        if (pixels.size != w * h) { pixels = IntArray(w * h); color = IntArray(w * h) }
        run {
            for (gy in 0 until 12) for (gx in 0 until 16) {
                var sum = 0; var k = 0
                val y0 = gy * h / 12; val x0 = gx * w / 16
                var yy = y0; while (yy < y0 + h / 12) { var xx = x0; while (xx < x0 + w / 16) { sum += y.get(yy * stride + xx).toInt() and 0xFF; k++; xx += 4 }; yy += 4 }
                grid[gy * 16 + gx] = if (k > 0) sum / k.toFloat() else 0f
            }
            if (gridOk) {
                var e = 0f; var cx = 0f; var cy = 0f
                for (i in grid.indices) { val d = kotlin.math.abs(grid[i] - gridPrev[i]); if (d > 18f) { e += d; cx += (i % 16 + 0.5f) / 16f * d; cy += (i / 16 + 0.5f) / 12f * d } }
                if (e > 600f) {   // wyraźny ruch: środek ruchu → obrót jak obraz twarzy (pion + lustro)
                    var u = cx / e - 0.5f; var v = cy / e - 0.5f
                    @Suppress("DEPRECATION")
                    val rot0 = when ((ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation) {
                        Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0 }
                    when ((sensorOrientation + rot0) % 360) { 90 -> { val t = u; u = -v; v = t }; 180 -> { u = -u; v = -v }; 270 -> { val t = u; u = v; v = -t } }
                    u = -u
                    var mx = (u * 2f).coerceIn(-1f, 1f); if (RobotBus.s.faceMirror) mx = -mx
                    RobotBus.motionX = mx; RobotBus.motionAt = System.currentTimeMillis()
                }
            }
            System.arraycopy(grid, 0, gridPrev, 0, grid.size); gridOk = true
        }
        for (row in 0 until h) {
            val base = row * stride
            for (col in 0 until w) {
                val v = y.get(base + col).toInt() and 0xFF
                pixels[row * w + col] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
        }
        val src = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        // v0.36: WZROK – kolorowy obraz (YUV → RGB) do MediaPipe
        var handled = false
        if (VisionCfg.on) try {
            val u = img.planes[1].buffer; val v = img.planes[2].buffer
            val uvRow = img.planes[1].rowStride; val uvPix = img.planes[1].pixelStride
            for (row in 0 until h) {
                val yb = row * stride; val ub = (row shr 1) * uvRow
                for (col in 0 until w) {
                    val yy = (y.get(yb + col).toInt() and 0xFF) - 16
                    val o = ub + (col shr 1) * uvPix
                    val uu = (u.get(o).toInt() and 0xFF) - 128; val vv = (v.get(o).toInt() and 0xFF) - 128
                    val yc = 1192 * yy.coerceAtLeast(0)
                    val r = ((yc + 1634 * vv) shr 10).coerceIn(0, 255)
                    val g = ((yc - 833 * vv - 400 * uu) shr 10).coerceIn(0, 255)
                    val b = ((yc + 2066 * uu) shr 10).coerceIn(0, 255)
                    color[row * w + col] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
            val csrc = Bitmap.createBitmap(color, w, h, Bitmap.Config.ARGB_8888)
            @Suppress("DEPRECATION")
            val rotC = when ((ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation) {
                Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0 }
            val mc = Matrix().apply { postRotate(((sensorOrientation + rotC) % 360).toFloat()); postScale(-1f, 1f) }
            val cup = Bitmap.createBitmap(csrc, 0, 0, w, h, mc, false)
            handled = Vision.process(ctx, cup)
            csrc.recycle(); cup.recycle()
        } catch (e: Throwable) { Vision.error = "aparat: ${e.message}" }
        // Face ID potrzebuje starego wykrywacza (tak uczył się twarzy) – tylko podczas nauki / skanu
        if (handled && !FaceId.busy()) { src.recycle(); return }
        // obrót do pionu (przedni aparat) + lustro
        @Suppress("DEPRECATION")
        val rot = when ((ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation) {
            Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0
        }
        val deg = (sensorOrientation + rot) % 360
        val m = Matrix().apply { postRotate(deg.toFloat()); postScale(-1f, 1f) }
        val up = Bitmap.createBitmap(src, 0, 0, w, h, m, false)
        val ew = up.width and 0x7FFFFFFE
        val rgb = Bitmap.createBitmap(up, 0, 0, ew, up.height).copy(Bitmap.Config.RGB_565, false)
        val n = FaceDetector(rgb.width, rgb.height, 1).findFaces(rgb, faces)
        if (n > 0) {
            val f = faces[0]!!
            if (f.confidence() > 0.3f) {
                f.getMidPoint(mid)
                val g = RobotBus.s.faceGain.coerceIn(50, 500) / 100f
                var fx = ((mid.x / rgb.width) * 2f - 1f) * g
                val fy = ((mid.y / rgb.height) * 2f - 1f) * g
                if (RobotBus.s.faceMirror) fx = -fx
                try { FaceId.onFace(up, mid.x, mid.y, f.eyesDistance()) } catch (_: Exception) {}
                if (!handled) {   // v0.36: przy działającym wzroku cel wybiera Vision
                    RobotBus.faceSize = f.eyesDistance() / rgb.width   // v0.26: bliskość
                    Vision.aimLegacy(mid.x / rgb.width, mid.y / rgb.height, f.eyesDistance() / rgb.width)   // v0.37: te same kąty co wzrok
                    RobotBus.faceSeen = System.currentTimeMillis(); RobotBus.realFaceAt = RobotBus.faceSeen
                    RobotBus.faceStatus = "twarz ✓"
                }
            }
        } else if (!handled && System.currentTimeMillis() - RobotBus.faceSeen > 2500) RobotBus.faceStatus = "szukam twarzy…"
        src.recycle(); up.recycle(); rgb.recycle()
    }
}
