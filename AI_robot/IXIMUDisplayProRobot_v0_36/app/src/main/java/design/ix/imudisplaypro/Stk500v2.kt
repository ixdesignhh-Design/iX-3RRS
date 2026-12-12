package design.ix.imudisplaypro

/**
 * Wgrywanie firmware do ATmega2560 przez bootloader Arduino Mega (STK500v2, 115200) — iX AI Software
 * Czysta logika (bez Androida): plik HEX → strony 256 B → zapis → weryfikacja → start programu.
 * Ten sam protokół co avrdude -c wiring / stk500v2.
 */
interface RawPort {
    fun write(b: ByteArray)
    /** odczyt do [buf]; zwraca liczbę bajtów, 0 = nic w czasie [timeoutMs] */
    fun read(buf: ByteArray, timeoutMs: Int): Int
    /** wyczyść bufory i zresetuj płytę (impuls DTR) – bootloader startuje */
    fun resetBoard()
}

object IntelHex {
    /** zwraca obraz pamięci od adresu 0 (puste = 0xFF) */
    fun parse(text: String): ByteArray {
        var base = 0L; var maxA = 0L
        val data = HashMap<Long, Byte>()
        for (raw in text.lineSequence()) {
            val l = raw.trim(); if (l.isEmpty()) continue
            require(l[0] == ':') { "Zły plik HEX" }
            val b = ByteArray((l.length - 1) / 2) { l.substring(1 + it * 2, 3 + it * 2).toInt(16).toByte() }
            var sum = 0; for (x in b) sum += x.toInt() and 0xFF
            require(sum and 0xFF == 0) { "Zła suma kontrolna w HEX" }
            val n = b[0].toInt() and 0xFF
            val addr = ((b[1].toInt() and 0xFF) shl 8) or (b[2].toInt() and 0xFF)
            when (b[3].toInt() and 0xFF) {
                0 -> for (i in 0 until n) { val a = base + addr + i; data[a] = b[4 + i]; if (a + 1 > maxA) maxA = a + 1 }
                1 -> break
                2 -> base = ((((b[4].toInt() and 0xFF) shl 8) or (b[5].toInt() and 0xFF)).toLong()) shl 4
                4 -> base = ((((b[4].toInt() and 0xFF) shl 8) or (b[5].toInt() and 0xFF)).toLong()) shl 16
            }
        }
        require(maxA in 1..(256L * 1024 - 8 * 1024)) { "HEX za duży lub pusty" }   // 8 KB na bootloader
        val img = ByteArray(maxA.toInt()) { 0xFF.toByte() }
        for ((a, v) in data) img[a.toInt()] = v
        return img
    }
}

class Stk500v2(private val port: RawPort, private val slow: Int = 1, private val log: (String) -> Unit = {}) {
    private var seq = 0
    private val rx = ByteArray(512)
    private var rxN = 0; private var rxP = 0

    private fun nextByte(deadline: Long): Int {
        while (rxP >= rxN) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) return -1
            rxN = port.read(rx, left.coerceAtMost(100).toInt()); rxP = 0
        }
        return rx[rxP++].toInt() and 0xFF
    }
    private fun flushRx() { rxN = 0; rxP = 0 }

    /** wysyła komendę i czeka na odpowiedź; null = brak/zła odpowiedź */
    fun cmd(body: ByteArray, timeoutMs: Int = 500): ByteArray? {
        seq = (seq + 1) and 0xFF
        val m = ByteArray(body.size + 6)
        m[0] = 0x1B; m[1] = seq.toByte(); m[2] = (body.size shr 8).toByte(); m[3] = body.size.toByte(); m[4] = 0x0E
        System.arraycopy(body, 0, m, 5, body.size)
        var c = 0; for (i in 0 until m.size - 1) c = c xor (m[i].toInt() and 0xFF)
        m[m.size - 1] = c.toByte()
        port.write(m)
        val deadline = System.currentTimeMillis() + timeoutMs.toLong() * slow
        while (true) {
            var b = nextByte(deadline); if (b < 0) return null
            if (b != 0x1B) continue
            var ck = b
            val s = nextByte(deadline); if (s < 0) return null; ck = ck xor s
            val h = nextByte(deadline); if (h < 0) return null; ck = ck xor h
            val lo = nextByte(deadline); if (lo < 0) return null; ck = ck xor lo
            val t = nextByte(deadline); if (t != 0x0E) continue; ck = ck xor t
            val n = (h shl 8) or lo
            if (n > 400) continue
            val out = ByteArray(n)
            for (i in 0 until n) { b = nextByte(deadline); if (b < 0) return null; out[i] = b.toByte(); ck = ck xor b }
            val cs = nextByte(deadline); if (cs < 0) return null
            if (cs != ck || s != seq) continue
            if (n < 2 || out[0] != body[0]) return null
            return out
        }
    }

    private fun ok(r: ByteArray?) = r != null && r.size >= 2 && r[1].toInt() == 0

    /** reset + rozmowa z bootloaderem; true = bootloader odpowiada */
    fun connect(): Boolean {
        for (attempt in 0 until 3) {
            port.resetBoard(); flushRx()
            for (i in 0 until 8) {
                val r = cmd(byteArrayOf(0x01), 250)   // CMD_SIGN_ON
                if (ok(r)) { log("Bootloader: " + String(r!!, 3, (r.size - 3).coerceAtLeast(0), Charsets.US_ASCII)); return true }
            }
        }
        return false
    }

    private fun loadAddress(byteAddr: Int): Boolean {
        val w = byteAddr / 2
        return ok(cmd(byteArrayOf(0x06, ((w shr 24) or 0x80).toByte(), (w shr 16).toByte(), (w shr 8).toByte(), w.toByte())))
    }

    @Volatile var failedPage = -1; private set

    /** wejście w tryb programowania (po connect) */
    fun enterProg(): Boolean = ok(cmd(byteArrayOf(0x10, 200.toByte(), 100, 25, 32, 0, 0x53, 3, 0xAC.toByte(), 0x53, 0, 0)))

    /**
     * v0.24: zapis od strony [fromPage] (wznawianie po przerwaniu). Każda strona do 5 prób.
     * null = OK, inaczej opis błędu; [failedPage] = strona, od której trzeba wznowić.
     */
    fun write(img: ByteArray, fromPage: Int, progress: (Int, String) -> Unit): String? {
        val page = 256
        val pages = (img.size + page - 1) / page
        for (p in fromPage until pages) {
            val a = p * page
            val d = ByteArray(page) { if (a + it < img.size) img[a + it] else 0xFF.toByte() }
            var done = false
            for (tr in 0 until 5) {
                if (tr > 0) { log("Strona ${p + 1}/$pages: próba ${tr + 1}"); flushRx(); Thread.sleep(30L * tr) }
                if (!loadAddress(a)) continue
                val body = ByteArray(10 + page)
                body[0] = 0x13; body[1] = (page shr 8).toByte(); body[2] = page.toByte(); body[3] = 0xC1.toByte(); body[4] = 10
                body[5] = 0x40; body[6] = 0x4C; body[7] = 0x20; body[8] = 0; body[9] = 0
                System.arraycopy(d, 0, body, 10, page)
                if (ok(cmd(body, 1500))) { done = true; break }
            }
            if (!done) { failedPage = p; return "Zapis strony ${p + 1}/$pages nieudany" }
            if (p % 16 == 0) log("Zapisano ${p + 1}/$pages")
            progress(p * 60 / pages, "Wgrywanie ${p * 100 / pages}%")
        }
        failedPage = -1
        return null
    }

    /** weryfikacja całości; null = OK; [failedPage] = pierwsza zła strona */
    fun verify(img: ByteArray, progress: (Int, String) -> Unit, verifyFrom: Int = 0): String? {
        val page = 256
        val pages = (img.size + page - 1) / page
        for (p in verifyFrom until pages) {
            val a = p * page
            var good = false
            for (tr in 0 until 4) {
                if (tr > 0) { log("Sprawdzanie ${p + 1}/$pages: próba ${tr + 1}"); flushRx() }
                if (!loadAddress(a)) continue
                val r = cmd(byteArrayOf(0x14, (page shr 8).toByte(), page.toByte(), 0x20), 1500) ?: continue
                if (r.size < page + 3 || r[1].toInt() != 0) continue
                good = (0 until page).all { i -> r[2 + i] == (if (a + i < img.size) img[a + i] else 0xFF.toByte()) }
                break
            }
            if (!good) { failedPage = p; return "Weryfikacja: różnica na stronie ${p + 1}/$pages" }
            progress(60 + p * 40 / pages, "Sprawdzanie ${p * 100 / pages}%")
        }
        failedPage = -1
        return null
    }

    fun leave() { cmd(byteArrayOf(0x11, 1, 1)) }   // LEAVE_PROGMODE → bootloader uruchamia nowy program

    /** pełne wgranie (zgodność / testy) */
    fun flash(img: ByteArray, progress: (Int, String) -> Unit, verifyFrom: Int = 0): String? {
        if (!enterProg()) return "Bootloader nie wszedł w tryb programowania"
        write(img, 0, progress)?.let { return it }
        verify(img, progress, verifyFrom)?.let { return it }
        leave(); progress(100, "Gotowe")
        return null
    }
}
