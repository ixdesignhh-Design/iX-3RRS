package design.ix.imudisplaypro

import android.os.Build
import android.view.KeyEvent

/**
 * Pilot Bluetooth dla Robota X (v0.24) — iX AI Software
 * Zwykły pilot BT (np. do zdjęć) łączy się z telefonem jak klawiatura. Przyciski → emocje i spojrzenia robota.
 * Kod każdego wciśnięcia trafia do logu (Ekran → Log), żeby było widać, co wysyła dany pilot.
 *  OK / Enter / aparat / głośniej (z pilota) → Cześć
 *  ↑ → Tak     ↓ → Nie     ← / → → spójrz w bok     ciszej (z pilota) → Taniec     odtwórz/pauza → Radość
 */
object RobotRemote {
    private var lastAt = 0L

    /** true = przycisk obsłużony (nie przekazywać dalej) */
    fun onKey(e: KeyEvent, p: Prefs): Boolean {
        if (!p.rxBtRemote || RobotX.state != RobotX.ConnState.CONNECTED) return false
        val code = e.keyCode
        val ext = isExternal(e)
        val mine = when (code) {
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN -> ext   // głośność z telefonu działa jak zwykle
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_CAMERA, KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> ext
            else -> false
        }
        if (!mine) return false
        if (e.action != KeyEvent.ACTION_DOWN) return true
        if (e.repeatCount > 0) return true
        HmdBus.log("Pilot BT: ${KeyEvent.keyCodeToString(code)}")
        val now = System.currentTimeMillis(); if (now - lastAt < 250) return true; lastAt = now
        when (code) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_CAMERA, KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_VOLUME_UP -> RobotCtl.playEmo(8)
            KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT -> RobotCtl.playEmo(9)
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> RobotCtl.playEmo(0)
            KeyEvent.KEYCODE_DPAD_UP -> RobotCtl.playEmo(6)
            KeyEvent.KEYCODE_DPAD_DOWN -> RobotCtl.playEmo(7)
            KeyEvent.KEYCODE_DPAD_LEFT -> { RobotX.send("GAZE -70 0"); RobotBus.robotLook(-0.8f, 0f) }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { RobotX.send("GAZE 70 0"); RobotBus.robotLook(0.8f, 0f) }
        }
        return true
    }

    private fun isExternal(e: KeyEvent): Boolean {
        val d = e.device ?: return false
        if (d.isVirtual) return false
        if (Build.VERSION.SDK_INT >= 29) return d.isExternal
        val n = d.name.lowercase()
        return !(n.contains("gpio") || n.contains("qpnp") || n.contains("pmic") || n.contains("keypad"))
    }
}
