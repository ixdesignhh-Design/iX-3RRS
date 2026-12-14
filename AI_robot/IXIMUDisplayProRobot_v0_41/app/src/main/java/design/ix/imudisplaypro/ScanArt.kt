package design.ix.imudisplaypro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import kotlin.math.min
import kotlin.math.sin

/**
 * v0.36: „Co widzi robot” – obraz jak ze skanera (iX AI Software).
 * Krawędzie w kolorze robota, linia skanu, siatka, szkielety ciała i dłoni, ramki przedmiotów z nazwami,
 * celownik śledzonego celu. Ten sam rysunek na brzuchu, w menu i na oczach DK2.
 */
object ScanArt {
    private val img = Paint(Paint.FILTER_BITMAP_FLAG)
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val tx = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) }
    private var tint = 0

    private fun a(col: Int, al: Int) = Color.argb(al.coerceIn(0, 255), Color.red(col), Color.green(col), Color.blue(col))

    /** [w]×[h] – cały obszar; [t] – czas w s; [col] – kolor robota; [big] – duże napisy (DK2). */
    @Synchronized   // v0.41: rysuje też wątek strony WWW (wspólne Painty)
    fun draw(c: Canvas, w: Float, h: Float, t: Float, col: Int, big: Boolean = false) {
        c.drawColor(Color.rgb(2, 5, 8))
        val s = Vision.snap
        val live = s != null && System.currentTimeMillis() - s.at < 3000
        // obszar obrazu (proporcje kadru, wyśrodkowany)
        val asp = s?.aspect ?: 0.75f
        var iw = w; var ih = w / asp
        if (ih > h) { ih = h; iw = h * asp }
        val r = RectF((w - iw) / 2, (h - ih) / 2, (w + iw) / 2, (h + ih) / 2)
        val u = min(w, h) / 100f * (if (big) 1.25f else 1f)

        // siatka
        st.color = a(col, 28); st.strokeWidth = u * 0.12f
        val step = r.width() / 12f
        var x = r.left; while (x <= r.right + 1) { c.drawLine(x, r.top, x, r.bottom, st); x += step }
        var y = r.top; while (y <= r.bottom + 1) { c.drawLine(r.left, y, r.right, y, st); y += step }

        if (!live || s == null) {
            tx.color = a(col, 200); tx.textSize = u * 4.2f; tx.textAlign = Paint.Align.CENTER
            c.drawText("WZROK · BRAK OBRAZU", w / 2, h / 2 - u * 2, tx)
            tx.textSize = u * 2.6f; tx.color = Color.argb(170, 220, 230, 240)
            c.drawText(when {
                !VisionCfg.on -> "Wzrok wyłączony (menu → Wzrok robota)"
                Vision.error.isNotEmpty() && !Vision.ready() -> Vision.error.take(60)
                else -> "Aparat działa, gdy brzuch albo menu jest na ekranie"
            }, w / 2, h / 2 + u * 3, tx)
            corners(c, r, col, u); return
        }

        // obraz krawędzi w kolorze robota
        s.scan?.let { b ->
            if (tint != col) { tint = col; img.colorFilter = PorterDuffColorFilter(col, PorterDuff.Mode.SRC_IN) }
            img.alpha = 235
            c.drawBitmap(b, null, r, img)
        }
        // linia skanu (z góry na dół, z poświatą)
        val k = (t * 0.45f) % 1f
        val sy = r.top + r.height() * k
        f.shader = LinearGradient(0f, sy - r.height() * 0.12f, 0f, sy, Color.TRANSPARENT, a(col, 90), Shader.TileMode.CLAMP)
        c.drawRect(r.left, (sy - r.height() * 0.12f).coerceAtLeast(r.top), r.right, sy, f); f.shader = null
        st.color = a(col, 220); st.strokeWidth = u * 0.35f; c.drawLine(r.left, sy, r.right, sy, st)
        // linie kineskopu
        f.color = Color.argb(40, 0, 0, 0)
        var ly = r.top; while (ly < r.bottom) { c.drawRect(r.left, ly, r.right, ly + u * 0.25f, f); ly += u * 0.8f }

        fun px(nx: Float) = r.left + nx * r.width()
        fun py(ny: Float) = r.top + ny * r.height()

        // szkielety ciała
        val bone = Color.rgb(120, 255, 200)
        for (p in s.poses) {
            st.color = a(bone, 220); st.strokeWidth = u * 0.7f
            val L = Vision.POSE_LINKS
            var i = 0
            while (i < L.size) {
                val a1 = L[i]; val b1 = L[i + 1]; i += 2
                if (p[a1 * 3 + 2] > 0.5f && p[b1 * 3 + 2] > 0.5f) c.drawLine(px(p[a1 * 3]), py(p[a1 * 3 + 1]), px(p[b1 * 3]), py(p[b1 * 3 + 1]), st)
            }
            f.color = Color.WHITE
            for (j in 0 until 33) if (p[j * 3 + 2] > 0.5f && (j == 0 || j >= 11)) c.drawCircle(px(p[j * 3]), py(p[j * 3 + 1]), u * 0.6f, f)
        }
        // dłonie
        val handCol = Color.rgb(255, 200, 80)
        for (hd in s.hands) {
            st.color = a(handCol, 230); st.strokeWidth = u * 0.45f
            val L = Vision.HAND_LINKS; val p = hd.pts
            var i = 0
            while (i < L.size) { val a1 = L[i]; val b1 = L[i + 1]; i += 2; c.drawLine(px(p[a1 * 2]), py(p[a1 * 2 + 1]), px(p[b1 * 2]), py(p[b1 * 2 + 1]), st) }
            f.color = handCol
            for (j in 0 until 21) c.drawCircle(px(p[j * 2]), py(p[j * 2 + 1]), u * 0.38f, f)
            val g = Vision.gestShort(hd.gesture)
            if (g.isNotEmpty()) label(c, px(hd.box.l), py(hd.box.t) - u * 1.2f, g, handCol, u)
        }
        // twarze
        for (fc in s.faces) {
            val br = RectF(px(fc.l), py(fc.t), px(fc.r), py(fc.b))
            bracket(c, br, Color.rgb(120, 220, 255), u, 0.25f)
            label(c, br.left, br.top - u * 1.2f, "TWARZ %d%%".format((fc.score * 100).toInt()), Color.rgb(120, 220, 255), u)
        }
        // przedmioty
        for (o in s.objects) {
            if (o.label == "person" && (s.poses.isNotEmpty() || s.faces.isNotEmpty())) continue
            val br = RectF(px(o.l), py(o.t), px(o.r), py(o.b))
            val oc = if (o.label == "person") Color.rgb(120, 255, 200) else Color.rgb(255, 120, 220)
            st.color = a(oc, 150); st.strokeWidth = u * 0.25f; c.drawRect(br, st)
            bracket(c, br, oc, u, 0.2f)
            label(c, br.left, br.top - u * 1.2f, "${Vision.plName(o.label).uppercase()} %d%%".format((o.score * 100).toInt()), oc, u)
        }
        // śledzony cel – obracający się celownik
        s.lock?.let { lb ->
            val cx = px(lb.cx); val cy = py(lb.cy)
            val rr = maxOf(r.width() * lb.w, r.height() * lb.h) * 0.62f + u * 2f
            st.color = Color.rgb(255, 70, 60); st.strokeWidth = u * 0.6f
            c.save(); c.rotate(t * 60f, cx, cy)
            for (q in 0 until 4) c.drawArc(RectF(cx - rr, cy - rr, cx + rr, cy + rr), q * 90f + 10f, 50f, false, st)
            c.restore()
            label(c, cx - rr, cy + rr + u * 3.2f, "CEL: ${s.lockLabel.uppercase()}", Color.rgb(255, 70, 60), u)
        }
        // punkt, na który patrzy robot
        if (s.hasTarget) {
            val cx = px(s.targetX); val cy = py(s.targetY)
            st.color = Color.WHITE; st.strokeWidth = u * 0.3f
            val d = u * 2.2f
            c.drawLine(cx - d, cy, cx - d * 0.4f, cy, st); c.drawLine(cx + d * 0.4f, cy, cx + d, cy, st)
            c.drawLine(cx, cy - d, cx, cy - d * 0.4f, st); c.drawLine(cx, cy + d * 0.4f, cx, cy + d, st)
            f.color = Color.WHITE; c.drawCircle(cx, cy, u * 0.35f, f)
        }

        corners(c, r, col, u)
        // napisy HUD
        tx.textAlign = Paint.Align.LEFT; tx.textSize = u * 2.4f; tx.color = a(col, 230)
        val blink = if (sin(t * 6f) > 0) "●" else "○"
        c.drawText("$blink WZROK iX  %.0f KL/S".format(s.fps), r.left + u * 2, r.top + u * 3.4f, tx)
        tx.textAlign = Paint.Align.RIGHT
        val people = maxOf(s.faces.size, s.poses.size)
        val things = s.objects.count { it.label != "person" }
        c.drawText("OSOBY $people · PRZEDMIOTY $things" + (if (s.hasTarget && s.distM > 0) " · %.1f M".format(s.distM) else ""), r.right - u * 2, r.bottom - u * 1.6f, tx)
    }

    private fun label(c: Canvas, x: Float, y: Float, t: String, col: Int, u: Float) {
        tx.textAlign = Paint.Align.LEFT; tx.textSize = u * 2.1f
        val wdt = tx.measureText(t)
        f.color = Color.argb(170, 0, 0, 0); c.drawRect(x, y - u * 2.1f, x + wdt + u * 1.2f, y + u * 0.6f, f)
        tx.color = col; c.drawText(t, x + u * 0.6f, y, tx)
    }

    private fun bracket(c: Canvas, r: RectF, col: Int, u: Float, frac: Float) {
        st.color = col; st.strokeWidth = u * 0.5f
        val L = minOf(r.width(), r.height()) * frac
        c.drawLine(r.left, r.top, r.left + L, r.top, st); c.drawLine(r.left, r.top, r.left, r.top + L, st)
        c.drawLine(r.right, r.top, r.right - L, r.top, st); c.drawLine(r.right, r.top, r.right, r.top + L, st)
        c.drawLine(r.left, r.bottom, r.left + L, r.bottom, st); c.drawLine(r.left, r.bottom, r.left, r.bottom - L, st)
        c.drawLine(r.right, r.bottom, r.right - L, r.bottom, st); c.drawLine(r.right, r.bottom, r.right, r.bottom - L, st)
    }

    private fun corners(c: Canvas, r: RectF, col: Int, u: Float) = bracket(c, RectF(r.left + u, r.top + u, r.right - u, r.bottom - u), a(col, 230), u, 0.08f)
}

/** v0.36: widok skanera (menu, DK2). */
class ScanView(ctx: Context, private val big: Boolean = false) : View(ctx) {
    private val t0 = System.nanoTime()
    private var running = false
    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; postInvalidateOnAnimation() }
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }
    override fun onDraw(c: Canvas) {
        ScanArt.draw(c, width.toFloat(), height.toFloat(), (System.nanoTime() - t0) / 1e9f, RobotBus.color(), big)
        if (running) postInvalidateOnAnimation()
    }
}
