package design.ix.imudisplaypro

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.view.Surface
import org.json.JSONObject

/** Ustawienia obrazu na ekranie DK2 (jeden profil) — iX AI Software */
class StageSettings {
    var source = 0          // 0 test, 1 lustro, 2 zdjęcie, 3 wideo, 4 tekst, 5 kamera, 6 myśliwiec, 7 panorama, 8 oczy
    var rotation = 0        // 0..3 × 90°
    var autoRotate = 0      // 0 wył., 1 skokowo, 2 płynnie
    var flipH = false
    var flipV = false
    var fit = 0             // 0 dopasuj, 1 wypełnij, 2 rozciągnij
    var scale = 100         // %
    var offX = 0            // % szerokości (-50..50)
    var offY = 0
    var margin = 0          // % (0..30)
    var brightness = 0      // -100..100
    var contrast = 100      // 0..200 %
    var gamma = 100         // 20..300 (×0,01)
    var saturation = 100    // 0..200 %
    var temperature = 0     // -100..100 (zimno ↔ ciepło)
    var ovCrosshair = false
    var ovGrid = false
    var ovClock = false
    var ovBattery = false
    var tiltMenu = false
    var text = "iX AI Software"
    var textColor = 0
    var textSize = 60       // % wysokości wiersza
    var photoUri: String? = null
    var videoUri: String? = null
    var panoUri: String? = null
    var videoSound = false
    var camFront = false
    var modeId = 0          // preferowany tryb HDMI (0 = auto)

    fun toJson(): JSONObject = JSONObject().apply {
        put("source", source); put("rotation", rotation); put("autoRotate", autoRotate)
        put("flipH", flipH); put("flipV", flipV); put("fit", fit); put("scale", scale)
        put("offX", offX); put("offY", offY); put("margin", margin)
        put("brightness", brightness); put("contrast", contrast); put("gamma", gamma)
        put("saturation", saturation); put("temperature", temperature)
        put("ovCrosshair", ovCrosshair); put("ovGrid", ovGrid); put("ovClock", ovClock); put("ovBattery", ovBattery)
        put("tiltMenu", tiltMenu); put("text", text); put("textColor", textColor); put("textSize", textSize)
        put("photoUri", photoUri ?: ""); put("videoUri", videoUri ?: ""); put("panoUri", panoUri ?: "")
        put("videoSound", videoSound); put("camFront", camFront); put("modeId", modeId)
    }

    fun fromJson(j: JSONObject) {
        source = j.optInt("source", source); rotation = j.optInt("rotation", rotation); autoRotate = j.optInt("autoRotate", autoRotate)
        flipH = j.optBoolean("flipH", flipH); flipV = j.optBoolean("flipV", flipV); fit = j.optInt("fit", fit); scale = j.optInt("scale", scale)
        offX = j.optInt("offX", offX); offY = j.optInt("offY", offY); margin = j.optInt("margin", margin)
        brightness = j.optInt("brightness", brightness); contrast = j.optInt("contrast", contrast); gamma = j.optInt("gamma", gamma)
        saturation = j.optInt("saturation", saturation); temperature = j.optInt("temperature", temperature)
        ovCrosshair = j.optBoolean("ovCrosshair", ovCrosshair); ovGrid = j.optBoolean("ovGrid", ovGrid)
        ovClock = j.optBoolean("ovClock", ovClock); ovBattery = j.optBoolean("ovBattery", ovBattery)
        tiltMenu = j.optBoolean("tiltMenu", tiltMenu); text = j.optString("text", text)
        textColor = j.optInt("textColor", textColor); textSize = j.optInt("textSize", textSize)
        photoUri = j.optString("photoUri", "").ifEmpty { null }
        videoUri = j.optString("videoUri", "").ifEmpty { null }
        panoUri = j.optString("panoUri", "").ifEmpty { null }
        videoSound = j.optBoolean("videoSound", videoSound); camFront = j.optBoolean("camFront", camFront)
        modeId = j.optInt("modeId", modeId)
    }

    fun resetImage() { rotation = 0; autoRotate = 0; flipH = false; flipV = false; fit = 0; scale = 100; offX = 0; offY = 0; margin = 0 }
    fun resetColors() { brightness = 0; contrast = 100; gamma = 100; saturation = 100; temperature = 0 }
    fun colorsNeutral() = brightness == 0 && contrast == 100 && gamma == 100 && saturation == 100 && temperature == 0
}

/** Wspólny stan ekranu DK2 + profile — iX AI Software */
object StageBus {

    val SOURCES = listOf("Obraz testowy", "Lustro", "Zdjęcie", "Wideo", "Tekst", "Kamera", "Myśliwiec 3D", "Panorama 360°", "Oczy robota", "Odjazdy", "Pogoda", "Wzrok robota")
    val SOURCES_SHORT = listOf("Test", "Lustro", "Zdjęcie", "Wideo", "Tekst", "Kamera", "Myśliwiec", "360°", "Oczy", "Odjazdy", "Pogoda", "Wzrok")
    val TEXT_COLORS = intArrayOf(0xFFFFFFFF.toInt(), 0xFF40C4FF.toInt(), 0xFFFFD60A.toInt(), 0xFF34C759.toInt(), 0xFFFF453A.toInt(), 0xFFE0E0E0.toInt())
    val TEXT_COLOR_NAMES = listOf("Biały", "Niebieski", "Żółty", "Zielony", "Czerwony", "Srebrny")

    val s = StageSettings()
    private val listeners = mutableListOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private var ctx: Context? = null

    /** Czy obraz na DK2 wyświetla usługa (okno nakładki). Jeśli nie — robi to aplikacja (Presentation). */
    @Volatile var shownByService = false

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    fun init(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext
        val sp = sp() ?: return
        try { sp.getString("current", null)?.let { s.fromJson(JSONObject(it)) } } catch (_: Exception) {}
        if (sp.getString("profiles", null) == null) {
            // profile startowe
            val p = JSONObject()
            p.put("DK2", StageSettings().apply { rotation = 1 }.toJson())
            p.put("Monitor", StageSettings().toJson())
            p.put("Projektor", StageSettings().apply { fit = 1 }.toJson())
            sp.edit().putString("profiles", p.toString()).apply()
        }
    }

    private fun sp() = ctx?.getSharedPreferences("ix_stage", Context.MODE_PRIVATE)

    /** Wywołaj po każdej zmianie ustawień. */
    fun changed() {
        sp()?.edit()?.putString("current", s.toJson().toString())?.apply()
        main.post { listeners.toList().forEach { it() } }
    }

    // ---------------------------------------------------------------- profile

    private fun profilesJson(): JSONObject = try { JSONObject(sp()?.getString("profiles", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }

    fun profileNames(): List<String> = profilesJson().keys().asSequence().toList().sorted()

    fun saveProfile(name: String) {
        val p = profilesJson(); p.put(name, s.toJson())
        sp()?.edit()?.putString("profiles", p.toString())?.apply()
    }

    fun loadProfile(name: String): Boolean {
        val j = profilesJson().optJSONObject(name) ?: return false
        // zdjęcia/wideo zostają, jeśli profil ich nie ma
        val keepPhoto = s.photoUri; val keepVideo = s.videoUri; val keepPano = s.panoUri
        s.fromJson(j)
        if (s.photoUri == null) s.photoUri = keepPhoto
        if (s.videoUri == null) s.videoUri = keepVideo
        if (s.panoUri == null) s.panoUri = keepPano
        changed(); return true
    }

    fun deleteProfile(name: String) {
        val p = profilesJson(); p.remove(name)
        sp()?.edit()?.putString("profiles", p.toString())?.apply()
    }
}

/** Lustro ekranu telefonu (MediaProjection → VirtualDisplay → powierzchnia na DK2). */
object Mirror {
    @Volatile var projection: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var surface: Surface? = null
    var width = 720
    var height = 1544
    var dpi = 280
    private val listeners = mutableListOf<() -> Unit>()
    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun notifyAll2() = Handler(Looper.getMainLooper()).post { listeners.toList().forEach { it() } }

    fun useProjection(p: MediaProjection?) {
        projection = p
        if (p == null) { try { vd?.release() } catch (_: Exception) {}; vd = null }
        notifyAll2()
    }

    /** Podłącza powierzchnię widoku. VirtualDisplay tworzymy tylko raz (wymóg Androida 14+), potem tylko podmieniamy powierzchnię. */
    fun attach(s: Surface) {
        val p = projection ?: return
        surface = s
        val v = vd
        if (v == null) {
            try {
                vd = p.createVirtualDisplay("iX-Lustro", width, height, dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, s, null, null)
                HmdBus.log("Lustro: VirtualDisplay ${width}×$height")
            } catch (e: Exception) { HmdBus.log("Lustro: błąd ${e.message}") }
        } else v.surface = s
    }

    /** Zmiana orientacji telefonu: lustro dostosowuje rozmiar (poziomo / pionowo). */
    fun resize(w: Int, h: Int, d: Int) {
        if (w == width && h == height) return
        width = w; height = h; dpi = d
        try { vd?.resize(w, h, d) } catch (e: Exception) { HmdBus.log("Lustro: resize ${e.message}") }
        HmdBus.log("Lustro: ${w}×$h")
        notifyAll2()
    }

    fun detach(s: Surface) {
        if (surface == s) { vd?.surface = null; surface = null }
    }

    fun stop() {
        try { vd?.release() } catch (_: Exception) {}
        vd = null
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
        notifyAll2()
    }
}
