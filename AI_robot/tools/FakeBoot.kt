package design.ix.imudisplaypro
// Udawany bootloader STK500v2 (Mega2560): pamięć flash, odpowiedzi, celowe zerwanie łącza na stronie N
class FakeBoot(val breakAtPage: Int) : RawPort {
    val flash = ByteArray(256 * 1024) { 0xFF.toByte() }
    private val out = java.util.ArrayDeque<Byte>()
    private var addrW = 0; var dead = false; var resets = 0; var broke = false
    override fun resetBoard() { resets++; dead = false; out.clear() }
    override fun write(b: ByteArray) {
        if (dead) return
        val seq = b[1]; val body = b.copyOfRange(5, b.size - 1)
        val r: ByteArray = when (body[0].toInt() and 0xFF) {
            0x01 -> byteArrayOf(0x01, 0, 8) + "AVRISP_2".toByteArray()
            0x10, 0x11 -> byteArrayOf(body[0], 0)
            0x06 -> { addrW = ((body[1].toInt() and 0x7F) shl 24) or ((body[2].toInt() and 0xFF) shl 16) or ((body[3].toInt() and 0xFF) shl 8) or (body[4].toInt() and 0xFF); byteArrayOf(0x06, 0) }
            0x13 -> {
                val a = addrW * 2
                if (!broke && a / 256 == breakAtPage) { broke = true; dead = true; return }   // kabel „szarpnięty”
                System.arraycopy(body, 10, flash, a, 256); byteArrayOf(0x13, 0) }
            0x14 -> { val a = addrW * 2; byteArrayOf(0x14, 0) + flash.copyOfRange(a, a + 256) + byteArrayOf(0) }
            else -> byteArrayOf(body[0], 0xC0.toByte())
        }
        val m = ByteArray(r.size + 6); m[0] = 0x1B; m[1] = seq; m[2] = (r.size shr 8).toByte(); m[3] = r.size.toByte(); m[4] = 0x0E
        System.arraycopy(r, 0, m, 5, r.size); var c = 0; for (i in 0 until m.size - 1) c = c xor (m[i].toInt() and 0xFF); m[m.size - 1] = c.toByte()
        m.forEach { out.add(it) }
    }
    override fun read(buf: ByteArray, timeoutMs: Int): Int {
        if (out.isEmpty()) { Thread.sleep(timeoutMs.toLong().coerceAtMost(5)); return 0 }
        var k = 0; while (k < buf.size && out.isNotEmpty()) buf[k++] = out.poll(); return k
    }
}
fun main(args: Array<String>) {
    val img = IntelHex.parse(java.io.File(args[0]).readText())
    val port = FakeBoot(breakAtPage = 150)
    var from = 0; var ok = false
    for (attempt in 1..4) {
        val st = Stk500v2(port, 1) { println("  log: $it") }
        if (!st.connect() || !st.enterProg()) { println("podejście $attempt: brak bootloadera"); continue }
        println("podejście $attempt: zapis od strony ${from + 1}")
        val we = st.write(img, from) { _, _ -> }
        if (we != null) { println("  błąd: $we"); if (st.failedPage >= 0) from = st.failedPage; continue }
        val ve = st.verify(img, { _, _ -> })
        if (ve != null) { println("  weryfikacja: $ve"); from = maxOf(0, st.failedPage); continue }
        st.leave(); ok = true
        if (ok) break
    }
    val same = (img.indices).all { port.flash[it] == img[it] }
    println("WYNIK: ok=$ok, pamięć = program: $same, resetów: ${port.resets}")
}
