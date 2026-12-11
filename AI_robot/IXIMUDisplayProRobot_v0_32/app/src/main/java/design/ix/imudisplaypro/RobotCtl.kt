package design.ix.imudisplaypro

/**
 * Robot X – wspólne akcje i wysyłanie ustawień (v0.20) — iX AI Software
 * Używane przez stronę robota i przez brzuch, żeby działały tak samo.
 */
/**
 * v0.21: USTAWIENIA MIESZKAJĄ W ROBOCIE. Aplikacja ich nie wysyła przy połączeniu, tylko czyta (GET → „SET k=v …”).
 * Każda zmiana w aplikacji idzie od razu do robota, a robot sam zapisuje ją w swojej pamięci.
 * Dzięki temu robot zachowuje się tak samo z telefonem i bez niego.
 */
object RobotConfig {
    @Volatile var loaded = false
    /** v0.24: wszystkie wartości z ostatniego „SET …” (nowe ustawienia firmware 0.14 czytane stąd) */
    val cfg = java.util.concurrent.ConcurrentHashMap<String, Float>()
    fun ci(k: String, def: Int) = cfg[k]?.toInt() ?: def
    @Volatile var sens = ""                 // ostatnia linia „SENS …”
    var onSens: (() -> Unit)? = null
    var onLoaded: (() -> Unit)? = null

    /** czy aplikacja prostuje głowę czujnikiem IMU (robot w trybie auto pomija wtedy szybkie bazowanie) */
    fun imuOn(p: Prefs) = p.rxLvlCal && p.rxLvlAfterEmo

    /** linia „SET spd=100 amp=100 …” z robota → ustawienia w aplikacji */
    fun parse(line: String, p: Prefs) {
        val m = HashMap<String, String>()
        line.removePrefix("SET").trim().split(' ').forEach { kv -> val i = kv.indexOf('='); if (i > 0) m[kv.substring(0, i)] = kv.substring(i + 1) }
        fun i(k: String) = m[k]?.toFloatOrNull()?.toInt()
        fun f(k: String) = m[k]?.toFloatOrNull()
        m.forEach { (k, v) -> v.toFloatOrNull()?.let { cfg[k] = it } }
        i("spd")?.let { p.rxSpeedPct = it }
        i("amp")?.let { p.rxEmoScale = it }
        i("prep")?.let { p.rxEmoPrepMode = it }
        i("hold")?.let { p.rxMotorHold = it != 0 }
        i("yawon")?.let { p.rxYawOn = it != 0 }
        i("shell")?.let { p.rxShellOn = it != 0 }
        i("dzlo")?.let { p.rxDzLo = it }
        i("dzhi")?.let { p.rxDzHi = it }
        i("dzb")?.let { p.rxDzBase = it }
        f("mnt")?.let { p.rxMountDeg = it }
        i("invn")?.let { p.rxInvNod = it != 0 }
        i("invt")?.let { p.rxInvTilt = it != 0 }
        f("yofs")?.let { p.rxYawOfs = it }
        i("yawz")?.let { p.rxYawZ = it }
        i("hspd")?.let { p.rxHomeSpd = it }
        i("tmax")?.let { p.rxTiltMax = it }
        i("life")?.let { p.rxLifeOn = it != 0 }
        i("lamp")?.let { p.rxLifeAmp = it }
        i("holdt")?.let { p.rxBackSec = it }   // v0.27: powrót do „Życia” (robot jest źródłem)
        i("rgbs")?.let { p.rgbSec = it }
        loaded = true
        onLoaded?.invoke()
    }
}

object RobotCtl {
    /** nazwy emocji w kolejności firmware (presets.h) */
    val EMO_NAMES = listOf("Radość", "Ciekawość", "Zdziwienie", "Smutek", "Złość", "Senność",
        "Tak", "Nie", "Cześć", "Taniec", "Sen", "Pobudka")
    const val EMO_SEN = 10
    @Volatile var lastCtlEmoAt = 0L   // emocja włączona przyciskiem (nie z asystenta)
    const val EMO_POBUDKA = 11

    fun connected() = RobotX.state == RobotX.ConnState.CONNECTED

    /** emocja: twarz na ekranie + ruch głowy (przygotowanie robi robot wg „Przed emocją”); 100 = pokaz WOW */
    fun playEmo(i: Int) {
        // twarz: Neutralny 0, Radość 1, Smutek 2, Złość 3, Zdziwienie 4
        val face = when (i) { 0, 8, 9, 11 -> 1; 3, 5 -> 2; 4 -> 3; 2, 1 -> 4; else -> 0 }
        lastCtlEmoAt = System.currentTimeMillis()
        // v0.27: mina tylko na czas emocji + „Powrót do Życia” (wcześniej zostawała na stałe)
        RobotBus.flashEmotion(face, RobotActs.backMs().coerceAtMost(8_000L))
        if (RobotBus.s.state != RobotBus.ST_NONE && RobotBus.s.state != RobotBus.ST_SLEEP) { RobotBus.s.state = 0; RobotBus.changed() }
        if (!connected()) return
        if (i == 100) RobotX.cmdEmoWow() else RobotX.cmdEmo(i)
    }

    fun straighten(p: Prefs) = RobotX.cmdPose(0f, 0f, p.rxDzBase.toFloat(), RobotX.status.yaw)
    fun stop() = RobotX.cmdStop()
    fun quickHome() = RobotX.cmdQuickHome()
    fun home() = RobotX.cmdHome()

    /** stan robota zwykłymi słowami (jedna/dwie linie) */
    fun statusText(): String {
        if (!connected()) return "Robot nie jest połączony"
        val s = RobotX.status
        val baz = if (s.homed) "Bazowanie: ✓" else "Bazowanie: brak – kliknij BAZUJ"
        val ruch = when {
            s.emotion == 100 -> "pokaz WOW"
            s.emotion in EMO_NAMES.indices -> "emocja: ${EMO_NAMES[s.emotion]}"
            s.busy -> "w ruchu"
            else -> "stoi"
        }
        fun es(b: Int) = if (s.endstops and (1 shl b) != 0) "●" else "○"
        val err = if (System.currentTimeMillis() - RobotX.lastErrAt < 6000 && RobotX.lastErr.isNotEmpty()) "\n⚠ ${RobotX.lastErr}" else ""
        return "$baz  ·  $ruch\n" +
            "Wysokość %+.0f mm · Pochylenie %+.0f° · Przechył %+.0f° · Obrót %+.0f°\n".format(java.util.Locale.US, s.dz, s.nod, s.tilt, s.yaw) +
            "Krańcówki: 1 ${es(0)}  2 ${es(1)}  3 ${es(2)}  obrót ${es(3)}$err"
    }
}
