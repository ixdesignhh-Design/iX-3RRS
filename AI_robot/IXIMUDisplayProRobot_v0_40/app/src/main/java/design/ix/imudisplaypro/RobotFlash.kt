package design.ix.imudisplaypro

import android.content.Context
import android.os.Handler
import android.os.Looper

/**
 * Aktualizacja firmware Robota X z telefonu (v0.23) — iX AI Software
 * Firmware jest w aplikacji (assets). Telefon resetuje płytę GT2560 przez kabel USB
 * i wgrywa program przez bootloader Arduino Mega – bez komputera i bez przepinania kabli.
 * Bootloader zostaje nietknięty, więc przerwane wgrywanie można po prostu powtórzyć.
 */
object RobotFlash {
    const val BUNDLED = "0.18"
    private const val ASSET = "robot_fw_0_18.hex"
    @Volatile var busy = false; private set
    private val main = Handler(Looper.getMainLooper())

    private fun num(v: String): Int {
        val p = v.trim().split(".")
        return (p.getOrNull(0)?.toIntOrNull() ?: 0) * 1000 + (p.getOrNull(1)?.filter { it.isDigit() }?.toIntOrNull() ?: 0)
    }
    /** robot połączony i ma starszy program niż ten w aplikacji */
    fun needsUpdate(): Boolean {
        val v = RobotX.firmwareVer
        return RobotX.state == RobotX.ConnState.CONNECTED && v.isNotEmpty() && num(v) < num(BUNDLED)
    }

    /** v0.24: log przebiegu – na ekranie i w pliku Android/data/design.ix.imudisplaypro/files/robot_flash_log.txt */
    private var logFile: java.io.File? = null
    private val t0 = System.currentTimeMillis()
    @Volatile var lastLog = ""; private set
    private fun log(s: String) {
        val line = "%6.1f s  %s".format(java.util.Locale.US, (System.currentTimeMillis() - t0) / 1000.0, s)
        lastLog = s
        HmdBus.log("Robot: $s")
        try { logFile?.appendText(line + "\n") } catch (_: Exception) {}
    }

    fun run(ctx: Context, progress: (Int, String) -> Unit, done: (String?) -> Unit) {
        if (busy) return
        if (RobotX.state != RobotX.ConnState.CONNECTED) { done("Robot nie jest połączony kablem USB"); return }
        busy = true
        val app = ctx.applicationContext
        logFile = try { java.io.File(app.getExternalFilesDir(null), "robot_flash_log.txt").also { it.writeText("Aktualizacja robota ${java.util.Date()} → $BUNDLED\n") } } catch (_: Exception) { null }
        Thread {
            var err: String? = null
            var port: RawPort? = null
            try {
                val img = IntelHex.parse(app.assets.open(ASSET).bufferedReader().readText())
                log("Program ${img.size} B (${(img.size + 255) / 256} stron)")
                port = RobotX.beginRaw() ?: throw IllegalStateException("Brak połączenia z robotem")
                val up: (Int, String) -> Unit = { p, s -> main.post { progress(p, s) } }
                // v0.24: do 4 podejść. Po błędzie: reset, ponowne wejście do bootloadera i WZNOWIENIE od nieudanej strony
                var from = 0; var verified = false
                for (attempt in 1..4) {
                    val st = Stk500v2(port, attempt) { log(it) }   // kolejne podejścia z dłuższym czekaniem
                    up(if (from == 0) 0 else from * 60 / 1024, if (attempt == 1) "Łączenie z bootloaderem…" else "Ponawiam (podejście $attempt)…")
                    if (!st.connect()) { err = "Płyta nie odpowiada w trybie wgrywania. Odłącz i podłącz kabel USB robota i spróbuj jeszcze raz."; log("Brak odpowiedzi bootloadera (podejście $attempt)"); continue }
                    if (!st.enterProg()) { err = "Bootloader nie wszedł w tryb programowania"; log(err); continue }
                    log("Podejście $attempt: zapis od strony ${from + 1}")
                    val we = st.write(img, from, up)
                    if (we != null) { err = we; log(we); if (st.failedPage >= 0) from = st.failedPage; continue }
                    val ve = st.verify(img, up)
                    if (ve != null) { err = ve; log(ve); from = maxOf(0, st.failedPage); continue }
                    st.leave(); verified = true; err = null; log("Gotowe – zapis i weryfikacja OK"); up(100, "Gotowe"); break
                }
                if (!verified && err == null) err = "Nie udało się wgrać programu"
            } catch (e: Exception) { err = e.message ?: "Błąd"; log("Wyjątek: $err") }
            finally { if (port != null) RobotX.endRaw() }
            if (err != null) err += "\n\nLog: Android/data/design.ix.imudisplaypro/files/robot_flash_log.txt\nBootloader jest nietknięty – możesz spróbować jeszcze raz."
            busy = false
            main.post { done(err) }
        }.also { it.isDaemon = true; it.start() }
    }
}
