package design.ix.imudisplaypro

import android.content.Context

/** Zapamiętane ustawienia — iX AI Software */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("ix_imu_display", Context.MODE_PRIVATE)

    /** 0 = telefon jest źródłem obrazu (HDMI z huba), 1 = tylko budzenie (inne urządzenie HDMI) */
    var mode: Int
        get() = sp.getInt("mode", 0)
        set(v) = sp.edit().putInt("mode", v).apply()
    var pattern: Int
        get() = sp.getInt("pattern", 0)
        set(v) = sp.edit().putInt("pattern", v).apply()
    /** Budź automatycznie po podłączeniu gogli / otwarciu aplikacji */
    var autoWake: Boolean
        get() = sp.getBoolean("autoWake", true)
        set(v) = sp.edit().putBoolean("autoWake", v).apply()
    var splash: Boolean
        get() = sp.getBoolean("splash", true)
        set(v) = sp.edit().putBoolean("splash", v).apply()
    var tab: Int
        get() = sp.getInt("tab", 0)
        set(v) = sp.edit().putInt("tab", v).apply()
    var udpHost: String
        get() = sp.getString("udpHost", "192.168.1.50") ?: "192.168.1.50"
        set(v) = sp.edit().putString("udpHost", v).apply()
    var udpPort: Int
        get() = sp.getInt("udpPort", 4210)
        set(v) = sp.edit().putInt("udpPort", v).apply()
    var udpRate: Int
        get() = sp.getInt("udpRate", 50)
        set(v) = sp.edit().putInt("udpRate", v).apply()
    /** strefa martwa × 10 (stopnie) */
    var deadzone10: Int
        get() = sp.getInt("deadzone10", 20)
        set(v) = sp.edit().putInt("deadzone10", v).apply()
    /** Mapowanie osi IMU: kody prawo/przód/góra (0 +X … 5 −Z) */
    var axes: IntArray
        get() = intArrayOf(sp.getInt("axR", 0), sp.getInt("axF", 2), sp.getInt("axU", 4))
        set(v) = sp.edit().putInt("axR", v[0]).putInt("axF", v[1]).putInt("axU", v[2]).apply()
    /** Jasność panelu DK2 (0..255, -1 = domyślna) i czas świecenia w % */
    var dk2Bri: Int
        get() = sp.getInt("dk2Bri", -1)
        set(v) = sp.edit().putInt("dk2Bri", v).apply()
    var dk2Pers: Int
        get() = sp.getInt("dk2Pers", 100)
        set(v) = sp.edit().putInt("dk2Pers", v).apply()
    /** Robot X — offset pozycji spoczynkowej Dz [mm × 10] */
    var rxDzOffset: Float
        get() = sp.getInt("rxDzOfs", 0) / 10f
        set(v) = sp.edit().putInt("rxDzOfs", (v * 10).toInt()).apply()
    /** Robot X — skala ogólna ruchów (10..200 = 10%..200%), domyślnie 100 */
    var rxScale: Float
        get() = sp.getInt("rxScale", 100) / 100f
        set(v) = sp.edit().putInt("rxScale", (v * 100).toInt()).apply()
    /** Robot X — skala osi Nod (10..200) */
    var rxNodScale: Float
        get() = sp.getInt("rxNodScale", 100) / 100f
        set(v) = sp.edit().putInt("rxNodScale", (v * 100).toInt()).apply()
    /** Robot X — skala osi Tilt (10..200) */
    var rxTiltScale: Float
        get() = sp.getInt("rxTiltScale", 100) / 100f
        set(v) = sp.edit().putInt("rxTiltScale", (v * 100).toInt()).apply()
    /** Robot X v0.6 — trzymaj silniki po ruchu */
    var rxMotorHold: Boolean
        get() = sp.getBoolean("rxMotorHold", true)
        set(v) = sp.edit().putBoolean("rxMotorHold", v).apply()
    /** Robot X v0.6 — bazuj przed emocją */
    var rxEmoHome: Boolean
        get() = sp.getBoolean("rxEmoHome", false)
        set(v) = sp.edit().putBoolean("rxEmoHome", v).apply()
    /** Robot X v0.6 — skala amplitudy emocji firmware [%] (10..200), domyślnie 70 */
    var rxEmoScale: Int
        get() = sp.getInt("rxEmoScale", 70)
        set(v) = sp.edit().putInt("rxEmoScale", v).apply()
    /** Robot X v0.6 — prędkość firmware [%] (10..200), domyślnie 100 */
    var rxSpeedPct: Int
        get() = sp.getInt("rxSpeedPct", 100)
        set(v) = sp.edit().putInt("rxSpeedPct", v).apply()
    // --- v0.7: układ platformy (limity góra/dół, środek, przód, kierunek kiwania/przechyłu)
    var rxDzLo: Int
        get() = sp.getInt("rxDzLo", -100)
        set(v) = sp.edit().putInt("rxDzLo", v).apply()
    var rxDzHi: Int
        get() = sp.getInt("rxDzHi", 100)
        set(v) = sp.edit().putInt("rxDzHi", v).apply()
    var rxDzBase: Int
        get() = sp.getInt("rxDzBase", 0)
        set(v) = sp.edit().putInt("rxDzBase", v).apply()
    var rxMountDeg: Float
        get() = sp.getFloat("rxMountDeg", 0f)
        set(v) = sp.edit().putFloat("rxMountDeg", v).apply()
    var rxInvNod: Boolean
        get() = sp.getBoolean("rxInvNod", false)
        set(v) = sp.edit().putBoolean("rxInvNod", v).apply()
    var rxInvTilt: Boolean
        get() = sp.getBoolean("rxInvTilt", false)
        set(v) = sp.edit().putBoolean("rxInvTilt", v).apply()
    var rxYawOfs: Float
        get() = sp.getFloat("rxYawOfs", 0f)
        set(v) = sp.edit().putFloat("rxYawOfs", v).apply()
    var rxYawZ: Int
        get() = sp.getInt("rxYawZ", 80)
        set(v) = sp.edit().putInt("rxYawZ", v).apply()
    // --- v0.18 / firmware v0.8: płynne, zsynchronizowane emocje
    /** tempo emocji [%] 20..200, domyślnie 80 */
    var rxEmoTempo: Int
        get() = sp.getInt("rxEmoTempo", 80)
        set(v) = sp.edit().putInt("rxEmoTempo", v).apply()
    /** maks. prędkość korby w emocjach [deg/s] 20..250, domyślnie 120 */
    var rxEmoVmax: Int
        get() = sp.getInt("rxEmoVmax", 120)
        set(v) = sp.edit().putInt("rxEmoVmax", v).apply()
    /** maks. prędkość góra/dół w emocjach [mm/s] 5..150, domyślnie 50 */
    var rxEmoDzV: Int
        get() = sp.getInt("rxEmoDzV", 50)
        set(v) = sp.edit().putInt("rxEmoDzV", v).apply()
    /** maks. prędkość obrotu w emocjach [deg/s] 10..200, domyślnie 60 */
    var rxEmoYawV: Int
        get() = sp.getInt("rxEmoYawV", 60)
        set(v) = sp.edit().putInt("rxEmoYawV", v).apply()
    // --- v0.19 / firmware v0.9
    /** maks. przyspieszenie korby w emocjach [deg/s²] 200..4000, domyślnie 900 */
    var rxEmoAmax: Int
        get() = sp.getInt("rxEmoAmax", 900)
        set(v) = sp.edit().putInt("rxEmoAmax", v).apply()
    /** poziom z IMU DK2: skalibrowano */
    var rxLvlCal: Boolean
        get() = sp.getBoolean("rxLvlCal", false)
        set(v) = sp.edit().putBoolean("rxLvlCal", v).apply()
    /** kierunek grawitacji przy prostej głowie (3 liczby) */
    var rxLvlRef: FloatArray
        get() = floats(sp.getString("rxLvlRef", "0,0,1"), 3)
        set(v) = sp.edit().putString("rxLvlRef", v.joinToString(",")).apply()
    /** macierz 2×2: jak IMU widzi kiw/przechył (m00 m01 m10 m11) */
    var rxLvlM: FloatArray
        get() = floats(sp.getString("rxLvlM", "1,0,0,1"), 4)
        set(v) = sp.edit().putString("rxLvlM", v.joinToString(",")).apply()
    /** korekta poziomu po każdej emocji */
    var rxLvlAfterEmo: Boolean
        get() = sp.getBoolean("rxLvlAfterEmo", true)
        set(v) = sp.edit().putBoolean("rxLvlAfterEmo", v).apply()
    /** pilnuj poziomu w spoczynku (co 15 s) */
    var rxLvlIdle: Boolean
        get() = sp.getBoolean("rxLvlIdle", false)
        set(v) = sp.edit().putBoolean("rxLvlIdle", v).apply()
    private fun floats(s: String?, n: Int): FloatArray {
        val p = (s ?: "").split(",").mapNotNull { it.trim().toFloatOrNull() }
        return if (p.size == n) p.toFloatArray() else FloatArray(n) { if (n == 4) (if (it == 0 || it == 3) 1f else 0f) else (if (it == 2) 1f else 0f) }
    }
    // --- v0.20 / firmware v0.10
    /** v0.21: przed emocją – wartość z robota: 0 nic, 1 powrót do bazy, 2 szybkie bazowanie, 3 auto */
    var rxEmoPrepMode: Int
        get() = sp.getInt("rxPrep11", 3)
        set(v) = sp.edit().putInt("rxPrep11", v).apply()
    /** talerz obrotowy zamontowany */
    var rxYawOn: Boolean
        get() = sp.getBoolean("rxYawOn", false)
        set(v) = sp.edit().putBoolean("rxYawOn", v).apply()
    /** obudowa założona (limity prześwitu) */
    var rxShellOn: Boolean
        get() = sp.getBoolean("rxShellOn", false)
        set(v) = sp.edit().putBoolean("rxShellOn", v).apply()
    /** odwróć strony obrotu w przyciskach */
    var rxYawInvUi: Boolean
        get() = sp.getBoolean("rxYawInvUi", false)
        set(v) = sp.edit().putBoolean("rxYawInvUi", v).apply()
    // --- v0.22 / firmware v0.12
    var rxHomeSpd: Int
        get() = sp.getInt("rxHomeSpd", 100)
        set(v) = sp.edit().putInt("rxHomeSpd", v).apply()
    var rxTiltMax: Int
        get() = sp.getInt("rxTiltMax", 15)
        set(v) = sp.edit().putInt("rxTiltMax", v).apply()
    var rxLifeOn: Boolean
        get() = sp.getBoolean("rxLifeOn", true)
        set(v) = sp.edit().putBoolean("rxLifeOn", v).apply()
    var rxLifeAmp: Int
        get() = sp.getInt("rxLifeAmp", 100)
        set(v) = sp.edit().putInt("rxLifeAmp", v).apply()
    /** robot rusza głową przy rozmowie z asystentem */
    var rxTalkMove: Boolean
        get() = sp.getBoolean("rxTalkMove", true)
        set(v) = sp.edit().putBoolean("rxTalkMove", v).apply()
    /** robot patrzy (wychyla się) za twarzą z kamery */
    var rxFollowFace: Boolean
        get() = sp.getBoolean("rxFollowFace", true)
        set(v) = sp.edit().putBoolean("rxFollowFace", v).apply()
    var rxGazeInv: Boolean
        get() = sp.getBoolean("rxGazeInv", false)
        set(v) = sp.edit().putBoolean("rxGazeInv", v).apply()
    /** v0.26: przełączniki funkcji (zachowanie, czujniki telefonu) – klucze rx… */
    fun flag(k: String, def: Boolean = true) = sp.getBoolean(k, def)
    fun setFlag(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()
    fun int(k: String, def: Int) = sp.getInt(k, def)
    fun setInt(k: String, v: Int) = sp.edit().putInt(k, v).apply()
    fun str(k: String, def: String = "") = sp.getString(k, def) ?: def
    fun setStr(k: String, v: String) = sp.edit().putString(k, v).apply()
    fun long(k: String) = sp.getLong(k, 0L)
    fun setLong(k: String, v: Long) = sp.edit().putLong(k, v).apply()
    /** v0.24: sen aplikacji (oczy) = sen robota (Sen / Pobudka) */
    var rxSleepSync: Boolean
        get() = sp.getBoolean("rxSleepSync", true)
        set(v) = sp.edit().putBoolean("rxSleepSync", v).apply()
    /** v0.24: pilot Bluetooth (np. pilot do zdjęć) steruje emocjami */
    var rxBtRemote: Boolean
        get() = sp.getBoolean("rxBtRemote", true)
        set(v) = sp.edit().putBoolean("rxBtRemote", v).apply()
    /** twarz na ekranie sama wraca na środek, gdy robot stoi prosto */
    var rxAutoCenter: Boolean
        get() = sp.getBoolean("rxAutoCenter", true)
        set(v) = sp.edit().putBoolean("rxAutoCenter", v).apply()
    // --- v0.23
    /** kalibracja poziomu wykonana wersją 0.23 (prawdziwy pion z grawitacji) */
    var rxLvlV23: Boolean
        get() = sp.getBoolean("rxLvlV23", false)
        set(v) = sp.edit().putBoolean("rxLvlV23", v).apply()
    /** sam prostuj głowę: po każdym ruchu i co 30 s w spoczynku */
    var rxLvlAuto: Boolean
        get() = sp.getBoolean("rxLvlAuto", true)
        set(v) = sp.edit().putBoolean("rxLvlAuto", v).apply()
    // --- v0.27: głos, światło RGB, powrót do „Życia”
    /** komendy głosowe (Vosk offline, słowo „X”) włączone */
    var voiceOn: Boolean
        get() = sp.getBoolean("voiceOn", true)
        set(v) = sp.edit().putBoolean("voiceOn", v).apply()
    /** 0 = tryb Robot (bez AI), 1 = tryb AI (rozmowa + szybkie komendy równolegle) */
    var voiceMode: Int
        get() = sp.getInt("voiceMode", 1)
        set(v) = sp.edit().putInt("voiceMode", v).apply()
    /** język komend i rozmowy: "pl" / "de" */
    var voiceLang: String
        get() = sp.getString("voiceLang", "pl") ?: "pl"
        set(v) = sp.edit().putString("voiceLang", v).apply()
    /** słowo budzące: 0 = „X”, 1 = „Hej X” */
    var voiceWake: Int
        get() = sp.getInt("voiceWake", 2)   // v0.31: domyślnie „Robot”
        set(v) = sp.edit().putInt("voiceWake", v).apply()
    /** czułość słowa budzącego 0..100 (większa = łatwiej się budzi, częściej przypadkiem) */
    var voiceSens: Int
        get() = sp.getInt("voiceSens", 60)
        set(v) = sp.edit().putInt("voiceSens", v).apply()
    /** po komendzie przez tyle sekund kolejne komendy działają bez „X” */
    var voiceFollowSec: Int
        get() = sp.getInt("voiceFollowSec", 6)
        set(v) = sp.edit().putInt("voiceFollowSec", v).apply()
    /** robot odpowiada piknięciami „po swojemu” */
    var voiceChirps: Boolean
        get() = sp.getBoolean("voiceChirps", true)
        set(v) = sp.edit().putBoolean("voiceChirps", v).apply()
    /** v0.30: pokazuj na brzuchu, co ucho słyszy bez „X” */
    var showHeard: Boolean
        get() = sp.getBoolean("showHeard", true)
        set(v) = sp.edit().putBoolean("showHeard", v).apply()
    /** v0.29: odpowiedzi w trybie Robot: 0 = piknięcia, 1 = piknięcie + mowa, 2 = tylko mowa */
    var voiceReply: Int
        get() = sp.getInt("voiceReply", 1)
        set(v) = sp.edit().putInt("voiceReply", v).apply()
    /** po ilu sekundach emocja / stan / pozycja wraca do normalnego „Życia” (0 = trzyma) */
    var rxBackSec: Int
        get() = sp.getInt("rxBackSec", 25)
        set(v) = sp.edit().putInt("rxBackSec", v).apply()
    /** po ilu sekundach kolor ustawiony głosem wraca do kolorów emocji */
    var rgbSec: Int
        get() = sp.getInt("rgbSec", 60)
        set(v) = sp.edit().putInt("rgbSec", v).apply()
    // --- v0.28: słuchanie bez „X”, rozpoznawanie głosu, pamięć
    private fun b(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun i(k: String, d: Int) = sp.getInt(k, d)
    /** 1) po „X” słucha bez słowa budzącego, aż zapadnie cisza */
    var listenConv: Boolean get() = b("listenConv", true); set(v) = sp.edit().putBoolean("listenConv", v).apply()
    var convSilenceSec: Int get() = i("convSilenceSec", 30); set(v) = sp.edit().putInt("convSilenceSec", v).apply()
    /** 2) bez „X”, gdy kamera widzi twarz zwróconą do robota */
    var listenLook: Boolean get() = b("listenLook", false); set(v) = sp.edit().putBoolean("listenLook", v).apply()
    var lookGraceSec: Int get() = i("lookGraceSec", 5); set(v) = sp.edit().putInt("lookGraceSec", v).apply()
    /** 3) zawsze słucha (bez „X”) */
    var listenAlways: Boolean get() = b("listenAlways", false); set(v) = sp.edit().putBoolean("listenAlways", v).apply()
    /** przy „zawsze słucha” krótkie ryzykowne słowa („stop”, „tak”, „nie”) tylko z „X” */
    var alwaysSafe: Boolean get() = b("alwaysSafe", true); set(v) = sp.edit().putBoolean("alwaysSafe", v).apply()
    /** rozpoznawanie, kto mówi (model głosu Vosk) */
    var spkOn: Boolean get() = b("spkOn", true); set(v) = sp.edit().putBoolean("spkOn", v).apply()
    /** próg podobieństwa głosu 30..90 (%) */
    var spkThr: Int get() = i("spkThr", 50); set(v) = sp.edit().putInt("spkThr", v).apply()
    /** v0.32: charakter – żartobliwość 0..100, gadatliwość 0..100 (0 = sam się nie odzywa) */
    var humor: Int get() = i("humor", 70); set(v) = sp.edit().putInt("humor", v).apply()
    var chatty: Int get() = i("chatty", 40); set(v) = sp.edit().putInt("chatty", v).apply()
    var greetByName: Boolean get() = b("greetByName", true); set(v) = sp.edit().putBoolean("greetByName", v).apply()
    /** ostatni dzień zapowiedzi urodzin (yyyy-MM-dd) */
    var lastBdayDay: String get() = sp.getString("lastBdayDay", "") ?: ""; set(v) = sp.edit().putString("lastBdayDay", v).apply()
}
