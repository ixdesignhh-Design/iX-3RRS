package design.ix.imudisplaypro

import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.view.Display
import android.view.WindowManager
import android.view.View
import kotlin.math.min

/** Obrazy testowe dla ekranu DK2 (na HDMI i jako mały podgląd w telefonie). iX AI Software */
class TestPatternView(ctx: Context, private val preview: Boolean) : View(ctx) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint().apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val logo: Bitmap? = BitmapFactory.decodeResource(resources, R.drawable.ix_logo_metal)
    private val accent = Color.rgb(64, 196, 255)
    private val listener: () -> Unit = { postInvalidate() }

    /** Checker 1×1 px (test ostrości) */
    private val checker: BitmapShader by lazy {
        val b = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        b.setPixel(0, 0, Color.WHITE); b.setPixel(1, 1, Color.WHITE)
        b.setPixel(1, 0, Color.BLACK); b.setPixel(0, 1, Color.BLACK)
        BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); HmdBus.addPatternListener(listener) }
    override fun onDetachedFromWindow() { HmdBus.removePatternListener(listener); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val u = min(w, h)
        c.drawColor(Color.BLACK)
        val p = HmdBus.pattern
        when (HmdBus.patterns[p]) {
            "Siatka" -> grid(c, w, h, u)
            "Paski" -> bars(c, w, h)
            "Biały" -> c.drawColor(Color.WHITE)
            "Czarny" -> {}
            "RGB" -> { val cs = intArrayOf(Color.RED, Color.GREEN, Color.BLUE)
                for (i in 0..2) { fill.color = cs[i]; c.drawRect(w * i / 3, 0f, w * (i + 1) / 3, h, fill) } }
            "Gradient" -> gradients(c, w, h)
            "Ostrość" -> sharpness(c, w, h, u)
            "Logo" -> bigLogo(c, w, h, u)
        }
        val name = HmdBus.patterns[p]
        if (name != "Biały" && name != "Czarny") info(c, w, h, u)
        if (preview) {
            line.color = Color.argb(110, 255, 255, 255); line.strokeWidth = 2f
            c.drawRect(1f, 1f, w - 1, h - 1, line)
        }
    }

    private fun grid(c: Canvas, w: Float, h: Float, u: Float) {
        line.color = Color.argb(90, 255, 255, 255); line.strokeWidth = 1f
        for (i in 1..15) c.drawLine(w * i / 16, 0f, w * i / 16, h, line)
        for (i in 1..8) c.drawLine(0f, h * i / 9, w, h * i / 9, line)
        line.color = accent; line.strokeWidth = u * 0.006f
        c.drawCircle(w / 2, h / 2, u * 0.30f, line)
        c.drawCircle(w / 2, h / 2, u * 0.12f, line)
        c.drawLine(w / 2 - u * 0.05f, h / 2, w / 2 + u * 0.05f, h / 2, line)
        c.drawLine(w / 2, h / 2 - u * 0.05f, w / 2, h / 2 + u * 0.05f, line)
        // narożniki — widać, czy obraz nie jest ucięty
        line.color = Color.WHITE; line.strokeWidth = u * 0.01f
        val k = u * 0.07f
        for ((cx, cy) in listOf(0f to 0f, w to 0f, w to h, 0f to h)) {
            val sx = if (cx == 0f) 1 else -1; val sy = if (cy == 0f) 1 else -1
            c.drawLine(cx, cy, cx + sx * k, cy, line); c.drawLine(cx, cy, cx, cy + sy * k, line)
        }
        text.textAlign = Paint.Align.CENTER; text.color = Color.WHITE; text.textSize = u * 0.07f
        c.drawText("Ekran DK2 działa ✓", w / 2, h / 2 - u * 0.36f, text)
    }

    private fun bars(c: Canvas, w: Float, h: Float) {
        val cs = intArrayOf(Color.WHITE, Color.YELLOW, Color.CYAN, Color.GREEN, Color.MAGENTA, Color.RED, Color.BLUE, Color.rgb(30, 30, 30))
        for (i in cs.indices) { fill.color = cs[i]; c.drawRect(w * i / cs.size, 0f, w * (i + 1) / cs.size, h * 0.72f, fill) }
        for (i in 0 until 16) { val g = i * 17; fill.color = Color.rgb(g, g, g); c.drawRect(w * i / 16, h * 0.72f, w * (i + 1) / 16, h, fill) }
    }

    private fun gradients(c: Canvas, w: Float, h: Float) {
        val rows = intArrayOf(Color.WHITE, Color.RED, Color.GREEN, Color.BLUE)
        for (i in rows.indices) {
            fill.shader = LinearGradient(0f, 0f, w, 0f, Color.BLACK, rows[i], Shader.TileMode.CLAMP)
            c.drawRect(0f, h * i / 4, w, h * (i + 1) / 4, fill)
        }
        fill.shader = null
    }

    private fun sharpness(c: Canvas, w: Float, h: Float, u: Float) {
        // lewa połowa: szachownica 1 px, prawa: linie 1/2/3 px
        fill.shader = checker
        c.drawRect(0f, 0f, w / 2, h, fill)
        fill.shader = null
        line.color = Color.WHITE
        var x = w / 2 + 4
        for (t in 1..3) {
            line.strokeWidth = t.toFloat()
            val end = x + w / 6 - 8
            while (x < end) { c.drawLine(x, 0f, x, h / 2, line); x += t * 2 }
            x += 8
        }
        var y = h / 2 + 4
        for (t in 1..3) {
            line.strokeWidth = t.toFloat()
            val end = y + h / 6 - 8
            while (y < end) { c.drawLine(w / 2, y, w, y, line); y += t * 2 }
            y += 8
        }
    }

    private fun bigLogo(c: Canvas, w: Float, h: Float, u: Float) {
        val b = logo ?: return
        val lw = u * 0.6f; val lh = lw * b.height / b.width
        c.drawBitmap(b, null, RectF((w - lw) / 2, (h - lh) / 2 - u * 0.05f, (w + lw) / 2, (h + lh) / 2 - u * 0.05f), bmpPaint)
        text.textAlign = Paint.Align.CENTER; text.color = Color.argb(220, 230, 233, 236); text.textSize = u * 0.05f
        c.drawText("IX IMU Display Pro", w / 2, (h + lh) / 2 + u * 0.06f, text)
    }

    /** Rozdzielczość, Hz, strzałka „GÓRA”, małe logo IX. */
    private fun info(c: Canvas, w: Float, h: Float, u: Float) {
        val hz = display?.refreshRate ?: 0f
        text.textAlign = Paint.Align.CENTER; text.textSize = u * 0.04f
        val label = "%d × %d · %.0f Hz".format(width, height, hz)
        val ty = h / 2 + u * 0.42f
        fill.color = Color.argb(150, 0, 0, 0)
        val tw = text.measureText(label)
        c.drawRoundRect(RectF(w / 2 - tw / 2 - u * 0.02f, ty - text.textSize, w / 2 + tw / 2 + u * 0.02f, ty + text.textSize * 0.4f), u * 0.02f, u * 0.02f, fill)
        text.color = Color.WHITE
        c.drawText(label, w / 2, ty, text)
        text.color = accent; text.textSize = u * 0.05f
        c.drawText("↑ GÓRA", w / 2, u * 0.08f, text)
        // małe logo IX (branding iX AI Software)
        val b = logo ?: return
        val lh = u * 0.05f; val lw = lh * b.width / b.height; val m = u * 0.03f
        c.drawBitmap(b, null, RectF(m, h - m - lh, m + lw, h - m), bmpPaint)
        text.textAlign = Paint.Align.RIGHT; text.textSize = u * 0.03f; text.color = Color.argb(150, 255, 255, 255)
        c.drawText("iX AI Software", w - m, h - m, text)
    }
}

/** Obraz na DK2 przez Presentation (gdy brak zgody na nakładkę — działa tylko z otwartą aplikacją). */
class StagePresentation(ctx: Context, display: Display) : Presentation(ctx, display) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(StageView(context, false))
    }
}
