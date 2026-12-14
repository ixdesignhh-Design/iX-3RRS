package design.ix.imudisplaypro

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow

/**
 * Ekran startowy iX AI Software: metalowe logo IX obraca się w 3D jak płytka,
 * hamuje i zatrzymuje się, po czym przesuwa się po nim błysk światła.
 */
class SplashView(ctx: Context, private val onDone: () -> Unit) : View(ctx) {

    private val logo: Bitmap? = BitmapFactory.decodeResource(resources, R.drawable.ix_logo_metal)
    private val cam = Camera()
    private val mtx = Matrix()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val edgePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var t = 0f           // 0..1 całej animacji
    private var finished = false
    private val total = 3400L

    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = total; interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: android.animation.Animator) { finish() }
        })
    }

    init {
        setBackgroundColor(Color.BLACK)
        // ciemniejsza „krawędź” płytki — daje wrażenie grubości metalu
        edgePaint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(0.35f, 0.36f, 0.38f, 1f) })
        isClickable = true
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) finish()
        return true
    }

    private fun finish() {
        if (finished) return
        finished = true
        animate().alpha(0f).setDuration(350).withEndAction { onDone() }.start()
    }

    private fun seg(a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
    private fun easeOut(x: Float) = 1f - (1f - x).pow(3)

    override fun onDraw(c: Canvas) {
        val b = logo ?: return
        val w = width.toFloat(); val h = height.toFloat(); val u = min(w, h)
        val cx = w / 2; val cy = h * 0.44f

        // faza 1 (0–0.55): obrót 1,5 obrotu z hamowaniem + lekkie kołysanie na końcu
        val r = easeOut(seg(0f, 0.55f))
        val wobble = if (t > 0.55f) (6f * cos(seg(0.55f, 0.75f) * 3.14159f * 3) * (1f - seg(0.55f, 0.75f))) else 0f
        val angle = -540f * (1f - r) + wobble
        val scale = 0.55f + 0.45f * r
        val alpha = (seg(0f, 0.12f) * 255).toInt()

        // poświata pod logo
        val gA = (seg(0.35f, 0.7f) * 70).toInt()
        glow.shader = RadialGradient(cx, cy, u * 0.45f, Color.argb(gA, 120, 170, 220), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, u * 0.45f, glow)

        val lw = u * 0.62f * scale; val lh = lw * b.height / b.width
        val dst = RectF(-lw / 2, -lh / 2, lw / 2, lh / 2)

        c.save()
        c.translate(cx, cy)
        // grubość płytki: kilka ciemnych warstw z tyłu
        edgePaint.alpha = alpha; paint.alpha = alpha
        for (k in 6 downTo 1) drawLayer(c, b, dst, angle, k * u * 0.0025f, edgePaint)
        // przód (lub tył — wtedy przyciemniony)
        val a = ((angle % 360f) + 360f) % 360f
        val back = a in 90f..270f
        drawLayer(c, b, dst, angle, 0f, if (back) edgePaint else paint)

        // faza 2 (0.62–0.85): błysk przesuwający się po metalu
        val s = seg(0.62f, 0.85f)
        if (s in 0.001f..0.999f) {
            val layer = c.saveLayer(dst.left - 2, dst.top - 2, dst.right + 2, dst.bottom + 2, null)
            drawLayer(c, b, dst, 0f, 0f, paint)
            val x = dst.left - lw * 0.4f + (lw * 1.8f) * s
            shinePaint.shader = LinearGradient(x - lw * 0.18f, dst.top, x + lw * 0.18f, dst.bottom,
                intArrayOf(Color.TRANSPARENT, Color.argb(230, 255, 255, 255), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.drawRect(dst, shinePaint)
            c.restoreToCount(layer)
        }
        c.restore()

        // faza 3: napisy
        val ta = seg(0.66f, 0.82f)
        text.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        text.letterSpacing = 0.35f; text.textSize = u * 0.042f
        text.color = Color.argb((ta * 200).toInt(), 225, 228, 232)
        c.drawText("iX AI SOFTWARE", cx, cy + lh / 2 + u * 0.14f, text)
        text.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        text.letterSpacing = 0.05f; text.textSize = u * 0.05f
        text.color = Color.argb((seg(0.72f, 0.88f) * 255).toInt(), 255, 255, 255)
        c.drawText("IX IMU Display Pro", cx, cy + lh / 2 + u * 0.22f, text)
    }

    /** Rysuje logo obrócone wokół osi Y o [deg], przesunięte w głąb o [z]. */
    private fun drawLayer(c: Canvas, b: Bitmap, dst: RectF, deg: Float, z: Float, p: Paint) {
        cam.save()
        cam.setLocation(0f, 0f, -20f)
        cam.rotateY(deg)
        cam.translate(0f, 0f, z)
        cam.getMatrix(mtx)
        cam.restore()
        c.save()
        c.concat(mtx)
        c.drawBitmap(b, null, dst, p)
        c.restore()
    }
}
