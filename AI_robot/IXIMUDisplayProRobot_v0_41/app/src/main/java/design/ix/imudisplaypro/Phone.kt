package design.ix.imudisplaypro

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.AlarmClock
import android.view.KeyEvent
import java.text.Normalizer

/**
 * X steruje telefonem: aplikacje, muzyka, głośność, latarka, minutnik, budzik, internet, nawigacja.
 * Wywoływane przez narzędzia AI (wątek w tle). — iX AI Software
 */
object Phone {
    private val main = Handler(Looper.getMainLooper())
    data class App(val label: String, val pkg: String)

    private fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").replace("ł", "l").replace(Regex("[^a-z0-9 ]"), " ").replace(Regex(" +"), " ").trim()

    fun apps(c: Context): List<App> {
        val pm = c.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        return pm.queryIntentActivities(i, 0).map { App(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.pkg != c.packageName }.distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
    }

    private fun start(c: Context, i: Intent): Boolean = try {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        main.post { try { c.startActivity(i) } catch (e: Exception) { HmdBus.log("X: nie mogę otworzyć: ${e.message}") } }
        true
    } catch (_: Exception) { false }

    fun openApp(c: Context, name: String): String {
        val q = norm(name)
        if (q.isEmpty()) return "Podaj nazwę aplikacji."
        val list = apps(c)
        val best = list.firstOrNull { norm(it.label) == q }
            ?: list.firstOrNull { norm(it.label).startsWith(q) }
            ?: list.firstOrNull { norm(it.label).contains(q) }
            ?: list.firstOrNull { q.contains(norm(it.label)) && norm(it.label).length >= 3 }
            ?: list.firstOrNull { it.pkg.lowercase().contains(q.replace(" ", "")) }
            ?: return "Nie znalazłem aplikacji „$name”. Podobne: " +
                list.filter { a -> q.split(" ").any { w -> w.length >= 3 && norm(a.label).contains(w.take(3)) } }.take(5).joinToString { it.label }.ifEmpty { "brak" }
        val i = c.packageManager.getLaunchIntentForPackage(best.pkg) ?: return "Aplikacji ${best.label} nie da się uruchomić."
        start(c, i)
        main.post { RobotBus.say("Otwieram ${best.label}", 1800) }
        return "Otworzono ${best.label}."
    }

    fun listApps(c: Context): String = "Zainstalowane aplikacje: " + apps(c).joinToString(", ") { it.label }.take(3000)

    fun media(c: Context, action: String): String {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val code = when (action) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY; "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT; "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP; else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        val t = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
        return "ok"
    }

    fun volume(c: Context, percent: Int): String {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, (max * percent.coerceIn(0, 100) / 100f).toInt(), 0)
        return "Głośność $percent%."
    }

    fun flashlight(c: Context, on: Boolean): String {
        return try {
            val cm = c.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            if (id == null) "Brak latarki." else { cm.setTorchMode(id, on); if (on) "Latarka włączona." else "Latarka wyłączona." }
        } catch (e: Exception) { "Latarka niedostępna (${e.message})." }
    }

    fun timer(c: Context, seconds: Int, label: String): String {
        val i = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceIn(1, 86_399))
            .putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "X" }).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return if (start(c, i)) "Minutnik na ${seconds / 60} min ${seconds % 60} s." else "Nie udało się ustawić minutnika."
    }

    fun alarm(c: Context, hour: Int, minute: Int, label: String): String {
        val i = Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23)).putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            .putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "X" }).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return if (start(c, i)) "Budzik na %d:%02d.".format(hour, minute) else "Nie udało się ustawić budzika."
    }

    fun web(c: Context, query: String): String {
        val q = query.trim()
        val u = if (q.startsWith("http://") || q.startsWith("https://")) Uri.parse(q) else Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))
        start(c, Intent(Intent.ACTION_VIEW, u)); return "Otworzono: $q"
    }

    fun navigate(c: Context, dest: String): String {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(dest)))
        if (i.resolveActivity(c.packageManager) == null) i.data = Uri.parse("geo:0,0?q=" + Uri.encode(dest))
        start(c, i); return "Nawigacja do: $dest"
    }

    fun music(c: Context, query: String): String {
        // wyszukaj i odtwórz (Spotify / YouTube Music / domyślny odtwarzacz)
        val i = Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(android.app.SearchManager.QUERY, query)
            .putExtra(android.provider.MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
        return if (i.resolveActivity(c.packageManager) != null && start(c, i)) "Puszczam: $query" else web(c, "https://music.youtube.com/search?q=" + Uri.encode(query))
    }

    fun home(c: Context): String { start(c, Intent(c, BellyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)); return "Wracam na brzuch." }

    @Suppress("unused") private fun unused(pm: PackageManager) = pm
}
