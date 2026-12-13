package design.ix.imudisplaypro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import kotlin.math.abs

/**
 * Lista na brzuchu (szkło iX): playlista utworów z telefonu i wybór stacji radiowych.
 * Zakładki: UTWORY · ULUBIONE · POLSKA · NIEMCY · ŚWIAT. Dotknięcie gra, przytrzymanie stacji dodaje/usuwa z ulubionych.
 */
object MusicList {
    const val TRACKS = 0; const val FAV = 1; const val PL = 2; const val DE = 3; const val WORLD = 4
    private val TABS = listOf("UTWORY", "ULUBIONE", "POLSKA", "NIEMCY", "ŚWIAT")
    @Volatile var visible = false; private set
    private var tab = TRACKS
    private var scroll = 0f; private var vel = 0f
    @Volatile private var stations: List<Music.Station> = emptyList()
    @Volatile private var loading = false
    private val cache = HashMap<Int, List<Music.Station>>()
    private val main = Handler(Looper.getMainLooper())

    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tx = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) }
    private val panel = RectF(); private val list = RectF()
    private var rowH = 1f
    private val tabR = Array(5) { RectF() }
    private val closeR = RectF(); private val allR = RectF(); private val shufR = RectF()

    fun open(ctx: Context, t: Int) {
        visible = true; select(ctx, t); SoundFx.play(SoundFx.CLICK)
    }
    fun close() { visible = false }

    private fun select(ctx: Context, t: Int) {
        tab = t; scroll = 0f; vel = 0f
        if (t == TRACKS && Music.tracks.isEmpty()) Thread { Music.scan(ctx) }.start()
        if (t >= PL) {
            cache[t]?.let { stations = it; return }
            stations = emptyList(); loading = true
            Thread {
                val r = Music.search("", when (t) { PL -> "PL"; DE -> "DE"; else -> "" })
                main.post { cache[t] = r; if (tab == t) stations = r; loading = false }
            }.start()
        }
        // przewiń do grającego
        if (t == TRACKS && Music.mode == Music.FILE && Music.qPos in Music.queue.indices) scroll = (Music.queue[Music.qPos] - 2).coerceAtLeast(0) * 1f
    }

    private fun items(): Int = when (tab) { TRACKS -> Music.tracks.size; FAV -> Music.favorites.size; else -> stations.size }

    fun draw(c: Canvas, w: Float, h: Float, t: Float, col: Int) {
        if (!visible) return
        f.color = Color.argb(150, 0, 0, 0); c.drawRect(0f, 0f, w, h, f)
        val m = w * 0.05f
        panel.set(m, h * 0.08f, w - m, h * 0.92f)
        val r = w * 0.05f
        // szkło
        f.shader = LinearGradient(0f, panel.top, 0f, panel.bottom, Color.argb(235, 34, 38, 46), Color.argb(235, 14, 16, 20), Shader.TileMode.CLAMP)
        c.drawRoundRect(panel, r, r, f); f.shader = null
        f.shader = LinearGradient(0f, panel.top, 0f, panel.top + h * 0.08f, Color.argb(60, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRoundRect(panel, r, r, f); f.shader = null
        st.color = Color.argb(120, 255, 255, 255); st.strokeWidth = 2f; c.drawRoundRect(panel, r, r, st)
        st.color = Skins.withA(col, 160); st.strokeWidth = 3f; c.drawRoundRect(RectF(panel.left + 3, panel.top + 3, panel.right - 3, panel.bottom - 3), r, r, st)
        // nagłówek
        val u = w
        tx.textAlign = Paint.Align.LEFT; tx.textSize = u * 0.05f; tx.color = Color.WHITE
        c.drawText(if (tab == TRACKS) "Playlista" else "Stacje radiowe", panel.left + u * 0.05f, panel.top + u * 0.09f, tx)
        tx.textSize = u * 0.028f; tx.color = Color.argb(170, 220, 228, 240)
        c.drawText("iX AI SOFTWARE · " + (if (tab == TRACKS) "${Music.tracks.size} utworów" else "przytrzymaj = ulubiona"), panel.left + u * 0.05f, panel.top + u * 0.13f, tx)
        closeR.set(panel.right - u * 0.15f, panel.top + u * 0.03f, panel.right - u * 0.04f, panel.top + u * 0.13f)
        button(c, closeR, "✕", col, false)
        // zakładki
        val ty = panel.top + u * 0.16f; val th = u * 0.085f
        val tw = (panel.width() - u * 0.08f - u * 0.02f * 4) / 5f
        for (i in 0 until 5) {
            val x = panel.left + u * 0.04f + i * (tw + u * 0.02f)
            tabR[i].set(x, ty, x + tw, ty + th)
            button(c, tabR[i], TABS[i], col, i == tab)
        }
        // przyciski playlisty
        var top = ty + th + u * 0.03f
        if (tab == TRACKS) {
            allR.set(panel.left + u * 0.04f, top, panel.centerX() - u * 0.01f, top + th)
            shufR.set(panel.centerX() + u * 0.01f, top, panel.right - u * 0.04f, top + th)
            button(c, allR, "▶  GRAJ WSZYSTKO", col, false)
            button(c, shufR, if (Music.shuffle) "⤮  LOSOWO: WŁ" else "⤮  LOSOWO: WYŁ", col, Music.shuffle)
            top += th + u * 0.03f
        } else { allR.setEmpty(); shufR.setEmpty() }
        // lista
        list.set(panel.left + u * 0.03f, top, panel.right - u * 0.03f, panel.bottom - u * 0.04f)
        rowH = u * 0.115f
        val n = items()
        // bezwładność przewijania
        if (!dragging && abs(vel) > 0.01f) { scroll += vel; vel *= 0.92f }
        val maxS = (n - list.height() / rowH).coerceAtLeast(0f)
        scroll = scroll.coerceIn(0f, maxS)
        c.save(); c.clipRect(list)
        val first = scroll.toInt()
        val off = (scroll - first) * rowH
        var i = first
        var y = list.top - off
        while (y < list.bottom && i < n) {
            row(c, i, RectF(list.left, y, list.right, y + rowH - u * 0.01f), col, t)
            y += rowH; i++
        }
        if (n == 0) {
            tx.textAlign = Paint.Align.CENTER; tx.textSize = u * 0.035f; tx.color = Color.argb(200, 220, 228, 240)
            val msg = when {
                tab == TRACKS -> "Brak utworów albo brak zgody na muzykę — nadaj ją w menu Muzyka i radio"
                loading -> "Wczytuję stacje…"
                else -> "Brak stacji (sprawdź internet)"
            }
            c.drawText(msg.take(48), list.centerX(), list.top + u * 0.1f, tx)
            if (msg.length > 48) c.drawText(msg.drop(48), list.centerX(), list.top + u * 0.15f, tx)
        }
        c.restore()
        // pasek przewijania
        if (n > 0 && maxS > 0) {
            val vis = list.height() / (n * rowH)
            val bh = (list.height() * vis).coerceAtLeast(u * 0.05f)
            val by = list.top + (list.height() - bh) * (scroll / maxS)
            f.color = Skins.withA(col, 160); c.drawRoundRect(list.right + u * 0.008f, by, list.right + u * 0.018f, by + bh, 6f, 6f, f)
        }
    }

    private fun button(c: Canvas, r: RectF, s: String, col: Int, on: Boolean) {
        val rad = r.height() / 2
        f.shader = LinearGradient(0f, r.top, 0f, r.bottom, if (on) Skins.withA(col, 200) else Color.argb(90, 255, 255, 255), if (on) Skins.withA(col, 110) else Color.argb(30, 255, 255, 255), Shader.TileMode.CLAMP)
        c.drawRoundRect(r, rad, rad, f); f.shader = null
        st.color = Color.argb(110, 255, 255, 255); st.strokeWidth = 1.5f; c.drawRoundRect(r, rad, rad, st)
        tx.textAlign = Paint.Align.CENTER; tx.textSize = r.height() * 0.42f; tx.color = Color.WHITE
        val tw = tx.measureText(s); if (tw > r.width() * 0.9f) tx.textSize *= r.width() * 0.9f / tw
        c.drawText(s, r.centerX(), r.centerY() + tx.textSize * 0.35f, tx)
    }

    private fun row(c: Canvas, i: Int, r: RectF, col: Int, t: Float) {
        val title: String; val sub: String; val playing: Boolean; var fav = false
        if (tab == TRACKS) {
            val tr = Music.tracks.getOrNull(i) ?: return
            title = tr.title; sub = (if (tr.artist.isNotBlank()) tr.artist + " · " else "") + "%d:%02d".format(tr.dur / 60000, tr.dur / 1000 % 60)
            playing = Music.mode == Music.FILE && Music.qPos in Music.queue.indices && Music.queue[Music.qPos] == i
        } else {
            val s = (if (tab == FAV) Music.favorites.getOrNull(i) else stations.getOrNull(i)) ?: return
            title = s.name; sub = listOf(s.country, s.tags.take(40)).filter { it.isNotBlank() }.joinToString(" · ")
            playing = Music.mode == Music.RADIO && Music.station?.name == s.name
            fav = Music.favorites.any { it.name == s.name }
        }
        val rad = r.height() * 0.25f
        f.color = if (playing) Skins.withA(col, 70) else if (i == pressedRow) Color.argb(60, 255, 255, 255) else Color.argb(22, 255, 255, 255)
        c.drawRoundRect(r, rad, rad, f)
        if (playing) { st.color = Skins.withA(col, 200); st.strokeWidth = 2.5f; c.drawRoundRect(r, rad, rad, st) }
        // ikona
        val ix = r.left + r.height() * 0.5f; val iy = r.centerY()
        f.color = if (playing) col else Color.argb(80, 255, 255, 255)
        if (playing && (Music.playing)) {
            for (k in 0 until 3) { val hh = r.height() * (0.15f + 0.2f * abs(kotlin.math.sin(t * 7f + k * 1.3f))); c.drawRect(ix - r.height() * 0.15f + k * r.height() * 0.11f, iy + r.height() * 0.2f - hh * 2, ix - r.height() * 0.08f + k * r.height() * 0.11f, iy + r.height() * 0.2f, f) }
        } else {
            tx.textAlign = Paint.Align.CENTER; tx.textSize = r.height() * 0.4f; tx.color = if (fav) Color.rgb(255, 200, 70) else Color.argb(170, 255, 255, 255)
            c.drawText(if (tab == TRACKS) "♪" else if (fav) "★" else "📻", ix, iy + tx.textSize * 0.35f, tx)
        }
        tx.textAlign = Paint.Align.LEFT
        val x = r.left + r.height() * 1.05f; val maxW = r.right - x - r.height() * 0.2f
        tx.textSize = r.height() * 0.36f; tx.color = Color.WHITE
        c.drawText(fit(title, maxW), x, r.top + r.height() * 0.46f, tx)
        tx.textSize = r.height() * 0.26f; tx.color = Color.argb(160, 220, 228, 240)
        c.drawText(fit(sub, maxW), x, r.top + r.height() * 0.82f, tx)
    }

    private fun fit(s: String, w: Float): String {
        if (tx.measureText(s) <= w) return s
        var e = s.length
        while (e > 1 && tx.measureText(s.take(e) + "…") > w) e--
        return s.take(e) + "…"
    }

    // ---- dotyk
    private var dragging = false; private var downY = 0f; private var lastY = 0f; private var moved = 0f; private var downT = 0L
    private var pressedRow = -1

    fun touch(e: MotionEvent, ctx: Context): Boolean {
        if (!visible) return false
        val x = e.x; val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = y; lastY = y; moved = 0f; downT = System.currentTimeMillis(); vel = 0f
                dragging = list.contains(x, y)
                pressedRow = if (dragging) (scroll + (y - list.top) / rowH).toInt() else -1
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                val d = (lastY - y) / rowH
                scroll += d; vel = d; lastY = y; moved += abs(d)
                if (moved > 0.15f) pressedRow = -1
            }
            MotionEvent.ACTION_UP -> {
                val wasDrag = dragging; dragging = false
                val row = pressedRow; pressedRow = -1
                if (wasDrag && moved < 0.15f && row in 0 until items()) { pick(ctx, row, System.currentTimeMillis() - downT > 600); return true }
                if (wasDrag) return true
                when {
                    closeR.contains(x, y) || !panel.contains(x, y) -> { close(); SoundFx.play(SoundFx.CLICK) }
                    allR.contains(x, y) -> { if (Music.tracks.isNotEmpty()) { Music.playAll(); SoundFx.play(SoundFx.CLICK) } }
                    shufR.contains(x, y) -> { Music.shuffle = !Music.shuffle; SoundFx.play(SoundFx.CLICK) }
                    else -> for (i in 0 until 5) if (tabR[i].contains(x, y)) select(ctx, i)
                }
            }
            MotionEvent.ACTION_CANCEL -> { dragging = false; pressedRow = -1 }
        }
        return true
    }

    private fun pick(ctx: Context, i: Int, long: Boolean) {
        SoundFx.play(SoundFx.CLICK)
        if (tab == TRACKS) {
            val idx = Music.tracks.indices.toMutableList()
            if (Music.shuffle) { idx.remove(i); idx.shuffle(); idx.add(0, i); Music.shuffle = false; Music.playList(idx, 0); Music.shuffle = true }
            else Music.playList(idx, i)
            return
        }
        val s = (if (tab == FAV) Music.favorites.getOrNull(i) else stations.getOrNull(i)) ?: return
        if (long) {
            val k = Music.favorites.indexOfFirst { it.name == s.name }
            if (k >= 0) { Music.favorites.removeAt(k); RobotBus.say("Usunięto z ulubionych: ${s.name}", 1800) }
            else { Music.favorites.add(s); RobotBus.say("Dodano do ulubionych: ${s.name}", 1800) }
            Music.saveFav(); return
        }
        Music.playRadio(s)
        RobotBus.say("Radio: ${s.name}", 1800)
    }
}
