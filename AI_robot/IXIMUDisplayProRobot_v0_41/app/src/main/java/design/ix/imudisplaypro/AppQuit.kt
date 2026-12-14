package design.ix.imudisplaypro

import android.app.Activity
import android.content.Context

/**
 * v0.37: pełne wyłączenie aplikacji. Wcześniej po zamknięciu okna usługa DK2 dalej żyła w tle
 * i grały z niej ćwierknięcia robota, dźwięki twarzy, AI i mikrofon („świszczy w tle”).
 */
object AppQuit {
    @Volatile var quitting = false
        private set

    fun quit(c: Context, act: Activity? = null) {
        if (quitting) return
        quitting = true
        Chirp.enabled = false
        try { Ai.stop() } catch (_: Exception) {}
        try { GroqAi.stop() } catch (_: Exception) {}
        try { Tts.stop() } catch (_: Exception) {}
        try { VoskEar.stop() } catch (_: Exception) {}
        try { Music.stop() } catch (_: Exception) {}
        try { WebServer.stop() } catch (_: Exception) {}
        try { PhoneSense.stop() } catch (_: Exception) {}
        try { RobotX.send("TALK 0"); RobotX.send("ATTN 0") } catch (_: Exception) {}
        try { RobotX.disconnect() } catch (_: Exception) {}
        try { Dk2Service.stop(c) } catch (_: Exception) {}
        try { act?.finishAffinity() } catch (_: Exception) {}
        // proces kończymy po chwili, żeby usługa zdążyła się zatrzymać
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            android.os.Process.killProcess(android.os.Process.myPid())
        }, 900)
    }
}
