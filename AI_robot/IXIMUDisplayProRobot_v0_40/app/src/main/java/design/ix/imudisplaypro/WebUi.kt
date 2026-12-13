package design.ix.imudisplaypro

import android.os.Handler
import android.os.Looper
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * v0.40: most między menu aplikacji a stroną WWW robota.
 * Każdy przełącznik, suwak, wybór i przycisk z menu zgłasza się tutaj (MainActivity: switchRow, sliderRow, segRow,
 * chipGrid, buttonRow, label). Strona widzi więc DOKŁADNIE te same ustawienia co aplikacja, a zmiana ze strony
 * wywołuje ten sam kod co dotknięcie w telefonie (zapis, wysłanie do robota, przebudowa strony).
 */
object WebUi {
    class Ctl(
        val type: String,                 // bool | int | seg | choice | acts | btns | sub
        val label: () -> String,
        val get: () -> Any? = { null },
        val set: (String) -> Unit = {},
        val min: Int = 0, val max: Int = 0,
        val opts: List<String>? = null
    ) {
        fun json(id: String): JSONObject = JSONObject().put("id", id).put("t", type).put("l", label()).apply {
            get()?.let { put("v", it) }
            if (type == "int") { put("min", min); put("max", max) }
            opts?.let { put("o", JSONArray(it)) }
        }
    }

    /** widok wiersza → kontrolka (słabe klucze: stare strony menu znikają same) */
    val reg = java.util.WeakHashMap<View, Ctl>()
    @Volatile var ids: Map<String, Ctl> = emptyMap()

    /** ustawia MainActivity (null = aplikacja zamknięta – ustawień nie ma kto zbudować) */
    @Volatile var builder: (() -> JSONObject)? = null

    private val main = Handler(Looper.getMainLooper())

    /** wykonaj na wątku UI i poczekaj na wynik (wątek serwera) */
    fun <T> onUi(timeoutMs: Long = 3000, f: () -> T): T? {
        if (Looper.myLooper() == Looper.getMainLooper()) return f()
        var r: T? = null; var err: Throwable? = null
        val l = CountDownLatch(1)
        main.post { try { r = f() } catch (e: Throwable) { err = e } finally { l.countDown() } }
        if (!l.await(timeoutMs, TimeUnit.MILLISECONDS)) return null
        err?.let { HmdBus.log("WWW: ${it.message}") }
        return r
    }

    fun settings(): JSONObject {
        val b = builder ?: return JSONObject().put("error", "Otwórz aplikację na telefonie – wtedy pojawią się wszystkie ustawienia.")
        return onUi { b() } ?: JSONObject().put("error", "Telefon nie odpowiada")
    }

    fun set(id: String, v: String): JSONObject {
        val c = ids[id] ?: return JSONObject().put("error", "Ustawienie się zmieniło – odświeżam")
        onUi { c.set(v) }
        Thread.sleep(120)   // przebudowa strony menu po zmianie
        return settings()
    }
}
