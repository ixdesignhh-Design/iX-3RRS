package design.ix.imudisplaypro

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Pasek powiadomień robota — ikonki aplikacji na oczach DK2 i/lub na brzuchu.
 * Pojawia się „na zawołanie”: przy nowym powiadomieniu, po dotknięciu zegara, z aplikacji albo na prośbę AI.
 * Dla każdej aplikacji: 0 = tylko ikonka, 1 = ikonka + tekst w dymku, 2 = czytaj na głos, 3 = ignoruj. — iX AI Software
 */
object Notif {
    const val TOP = 0; const val BOTTOM = 1; const val LEFT = 2; const val RIGHT = 3
    val POSITIONS = listOf("Góra", "Dół", "Lewo", "Prawo")
    val MODES = listOf("Ikonka", "Tekst", "Czytaj", "Ignoruj")

    var enabled = true
    var onDk2 = true
    var onBelly = true
    var posDk2 = TOP
    var posBelly = TOP
    var alpha = 60            // % krycia tła paska
    var showSec = 8
    var beep = true
    var blink = true
    var readAloud = false     // główny włącznik czytania
    var defaultMode = 0
    val modes = HashMap<String, Int>()

    data class Item(val pkg: String, val app: String, val title: String, val text: String, val time: Long, val icon: Bitmap?, val key: String)
    @Volatile var items: List<Item> = emptyList()
    @Volatile var barUntil = 0L
    @Volatile var barStart = 0L
    @Volatile var blinkPkg = ""
    @Volatile var blinkUntil = 0L
    val seenApps = LinkedHashMap<String, String>()   // pkg → nazwa (do listy w ustawieniach)

    private var ctx: Context? = null
    private val main = Handler(Looper.getMainLooper())
    private val iconCache = HashMap<String, Bitmap?>()

    fun init(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext
        val sp = c.getSharedPreferences("ix_notif", Context.MODE_PRIVATE)
        enabled = sp.getBoolean("enabled", enabled); onDk2 = sp.getBoolean("onDk2", onDk2); onBelly = sp.getBoolean("onBelly", onBelly)
        posDk2 = sp.getInt("posDk2", posDk2); posBelly = sp.getInt("posBelly", posBelly); alpha = sp.getInt("alpha", alpha)
        showSec = sp.getInt("showSec", showSec); beep = sp.getBoolean("beep", beep); blink = sp.getBoolean("blink", blink)
        readAloud = sp.getBoolean("readAloud", readAloud); defaultMode = sp.getInt("defaultMode", defaultMode)
        sp.getStringSet("modes", emptySet())?.forEach { e -> val i = e.lastIndexOf('='); if (i > 0) modes[e.substring(0, i)] = e.substring(i + 1).toIntOrNull() ?: 0 }
        sp.getStringSet("apps", emptySet())?.forEach { e -> val i = e.indexOf('='); if (i > 0) seenApps[e.substring(0, i)] = e.substring(i + 1) }
    }

    fun save() {
        val c = ctx ?: return
        c.getSharedPreferences("ix_notif", Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", enabled).putBoolean("onDk2", onDk2).putBoolean("onBelly", onBelly)
            .putInt("posDk2", posDk2).putInt("posBelly", posBelly).putInt("alpha", alpha).putInt("showSec", showSec)
            .putBoolean("beep", beep).putBoolean("blink", blink).putBoolean("readAloud", readAloud).putInt("defaultMode", defaultMode)
            .putStringSet("modes", modes.map { "${it.key}=${it.value}" }.toSet())
            .putStringSet("apps", seenApps.entries.take(60).map { "${it.key}=${it.value}" }.toSet()).apply()
    }

    fun modeOf(pkg: String) = modes[pkg] ?: defaultMode

    fun hasAccess(c: Context): Boolean {
        val s = Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners") ?: return false
        return s.contains(ComponentName(c, NotifService::class.java).flattenToString()) || s.contains(c.packageName)
    }

    fun showBar(ms: Long = showSec * 1000L) {
        val now = System.currentTimeMillis()
        if (now > barUntil) barStart = now
        barUntil = now + ms
    }

    fun barVisible() = enabled && System.currentTimeMillis() < barUntil + 400

    fun summary(): String {
        val l = items.take(6)
        if (l.isEmpty()) return "Brak nowych powiadomień."
        return "Powiadomienia: " + l.joinToString("; ") { it.app + (if (modeOf(it.pkg) >= 1 && it.title.isNotBlank()) ": ${it.title}" else "") }
    }

    fun icon(c: Context, pkg: String, n: Notification? = null): Bitmap? {
        iconCache[pkg]?.let { return it }
        val b = try { toBitmap(c.packageManager.getApplicationIcon(pkg), 96) } catch (_: Exception) {
            try { n?.smallIcon?.loadDrawable(c.createPackageContext(pkg, 0))?.let { toBitmap(it, 96) } } catch (_: Exception) { null }
        }
        if (b != null) iconCache[pkg] = b
        return b
    }

    private fun toBitmap(d: Drawable, px: Int): Bitmap {
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b); d.setBounds(0, 0, px, px); d.draw(cv); return b
    }

    // ------------------------------------------------------------------ zdarzenia z usługi

    internal fun posted(c: Context, sbn: StatusBarNotification) {
        init(c)
        if (sbn.packageName == c.packageName) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (sbn.isOngoing) return
        val pkg = sbn.packageName
        val app = try { val pm = c.packageManager; pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } catch (_: PackageManager.NameNotFoundException) { pkg }
        if (seenApps[pkg] != app) { seenApps[pkg] = app; save() }
        val mode = modeOf(pkg)
        if (mode == 3) return
        val ex = n.extras
        val title = ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (ex?.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex?.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val it = Item(pkg, app, title, text, sbn.postTime, icon(c, pkg, n), sbn.key)
        val prev = items.firstOrNull { x -> x.key == it.key }
        items = (listOf(it) + items.filter { x -> x.key != it.key }).take(12)
        if (!enabled || (prev != null && prev.title == title && prev.text == text)) return
        main.post {
            showBar()
            if (blink) { blinkPkg = pkg; blinkUntil = System.currentTimeMillis() + 3000 }
            if (beep) SoundFx.play(SoundFx.INFO, 0.7f)
            MiniBus.deliver(it.icon, "$app${if (title.isNotBlank()) ": $title" else ""}")
            HmdBus.log("Powiadomienie: $app")
            when (mode) {
                1 -> RobotBus.say("$app: $title${if (text.isNotBlank()) " — $text" else ""}".take(140), 4000)
                2 -> if (readAloud && !Ai.active) {
                    val s = "$app. $title. $text".take(220)
                    RobotBus.sayQuiet(s, 4000)
                    Tts.speak(c, s) { Ai.idle() }
                } else RobotBus.say("$app: $title".take(120), 3000)
            }
        }
    }

    internal fun removed(sbn: StatusBarNotification) { items = items.filter { it.key != sbn.key } }

    internal fun loadActive(sv: NotificationListenerService) {
        try {
            val c = sv.applicationContext
            val l = sv.activeNotifications?.filter { it.packageName != c.packageName && !it.isOngoing && (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 && modeOf(it.packageName) != 3 }
                ?.sortedByDescending { it.postTime }?.take(12) ?: return
            items = l.map { s ->
                val ex = s.notification.extras
                val app = try { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(s.packageName, 0)).toString() } catch (_: Exception) { s.packageName }
                Item(s.packageName, app, ex?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
                    ex?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(), s.postTime, icon(c, s.packageName), s.key)
            }
        } catch (_: Exception) {}
    }

    // ------------------------------------------------------------------ rysowanie paska (wspólne: DK2 i brzuch)

    private val glass = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bmp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }

    /** Rysuje pasek na krawędzi obszaru (w, h). size = rozmiar ikonki w px. */
    fun draw(c: Canvas, w: Float, h: Float, pos: Int, size: Float, accent: Int) {
        if (!barVisible()) return
        val now = System.currentTimeMillis()
        // wjazd / zjazd
        val inK = ((now - barStart) / 300f).coerceIn(0f, 1f)
        val outK = ((barUntil + 400 - now) / 400f).coerceIn(0f, 1f)
        val k = min(inK, outK).let { 1 - (1 - it) * (1 - it) }
        val list = items.distinctBy { it.pkg }.take(8)
        val n = list.size.coerceAtLeast(1)
        val pad = size * 0.28f
        val horiz = pos == TOP || pos == BOTTOM
        val len = n * size + (n + 1) * pad + (if (list.isEmpty()) size * 3 else 0f)
        val thick = size + pad * 2
        val margin = size * 0.35f
        val r = RectF()
        val off = (1 - k) * (thick + margin * 2)
        when (pos) {
            TOP -> r.set((w - len) / 2, margin - off, (w + len) / 2, margin + thick - off)
            BOTTOM -> r.set((w - len) / 2, h - margin - thick + off, (w + len) / 2, h - margin + off)
            LEFT -> r.set(margin - off, (h - len) / 2, margin + thick - off, (h + len) / 2)
            else -> r.set(w - margin - thick + off, (h - len) / 2, w - margin + off, (h + len) / 2)
        }
        val a = (alpha * 2.55f * k).toInt().coerceIn(0, 255)
        glass.color = Color.argb(a, 18, 22, 30)
        c.drawRoundRect(r, thick / 2, thick / 2, glass)
        stroke.strokeWidth = size * 0.04f; stroke.color = Color.argb((110 * k).toInt(), 255, 255, 255)
        c.drawRoundRect(r, thick / 2, thick / 2, stroke)
        bmp.alpha = (255 * k).toInt()
        if (list.isEmpty()) {
            txt.textSize = size * 0.42f; txt.color = Color.argb((220 * k).toInt(), 230, 236, 245)
            c.drawText("BRAK", r.centerX(), r.centerY() + size * 0.15f, txt); return
        }
        for ((i, it) in list.withIndex()) {
            val cx = if (horiz) r.left + pad + size / 2 + i * (size + pad) else r.centerX()
            val cy = if (horiz) r.centerY() else r.top + pad + size / 2 + i * (size + pad)
            val ic = it.icon
            if (ic != null) c.drawBitmap(ic, null, RectF(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2), bmp)
            else { glass.color = Color.argb((200 * k).toInt(), 90, 100, 120); c.drawCircle(cx, cy, size / 2, glass) }
            // licznik
            val cnt = items.count { x -> x.pkg == it.pkg }
            if (cnt > 1) {
                glass.color = accent; c.drawCircle(cx + size * 0.38f, cy - size * 0.38f, size * 0.2f, glass)
                txt.textSize = size * 0.26f; txt.color = Color.BLACK
                c.drawText(if (cnt > 9) "9+" else "$cnt", cx + size * 0.38f, cy - size * 0.29f, txt)
            }
            // mruganie nowej ikonki
            if (it.pkg == blinkPkg && now < blinkUntil) {
                val p = (0.5f + 0.5f * sin((now % 600) / 600f * 2 * PI)).toFloat()
                stroke.strokeWidth = size * 0.08f; stroke.color = Color.argb((255 * p * k).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent))
                c.drawCircle(cx, cy, size * 0.62f, stroke)
            }
        }
    }
}

/** Widok paska na ekranie DK2 (nad każdym źródłem obrazu). */
class NotifBarView(ctx: Context) : View(ctx) {
    private var running = false
    override fun onAttachedToWindow() { super.onAttachedToWindow(); running = true; postInvalidateOnAnimation() }
    override fun onDetachedFromWindow() { running = false; super.onDetachedFromWindow() }
    override fun onDraw(c: Canvas) {
        if (Notif.onDk2) {
            val s = min(width, height) * 0.085f
            Notif.draw(c, width.toFloat(), height.toFloat(), Notif.posDk2, s, RobotBus.color())
        }
        if (running) { if (Notif.barVisible()) postInvalidateOnAnimation() else postDelayed({ invalidate() }, 250) }
    }
}

/** Usługa systemowa: odbiera powiadomienia (użytkownik musi zezwolić w ustawieniach). */
class NotifService : NotificationListenerService() {
    override fun onListenerConnected() { Notif.init(this); Notif.loadActive(this); HmdBus.log("Powiadomienia: dostęp OK") }
    override fun onNotificationPosted(sbn: StatusBarNotification?) { if (sbn != null) try { Notif.posted(this, sbn) } catch (e: Exception) { HmdBus.log("Powiadomienie: ${e.message}") } }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { if (sbn != null) Notif.removed(sbn) }
}
