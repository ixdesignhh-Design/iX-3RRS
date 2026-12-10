package design.ix.imudisplaypro

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Haptyka (Taptic): klik przycisków i „zapadki” przy kręceniu gałkami / pierścieniami. iX AI Software. */
object Haptic {
    private var vib: Vibrator? = null
    var enabled = true
    private val last = HashMap<Int, Int>()

    fun init(c: Context) {
        if (vib != null) return
        vib = try {
            if (Build.VERSION.SDK_INT >= 31) (c.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            else @Suppress("DEPRECATION") (c.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
        } catch (_: Exception) { null }
        enabled = c.getSharedPreferences("ix_haptic", Context.MODE_PRIVATE).getBoolean("on", true)
    }

    fun save(c: Context) { c.getSharedPreferences("ix_haptic", Context.MODE_PRIVATE).edit().putBoolean("on", enabled).apply() }

    private fun fx(id: Int, ms: Long) {
        val v = vib ?: return
        if (!enabled) return
        try {
            if (Build.VERSION.SDK_INT >= 29) v.vibrate(VibrationEffect.createPredefined(id))
            else if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, 120))
            else @Suppress("DEPRECATION") v.vibrate(ms)
        } catch (_: Exception) {}
    }

    fun click() = fx(if (Build.VERSION.SDK_INT >= 29) VibrationEffect.EFFECT_CLICK else 0, 18)
    fun tick() = fx(if (Build.VERSION.SDK_INT >= 29) VibrationEffect.EFFECT_TICK else 0, 8)
    fun heavy() = fx(if (Build.VERSION.SDK_INT >= 29) VibrationEffect.EFFECT_HEAVY_CLICK else 0, 30)

    /** Zapadka: tyk + cichy klik, gdy wartość przejdzie na kolejny ząbek. */
    fun detent(key: Int, v: Float, steps: Int = 24) {
        val s = (v * steps).toInt()
        val l = last[key]
        if (l != null && l != s) { tick(); SoundFx.playRaw(SoundFx.CLICK, 0.35f, 1.6f) }
        last[key] = s
    }
}
