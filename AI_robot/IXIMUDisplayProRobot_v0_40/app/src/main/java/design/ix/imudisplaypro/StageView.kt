package design.ix.imudisplaypro

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * „Scena” ekranu DK2: źródło obrazu + obrót, odbicie, skala, kadrowanie, kolory, nakładki
 * i menu sterowane przechyleniem. Używana na DK2 (okno usługi / Presentation) i jako podgląd
 * w telefonie (preview = true: bez wideo, kamery i lustra). — iX AI Software
 */
@SuppressLint("ViewConstructor")
class StageView(ctx: Context, private val preview: Boolean) : FrameLayout(ctx) {

    private val frame = FrameLayout(ctx)
    private var content: View? = null
    private val overlay = OverlayLayer(ctx, !preview)
    private var srcShown = -1
    private var cw = 0      // naturalny rozmiar treści (0 = wypełnia ramkę)
    private var ch = 0

    // zasoby źródeł
    private var player: MediaPlayer? = null
    private var camDevice: CameraDevice? = null
    private var camSession: CameraCaptureSession? = null
    private var camThread: HandlerThread? = null
    private var mirrorSurface: Surface? = null
    private var photoUriShown: String? = null
    private var videoUriShown: String? = null
    private var camFrontShown = false

    // auto-obrót
    private val eul = FloatArray(3)
    private var autoStep = 0
    private var running = false

    private val listener: () -> Unit = { apply() }
    private val mirrorListener: () -> Unit = { if (StageBus.s.source == 1) { srcShown = -1; apply() } }

    init {
        setBackgroundColor(Color.BLACK)
        clipChildren = true
        addView(frame, LayoutParams(0, 0, Gravity.CENTER))
        if (!preview) addView(NotifBarView(ctx), LayoutParams(-1, -1))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        StageBus.addListener(listener)
        Mirror.addListener(mirrorListener)
        running = true
        srcShown = -1
        apply()
        post(tick)
    }

    override fun onDetachedFromWindow() {
        running = false
        StageBus.removeListener(listener)
        Mirror.removeListener(mirrorListener)
        releaseSource()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { relayout() }
    }

    /** Pętla ~60 Hz: auto-obrót z IMU. */
    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val s = StageBus.s
            if (s.autoRotate != 0 && !s.tiltMenu) {
                Imu.faceEuler(eul)
                val roll = eul[2]
                if (s.autoRotate == 1) {
                    // skokowo co 90°: zmiana dopiero po przekroczeniu 55° od bieżącej pozycji (histereza)
                    val dist = abs(((-roll - autoStep * 90f) % 360f + 540f) % 360f - 180f)
                    if (dist > 55f) {
                        val target = Math.floorMod(Math.round(-roll / 90f), 4)
                        if (target != autoStep) { autoStep = target; relayout() }
                    }
                } else {
                    frame.rotation = s.rotation * 90f - roll
                }
            }
            postOnAnimation(this)
        }
    }

    // ------------------------------------------------------------------ zastosowanie ustawień

    private fun apply() {
        val s = StageBus.s
        if (s.source != srcShown || (s.source == 2 && s.photoUri != photoUriShown) ||
            (s.source == 3 && s.videoUri != videoUriShown) || (s.source == 5 && s.camFront != camFrontShown)) {
            buildSource()
        }
        player?.let { p -> val v = if (StageBus.s.videoSound) 1f else 0f; try { p.setVolume(v, v) } catch (_: Exception) {} }
        if (s.autoRotate != 1) autoStep = 0
        applyColors()
        relayout()
        overlay.invalidate()
        content?.invalidate()
    }

    /** Geometria: ramka (obrót/odbicie/marginesy) i treść (dopasowanie/skala/przesunięcie). */
    private fun relayout() {
        val W = width; val H = height
        if (W == 0 || H == 0) return
        val s = StageBus.s
        val m = s.margin.coerceIn(0, 40) / 100f
        val aw = (W * (1 - 2 * m)).toInt().coerceAtLeast(1)
        val ah = (H * (1 - 2 * m)).toInt().coerceAtLeast(1)
        val rot = (s.rotation + (if (s.autoRotate == 1) autoStep else 0)) % 4
        val odd = rot % 2 == 1
        val fw = if (odd) ah else aw
        val fh = if (odd) aw else ah
        val flp = frame.layoutParams as LayoutParams
        if (flp.width != fw || flp.height != fh) { frame.layoutParams = LayoutParams(fw, fh, Gravity.CENTER) }
        if (s.autoRotate != 2 || s.tiltMenu) frame.rotation = rot * 90f
        frame.scaleX = if (s.flipH) -1f else 1f
        frame.scaleY = if (s.flipV) -1f else 1f

        val c = content ?: return
        val iw = if (cw > 0) cw else fw
        val ih = if (ch > 0) ch else fh
        val clp = c.layoutParams as LayoutParams
        if (clp.width != iw || clp.height != ih) c.layoutParams = LayoutParams(iw, ih, Gravity.CENTER)
        var sx: Float; var sy: Float
        when (s.fit) {
            1 -> { val k = max(fw / iw.toFloat(), fh / ih.toFloat()); sx = k; sy = k }
            2 -> { sx = fw / iw.toFloat(); sy = fh / ih.toFloat() }
            else -> { val k = min(fw / iw.toFloat(), fh / ih.toFloat()); sx = k; sy = k }
        }
        val us = s.scale.coerceIn(10, 400) / 100f
        sx *= us; sy *= us
        c.scaleX = sx; c.scaleY = sy
        c.translationX = s.offX / 100f * fw
        c.translationY = s.offY / 100f * fh
    }

    // ------------------------------------------------------------------ kolory (AGSL na Androidzie 13+)

    private var colorShader: Any? = null
    private val colorAgsl = """
        uniform shader content;
        uniform float bright;
        uniform float contrast;
        uniform float gammaInv;
        uniform float sat;
        uniform float temp;
        half4 main(float2 p) {
            float4 c = float4(content.eval(p));
            float3 rgb = c.a > 0.0 ? c.rgb / c.a : c.rgb;
            rgb = pow(max(rgb, float3(0.0)), float3(gammaInv));
            rgb = (rgb - 0.5) * contrast + 0.5 + bright;
            float l = dot(rgb, float3(0.299, 0.587, 0.114));
            rgb = mix(float3(l), rgb, sat);
            rgb += float3(temp * 0.12, temp * 0.02, -temp * 0.12);
            rgb = clamp(rgb, 0.0, 1.0);
            return half4(half3(rgb * c.a), half(c.a));
        }
    """.trimIndent()

    private fun applyColors() {
        val s = StageBus.s
        if (s.colorsNeutral()) {
            if (Build.VERSION.SDK_INT >= 31) frame.setRenderEffect(null)
            frame.setLayerType(View.LAYER_TYPE_NONE, null)
            return
        }
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                var rs = colorShader as RuntimeShader?
                if (rs == null) { rs = RuntimeShader(colorAgsl); colorShader = rs }
                rs.setFloatUniform("bright", s.brightness / 200f)
                rs.setFloatUniform("contrast", s.contrast / 100f)
                rs.setFloatUniform("gammaInv", 100f / s.gamma.coerceIn(20, 300))
                rs.setFloatUniform("sat", s.saturation / 100f)
                rs.setFloatUniform("temp", s.temperature / 100f)
                frame.setRenderEffect(RenderEffect.createRuntimeShaderEffect(rs, "content"))
                return
            } catch (e: Exception) { HmdBus.log("Kolory AGSL: ${e.message}") }
        }
        // starsze Androidy: macierz kolorów (bez gammy)
        val cm = ColorMatrix()
        val sat = ColorMatrix().apply { setSaturation(s.saturation / 100f) }
        val k = s.contrast / 100f; val off = 128f * (1 - k) + s.brightness * 1.27f
        val t = s.temperature / 100f * 30f
        cm.set(floatArrayOf(k, 0f, 0f, 0f, off + t, 0f, k, 0f, 0f, off, 0f, 0f, k, 0f, off - t, 0f, 0f, 0f, 1f, 0f))
        cm.postConcat(sat)
        frame.setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply { colorFilter = ColorMatrixColorFilter(cm) })
    }

    // ------------------------------------------------------------------ źródła

    private fun placeholder(msg: String): View = TextSourceView(context, msg)

    private fun buildSource() {
        releaseSource()
        frame.removeAllViews()
        val s = StageBus.s
        srcShown = s.source
        cw = 0; ch = 0
        val v: View = when (s.source) {
            0 -> TestPatternView(context, false)
            1 -> if (preview) placeholder("Lustro ekranu\n(widoczne na DK2)") else mirrorView()
            2 -> photoView(s.photoUri)
            3 -> if (preview) placeholder("Wideo\n(odtwarzane na DK2)") else videoView(s.videoUri)
            4 -> TextSourceView(context)
            5 -> if (preview) placeholder("Kamera\n(widoczna na DK2)") else cameraView(s.camFront)
            6 -> JetView(context, true)
            7 -> PanoramaView(context)
            8 -> EyesView(context, preview)
            9 -> BoardView(context)
            10 -> WeatherView(context)
            11 -> ScanView(context, true)   // v0.36: co widzi robot
            else -> placeholder("?")
        }
        content = v
        frame.addView(v, LayoutParams(1, 1, Gravity.CENTER))
        frame.addView(overlay, LayoutParams(-1, -1))
        relayout()
    }

    private fun releaseSource() {
        try { player?.release() } catch (_: Exception) {}
        player = null
        try { camSession?.close() } catch (_: Exception) {}
        try { camDevice?.close() } catch (_: Exception) {}
        camSession = null; camDevice = null
        camThread?.quitSafely(); camThread = null
        mirrorSurface?.let { Mirror.detach(it); it.release() }
        mirrorSurface = null
        photoUriShown = null; videoUriShown = null
        (overlay.parent as? FrameLayout)?.removeView(overlay)
    }

    private fun photoView(uri: String?): View {
        photoUriShown = uri
        if (uri == null) return placeholder("Wybierz zdjęcie w aplikacji")
        val iv = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_XY }
        Thread {
            val b: Bitmap? = decodeUri(context, Uri.parse(uri), if (preview) 1024 else 2560)
            post {
                if (b != null && content === iv) { iv.setImageBitmap(b); cw = b.width; ch = b.height; relayout() }
            }
        }.start()
        return iv
    }

    private fun videoView(uri: String?): View {
        videoUriShown = uri
        if (uri == null) return placeholder("Wybierz wideo w aplikacji")
        val tv = TextureView(context)
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                try {
                    val mp = MediaPlayer()
                    mp.setDataSource(context, Uri.parse(uri))
                    mp.setSurface(Surface(st))
                    mp.isLooping = true
                    mp.setOnVideoSizeChangedListener { _, vw, vh -> if (vw > 0 && vh > 0) { cw = vw; ch = vh; relayout() } }
                    mp.setOnPreparedListener { p -> val vol = if (StageBus.s.videoSound) 1f else 0f; p.setVolume(vol, vol); p.start() }
                    mp.setOnErrorListener { _, what, extra -> HmdBus.log("Wideo: błąd $what/$extra"); true }
                    mp.prepareAsync()
                    player = mp
                } catch (e: Exception) { HmdBus.log("Wideo: ${e.message}") }
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { try { player?.release() } catch (_: Exception) {}; player = null; return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        return tv
    }

    private fun mirrorView(): View {
        if (Mirror.projection == null) return placeholder("Lustro: naciśnij „Start lustra” w aplikacji\ni zezwól na nagrywanie ekranu")
        cw = Mirror.width; ch = Mirror.height
        val tv = TextureView(context)
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                st.setDefaultBufferSize(Mirror.width, Mirror.height)
                val sf = Surface(st); mirrorSurface = sf
                Mirror.attach(sf)
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                mirrorSurface?.let { Mirror.detach(it); it.release() }; mirrorSurface = null; return true
            }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        return tv
    }

    @SuppressLint("MissingPermission")
    private fun cameraView(front: Boolean): View {
        camFrontShown = front
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            return placeholder("Kamera: zezwól na dostęp do aparatu w aplikacji")
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val want = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val id = try { cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == want } ?: cm.cameraIdList.firstOrNull() } catch (_: Exception) { null }
            ?: return placeholder("Brak aparatu")
        val map = cm.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(SurfaceTexture::class.java)?.toList() ?: emptyList()
        val size = sizes.filter { it.width <= 1920 && it.height <= 1080 }.minByOrNull { abs(it.width - 1280) + abs(it.height - 720) }
            ?: sizes.firstOrNull()
        val pw = size?.width ?: 1280; val ph = size?.height ?: 720
        cw = pw; ch = ph
        val tv = TextureView(context)
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                st.setDefaultBufferSize(pw, ph)
                val sf = Surface(st)
                val t = HandlerThread("iX-Cam").also { it.start() }; camThread = t
                val hd = Handler(t.looper)
                try {
                    cm.openCamera(id, object : CameraDevice.StateCallback() {
                        override fun onOpened(d: CameraDevice) {
                            camDevice = d
                            @Suppress("DEPRECATION")
                            d.createCaptureSession(listOf(sf), object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(ss: CameraCaptureSession) {
                                    camSession = ss
                                    try {
                                        val rb = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW); rb.addTarget(sf)
                                        ss.setRepeatingRequest(rb.build(), null, hd)
                                    } catch (e: Exception) { HmdBus.log("Kamera: ${e.message}") }
                                }
                                override fun onConfigureFailed(ss: CameraCaptureSession) { HmdBus.log("Kamera: konfiguracja nieudana") }
                            }, hd)
                        }
                        override fun onDisconnected(d: CameraDevice) { d.close() }
                        override fun onError(d: CameraDevice, error: Int) { HmdBus.log("Kamera: błąd $error"); d.close() }
                    }, hd)
                } catch (e: Exception) { HmdBus.log("Kamera: ${e.message}") }
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                try { camSession?.close() } catch (_: Exception) {}
                try { camDevice?.close() } catch (_: Exception) {}
                camSession = null; camDevice = null; return true
            }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        return tv
    }
}
