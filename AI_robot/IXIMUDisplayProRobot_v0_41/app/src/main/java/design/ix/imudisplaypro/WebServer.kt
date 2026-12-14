package design.ix.imudisplaypro

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

/**
 * v0.40: strona WWW robota (iX AI Software) – serwer w telefonie, bez bibliotek.
 * W tej samej sieci Wi-Fi: http://<IP telefonu>:8080 (MacBook, tablet, drugi telefon).
 *  /                 strona (assets/web)
 *  /api/stream       stan na żywo (Server-Sent Events, 10×/s): pozycja głowy, płetwy, emocja, mowa…
 *  /api/meta         nazwy emocji i gestów, wersja, adres
 *  /api/settings     wszystkie ustawienia z menu aplikacji (WebUi)
 *  /api/set          {id, v} – zmiana ustawienia
 *  /api/act          {a, …} – sterowanie robotem
 *  /cam.mjpg?m=scan|cam   podgląd: skaner albo obraz z aparatu (MJPEG)
 * Na razie bez hasła (ustalone z użytkownikiem) – tylko sieć domowa. Internet: później (np. Tailscale).
 */
object WebServer {
    const val PORT = 8080
    @Volatile var running = false; private set
    @Volatile var error = ""
    @Volatile var camClients = 0
    @Volatile var clients = 0
    private var ss: ServerSocket? = null
    private var ctx: Context? = null

    val GESTURES = listOf("Mhm", "Myśli", "Wdech", "Ziewanie", "Przeciąganie", "Westchnienie", "Mucha", "Otrzepanie", "Równowaga",
        "Zawroty", "Nachylenie", "W górę", "Płetwa", "Skinienie", "Machanie lewą", "Machanie prawą", "Trzepot")

    fun start(c: Context) {
        if (running) return
        ctx = c.applicationContext; running = true; error = ""
        Thread({ loop() }, "WebServer").apply { isDaemon = true }.start()
    }

    fun stop() { running = false; try { ss?.close() } catch (_: Exception) {}; ss = null }

    /** adres w sieci domowej (Wi-Fi) */
    fun address(): String {
        try {
            val all = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { it.isUp && !it.isLoopback }
            val pick = all.sortedBy { if (it.name.startsWith("wlan")) 0 else if (it.name.startsWith("eth")) 1 else 2 }
                .flatMap { i -> i.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { !it.isLoopbackAddress } }
                .firstOrNull { it.isSiteLocalAddress } ?: return ""
            return "http://${pick.hostAddress}:$PORT"
        } catch (_: Exception) { return "" }
    }

    private fun loop() {
        try {
            val s = ServerSocket(); s.reuseAddress = true; s.bind(InetSocketAddress(PORT)); ss = s
            HmdBus.log("Strona robota: ${address()}")
            while (running) {
                val k = s.accept()
                Thread({ handle(k) }, "web").apply { isDaemon = true }.start()
            }
        } catch (e: Exception) {
            if (running) { error = e.message ?: "błąd"; HmdBus.log("WWW: $error") }
        } finally { running = false }
    }

    // ------------------------------------------------------------------ HTTP

    private class Req(val method: String, val path: String, val query: Map<String, String>, val body: String)

    private fun readLine(i: InputStream): String? {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = i.read(); if (c < 0) return if (b.size() == 0) null else b.toString("UTF-8")
            if (c == '\n'.code) return b.toString("UTF-8").trimEnd('\r')
            if (b.size() > 8192) return null
            b.write(c)
        }
    }

    private fun handle(k: Socket) {
        try {
            k.soTimeout = 15000; k.tcpNoDelay = true
            val inp = BufferedInputStream(k.getInputStream())
            val first = readLine(inp) ?: return
            val parts = first.split(" ")
            if (parts.size < 2) return
            var len = 0
            while (true) {
                val h = readLine(inp) ?: break
                if (h.isEmpty()) break
                val c = h.indexOf(':')
                if (c > 0 && h.substring(0, c).trim().equals("content-length", true)) len = h.substring(c + 1).trim().toIntOrNull() ?: 0
            }
            val body = if (len in 1..1_000_000) { val buf = ByteArray(len); var n = 0; while (n < len) { val r = inp.read(buf, n, len - n); if (r < 0) break; n += r }; String(buf, 0, n, Charsets.UTF_8) } else ""
            val full = parts[1]
            val qi = full.indexOf('?')
            val path = URLDecoder.decode(if (qi >= 0) full.substring(0, qi) else full, "UTF-8")
            val q = HashMap<String, String>()
            if (qi >= 0) full.substring(qi + 1).split('&').forEach { kv -> val e = kv.indexOf('='); if (e > 0) q[kv.substring(0, e)] = URLDecoder.decode(kv.substring(e + 1), "UTF-8") }
            route(Req(parts[0], path, q, body), k.getOutputStream())
        } catch (_: Exception) {
        } finally { try { k.close() } catch (_: Exception) {} }
    }

    private fun send(o: OutputStream, code: Int, type: String, data: ByteArray, cache: Boolean = false) {
        val st = when (code) { 200 -> "OK"; 404 -> "Not Found"; else -> "Error" }
        o.write(("HTTP/1.1 $code $st\r\nContent-Type: $type\r\nContent-Length: ${data.size}\r\n" +
            "Cache-Control: ${if (cache) "max-age=86400" else "no-store"}\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n").toByteArray())
        o.write(data); o.flush()
    }

    private fun json(o: OutputStream, j: Any) = send(o, 200, "application/json; charset=utf-8", j.toString().toByteArray())

    private fun type(p: String) = when (p.substringAfterLast('.').lowercase()) {
        "html" -> "text/html; charset=utf-8"; "js" -> "text/javascript; charset=utf-8"; "json" -> "application/json"
        "css" -> "text/css"; "png" -> "image/png"; "svg" -> "image/svg+xml"; "txt" -> "text/plain; charset=utf-8"; else -> "application/octet-stream"
    }

    private fun route(r: Req, o: OutputStream) {
        when (r.path) {
            "/api/stream" -> stream(o)
            "/api/meta" -> json(o, meta())
            "/api/state" -> json(o, state())
            "/api/settings" -> json(o, WebUi.settings())
            "/api/set" -> { val j = JSONObject(r.body.ifEmpty { "{}" }); json(o, WebUi.set(j.optString("id"), j.optString("v"))) }
            "/api/act" -> json(o, act(JSONObject(r.body.ifEmpty { "{}" })))
            "/cam.mjpg" -> mjpeg(o, r.query["m"] ?: "scan")
            "/cam.jpg" -> send(o, 200, "image/jpeg", frame(r.query["m"] ?: "scan") ?: ByteArray(0))
            else -> {
                val p = if (r.path == "/" || r.path.isEmpty()) "/index.html" else r.path
                if (p.contains("..")) { send(o, 404, "text/plain", "404".toByteArray()); return }
                val data = try { ctx!!.assets.open("web$p").use { it.readBytes() } } catch (_: Exception) { null }
                if (data == null) send(o, 404, "text/plain", "404".toByteArray())
                else send(o, 200, type(p), data, cache = p.startsWith("/lib/") || p.endsWith(".json"))
            }
        }
    }

    // ------------------------------------------------------------------ stan na żywo

    private fun meta() = JSONObject()
        .put("ver", MainActivity.VERSION).put("addr", address())
        .put("emo", JSONArray(RobotCtl.EMO_NAMES)).put("gest", JSONArray(GESTURES)).put("face", JSONArray(RobotBus.EMOTIONS))

    private fun state(): JSONObject {
        val st = RobotX.status
        fun ci(k: String, d: Int) = try { RobotConfig.ci(k, d) } catch (_: Exception) { d }
        fun open(v: Int, cl: Int, op: Int) = if (op == cl) 0f else ((v - cl).toFloat() / (op - cl)).coerceIn(0f, 1f)
        val now = System.currentTimeMillis()
        return JSONObject()
            .put("conn", RobotX.state.name).put("homed", st.homed).put("busy", st.busy).put("fw", RobotX.firmwareVer)
            .put("nod", st.nod).put("tilt", st.tilt).put("dz", st.dz).put("yaw", st.yaw)
            .put("fl", open(st.fL, ci("fcl", 12), ci("fol", 120))).put("fr", open(st.fR, ci("fcr", 168), ci("for", 60)))
            .put("fla", st.fL).put("fra", st.fR)
            .put("emo", st.emotion).put("face", RobotBus.effectiveEmotion()).put("state", RobotBus.effectiveState())
            .put("say", if (RobotBus.speechVisible()) RobotBus.speech else "")
            .put("voice", Ai.voiceLevel).put("ai", Ai.status)
            .put("fx", RobotBus.faceX).put("fy", RobotBus.faceY)
            .put("seen", now - RobotBus.faceSeen < 1500).put("faceTxt", RobotBus.faceStatus)
            .put("vision", Vision.status).put("visOn", VisionCfg.on).put("cam", now - Vision.lastFrameAt < 2000)
            .put("col", String.format("#%06X", 0xFFFFFF and RobotBus.color()))
            .put("ui", WebUi.builder != null)
    }

    private fun stream(o: OutputStream) {
        o.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray()); o.flush()
        clients++
        try {
            var n = 0
            while (running) {
                val j = state()
                if (n++ % 20 == 0) j.put("log", HmdBus.logText().lines().takeLast(14).joinToString("\n"))
                o.write("data: $j\n\n".toByteArray(Charsets.UTF_8)); o.flush()
                Thread.sleep(100)
            }
        } catch (_: Exception) {} finally { clients-- }
    }

    // ------------------------------------------------------------------ sterowanie

    private fun act(j: JSONObject): JSONObject {
        val a = j.optString("a")
        val f = { k: String -> j.optDouble(k, 0.0).toFloat() }
        val txt = j.optString("text").trim()
        // v0.41: ruch idzie od razu do kolejki USB (bez czekania na wątek ekranu telefonu – wcześniej sterowanie się zacinało)
        when (a) {
            "pose" -> { RobotX.cmdPose(f("nod"), f("tilt"), f("dz"), f("yaw")); return JSONObject().put("ok", true) }
            "look" -> { RobotX.cmdLook(f("nod"), f("tilt")); return JSONObject().put("ok", true) }
            "flap" -> { RobotX.cmdFlap(j.optInt("l", 90), j.optInt("r", 90), j.optInt("ms", 300)); return JSONObject().put("ok", true) }
            "flapfree" -> { RobotX.send("FLAP FREE"); return JSONObject().put("ok", true) }
            "stop" -> { RobotX.cmdStop(); return JSONObject().put("ok", true) }
            "raw" -> { if (txt.isNotEmpty()) RobotX.send(txt); return JSONObject().put("ok", true) }
        }
        val ok = WebUi.onUi(1200) {
            when (a) {
                "emo" -> RobotCtl.playEmo(j.optInt("i"))
                "emostop" -> RobotX.cmdEmoStop()
                "gest" -> RobotX.send("GEST ${j.optInt("i", 1)} ${j.optInt("amp", 100)}")
                "face" -> { RobotBus.flashEmotion(j.optInt("i"), 5000); RobotBus.changed() }
                "home" -> RobotX.cmdHome()
                "qhome" -> RobotX.cmdQuickHome()
                "sleep" -> RobotX.cmdSleep()
                "wake" -> RobotX.cmdWake()
                "startle" -> RobotX.cmdStartle()
                "motors" -> RobotX.cmdMotors(j.optBoolean("on", false))
                "life" -> RobotX.cmdLife(j.optBoolean("on", true))
                "connect" -> ctx?.let { RobotX.connect(it) }
                "say" -> if (txt.isNotEmpty()) { RobotBus.say(txt, 3000); ctx?.let { Tts.speak(it, txt) {} } }
                "cmd" -> if (txt.isNotEmpty() && !VoiceCmd.onAiText(txt, true)) RobotBus.say("Nie znam komendy: $txt", 2500)
                "see" -> VoiceCmd.onAiText(if (j.optBoolean("de")) "was siehst du" else "co widzisz", true)
                "vision" -> { VisionCfg.on = j.optBoolean("on", true); VisionCfg.save() }
                else -> return@onUi false
            }
            true
        } ?: false
        return JSONObject().put("ok", ok)
    }

    // ------------------------------------------------------------------ podgląd (MJPEG)

    private var scanBmp: Bitmap? = null
    private var scanJpg: ByteArray? = null; private var scanAt = 0L
    private var camJpg: ByteArray? = null; private var camAt = 0L
    private val t0 = System.nanoTime()

    /** jedna klatka JPEG: „scan” – rysunek skanera (jak na brzuchu), „cam” – obraz z aparatu */
    private fun frame(m: String): ByteArray? {
        // v0.41: jedna klatka na ~110 ms dla wszystkich oglądających, rysowana poza wątkiem ekranu
        synchronized(this) {
            val now = System.currentTimeMillis()
            val cached = if (m == "cam") camJpg else scanJpg
            if (cached != null && now - (if (m == "cam") camAt else scanAt) < 100) return cached
            val b: Bitmap? = if (m == "cam") Vision.lastColor else {
                val bm = scanBmp ?: Bitmap.createBitmap(480, 360, Bitmap.Config.ARGB_8888).also { scanBmp = it }
                val c = Canvas(bm); c.drawColor(Color.BLACK)
                ScanArt.draw(c, 480f, 360f, (System.nanoTime() - t0) / 1e9f, RobotBus.color(), true)
                bm
            }
            if (b == null || b.isRecycled) return null
            val out = ByteArrayOutputStream(50_000)
            synchronized(b) { b.compress(Bitmap.CompressFormat.JPEG, if (m == "cam") 70 else 75, out) }
            val r = out.toByteArray()
            if (m == "cam") { camJpg = r; camAt = now } else { scanJpg = r; scanAt = now }
            return r
        }
    }

    private fun mjpeg(o: OutputStream, m: String) {
        o.write("HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=ixframe\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
        if (m == "cam") camClients++
        try {
            while (running) {
                val t = System.currentTimeMillis()
                val f = frame(m)
                if (f != null) {
                    o.write("--ixframe\r\nContent-Type: image/jpeg\r\nContent-Length: ${f.size}\r\n\r\n".toByteArray())
                    o.write(f); o.write("\r\n".toByteArray()); o.flush()
                }
                Thread.sleep((110 - (System.currentTimeMillis() - t)).coerceIn(20, 110))
            }
        } catch (_: Exception) {} finally { if (m == "cam") camClients-- }
    }
}
