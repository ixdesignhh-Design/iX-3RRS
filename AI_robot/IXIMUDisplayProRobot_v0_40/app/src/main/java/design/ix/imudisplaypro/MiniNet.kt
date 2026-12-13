package design.ix.imudisplaypro

import android.util.Base64
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.random.Random

/**
 * Sieć bez zewnętrznych bibliotek (pewny build w Code on the Go): proste HTTP POST i klient WebSocket (RFC 6455).
 * — iX AI Software
 */
object MiniHttp {
    data class Res(val code: Int, val body: String)

    fun post(url: String, body: String, headers: Map<String, String>, timeoutMs: Int = 15_000): Res {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = timeoutMs; c.readTimeout = 60_000
            c.setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.outputStream.use { it.write(body.toByteArray()) }
            val code = c.responseCode
            val s = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            return Res(code, s)
        } finally { c.disconnect() }
    }
}

class MiniWs(private val url: String, private val headers: Map<String, String>, private val l: Listener) {
    interface Listener {
        fun onOpen()
        fun onText(s: String)
        fun onBinary(b: ByteArray)
        fun onClose(code: Int, reason: String)
        fun onError(e: Exception)
    }

    private var sock: Socket? = null
    private var out: OutputStream? = null
    @Volatile private var open = false
    @Volatile private var closedNotified = false

    fun connect() {
        Thread({
            try {
                val u = URI(url)
                val secure = u.scheme.equals("wss", true) || u.scheme.equals("https", true)
                val port = if (u.port > 0) u.port else if (secure) 443 else 80
                val host = u.host
                val s: Socket = if (secure) {
                    val raw = Socket(); raw.connect(InetSocketAddress(host, port), 10_000)
                    val ss = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true) as SSLSocket
                    ss.startHandshake()
                    if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ss.session)) throw Exception("certyfikat nie pasuje do $host")
                    ss
                } else Socket().apply { connect(InetSocketAddress(host, port), 10_000) }
                s.tcpNoDelay = true
                sock = s
                val o = s.getOutputStream(); out = o
                val key = Base64.encodeToString(Random.nextBytes(16), Base64.NO_WRAP)
                val path = (u.rawPath?.ifEmpty { "/" } ?: "/") + (u.rawQuery?.let { "?$it" } ?: "")
                val sb = StringBuilder()
                sb.append("GET $path HTTP/1.1\r\nHost: $host${if (u.port > 0) ":$port" else ""}\r\n")
                sb.append("Upgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n")
                headers.forEach { (k, v) -> sb.append("$k: $v\r\n") }
                sb.append("\r\n")
                o.write(sb.toString().toByteArray()); o.flush()
                val inp = DataInputStream(BufferedInputStream(s.getInputStream()))
                // nagłówki odpowiedzi
                val status = readLine(inp)
                if (!status.contains(" 101")) {
                    val rest = StringBuilder(); var ln: String
                    do { ln = readLine(inp); rest.append(ln).append(' ') } while (ln.isNotEmpty() && rest.length < 2000)
                    throw Exception("WebSocket: $status")
                }
                while (readLine(inp).isNotEmpty()) { /* pomiń */ }
                open = true
                l.onOpen()
                readLoop(inp)
            } catch (e: Exception) {
                if (open || !closedNotified) { open = false; if (!closedNotified) { closedNotified = true; l.onError(e) } }
            } finally { try { sock?.close() } catch (_: Exception) {} }
        }, "ix-ws").start()
    }

    private fun readLine(i: DataInputStream): String {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = i.read(); if (c < 0) throw Exception("połączenie zerwane")
            if (c == '\n'.code) break
            if (c != '\r'.code) b.write(c)
            if (b.size() > 8192) break
        }
        return b.toString("UTF-8")
    }

    private fun readLoop(i: DataInputStream) {
        val msg = ByteArrayOutputStream(); var msgOp = 0
        while (open) {
            val b0 = i.readUnsignedByte(); val b1 = i.readUnsignedByte()
            val fin = b0 and 0x80 != 0; val op = b0 and 0x0F
            val masked = b1 and 0x80 != 0
            var len = (b1 and 0x7F).toLong()
            if (len == 126L) len = i.readUnsignedShort().toLong() else if (len == 127L) len = i.readLong()
            if (len < 0 || len > 8_000_000) throw Exception("ramka za duża")
            val mask = if (masked) ByteArray(4).also { i.readFully(it) } else null
            val data = ByteArray(len.toInt()); i.readFully(data)
            if (mask != null) for (k in data.indices) data[k] = (data[k].toInt() xor mask[k % 4].toInt()).toByte()
            when (op) {
                0x8 -> {
                    val code = if (data.size >= 2) ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF) else 1000
                    val reason = if (data.size > 2) String(data, 2, data.size - 2) else ""
                    try { frame(0x8, data.copyOf(minOf(2, data.size))) } catch (_: Exception) {}
                    open = false; if (!closedNotified) { closedNotified = true; l.onClose(code, reason) }
                    return
                }
                0x9 -> frame(0xA, data)
                0xA -> {}
                0x0, 0x1, 0x2 -> {
                    if (op != 0) { msg.reset(); msgOp = op }
                    msg.write(data)
                    if (fin) {
                        val all = msg.toByteArray(); msg.reset()
                        if (msgOp == 1) l.onText(String(all, Charsets.UTF_8)) else l.onBinary(all)
                    }
                }
            }
        }
    }

    @Synchronized private fun frame(op: Int, data: ByteArray) {
        val o = out ?: return
        val hdr = ByteArrayOutputStream()
        hdr.write(0x80 or op)
        val n = data.size
        when {
            n < 126 -> hdr.write(0x80 or n)
            n < 65536 -> { hdr.write(0x80 or 126); hdr.write(n shr 8); hdr.write(n and 0xFF) }
            else -> { hdr.write(0x80 or 127); for (k in 7 downTo 0) hdr.write(((n.toLong() shr (8 * k)) and 0xFF).toInt()) }
        }
        val mask = Random.nextBytes(4); hdr.write(mask)
        val m = ByteArray(n) { (data[it].toInt() xor mask[it % 4].toInt()).toByte() }
        o.write(hdr.toByteArray()); o.write(m); o.flush()
    }

    fun sendText(s: String): Boolean = try { if (open) { frame(0x1, s.toByteArray(Charsets.UTF_8)); true } else false } catch (e: Exception) { false }
    fun sendBinary(b: ByteArray): Boolean = try { if (open) { frame(0x2, b); true } else false } catch (e: Exception) { false }
    fun ping() { try { if (open) frame(0x9, ByteArray(0)) } catch (_: Exception) {} }
    fun isOpen() = open

    fun close() {
        if (open) try { frame(0x8, byteArrayOf(0x03, 0xE8.toByte())) } catch (_: Exception) {}
        open = false; closedNotified = true
        try { sock?.close() } catch (_: Exception) {}
    }
}
