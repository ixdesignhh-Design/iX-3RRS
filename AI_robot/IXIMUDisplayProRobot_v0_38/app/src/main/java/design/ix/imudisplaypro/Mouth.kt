package design.ix.imudisplaypro

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * Usta robota LED — iX AI Software. Style: equalizer, usta z diod, fala, kratka.
 * Poziom otwarcia z RobotBus.mouthLevel() (komunikaty; w v0.7 synchronizacja z głosem).
 */
object Mouth {
    val STYLES = listOf("Equalizer", "Usta LED", "Fala", "Kratka")
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()

    fun draw(c: Canvas, r: RectF, style: Int, t: Float, col: Int) {
        val lvl = RobotBus.mouthLevel(t)
        val emo = RobotBus.effectiveEmotion()
        val st = RobotBus.effectiveState()
        val speaking = lvl > 0.02f
        when (style) {
            1 -> lips(c, r, lvl, emo, st, col, speaking)
            2 -> wave(c, r, lvl, t, emo, col, speaking)
            3 -> grille(c, r, lvl, t, col, speaking, emo)
            else -> equalizer(c, r, lvl, t, emo, col, speaking)
        }
    }

    /** Krzywizna uśmiechu wg emocji: + uśmiech, − smutek. */
    private fun smile(emo: Int, st: Int) = when {
        st == RobotBus.ST_LAUGH -> 1f; st == RobotBus.ST_PAIN -> -0.6f; st == RobotBus.ST_SLEEP -> 0f
        emo == 1 -> 0.8f; emo == 2 -> -0.7f; emo == 3 -> -0.4f; emo == 4 -> 0f; else -> 0.25f
    }

    private fun equalizer(c: Canvas, r: RectF, lvl: Float, t: Float, emo: Int, col: Int, speaking: Boolean) {
        val n = 15; val gap = r.width() / n; val bw = gap * 0.6f
        val sm = smile(emo, RobotBus.effectiveState())
        for (i in 0 until n) {
            val x = r.left + gap * (i + 0.5f)
            val f = (i - (n - 1) / 2f) / ((n - 1) / 2f)       // -1..1
            val base = r.height() * 0.08f
            val a = if (speaking) (0.2f + 0.8f * abs(sin(t * 11f + i * 1.3f) * sin(t * 4.3f + i * 0.7f))) * lvl * r.height() * (1f - 0.55f * f * f) else base
            val yOff = -sm * (1f - f * f) * r.height() * 0.28f * (if (speaking) 0.3f else 1f)
            val cy = r.centerY() - yOff
            val h = a.coerceAtLeast(base)
            // kolumna z „diod”
            val segs = (h / (bw * 0.9f)).toInt().coerceAtLeast(1)
            for (k in 0 until segs) {
                val y0 = cy - h / 2 + k * (h / segs)
                fill.color = Color.argb(230 - k * 6, Color.red(col), Color.green(col), Color.blue(col))
                c.drawRoundRect(RectF(x - bw / 2, y0 + 1, x + bw / 2, y0 + h / segs - 1), bw * 0.3f, bw * 0.3f, fill)
            }
        }
    }

    private fun lips(c: Canvas, r: RectF, lvl: Float, emo: Int, st: Int, col: Int, speaking: Boolean) {
        // macierz diod; kształt ust = obszar między górną a dolną krzywą
        val cols = 24; val rows = 9
        val sx = r.width() / cols; val sy = r.height() / rows
        val sm = smile(emo, st)
        val open = if (speaking) 0.15f + 0.85f * lvl else if (emo == 4) 0.45f else 0.08f
        for (i in 0 until cols) for (j in 0 until rows) {
            val f = (i + 0.5f) / cols * 2 - 1          // -1..1
            val y = (j + 0.5f) / rows * 2 - 1          // -1..1
            val curve = -sm * (1 - f * f) * 0.55f      // uśmiech: kąciki w górę
            val width = 1 - f * f
            val top = curve - open * width * 0.9f - 0.08f * width
            val bottom = curve + open * width * 0.9f + 0.08f * width
            val on = y in top..bottom && abs(f) < 0.96f
            fill.color = if (on) col else Color.argb(28, 255, 255, 255)
            c.drawCircle(r.left + sx * (i + 0.5f), r.top + sy * (j + 0.5f), min(sx, sy) * 0.36f, fill)
        }
    }

    private fun wave(c: Canvas, r: RectF, lvl: Float, t: Float, emo: Int, col: Int, speaking: Boolean) {
        val sm = smile(emo, RobotBus.effectiveState())
        stroke.color = col; stroke.strokeWidth = r.height() * 0.08f
        path.reset()
        val n = 80
        for (i in 0..n) {
            val f = i / n.toFloat(); val ff = f * 2 - 1
            val env = sin(f * PI.toFloat())
            val amp = if (speaking) lvl * r.height() * 0.42f * env * (sin(t * 20f + f * 18f) * 0.7f + sin(t * 9f + f * 31f) * 0.3f) else 0f
            val y = r.centerY() - sm * (1 - ff * ff) * r.height() * 0.3f + amp
            val x = r.left + f * r.width()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        stroke.color = Color.argb(70, Color.red(col), Color.green(col), Color.blue(col)); stroke.strokeWidth = r.height() * 0.22f
        c.drawPath(path, stroke)
        stroke.color = col; stroke.strokeWidth = r.height() * 0.07f
        c.drawPath(path, stroke)
    }

    private fun grille(c: Canvas, r: RectF, lvl: Float, t: Float, col: Int, speaking: Boolean, emo: Int) {
        fill.color = Color.rgb(14, 16, 20)
        c.drawRoundRect(r, r.height() * 0.3f, r.height() * 0.3f, fill)
        val n = 11; val gap = r.width() / n
        for (i in 0 until n) {
            val x = r.left + gap * (i + 0.5f)
            val f = (i - (n - 1) / 2f) / ((n - 1) / 2f)
            val lit = if (speaking) (lvl * (1f - 0.6f * f * f) * (0.6f + 0.4f * sin(t * 13f + i))) else if (emo == 1) 0.25f * (1 - f * f) else 0.08f
            fill.color = Color.argb((40 + 215 * lit.coerceIn(0f, 1f)).toInt(), Color.red(col), Color.green(col), Color.blue(col))
            c.drawRoundRect(RectF(x - gap * 0.3f, r.top + r.height() * 0.18f, x + gap * 0.3f, r.bottom - r.height() * 0.18f), gap * 0.2f, gap * 0.2f, fill)
        }
        stroke.color = Color.argb(140, 170, 180, 195); stroke.strokeWidth = 2f
        c.drawRoundRect(r, r.height() * 0.3f, r.height() * 0.3f, stroke)
    }
}
