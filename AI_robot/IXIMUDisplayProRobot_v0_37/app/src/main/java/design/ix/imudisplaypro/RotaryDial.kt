package design.ix.imudisplaypro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Jog obrotowy – kółko, które kręci się palcem. 0° = góra ekranu, zgodnie z ruchem wskazówek zegara = dodatnie.
 * Zero bibliotek: czysty Canvas.
 *
 * [onTurn] dostaje (kąt bezwzględny, przyrost od ostatniego wywołania). Wywołania są ograniczone do [minIntervalMs],
 * przyrost jest sumowany, więc nic nie ginie.
 */
class RotaryDial(
    ctx: Context,
    private val accent: Int,
    private val caption: String,
    var angle: Float = 0f,
    private val minIntervalMs: Long = 90,
    private val onTurn: (angle: Float, delta: Float) -> Unit
) : View(ctx) {

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 6f; color = Color.argb(70, 255, 255, 255) }
    private val ringActive = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 6f; strokeCap = Paint.Cap.ROUND; color = accent }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 3f; color = Color.argb(110, 255, 255, 255) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.argb(40, 255, 255, 255) }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = accent }
    private val knobEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.WHITE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER }
    private val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(170, 255, 255, 255); textAlign = Paint.Align.CENTER }

    private var lastTouch = 0f
    private var pending = 0f
    private var lastSend = 0L

    override fun onMeasure(w: Int, h: Int) {
        val s = min(MeasureSpec.getSize(w).takeIf { it > 0 } ?: 600, (resources.displayMetrics.density * 240).toInt())
        setMeasuredDimension(s, s)
    }

    private fun touchAngle(x: Float, y: Float): Float {
        val cx = width / 2f; val cy = height / 2f
        return Math.toDegrees(atan2((x - cx).toDouble(), (cy - y).toDouble())).toFloat()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                lastTouch = touchAngle(e.x, e.y); return true
            }
            MotionEvent.ACTION_MOVE -> {
                val a = touchAngle(e.x, e.y)
                var d = a - lastTouch
                while (d > 180f) d -= 360f
                while (d < -180f) d += 360f
                lastTouch = a
                angle += d; pending += d
                invalidate()
                val now = System.currentTimeMillis()
                if (now - lastSend >= minIntervalMs) flush(now)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                flush(System.currentTimeMillis())
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    private fun flush(now: Long) {
        if (pending == 0f) return
        val d = pending; pending = 0f; lastSend = now
        onTurn(angle, d)
    }

    /** Ustawia kąt z zewnątrz (bez wywołania [onTurn]). */
    fun setAngleSilently(a: Float) { angle = a; invalidate() }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = min(cx, cy) - 14f
        c.drawCircle(cx, cy, r, fill)
        c.drawCircle(cx, cy, r, ring)
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            val r1 = r - (if (i % 3 == 0) 22f else 12f)
            c.drawLine(cx + (r * sin(a)).toFloat(), cy - (r * cos(a)).toFloat(), cx + (r1 * sin(a)).toFloat(), cy - (r1 * cos(a)).toFloat(), tick)
        }
        // znacznik przodu (góra kółka)
        val mark = Path().apply { moveTo(cx, cy - r - 10f); lineTo(cx - 12f, cy - r + 10f); lineTo(cx + 12f, cy - r + 10f); close() }
        c.drawPath(mark, knob)
        // wskaźnik kąta
        val a = Math.toRadians(angle.toDouble())
        val kx = cx + ((r - 6f) * sin(a)).toFloat(); val ky = cy - ((r - 6f) * cos(a)).toFloat()
        c.drawLine(cx, cy, kx, ky, ringActive)
        c.drawCircle(kx, ky, 17f, knob); c.drawCircle(kx, ky, 17f, knobEdge)
        txt.textSize = r * 0.30f
        var shown = angle % 360f
        if (shown > 180f) shown -= 360f
        if (shown < -180f) shown += 360f
        c.drawText("%+.0f°".format(shown), cx, cy + txt.textSize * 0.35f, txt)
        sub.textSize = r * 0.13f
        c.drawText(caption, cx, cy + r * 0.52f, sub)
    }
}
