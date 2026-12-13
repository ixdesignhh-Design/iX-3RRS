package design.ix.imudisplaypro

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facedetector.FaceDetector
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/** v0.36: ustawienia wzroku robota (osobny plik ustawień „ix_vision”). */
object VisionCfg {
    var on = true            // wzrok włączony (kamera w telefonie na brzuchu)
    var body = true          // całe ciało (szkielet)
    var hands = true         // dłonie i gesty
    var objects = true       // przedmioty
    var recoil = true        // cofa się, gdy ręka się zbliża
    var recoilSens = 60      // czułość cofania, %
    var gestures = true      // reaguje na gesty (kciuk, „V”, otwarta dłoń…)
    var headCm = 10          // o ile głowa (oczy DK2) jest wyżej niż aparat telefonu, cm (v0.37: domyślnie 10, nowy klucz)
    var fovDeg = 78          // pole widzenia przedniego aparatu (poziome), °
    var dk2Sec = 15          // jak długo skaner na oczach po „co widzisz”, s
    var lockSec = 4          // po ilu sekundach bez celu robot przestaje śledzić
    var comment = false      // sam mówi, gdy zobaczy nowy przedmiot
    private var ctx: Context? = null

    fun init(c: Context) {
        ctx = c.applicationContext
        val p = c.getSharedPreferences("ix_vision", Context.MODE_PRIVATE)
        on = p.getBoolean("on", on); body = p.getBoolean("body", body); hands = p.getBoolean("hands", hands)
        objects = p.getBoolean("objects", objects); recoil = p.getBoolean("recoil", recoil); recoilSens = p.getInt("recoilSens", recoilSens)
        gestures = p.getBoolean("gestures", gestures); headCm = p.getInt("headCm2", headCm); fovDeg = p.getInt("fovDeg", fovDeg)
        dk2Sec = p.getInt("dk2Sec", dk2Sec); lockSec = p.getInt("lockSec", lockSec); comment = p.getBoolean("comment", comment)
    }

    fun save() {
        ctx?.getSharedPreferences("ix_vision", Context.MODE_PRIVATE)?.edit()
            ?.putBoolean("on", on)?.putBoolean("body", body)?.putBoolean("hands", hands)?.putBoolean("objects", objects)
            ?.putBoolean("recoil", recoil)?.putInt("recoilSens", recoilSens)?.putBoolean("gestures", gestures)
            ?.putInt("headCm2", headCm)?.putInt("fovDeg", fovDeg)?.putInt("dk2Sec", dk2Sec)?.putInt("lockSec", lockSec)
            ?.putBoolean("comment", comment)?.apply()
    }
}

/**
 * v0.36: WZROK ROBOTA — iX AI Software.
 * Offline (Google MediaPipe): twarze, całe ciało (33 punkty), dłonie + gesty, przedmioty (80 rodzajów, nazwy po polsku).
 * Wynik → RobotBus.faceX/faceY (oczy i szyja patrzą), cofanie przed ręką, „patrz na to” (śledzenie celu),
 * obraz jak ze skanera (Vision.snap) dla brzucha, menu i DK2.
 */
object Vision {
    /** Prostokąt w kadrze, współrzędne 0..1 (obraz pionowy, lustrzany jak selfie). */
    class Box(val l: Float, val t: Float, val r: Float, val b: Float, val label: String, val score: Float) {
        val cx get() = (l + r) / 2; val cy get() = (t + b) / 2
        val w get() = r - l; val h get() = b - t
        fun iou(o: Box): Float {
            val il = max(l, o.l); val it = max(t, o.t); val ir = min(r, o.r); val ib = min(b, o.b)
            val inter = max(0f, ir - il) * max(0f, ib - it)
            val u = w * h + o.w * o.h - inter
            return if (u > 0f) inter / u else 0f
        }
    }
    class Hand(val pts: FloatArray, val gesture: String, val box: Box)
    /** Jedna klatka do rysowania (niezmienna po utworzeniu). */
    class Snap(
        val scan: Bitmap?, val aspect: Float, val at: Long, val fps: Float,
        val faces: List<Box>, val poses: List<FloatArray>, val hands: List<Hand>, val objects: List<Box>,
        val targetX: Float, val targetY: Float, val hasTarget: Boolean, val lock: Box?, val lockLabel: String, val distM: Float
    )

    @Volatile var snap: Snap? = null
    /** v0.40: ostatnia klatka z aparatu (dla strony WWW – tylko gdy ktoś ogląda) */
    @Volatile var lastColor: Bitmap? = null
    @Volatile var status = "wyłączony"
    @Volatile var error = ""
    @Volatile var lastFrameAt = 0L
    private val main = Handler(Looper.getMainLooper())

    private var faceDet: FaceDetector? = null
    private var pose: PoseLandmarker? = null
    private var gest: GestureRecognizer? = null
    private var obj: ObjectDetector? = null
    private var tried = false
    private var tsLast = 0L
    private var frameN = 0L
    private var fpsAcc = 0f; private var fpsAt = 0L; private var fps = 0f

    // ostatnie wyniki (część modeli liczona co 2–3 klatki)
    private var lastObjects: List<Box> = emptyList()
    private var lastHands: List<Hand> = emptyList()
    private var lastPoses: List<FloatArray> = emptyList()

    fun ready() = faceDet != null || pose != null

    /** Ładowanie modeli – w wątku aparatu, przy pierwszej klatce. */
    private fun load(c: Context) {
        if (tried) return
        tried = true
        val errs = ArrayList<String>()
        fun base(path: String) = BaseOptions.builder().setModelAssetPath(path).setDelegate(Delegate.CPU).build()
        try {
            faceDet = FaceDetector.createFromOptions(c, FaceDetector.FaceDetectorOptions.builder()
                .setBaseOptions(base("vision/blaze_face_short_range.tflite")).setRunningMode(RunningMode.VIDEO)
                .setMinDetectionConfidence(0.5f).build())
        } catch (e: Throwable) { errs += "twarz: ${e.message}" }
        try {
            pose = PoseLandmarker.createFromOptions(c, PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(base("vision/pose_landmarker_lite.task")).setRunningMode(RunningMode.VIDEO)
                .setNumPoses(2).setMinPoseDetectionConfidence(0.5f).setMinTrackingConfidence(0.5f).build())
        } catch (e: Throwable) { errs += "ciało: ${e.message}" }
        try {
            gest = GestureRecognizer.createFromOptions(c, GestureRecognizer.GestureRecognizerOptions.builder()
                .setBaseOptions(base("vision/gesture_recognizer.task")).setRunningMode(RunningMode.VIDEO)
                .setNumHands(2).build())
        } catch (e: Throwable) { errs += "dłonie: ${e.message}" }
        try {
            obj = ObjectDetector.createFromOptions(c, ObjectDetector.ObjectDetectorOptions.builder()
                .setBaseOptions(base("vision/efficientdet_lite0.tflite")).setRunningMode(RunningMode.VIDEO)
                .setScoreThreshold(0.42f).setMaxResults(8).build())
        } catch (e: Throwable) { errs += "przedmioty: ${e.message}" }
        error = errs.joinToString("; ")
        if (error.isNotEmpty()) HmdBus.log("Wzrok: $error")
        status = if (ready()) "gotowy" else "modele nie działają"
    }

    fun close() {
        try { faceDet?.close() } catch (_: Throwable) {}; try { pose?.close() } catch (_: Throwable) {}
        try { gest?.close() } catch (_: Throwable) {}; try { obj?.close() } catch (_: Throwable) {}
        faceDet = null; pose = null; gest = null; obj = null; tried = false
    }

    /**
     * Klatka z aparatu (wątek aparatu). [color] – ARGB_8888 pionowy i lustrzany (jak selfie).
     * Zwraca true, gdy wzrok obsłużył klatkę (wtedy stary wykrywacz twarzy nie jest potrzebny).
     */
    private var px = IntArray(0)
    private var lum = ByteArray(0)
    fun process(c: Context, color: Bitmap): Boolean {
        if (!VisionCfg.on) { status = "wyłączony"; return false }
        load(c)
        if (!ready()) return false
        val now = System.currentTimeMillis()
        var ts = android.os.SystemClock.uptimeMillis(); if (ts <= tsLast) ts = tsLast + 1; tsLast = ts
        frameN++
        val img: MPImage = BitmapImageBuilder(color).build()
        val W = color.width.toFloat(); val H = color.height.toFloat()

        // --- twarze (każda klatka)
        val faces = ArrayList<Box>()
        try {
            faceDet?.detectForVideo(img, ts)?.detections()?.forEach { d ->
                val bb = d.boundingBox()
                faces += Box((bb.left / W).coerceIn(0f, 1f), (bb.top / H).coerceIn(0f, 1f), (bb.right / W).coerceIn(0f, 1f), (bb.bottom / H).coerceIn(0f, 1f),
                    "twarz", d.categories().firstOrNull()?.score() ?: 1f)
            }
        } catch (_: Throwable) {}
        // --- ciało (co klatkę, gdy włączone)
        if (VisionCfg.body && pose != null) {
            try {
                val r = pose!!.detectForVideo(img, ts)
                lastPoses = r.landmarks().map { lm ->
                    val a = FloatArray(33 * 3)
                    lm.forEachIndexed { i, p -> if (i < 33) { a[i * 3] = p.x(); a[i * 3 + 1] = p.y(); a[i * 3 + 2] = p.visibility().orElse(1f) } }
                    a
                }
            } catch (_: Throwable) {}
        } else lastPoses = emptyList()
        // --- dłonie + gesty (co 2. klatkę)
        if (VisionCfg.hands && gest != null) {
            if (frameN % 2L == 0L) try {
                val r = gest!!.recognizeForVideo(img, ts)
                val lms = r.landmarks(); val gs = r.gestures()
                lastHands = lms.mapIndexed { i, lm ->
                    val pts = FloatArray(21 * 2)
                    var l = 1f; var t = 1f; var rr = 0f; var b = 0f
                    lm.forEachIndexed { k, p -> if (k < 21) { pts[k * 2] = p.x(); pts[k * 2 + 1] = p.y(); l = min(l, p.x()); t = min(t, p.y()); rr = max(rr, p.x()); b = max(b, p.y()) } }
                    val g = gs.getOrNull(i)?.firstOrNull()?.let { if (it.score() > 0.55f) it.categoryName() else "None" } ?: "None"
                    Hand(pts, g, Box(l.coerceIn(0f, 1f), t.coerceIn(0f, 1f), rr.coerceIn(0f, 1f), b.coerceIn(0f, 1f), "dłoń", 1f))
                }
            } catch (_: Throwable) {}
        } else lastHands = emptyList()
        // --- przedmioty (co 3. klatkę)
        if (VisionCfg.objects && obj != null) {
            if (frameN % 3L == 0L) try {
                lastObjects = obj!!.detectForVideo(img, ts).detections().mapNotNull { d ->
                    val cat = d.categories().firstOrNull() ?: return@mapNotNull null
                    val bb = d.boundingBox()
                    Box((bb.left / W).coerceIn(0f, 1f), (bb.top / H).coerceIn(0f, 1f), (bb.right / W).coerceIn(0f, 1f), (bb.bottom / H).coerceIn(0f, 1f),
                        cat.categoryName(), cat.score())
                }
            } catch (_: Throwable) {}
        } else lastObjects = emptyList()

        // --- reakcje
        if (VisionCfg.recoil) checkRecoil(now, faces)
        if (VisionCfg.gestures) checkGestures(now)
        if (VisionCfg.comment) checkNewObjects(now)

        // --- cel spojrzenia
        val tgt = pickTarget(now, faces)
        if (tgt != null) {
            val (tx, ty, size, dist) = tgt
            aim(tx, ty, dist, now)
            RobotBus.faceSize = size
            RobotBus.faceSeen = now
            if (faces.isNotEmpty() && lockLabel.isEmpty()) RobotBus.realFaceAt = now
            RobotBus.faceStatus = when { lockLabel.isNotEmpty() -> "śledzę: $lockLabel"; faces.isNotEmpty() -> "twarz ✓"; else -> "osoba ✓" }
            lastDist = dist
        } else if (now - RobotBus.faceSeen > 2500) RobotBus.faceStatus = "szukam…"

        // --- obraz skanera (krawędzie) i licznik klatek
        if (fpsAt == 0L) fpsAt = now
        fpsAcc++
        if (now - fpsAt >= 1000) { fps = fpsAcc * 1000f / (now - fpsAt); fpsAcc = 0f; fpsAt = now }
        lastFrameAt = now
        status = "działa · %.0f kl/s".format(fps)
        val n = color.width * color.height
        if (px.size != n) { px = IntArray(n); lum = ByteArray(n) }
        color.getPixels(px, 0, color.width, 0, 0, color.width, color.height)
        for (i in 0 until n) { val v = px[i]; lum[i] = ((((v shr 16) and 0xFF) * 77 + ((v shr 8) and 0xFF) * 150 + (v and 0xFF) * 29) shr 8).toByte() }
        if (WebServer.camClients > 0) try {
            val sw = 480; val sh = (color.height * sw / color.width.toFloat()).toInt().coerceAtLeast(1)
            lastColor = Bitmap.createScaledBitmap(color, sw, sh, true).let { if (it === color) color.copy(Bitmap.Config.ARGB_8888, false) else it }
        } catch (_: Exception) {}
        snap = Snap(edges(lum, color.width, color.height), color.width / color.height.toFloat(), now, fps,
            faces, lastPoses, lastHands, lastObjects,
            tgt?.first ?: 0.5f, tgt?.second ?: 0.5f, tgt != null, lockBox, lockLabel, lastDist)
        return true
    }

    // ------------------------------------------------------------------ geometria aparat ↔ oczy

    private var lastDist = 0f
    // v0.37: pole widzenia aparatu (fovDeg = dłuższy bok). Obraz jest pionowy: w poziomie krótszy bok (4:3), w pionie dłuższy.
    private fun tanLong() = tan(Math.toRadians(VisionCfg.fovDeg.coerceIn(40, 120) / 2.0)).toFloat()
    private fun tanShort() = tanLong() * 0.75f

    /** odległość z szerokości (w kadrze 0..1, poziomo) przedmiotu o znanej szerokości [m]. */
    private fun distFromWidth(wNorm: Float, realM: Float) = if (wNorm > 0.01f) (realM / (2f * tanShort() * wNorm)).coerceIn(0.25f, 5f) else 3f

    /** v0.38: siła obrotu głowy robota za człowiekiem, % (ustawiane z menu, prefs rxHeadGain) */
    @Volatile var headGain = 250

    // wygładzone wyjścia (mniej drgań głowy i oczu)
    private var sEyeX = 0f; private var sEyeY = 0f; private var sHeadX = 0f; private var sHeadY = 0f; private var aimAt = 0L

    /**
     * v0.37: punkt w kadrze → (1) oczy na DK2 (faceX/faceY, z „Siłą śledzenia”) i (2) GŁOWA robota w prawdziwych kątach
     * (headX: 1 = 25° obrotu, headY: 1 = 15° kiwnięcia – tak liczy firmware GAZE). Aparat jest w brzuchu, oczy wyżej
     * o headCm – przeliczone z odległością. W dół głowa schodzi najwyżej do 0,5 (do 0.36 leciała cała w dół).
     * Też dla starego wykrywacza (bez MediaPipe).
     */
    fun aim(tx: Float, ty: Float, dist: Float, now: Long) {
        val d = dist.coerceIn(0.25f, 5f)
        val sx = if (RobotBus.s.faceMirror) -1f else 1f
        val angX = Math.toDegrees(atan(((tx * 2f - 1f) * tanShort()).toDouble())).toFloat() * sx
        val yCam = d * (ty * 2f - 1f) * tanLong()                       // m w dół od osi aparatu
        val yHead = yCam + VisionCfg.headCm.coerceIn(0, 80) / 100f       // oczy wyżej → cel względnie niżej
        val angY = Math.toDegrees(atan((yHead / d).toDouble())).toFloat()
        // oczy: kąt → −1..1 (≈ ±35° pełne wychylenie źrenic) × siła śledzenia (100% = naturalnie)
        // v0.38: 0.37 dawało połowę dawnego wychylenia (oczy i głowa ledwo się ruszały – „patrzy w jedno miejsce”).
        // Teraz 250% = jak do 0.36 w poziomie; pion łagodniej i w dół najwyżej 0,5 (żeby głowa znów nie opadała).
        val g = RobotBus.s.faceGain.coerceIn(50, 500) / 125f
        val ex = (angX / 30f * g).coerceIn(-1f, 1f)
        val ey = (angY / 30f * g).coerceIn(-1f, 0.6f)
        // głowa: jednostki GAZE × „Siła obrotu głowy”
        val hg = headGain / 100f
        val hx = (angX / 25f * hg).coerceIn(-1f, 1f)
        val hy = (angY / 15f * hg * 0.6f).coerceIn(-1f, 0.5f)
        val k = if (now - aimAt > 900) 1f else 0.6f                    // nowy cel – od razu; dalej lekkie wygładzanie
        aimAt = now
        sEyeX += (ex - sEyeX) * k; sEyeY += (ey - sEyeY) * k
        // głowa: martwa strefa 1° – nie drga, ale idzie za każdym ruchem
        if (abs(hx - sHeadX) * 25f > 1f || k == 1f) sHeadX += (hx - sHeadX) * k
        if (abs(hy - sHeadY) * 15f > 1f || k == 1f) sHeadY += (hy - sHeadY) * k
        RobotBus.faceX = sEyeX; RobotBus.faceY = sEyeY
        RobotBus.headX = sHeadX; RobotBus.headY = sHeadY
    }

    /** dla starego wykrywacza twarzy: środek twarzy (0..1) i odległość oczu (część szerokości) */
    fun aimLegacy(tx: Float, ty: Float, eyeDistNorm: Float) = aim(tx, ty, distFromWidth(eyeDistNorm / 0.42f, 0.16f), System.currentTimeMillis())

    // ------------------------------------------------------------------ wybór celu i „patrz na to”

    @Volatile private var lockBox: Box? = null
    @Volatile var lockLabel = ""; private set
    private var lockSeen = 0L
    @Volatile private var lockReq = ""     // "obj" / "person" / "" – prośba z głosu (wykonana przy następnej klatce)

    fun locked() = lockLabel.isNotEmpty()

    /** „Patrz na to” – kind: obj (przedmiot), person (osoba) albo "" (cokolwiek najbliżej środka). */
    fun lockOn(kind: String = "") { lockReq = if (kind.isEmpty()) "any" else kind }
    fun unlock() { lockReq = ""; lockBox = null; lockLabel = ""; lockSeen = 0L }

    private fun personBoxes(faces: List<Box>): List<Box> {
        val out = ArrayList<Box>(faces)
        for (p in lastPoses) {
            var l = 1f; var t = 1f; var r = 0f; var b = 0f; var n = 0
            for (i in 0 until 33) if (p[i * 3 + 2] > 0.5f) { l = min(l, p[i * 3]); t = min(t, p[i * 3 + 1]); r = max(r, p[i * 3]); b = max(b, p[i * 3 + 1]); n++ }
            if (n >= 5) out += Box(l.coerceIn(0f, 1f), t.coerceIn(0f, 1f), r.coerceIn(0f, 1f), b.coerceIn(0f, 1f), "person", 1f)
        }
        lastObjects.filter { it.label == "person" }.forEach { out += it }
        return out
    }

    /** cel: (x 0..1, y 0..1, wielkość jak „odległość oczu”, odległość m) */
    private data class Tgt(val first: Float, val second: Float, val third: Float, val fourth: Float)

    private fun pickTarget(now: Long, faces: List<Box>): Tgt? {
        // 1) prośba „patrz na to”
        if (lockReq.isNotEmpty()) {
            val want = lockReq; lockReq = ""
            val held = lastHands.flatMap { h -> lastObjects.filter { it.label != "person" && it.iou(h.box) > 0.02f } }   // przedmiot w dłoni
            val objs = lastObjects.filter { it.label != "person" }
            val people = personBoxes(faces)
            fun central(l: List<Box>) = l.minByOrNull { abs(it.cx - 0.5f) + abs(it.cy - 0.5f) - it.w * it.h }
            val pick = when (want) {
                "obj" -> held.firstOrNull() ?: central(objs)
                "person" -> people.maxByOrNull { it.w * it.h }
                else -> held.firstOrNull() ?: central(objs) ?: people.maxByOrNull { it.w * it.h }
            }
            if (pick != null) {
                lockBox = pick; lockLabel = if (pick.label == "person" || pick.label == "twarz") "osoba" else plName(pick.label); lockSeen = now
                main.post { RobotBus.say("Patrzę na: $lockLabel", 2000); SoundFx.play(SoundFx.SCAN, 0.6f) }
            } else main.post { RobotBus.say("Nic tu nie widzę", 1800) }
        }
        // 2) śledzenie zablokowanego celu
        lockBox?.let { lb ->
            val pool = if (lockLabel == "osoba") personBoxes(faces) else lastObjects.filter { it.label != "person" }
            val best = pool.maxByOrNull { it.iou(lb) * 2f - (abs(it.cx - lb.cx) + abs(it.cy - lb.cy)) + (if (plName(it.label) == lockLabel) 0.5f else 0f) }
            if (best != null && (best.iou(lb) > 0.05f || abs(best.cx - lb.cx) + abs(best.cy - lb.cy) < 0.25f)) {
                // wygładzenie ramki (mniej drgań)
                val k = 0.6f
                lockBox = Box(lb.l + (best.l - lb.l) * k, lb.t + (best.t - lb.t) * k, lb.r + (best.r - lb.r) * k, lb.b + (best.b - lb.b) * k, best.label, best.score)
                lockSeen = now
            } else if (now - lockSeen > VisionCfg.lockSec * 1000L) {
                val was = lockLabel; unlock(); main.post { RobotBus.say("Zgubiłem: $was", 1800) }
            }
            lockBox?.let { b ->
                val d = if (lockLabel == "osoba") distFromWidth(b.w, 0.42f) else distFromWidth(b.w, 0.12f).coerceIn(0.2f, 4f)
                return Tgt(b.cx, b.cy, 0.42f * b.w, d)
            }
        }
        // 3) twarz (największa)
        faces.maxByOrNull { it.w * it.h }?.let { f ->
            return Tgt(f.cx, f.cy - f.h * 0.1f, 0.42f * f.w, distFromWidth(f.w, 0.16f))
        }
        // 4) całe ciało: nos albo środek barków
        lastPoses.firstOrNull()?.let { p ->
            val nose = p[2] > 0.5f
            val sh = p[11 * 3 + 2] > 0.5f && p[12 * 3 + 2] > 0.5f
            if (nose || sh) {
                val x = if (nose) p[0] else (p[33] + p[36]) / 2
                val y = if (nose) p[1] else (p[34] + p[37]) / 2 - 0.08f
                val shw = if (sh) abs(p[33] - p[36]) else 0.2f
                return Tgt(x, y, shw * 0.25f, distFromWidth(shw, 0.38f))
            }
        }
        return null
    }

    // ------------------------------------------------------------------ cofanie przed ręką

    private var handArea = 0f; private var handAt = 0L; private var recoilAt = 0L

    private fun checkRecoil(now: Long, faces: List<Box>) {
        val a = lastHands.maxOfOrNull { it.box.w * it.box.h } ?: 0f
        val dt = (now - handAt).coerceAtLeast(1L) / 1000f
        val grow = if (handAt > 0L && dt < 0.6f) (a - handArea) / dt else 0f
        handArea = a; handAt = now
        val sens = VisionCfg.recoilSens.coerceIn(0, 100)
        val thr = 0.34f - sens * 0.0024f            // 60% → ~0,20 kadru
        val faceClose = faces.any { it.w > 0.62f - sens * 0.002f }
        if (now - recoilAt < 4000) return
        if ((a > thr && grow > 0.25f) || a > thr * 1.7f || faceClose) {
            recoilAt = now
            main.post {
                RobotBus.flashEmotion(4, 1600)
                SoundFx.play(SoundFx.BOING, 0.7f)
                RobotBus.say(if (faceClose) "Za blisko!" else "Uuu, ostrożnie!", 1400)
                if (RobotCtl.connected() && RobotX.homed) RobotX.send("STARTLE")
            }
        }
    }

    // ------------------------------------------------------------------ gesty

    private var gName = ""; private var gCount = 0; private var gDoneAt = 0L; private var gDone = ""

    private fun checkGestures(now: Long) {
        val g = lastHands.firstOrNull { it.gesture != "None" }?.gesture ?: ""
        if (g == gName) gCount++ else { gName = g; gCount = 1 }
        if (g.isEmpty() || gCount < 3) return
        if (g == gDone && now - gDoneAt < 6000) return
        gDone = g; gDoneAt = now
        main.post {
            when (g) {
                "Thumb_Up" -> { RobotBus.flashEmotion(1, 2500); RobotBus.say("👍 Super!", 1500); SoundFx.play(SoundFx.GIGGLE, 0.6f) }
                "Thumb_Down" -> { RobotBus.flashEmotion(2, 2500); RobotBus.say("Oj… przykro mi", 1500) }
                "Victory" -> { RobotBus.flashEmotion(1, 2500); RobotBus.say("✌ Pokój!", 1500) }
                "ILoveYou" -> { RobotBus.flashEmotion(1, 3000); RobotBus.say("Też cię lubię ❤", 1800); SoundFx.play(SoundFx.PURR, 0.7f) }
                "Open_Palm" -> { RobotBus.say("Cześć! 👋", 1500); try { RobotActs.flaps("wave_left") } catch (_: Exception) {} }
                "Pointing_Up" -> { RobotBus.flashEmotion(4, 1500); RobotBus.robotLook(0f, -0.8f) }
                "Closed_Fist" -> { RobotBus.flashEmotion(4, 1200) }
            }
        }
    }

    private var seenObj = HashSet<String>(); private var commentAt = 0L
    private fun checkNewObjects(now: Long) {
        val names = lastObjects.filter { it.label != "person" && it.score > 0.55f }.map { it.label }.toSet()
        val fresh = names - seenObj
        seenObj = HashSet(names)
        if (fresh.isNotEmpty() && now - commentAt > 15000) {
            commentAt = now
            val t = "O, ${plName(fresh.first())}!"
            main.post { RobotBus.say(t, 1800) }
        }
    }

    // ------------------------------------------------------------------ opis słowami

    /** „Co widzisz?” – zdanie po polsku albo niemiecku. */
    fun describe(de: Boolean = false): String {
        val s = snap
        if (!VisionCfg.on) return if (de) "Mein Sehen ist ausgeschaltet." else "Mój wzrok jest wyłączony – włącz go w menu Wzrok robota."
        if (s == null || System.currentTimeMillis() - s.at > 4000)
            return if (de) "Ich sehe gerade nichts – die Kamera ist aus." else "Teraz nic nie widzę – aparat jest wyłączony albo zasłonięty."
        val people = max(max(s.faces.size, s.poses.size), s.objects.count { it.label == "person" })
        val things = s.objects.filter { it.label != "person" }.groupBy { it.label }
        val parts = ArrayList<String>()
        if (people > 0) parts += if (de) (if (people == 1) "eine Person" else "$people Personen") else when (people) { 1 -> "jedną osobę"; in 2..4 -> "$people osoby"; else -> "$people osób" }
        things.forEach { (k, v) -> parts += (if (v.size > 1) "${v.size}× " else "") + (if (de) k else plName(k)) }
        val gestures = s.hands.map { it.gesture }.filter { it != "None" }.mapNotNull { if (de) null else gestPl(it) }
        var out = if (parts.isEmpty()) (if (de) "Ich sehe nichts Besonderes." else "Nie widzę nic szczególnego.")
                  else (if (de) "Ich sehe: " else "Widzę: ") + parts.joinToString(", ") + "."
        if (gestures.isNotEmpty()) out += " Pokazujesz: ${gestures.joinToString(", ")}."
        if (s.lockLabel.isNotEmpty()) out += if (de) " Ich verfolge: ${s.lockLabel}." else " Patrzę na: ${s.lockLabel}."
        if (s.hasTarget && s.distM > 0f && !de) out += " Odległość około %.1f m.".format(s.distM)
        return out
    }

    private fun gestPl(g: String) = when (g) {
        "Thumb_Up" -> "kciuk w górę"; "Thumb_Down" -> "kciuk w dół"; "Victory" -> "znak V"; "ILoveYou" -> "„kocham cię”"
        "Open_Palm" -> "otwartą dłoń"; "Pointing_Up" -> "palec w górę"; "Closed_Fist" -> "pięść"; else -> null
    }

    fun gestShort(g: String) = when (g) {
        "Thumb_Up" -> "KCIUK ↑"; "Thumb_Down" -> "KCIUK ↓"; "Victory" -> "V"; "ILoveYou" -> "❤"
        "Open_Palm" -> "DŁOŃ"; "Pointing_Up" -> "PALEC ↑"; "Closed_Fist" -> "PIĘŚĆ"; else -> ""
    }

    // ------------------------------------------------------------------ obraz skanera

    /** Krawędzie (Sobel) z jasności → biały obraz na przezroczystym tle (kolor nadaje rysowanie). */
    private fun edges(gray: ByteArray, w: Int, h: Int): Bitmap? {
        if (gray.size < w * h || w < 8 || h < 8) return null
        val sw = w / 2; val sh = h / 2
        val g = IntArray(sw * sh)
        for (y in 0 until sh) for (x in 0 until sw) g[y * sw + x] = gray[(y * 2) * w + x * 2].toInt() and 0xFF
        val out = IntArray(sw * sh)
        for (y in 1 until sh - 1) for (x in 1 until sw - 1) {
            val i = y * sw + x
            val gx = -g[i - sw - 1] - 2 * g[i - 1] - g[i + sw - 1] + g[i - sw + 1] + 2 * g[i + 1] + g[i + sw + 1]
            val gy = -g[i - sw - 1] - 2 * g[i - sw] - g[i - sw + 1] + g[i + sw - 1] + 2 * g[i + sw] + g[i + sw + 1]
            val m = (abs(gx) + abs(gy)) / 3
            val e = (m * 2 - 30).coerceIn(0, 255)
            val base = (g[i] / 6)                              // słaby obraz „nocny” pod krawędziami
            val a = (e + base).coerceIn(0, 255)
            out[i] = (a shl 24) or 0xFFFFFF
        }
        return try { Bitmap.createBitmap(out, sw, sh, Bitmap.Config.ARGB_8888) } catch (_: Throwable) { null }
    }

    // ------------------------------------------------------------------ nazwy przedmiotów (COCO) po polsku

    private val PL = mapOf(
        "person" to "osoba", "bicycle" to "rower", "car" to "samochód", "motorcycle" to "motocykl", "airplane" to "samolot",
        "bus" to "autobus", "train" to "pociąg", "truck" to "ciężarówka", "boat" to "łódka", "traffic light" to "sygnalizator",
        "fire hydrant" to "hydrant", "stop sign" to "znak stop", "parking meter" to "parkometr", "bench" to "ławka", "bird" to "ptak",
        "cat" to "kot", "dog" to "pies", "horse" to "koń", "sheep" to "owca", "cow" to "krowa", "elephant" to "słoń", "bear" to "niedźwiedź",
        "zebra" to "zebra", "giraffe" to "żyrafa", "backpack" to "plecak", "umbrella" to "parasol", "handbag" to "torebka", "tie" to "krawat",
        "suitcase" to "walizka", "frisbee" to "frisbee", "skis" to "narty", "snowboard" to "snowboard", "sports ball" to "piłka",
        "kite" to "latawiec", "baseball bat" to "kij baseballowy", "baseball glove" to "rękawica", "skateboard" to "deskorolka",
        "surfboard" to "deska surfingowa", "tennis racket" to "rakieta tenisowa", "bottle" to "butelka", "wine glass" to "kieliszek",
        "cup" to "kubek", "fork" to "widelec", "knife" to "nóż", "spoon" to "łyżka", "bowl" to "miska", "banana" to "banan",
        "apple" to "jabłko", "sandwich" to "kanapka", "orange" to "pomarańcza", "broccoli" to "brokuł", "carrot" to "marchewka",
        "hot dog" to "hot dog", "pizza" to "pizza", "donut" to "pączek", "cake" to "ciasto", "chair" to "krzesło", "couch" to "kanapa",
        "potted plant" to "roślina", "bed" to "łóżko", "dining table" to "stół", "toilet" to "toaleta", "tv" to "telewizor",
        "laptop" to "laptop", "mouse" to "myszka", "remote" to "pilot", "keyboard" to "klawiatura", "cell phone" to "telefon",
        "microwave" to "mikrofalówka", "oven" to "piekarnik", "toaster" to "toster", "sink" to "zlew", "refrigerator" to "lodówka",
        "book" to "książka", "clock" to "zegar", "vase" to "wazon", "scissors" to "nożyczki", "teddy bear" to "pluszowy miś",
        "hair drier" to "suszarka", "toothbrush" to "szczoteczka do zębów")

    fun plName(en: String) = PL[en] ?: en

    /** Połączenia szkieletu (MediaPipe Pose, 33 punkty) i dłoni (21 punktów). */
    val POSE_LINKS = intArrayOf(11, 12, 11, 13, 13, 15, 12, 14, 14, 16, 11, 23, 12, 24, 23, 24, 23, 25, 25, 27, 24, 26, 26, 28,
        27, 31, 28, 32, 27, 29, 28, 30, 15, 19, 16, 20, 0, 2, 0, 5, 2, 7, 5, 8, 9, 10)
    val HAND_LINKS = intArrayOf(0, 1, 1, 2, 2, 3, 3, 4, 0, 5, 5, 6, 6, 7, 7, 8, 5, 9, 9, 10, 10, 11, 11, 12, 9, 13, 13, 14, 14, 15,
        15, 16, 13, 17, 17, 18, 18, 19, 19, 20, 0, 17)

}
