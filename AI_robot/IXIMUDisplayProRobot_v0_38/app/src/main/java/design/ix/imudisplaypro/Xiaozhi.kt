package design.ix.imudisplaypro

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import org.concentus.OpusApplication
import org.concentus.OpusDecoder
import org.concentus.OpusEncoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * Klient Xiaozhi (xiaozhi.me) — protokół jak w xiaozhi-esp32:
 * OTA (konfiguracja + aktywacja kodem) → WebSocket (hello, listen, Opus 16 kHz / 60 ms, stt/llm/tts, MCP).
 * Robot udostępnia AI swoje narzędzia (MCP): emocje, stany, odjazdy, pogoda, jasność… — iX AI Software
 */
object Xiaozhi {
    @Volatile private var ws: MiniWs? = null
    @Volatile private var sessionId = ""
    @Volatile private var helloOk = false
    @Volatile private var recording = false
    @Volatile private var speaking = false
    @Volatile private var ttsGen = 0   // v0.37: nowa wypowiedź unieważnia czekanie na wybrzmienie poprzedniej
    @Volatile private var running = false
    private var recThread: Thread? = null
    private var player: VoicePlayer? = null
    private var decoder: OpusDecoder? = null
    private var serverRate = 24000
    private var lastSttAt = 0L
    @Volatile var activationCode = ""
    /** v0.27: mikrofon nagrywa (VoskEar dostaje wtedy te same próbki) */
    fun isRecording() = recording
    /** v0.33: serwer Xiaozhi właśnie mówi – inne głosy (Tts, Vosk) czekają */
    fun isSpeaking() = speaking && running
    private fun langTag() = if (Ai.ctx?.let { Prefs(it).voiceLang } == "de") "de-DE" else "pl-PL"

    fun start(c: Context) {
        if (running) { listen(); return }
        running = true
        Ai.status = "łączę z Xiaozhi…"
        Thread { try { connect(c) } catch (e: Exception) { Ai.error("Xiaozhi: ${e.message}"); stop() } }.start()
    }

    fun stop() {
        if (helloOk) {
            try { send(JSONObject().put("type", "abort").put("reason", "user")) } catch (_: Exception) {}
            try { send(JSONObject().put("type", "listen").put("state", "stop")) } catch (_: Exception) {}
        }
        running = false; speaking = false
        stopRecording()
        try { ws?.close() } catch (_: Exception) {}
        ws = null; helloOk = false
        player?.release(); player = null
    }

    // ---------------------------------------------------------------- OTA i aktywacja

    private fun headers() = mapOf("Device-Id" to AiConfig.deviceId, "Client-Id" to AiConfig.clientId,
        "User-Agent" to "ix-imu-display-pro/0.7.0", "Accept-Language" to langTag(), "Activation-Version" to "1")

    private fun otaBody(): String = JSONObject()
        .put("version", 2).put("language", langTag()).put("mac_address", AiConfig.deviceId).put("uuid", AiConfig.clientId)
        .put("application", JSONObject().put("name", "ix-imu-display-pro").put("version", "0.7.0")
            .put("elf_sha256", "0000000000000000000000000000000000000000000000000000000000000000"))
        .put("board", JSONObject().put("type", "ix-android-robot").put("name", "IX IMU Display Pro").put("mac", AiConfig.deviceId))
        .put("protocol", JSONObject().put("features", JSONObject().put("mcp", true)))
        .toString()

    private fun ota(): JSONObject {
        val r = MiniHttp.post(AiConfig.otaUrl, otaBody(), headers())
        if (r.code !in 200..299) throw Exception("OTA HTTP ${r.code}")
        return JSONObject(r.body)
    }

    private fun connect(c: Context) {
        var cfg = ota()
        // aktywacja: kod do wpisania na xiaozhi.me
        var tries = 0
        while (cfg.has("activation") && running) {
            val a = cfg.getJSONObject("activation")
            activationCode = a.optString("code")
            Ai.status = "aktywacja: kod $activationCode"
            HmdBus.log("Xiaozhi: kod aktywacji $activationCode")
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                RobotBus.say("Kod aktywacji: $activationCode — dodaj urządzenie na xiaozhi.me", 20_000)
            }
            val url = AiConfig.otaUrl.trimEnd('/') + "/activate"
            var ok = false
            while (running && !ok && tries < 60) {
                tries++
                try { if (MiniHttp.post(url, "{}", headers()).code == 200) ok = true } catch (_: Exception) {}
                if (!ok) Thread.sleep(3000)
            }
            if (!ok) throw Exception("aktywacja nieukończona")
            activationCode = ""
            cfg = ota()
        }
        if (!running) return
        val wsObj = cfg.optJSONObject("websocket")
        var url = wsObj?.optString("url", "") ?: ""
        var token = wsObj?.optString("token", "") ?: ""
        if (url.isEmpty()) { url = AiConfig.wsUrl().ifEmpty { "wss://api.tenclass.net/xiaozhi/v1/" }; token = AiConfig.wsToken() }
        if (token.isEmpty()) token = "test-token"
        AiConfig.putWs(url, token)
        HmdBus.log("Xiaozhi: WebSocket $url")
        openWs(url, token)
    }

    // ---------------------------------------------------------------- WebSocket

    private fun openWs(url: String, token: String) {
        helloOk = false
        val auth = if (token.contains(" ")) token else "Bearer $token"
        val hdr = mapOf("Authorization" to auth, "Protocol-Version" to "1", "Device-Id" to AiConfig.deviceId, "Client-Id" to AiConfig.clientId)
        var self: MiniWs? = null
        // v0.33: zdarzenia starego połączenia (po stop → start) nie mogą zamknąć nowej rozmowy
        fun mine() = self != null && ws === self
        val w = MiniWs(url, hdr, object : MiniWs.Listener {
            override fun onOpen() {
                val hello = JSONObject().put("type", "hello").put("version", 1)
                    .put("features", JSONObject().put("mcp", true)).put("transport", "websocket")
                    .put("audio_params", JSONObject().put("format", "opus").put("sample_rate", 16000).put("channels", 1).put("frame_duration", 60))
                ws?.sendText(hello.toString())
            }
            override fun onText(s: String) { if (mine()) onJson(s) }
            override fun onBinary(b: ByteArray) { if (mine()) onAudio(b) }
            override fun onClose(code: Int, reason: String) { HmdBus.log("Xiaozhi: zamknięto ($code $reason)"); if (mine()) closed() }
            override fun onError(e: Exception) { HmdBus.log("Xiaozhi: błąd ${e.message}"); if (!mine()) return; if (running) Ai.error("Brak połączenia z Xiaozhi"); closed() }
        })
        self = w
        ws = w
        w.connect()
        // ping co 20 s
        Thread { while (running && ws === w) { Thread.sleep(20_000); w.ping() } }.start()
        // limit na odpowiedź hello
        Thread { Thread.sleep(10_000); if (running && ws === w && !helloOk) { Ai.error("Xiaozhi nie odpowiada"); stop() } }.start()
    }

    private fun closed() {
        stopRecording(); ws = null; helloOk = false; speaking = false
        if (running) { running = false; Ai.active = false; Ai.idle() }
    }

    private fun send(o: JSONObject) { if (sessionId.isNotEmpty()) o.put("session_id", sessionId); ws?.sendText(o.toString()) }

    private fun onJson(text: String) {
        val o = try { JSONObject(text) } catch (_: Exception) { return }
        when (o.optString("type")) {
            "hello" -> {
                sessionId = o.optString("session_id", "")
                serverRate = o.optJSONObject("audio_params")?.optInt("sample_rate", 24000) ?: 24000
                decoder = OpusDecoder(serverRate, 1)
                player?.release(); player = VoicePlayer(serverRate)
                helloOk = true
                Ai.status = "połączono"
                HmdBus.log("Xiaozhi: hello OK, sesja $sessionId, audio $serverRate Hz")
                listen()
            }
            "stt" -> { val t = o.optString("text"); if (t.isNotBlank()) { lastSttAt = System.currentTimeMillis(); Ai.userSaid(t); Ai.thinking(); VoiceCmd.onAiText(t, speak = false) } }   // v0.27: szybka komenda od razu; v0.33: bez własnej mowy – odpowiada serwer
            "llm" -> o.optString("emotion").takeIf { it.isNotEmpty() }?.let { Ai.emotion(it) }
            "tts" -> when (o.optString("state")) {
                "start" -> { ttsGen++; speaking = true; stopRecording(); Ai.speaking() }
                "sentence_start" -> o.optString("text").takeIf { it.isNotBlank() }?.let { Ai.robotSays(it) }
                "stop" -> {
                    // v0.37: serwer skończył WYSYŁAĆ, ale telefon jeszcze gra końcówkę z bufora. Mikrofon dopiero po
                    // wybrzmieniu + 0,6 s – wcześniej robot słyszał sam siebie i odpowiadał w kółko to samo.
                    val w = ws; val pl = player; val g = ttsGen
                    Thread {
                        pl?.drain(5000); Thread.sleep(600)
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            if (ws !== w || g != ttsGen) return@post
                            speaking = false; Ai.voiceLevel = 0f
                            if (AiConfig.continuous && running) listen() else { Ai.idle(); Ai.active = false }
                        }
                    }.start()
                }
            }
            "mcp" -> o.optJSONObject("payload")?.let { mcp(it) }
            "alert" -> Ai.robotSays(o.optString("status") + ": " + o.optString("message"))
        }
    }

    private fun onAudio(b: ByteArray) {
        if (recording) return            // jak w firmware: podczas słuchania odrzucamy
        val d = decoder ?: return
        val p = player ?: return
        try {
            val pcm = ShortArray(serverRate / 1000 * 120)
            val n = d.decode(b, 0, b.size, pcm, 0, pcm.size, false)
            p.write(pcm, n)
        } catch (e: Exception) { HmdBus.log("Xiaozhi: dekodowanie ${e.message}") }
    }

    // ---------------------------------------------------------------- mikrofon (Opus 16 kHz, 60 ms)

    private fun listen() {
        if (!helloOk || speaking) return
        send(JSONObject().put("type", "listen").put("state", "start").put("mode", "auto"))
        Ai.listening()
        startRecording()
        // bez odpowiedzi przez 12 s → koniec rozmowy
        val t0 = System.currentTimeMillis()
        Thread {
            Thread.sleep(12_000)
            if (running && recording && lastSttAt < t0) {
                send(JSONObject().put("type", "listen").put("state", "stop"))
                stopRecording(); Ai.idle(); Ai.active = false
                Ai.status = "gotowe (cisza)"
            }
        }.start()
    }

    @SuppressLint("MissingPermission")
    private fun startRecording() {
        if (recording) return
        recording = true
        recThread = Thread {
            val frame = 960   // 60 ms przy 16 kHz
            val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = try { AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, frame * 4)) }
                catch (e: Exception) { Ai.error("Mikrofon: ${e.message}"); recording = false; return@Thread }
            val enc = OpusEncoder(16000, 1, OpusApplication.OPUS_APPLICATION_VOIP)
            enc.bitrate = 24000
            val pcm = ShortArray(frame); val out = ByteArray(1275)
            try {
                rec.startRecording()
                while (recording) {
                    var got = 0
                    while (got < frame && recording) { val r = rec.read(pcm, got, frame - got); if (r <= 0) break; got += r }
                    if (got < frame) continue
                    VoskEar.feed(pcm, frame)   // v0.27: komendy głosowe także w trakcie rozmowy
                    val n = enc.encode(pcm, 0, frame, out, 0, out.size)
                    if (n > 0) ws?.sendBinary(out.copyOf(n))
                }
            } catch (e: Exception) { HmdBus.log("Mikrofon: ${e.message}") }
            finally { try { rec.stop() } catch (_: Exception) {}; rec.release() }
        }.also { it.start() }
    }

    private fun stopRecording() { recording = false; recThread = null }

    // ---------------------------------------------------------------- MCP (robot = serwer narzędzi)

    private fun mcp(p: JSONObject) {
        val method = p.optString("method")
        val hasId = p.has("id")
        val id = p.opt("id")
        fun reply(result: JSONObject? = null, err: Pair<Int, String>? = null) {
            if (!hasId) return
            val pl = JSONObject().put("jsonrpc", "2.0").put("id", id)
            if (err != null) pl.put("error", JSONObject().put("code", err.first).put("message", err.second)) else pl.put("result", result)
            send(JSONObject().put("type", "mcp").put("payload", pl))
        }
        when (method) {
            "server/discover" -> reply(err = -32601 to "Method not found")      // wybór starszej wersji MCP
            "initialize" -> reply(JSONObject().put("protocolVersion", "2024-11-05").put("capabilities", JSONObject().put("tools", JSONObject()))
                .put("serverInfo", JSONObject().put("name", "ix-imu-display-pro").put("version", "0.7.0")))
            "tools/list" -> reply(JSONObject().put("tools", AiTools.mcpList()))
            "tools/call" -> Thread {
                val params = p.optJSONObject("params") ?: JSONObject()
                val res = try { AiTools.call(params.optString("name"), params.optJSONObject("arguments") ?: JSONObject()) } catch (e: Exception) { "Błąd: ${e.message}" }
                reply(JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", res))).put("isError", false))
            }.start()
            "notifications/initialized", "" -> {}
            else -> reply(err = -32601 to "Method not found")
        }
    }
}
