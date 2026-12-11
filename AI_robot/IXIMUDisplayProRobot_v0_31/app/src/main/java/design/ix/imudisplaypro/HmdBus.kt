package design.ix.imudisplaypro

import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Wspólny stan aplikacji: status gogli, log diagnostyczny, wybrany obraz testowy — iX AI Software */
object HmdBus {

    data class State(
        val running: Boolean = false,
        val found: Boolean = false,
        val opened: Boolean = false,
        val sent: Int = 0,
        val fails: Int = 0,
        val imuHz: Int = 0,
        val text: String = "Budzenie wyłączone"
    ) {
        /** Gogle przyjmują komendę budzenia. */
        val awake get() = opened && sent > 0 && fails == 0
    }

    private val main = Handler(Looper.getMainLooper())

    @Volatile var state = State()
        private set
    private val stateListeners = mutableListOf<(State) -> Unit>()

    fun addStateListener(l: (State) -> Unit) { stateListeners += l; l(state) }
    fun removeStateListener(l: (State) -> Unit) { stateListeners -= l }
    fun post(s: State) = main.post { state = s; stateListeners.toList().forEach { it(s) } }

    // ---------------------------------------------------------------- obraz testowy

    val patterns = listOf("Siatka", "Paski", "Biały", "Czarny", "RGB", "Gradient", "Ostrość", "Logo")
    var pattern = 0
        set(v) { field = v; patternListeners.toList().forEach { it() } }
    private val patternListeners = mutableListOf<() -> Unit>()
    fun addPatternListener(l: () -> Unit) { patternListeners += l }
    fun removePatternListener(l: () -> Unit) { patternListeners -= l }

    // ---------------------------------------------------------------- log

    private val log = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun log(msg: String) {
        android.util.Log.i("iXIMU", msg)
        synchronized(log) {
            log.addLast("${fmt.format(Date())}  $msg")
            while (log.size > 600) log.removeFirst()
        }
    }

    fun logText(): String = synchronized(log) { log.joinToString("\n") }
    fun clearLog() = synchronized(log) { log.clear() }
}
