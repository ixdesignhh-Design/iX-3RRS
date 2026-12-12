package design.ix.imudisplaypro

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.view.animation.OvershootInterpolator

/** Styl „szkła” jak w najnowszym iOS — przezroczyste, płynne elementy. iX AI Software */
object Glass {

    fun lighten(c: Int, f: Float) = Color.rgb(
        (Color.red(c) + (255 - Color.red(c)) * f).toInt(),
        (Color.green(c) + (255 - Color.green(c)) * f).toInt(),
        (Color.blue(c) + (255 - Color.blue(c)) * f).toInt()
    )

    private fun dp(ctx: Context, v: Float) = v * ctx.resources.displayMetrics.density

    /** Szklana kapsuła: półprzezroczyste wypełnienie, jasna krawędź, odblask u góry. */
    fun pill(ctx: Context, radiusDp: Float = 22f, fillAlpha: Int = 40, tint: Int? = null): Drawable {
        val r = dp(ctx, radiusDp)
        val base = GradientDrawable().apply {
            cornerRadius = r
            setColor(if (tint != null) Color.argb(165, Color.red(tint), Color.green(tint), Color.blue(tint))
                     else Color.argb(fillAlpha, 255, 255, 255))
            setStroke(dp(ctx, 1f).toInt().coerceAtLeast(1), Color.argb(75, 255, 255, 255))
        }
        val shine = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(52, 255, 255, 255), Color.argb(8, 255, 255, 255), Color.argb(0, 255, 255, 255))
        ).apply { cornerRadius = r }
        return LayerDrawable(arrayOf(base, shine))
    }

    /** Ciemna szklana karta (panele, arkusz ustawień). */
    fun card(ctx: Context, radiusDp: Float = 14f, alpha: Int = 175, topOnly: Boolean = false): Drawable {
        val r = dp(ctx, radiusDp.coerceAtMost(16f))
        val radii = if (topOnly) floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) else FloatArray(8) { r }
        // płynne szkło: półprzezroczyste tło, połysk u góry, jasna krawędź (załamanie światła)
        val base = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb((alpha * 0.72f).toInt(), 46, 50, 58), Color.argb((alpha * 0.82f).toInt(), 22, 24, 30))).apply {
            cornerRadii = radii
            setStroke(dp(ctx, 1f).toInt().coerceAtLeast(1), Color.argb(46, 255, 255, 255))
        }
        val sheen = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(34, 255, 255, 255), Color.argb(6, 255, 255, 255), Color.argb(0, 255, 255, 255))).apply { cornerRadii = radii }
        val rim = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(70, 255, 255, 255), Color.argb(0, 255, 255, 255), Color.argb(0, 255, 255, 255), Color.argb(26, 255, 255, 255))).apply {
            cornerRadii = radii; setColor(Color.TRANSPARENT)
            setStroke(dp(ctx, 0.8f).toInt().coerceAtLeast(1), Color.argb(55, 255, 255, 255))
        }
        return LayerDrawable(arrayOf(base, sheen, rim))
    }

    /** Płynna animacja wciśnięcia: zmniejszenie + sprężynujący powrót. */
    @SuppressLint("ClickableViewAccessibility")
    fun press(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN ->
                    view.animate().scaleX(0.92f).scaleY(0.92f).alpha(0.8f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(320)
                        .setInterpolator(OvershootInterpolator(2.6f)).start()
            }
            false
        }
    }

    fun font(bold: Boolean = false): Typeface =
        Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)

    /** Przycisk paska narzędzi: symbol + podpis. */
    fun toolButton(ctx: Context, glyph: String, label: String, onClick: (LinearLayout) -> Unit): LinearLayout {
        val d = ctx.resources.displayMetrics.density
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(0, (7 * d).toInt(), 0, (7 * d).toInt())
            isClickable = true
            addView(TextView(ctx).apply {
                text = glyph; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            })
            addView(TextView(ctx).apply {
                text = label; textSize = 10.5f; setTextColor(Color.argb(215, 255, 255, 255))
                gravity = Gravity.CENTER; typeface = font(true); tag = "label"
            })
            press(this)
            setOnClickListener { onClick(this) }
        }
    }

    fun setToolLabel(b: LinearLayout, text: String) {
        (b.findViewWithTag<TextView>("label"))?.text = text
    }

    /** Szklany przycisk tekstowy (kapsuła). */
    fun textButton(ctx: Context, text: String, tint: Int? = null, onClick: (TextView) -> Unit): TextView {
        val d = ctx.resources.displayMetrics.density
        return TextView(ctx).apply {
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = font(true)
            gravity = Gravity.CENTER
            background = pill(ctx, 11f, 46, tint)
            setPadding((16 * d).toInt(), (10 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())
            isClickable = true
            press(this)
            setOnClickListener { onClick(this) }
        }
    }

    fun tintSeek(seek: SeekBar, accent: Int) {
        seek.progressTintList = ColorStateList.valueOf(accent)
        seek.progressBackgroundTintList = ColorStateList.valueOf(Color.argb(90, 255, 255, 255))
        seek.thumbTintList = ColorStateList.valueOf(Color.WHITE)
    }

    /** Przełącznik w stylu iOS: biały suwak, tor w kolorze akcentu. */
    fun tintSwitch(sw: Switch, accent: Int) {
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        sw.thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, Color.rgb(230, 230, 230)))
        sw.trackTintList = ColorStateList(states, intArrayOf(accent, Color.argb(110, 255, 255, 255)))
    }

    /** Rozmycie widoku (Android 12+), np. tła pod arkuszem ustawień. */
    fun blur(v: View, on: Boolean) {
        if (Build.VERSION.SDK_INT >= 31) {
            v.setRenderEffect(if (on) RenderEffect.createBlurEffect(28f, 28f, Shader.TileMode.CLAMP) else null)
        }
    }
}

/** Kontrolka segmentowa jak w iOS z płynnie przesuwanym, szklanym wskaźnikiem. */
class GlassSegmented(
    ctx: Context,
    private val items: List<String>,
    accent: Int,
    private val onSelect: (Int) -> Unit
) : FrameLayout(ctx) {

    private val d = ctx.resources.displayMetrics.density
    private val indicator = View(ctx)
    private val row = LinearLayout(ctx)
    private val labels = mutableListOf<TextView>()
    var selected = 0
        private set

    init {
        background = Glass.pill(ctx, 12f, 34)
        val p = (3 * d).toInt()
        setPadding(p, p, p, p)
        indicator.background = Glass.pill(ctx, 10f, 60, accent)
        // wysokość 0 przy pomiarze — inaczej pusty View z MATCH_PARENT rozciąga kontrolkę na cały ekran
        addView(indicator, LayoutParams(0, 0))
        row.orientation = LinearLayout.HORIZONTAL
        items.forEachIndexed { i, t ->
            val tv = TextView(ctx).apply {
                text = t; gravity = Gravity.CENTER; setTextColor(Color.WHITE); textSize = 12.5f
                typeface = Glass.font(true); setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
                isClickable = true
                setOnClickListener { select(i, true) }
            }
            labels += tv
            row.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    fun setAccent(accent: Int) { indicator.background = Glass.pill(context, 10f, 60, accent) }

    private fun segW() = ((width - paddingLeft - paddingRight) / items.size.coerceAtLeast(1))

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (h == oldh && w == oldw) return
        post {
            // v0.33: zatrzymaj animację z select() sprzed pomiaru – inaczej po 360 ms wskaźnik wracał na 1. zakładkę
            indicator.animate().cancel()
            indicator.layoutParams = LayoutParams(segW(), (height - paddingTop - paddingBottom).coerceAtLeast(0))
            indicator.translationX = selected * segW().toFloat()
        }
    }

    fun select(i: Int, fromUser: Boolean) {
        selected = i.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        val w = segW()
        indicator.animate().cancel()
        // v0.33: przed pomiarem (szerokość 0) albo przy ustawianiu z kodu – bez animacji, od razu we właściwym miejscu.
        // Wcześniej select() przed pomiarem animował wskaźnik do 0 i nadpisywał pozycję ustawioną w onSizeChanged.
        if (w <= 0 || !fromUser || !isLaidOut) indicator.translationX = selected * w.toFloat()
        else indicator.animate().translationX(selected * w.toFloat()).setDuration(360)
            .setInterpolator(OvershootInterpolator(1.1f)).start()
        labels.forEachIndexed { k, tv -> tv.alpha = if (k == selected) 1f else 0.6f }
        if (fromUser) onSelect(selected)
    }
}
