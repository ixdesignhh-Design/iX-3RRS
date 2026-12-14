package design.ix.imudisplaypro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Usypianie i budzik: po ustawionym czasie robot zasypia, cichnie muzyka, a na oczach i brzuchu
 * pojawia się graficzny zegar z budzikiem. O ustawionej godzinie budzik budzi (radio albo dzwonek). — iX AI Software
 */
object SleepBus {
    var clockOn = true             // pokazuj zegar w trybie snu
    var alarmOn = false
    var alarmH = 7; var alarmM = 0
    var alarmRadio = true          // budzik z radiem (ulubiona stacja), inaczej dzwonek
    @Volatile var ringing = false
    @Volatile var sleeping = false
    private var lastAlarmDay = -1
    private var ctx: Context? = null
    private val main = Handler(Looper.getMainLooper())

    fun init(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext
        val sp = c.getSharedPreferences("ix_sleep", Context.MODE_PRIVATE)
        clockOn = sp.getBoolean("clockOn", true); alarmOn = sp.getBoolean("alarmOn", false)
        alarmH = sp.getInt("h", 7); alarmM = sp.getInt("m", 0); alarmRadio = sp.getBoolean("radio", true)
        main.post(tick)
    }

    fun save() {
        ctx?.getSharedPreferences("ix_sleep", Context.MODE_PRIVATE)?.edit()?.putBoolean("clockOn", clockOn)?.putBoolean("alarmOn", alarmOn)
            ?.putInt("h", alarmH)?.putInt("m", alarmM)?.putBoolean("radio", alarmRadio)?.apply()
    }

    fun setTimer(min: Int) { Music.sleepAt = if (min <= 0) 0L else System.currentTimeMillis() + min * 60_000L }
    fun timerLeftMin(): Int = if (Music.sleepAt == 0L) 0 else (((Music.sleepAt - System.currentTimeMillis()) / 60_000L) + 1).toInt().coerceAtLeast(0)

    fun fallAsleep() {
        Music.stop()
        sleeping = true
        RobotBus.s.state = RobotBus.ST_SLEEP; RobotBus.changed()
        SoundFx.play(SoundFx.SLEEP, 0.5f)
    }

    fun wake() {
        sleeping = false; ringing = false
        if (RobotBus.s.state == RobotBus.ST_SLEEP) { RobotBus.s.state = RobotBus.ST_NONE; RobotBus.changed() }
    }

    fun stopAlarm() { ringing = false; if (!alarmRadio) Music.stop(); RobotBus.say("Dzień dobry! ☀", 3000) }

    fun showClock() = clockOn && (sleeping || RobotBus.s.state == RobotBus.ST_SLEEP || ringing)

    private val tick = object : Runnable {
        override fun run() {
            if (RobotBus.s.state != RobotBus.ST_SLEEP && sleeping && !ringing) sleeping = false
            val c = Calendar.getInstance()
            val day = c.get(Calendar.DAY_OF_YEAR)
            if (alarmOn && day != lastAlarmDay && c.get(Calendar.HOUR_OF_DAY) == alarmH && c.get(Calendar.MINUTE) == alarmM) {
                lastAlarmDay = day; ring()
            }
            if (ringing && !alarmRadio && (System.currentTimeMillis() / 1200) % 2 == 0L) SoundFx.play(SoundFx.ALERT, 0.8f)
            main.postDelayed(this, 1000)
        }
    }

    private fun ring() {
        ringing = true; sleeping = false
        RobotBus.s.state = RobotBus.ST_NONE; RobotBus.changed()
        RobotBus.flashEmotion(1, 8000)
        if (alarmRadio) Music.favorites.firstOrNull()?.let { Music.setVolume(0.45f); Music.playRadio(it) }
        RobotBus.say("Pobudka! ⏰ ${"%02d:%02d".format(alarmH, alarmM)}", 6000)
        main.postDelayed({ if (ringing) ringing = false }, 5 * 60_000L)
    }
}

/** Graficzny zegar z budzikiem (retro budzik z dzwonkami, tarcza, wskazówki, godzina budzenia). */
object ClockArt {
    private val f = Paint(Paint.ANTI_ALIAS_FLAG)
    private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD) }

    fun draw(c: Canvas, w: Float, h: Float, t: Float, col: Int, compact: Boolean = false) {
        f.shader = RadialGradient(w / 2, h * 0.45f, maxOf(w, h) * 0.7f, Color.rgb(16, 22, 36), Color.rgb(2, 3, 6), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, f); f.shader = null
        // gwiazdy
        for (k in 0 until 40) {
            val x = ((k * 0.6180339f) % 1f) * w; val y = ((k * 0.3819f + 0.13f) % 1f) * h * 0.9f
            f.color = Color.argb((60 + 60 * sin(t * 1.3f + k * 2.1f)).toInt().coerceIn(0, 255), 200, 220, 255); c.drawCircle(x, y, 1.2f + (k % 3) * 0.7f, f)
        }
        val ring = SleepBus.ringing
        val shake = if (ring) sin(t * 60f) * 4f else 0f
        val R = min(w, h) * (if (compact) 0.3f else 0.34f)
        val cx = w / 2 + shake; val cy = h * 0.5f
        c.save(); c.rotate(if (ring) sin(t * 45f) * 3f else 0f, cx, cy)
        // nóżki i dzwonki
        f.color = Color.rgb(150, 156, 168)
        for (k in -1..1 step 2) {
            c.save(); c.rotate(k * 35f, cx, cy)
            c.drawRoundRect(RectF(cx - R * 0.07f, cy + R * 0.95f, cx + R * 0.07f, cy + R * 1.25f), R * 0.04f, R * 0.04f, f)
            c.restore()
            val bx = cx + k * R * 0.72f; val by = cy - R * 0.92f
            f.shader = RadialGradient(bx - R * 0.08f, by - R * 0.1f, R * 0.4f, Color.rgb(250, 250, 255), Color.rgb(120, 126, 140), Shader.TileMode.CLAMP)
            c.drawArc(RectF(bx - R * 0.32f, by - R * 0.3f, bx + R * 0.32f, by + R * 0.34f), 180f, 180f, true, f); f.shader = null
        }
        st.color = Color.rgb(170, 176, 190); st.strokeWidth = R * 0.05f
        c.drawArc(RectF(cx - R * 0.55f, cy - R * 1.35f, cx + R * 0.55f, cy - R * 0.75f), 200f, 140f, false, st)
        if (ring) { f.color = Color.rgb(200, 200, 210); c.drawCircle(cx + sin(t * 50f) * R * 0.5f, cy - R * 0.98f, R * 0.06f, f) }
        // obudowa i tarcza
        f.shader = LinearGradient(cx - R, cy - R, cx + R, cy + R, intArrayOf(Color.rgb(240, 244, 250), Color.rgb(150, 158, 172), Color.rgb(90, 96, 110)), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, R * 1.08f, f); f.shader = null
        f.shader = RadialGradient(cx, cy - R * 0.2f, R, Color.rgb(18, 26, 40), Color.rgb(6, 9, 14), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, R * 0.95f, f); f.shader = null
        // podziałka
        for (k in 0 until 60) {
            val a = Math.toRadians(k * 6.0).toFloat()
            val big = k % 5 == 0
            st.color = if (big) col else Color.argb(120, 200, 220, 240); st.strokeWidth = if (big) R * 0.025f else R * 0.01f
            val r1 = R * (if (big) 0.78f else 0.84f); val r2 = R * 0.9f
            c.drawLine(cx + sin(a) * r1, cy - cos(a) * r1, cx + sin(a) * r2, cy - cos(a) * r2, st)
        }
        val cal = Calendar.getInstance()
        val hh = cal.get(Calendar.HOUR_OF_DAY); val mm = cal.get(Calendar.MINUTE); val ss = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f
        // cyfrowa godzina na tarczy
        txt.color = col; txt.textSize = R * 0.3f
        f.color = Color.argb(60, Color.red(col), Color.green(col), Color.blue(col))
        c.drawText("%02d:%02d".format(hh, mm), cx, cy + R * 0.45f, txt)
        // wskazówka budzika
        if (SleepBus.alarmOn) {
            val aa = Math.toRadians(((SleepBus.alarmH % 12) * 30 + SleepBus.alarmM * 0.5)).toFloat()
            st.color = Color.rgb(255, 170, 60); st.strokeWidth = R * 0.02f
            c.drawLine(cx, cy, cx + sin(aa) * R * 0.6f, cy - cos(aa) * R * 0.6f, st)
        }
        val ha = Math.toRadians(((hh % 12) * 30 + mm * 0.5)).toFloat()
        val ma = Math.toRadians((mm * 6 + ss * 0.1).toDouble()).toFloat()
        val sa = Math.toRadians((ss * 6).toDouble()).toFloat()
        st.color = Color.WHITE; st.strokeWidth = R * 0.05f; c.drawLine(cx, cy, cx + sin(ha) * R * 0.45f, cy - cos(ha) * R * 0.45f, st)
        st.strokeWidth = R * 0.03f; c.drawLine(cx, cy, cx + sin(ma) * R * 0.7f, cy - cos(ma) * R * 0.7f, st)
        st.color = col; st.strokeWidth = R * 0.012f; c.drawLine(cx, cy, cx + sin(sa) * R * 0.8f, cy - cos(sa) * R * 0.8f, st)
        f.color = col; c.drawCircle(cx, cy, R * 0.045f, f)
        // szkło
        f.shader = LinearGradient(cx - R, cy - R, cx, cy, Color.argb(60, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, R * 0.95f, f); f.shader = null
        c.restore()
        // podpisy
        txt.textSize = min(w, h) * 0.045f; txt.color = Color.argb(200, 220, 230, 245)
        val line = when {
            SleepBus.ringing -> "POBUDKA! — dotknij, aby wyłączyć"
            SleepBus.alarmOn -> "⏰ budzik %02d:%02d".format(SleepBus.alarmH, SleepBus.alarmM)
            else -> "Dobranoc · Zzz"
        }
        c.drawText(line, w / 2, h * 0.93f, txt)
        if (!ring) { txt.textSize = min(w, h) * 0.06f; txt.color = Color.argb((120 + 100 * sin(t * 1.2f)).toInt().coerceIn(0, 255), 160, 190, 255)
            c.drawText("z", w * 0.78f, h * 0.2f - (t * 10f % 30f), txt); c.drawText("Z", w * 0.84f, h * 0.14f - (t * 8f % 26f), txt) }
    }
}
