package design.ix.imudisplaypro

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * IMU gogli DK2: dekodowanie pakietów (raport 0x0B, jak OpenHMD), fuzja Madgwick,
 * historia do wykresów, zapis CSV, wysyłanie UDP — iX AI Software.
 *
 * Jednostki z płytki: przyspieszenie 1e-4 m/s², żyroskop 1e-4 rad/s, magnetometr 1e-4 Gs,
 * temperatura 0,01 °C, znacznik czasu µs.
 */
object Imu {

    // ---------------------------------------------------------------- bieżące wartości
    val accel = FloatArray(3)          // m/s²
    val gyro = FloatArray(3)           // rad/s
    val mag = FloatArray(3)            // Gs
    @Volatile var temp = 0f            // °C
    @Volatile var hasMag = false
    @Volatile var samples = 0L

    /** Orientacja (w, x, y, z) w układzie Ziemi. */
    private val q = floatArrayOf(1f, 0f, 0f, 0f)
    /** Orientacja „wyśrodkowana” (zapisana przyciskiem). */
    private val ref = floatArrayOf(1f, 0f, 0f, 0f)
    @Volatile private var centerRequested = true
    /** v0.23: odniesienie twarzy – samo, powoli wraca do bieżącej pozycji (bez dryfu i krzywego „środka”) */
    private val refF = floatArrayOf(1f, 0f, 0f, 0f)
    /** stała czasowa powrotu twarzy na środek [s]; 0 = wyłączone (tylko przycisk „Wyśrodkuj”) */
    @Volatile var faceTau = 4f
    private var lastTs = -1L
    var beta = 0.04f

    // ---------------------------------------------------------------- historia (100 Hz, 4 s)
    const val HIST = 400
    val histGyro = Array(3) { FloatArray(HIST) }
    val histAcc = Array(3) { FloatArray(HIST) }
    @Volatile var histPos = 0
    private var decim = 0

    // ---------------------------------------------------------------- odczyt (wątek USB)

    fun onPacket(b: ByteArray, n: Int) {
        if (n < 50 || (b[0].toInt() and 0xFF) != 0x0B) return
        val num = b[3].toInt() and 0xFF
        temp = (u16(b, 6)).toShort().toFloat() / 100f
        val ts = u32(b, 8)
        val actual = num.coerceIn(0, 2)
        var dt = 0.001f
        if (lastTs >= 0 && actual > 0) {
            var d = ts - lastTs
            if (d < 0) d += 1L shl 32
            dt = (d / 1e6f / actual).coerceIn(0.0002f, 0.05f)
        }
        lastTs = ts
        val a = IntArray(3); val g = IntArray(3)
        for (i in 0 until actual) {
            decode(b, 12 + i * 16, a)
            decode(b, 20 + i * 16, g)
            synchronized(this) {
                for (k in 0..2) { rawAcc[k] = a[k] * 1e-4f; rawGyro[k] = g[k] * 1e-4f }
                if (integrating) for (k in 0..2) gyroInt[k] += rawGyro[k] * dt
                remap(rawAcc, accel, 1f)
                remap(rawGyro, gyro, det)
                madgwick(gyro[0], gyro[1], gyro[2], accel[0], accel[1], accel[2], dt)
                if (centerRequested) { System.arraycopy(q, 0, ref, 0, 4); System.arraycopy(q, 0, refF, 0, 4); centerRequested = false }
                if (faceTau > 0f) leakFace(dt / faceTau)
            }
            samples++
            detectMotion()
            if (++decim >= 10) { decim = 0; pushHistory(); record() }
        }
        val mx = s16(b, 44); val my = s16(b, 46); val mz = s16(b, 48)
        if (mx != 0 || my != 0 || mz != 0) {
            hasMag = true
            val rm = floatArrayOf(mx * 1e-4f, my * 1e-4f, mz * 1e-4f)
            remap(rm, mag, 1f)
        }
    }

    // ---------------------------------------------------------------- stuknięcie i potrząśnięcie
    @Volatile var tapCount = 0
    @Volatile var tapThreshold = 3f       // m/s² ponad wolne tło
    @Volatile var lastTapStrength = 0f    // szczyt ostatniego uderzenia, m/s²
    @Volatile var shakeLevel = 0f         // średnia prędkość obrotu (rad/s)
    private var lastTapSample = 0L
    private var slowMag = 9.81f
    private var collecting = 0
    private var peak = 0f

    /** Stuknięcie = krótki szczyt przyspieszenia ponad wolno zmienne tło (grawitacja + ruch ręki). */
    private fun detectMotion() {
        val an = sqrt(accel[0] * accel[0] + accel[1] * accel[1] + accel[2] * accel[2])
        slowMag = slowMag * 0.995f + an * 0.005f
        val spike = abs(an - slowMag)
        if (collecting > 0) {
            if (spike > peak) peak = spike
            if (--collecting == 0) { lastTapStrength = peak; tapCount++; lastTapSample = samples }
        } else if (spike > tapThreshold && samples - lastTapSample > 350 && shakeLevel < 2.5f) {
            collecting = 25; peak = spike
        }
        val gm = sqrt(gyro[0] * gyro[0] + gyro[1] * gyro[1] + gyro[2] * gyro[2])
        shakeLevel = shakeLevel * 0.996f + gm * 0.004f
    }

    private fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
    private fun s16(b: ByteArray, o: Int) = u16(b, o).toShort().toInt()
    private fun u32(b: ByteArray, o: Int) = (u16(b, o).toLong()) or (u16(b, o + 2).toLong() shl 16)

    /** 3 wartości 21-bitowe ze znakiem upakowane w 8 bajtach (OpenHMD decode_sample). */
    private fun decode(b: ByteArray, o: Int, out: IntArray) {
        fun u(i: Int) = b[o + i].toInt() and 0xFF
        val x = (u(0) shl 24) or (u(1) shl 16) or ((u(2) and 0xF8) shl 8)
        val y = ((u(2) and 0x07) shl 29) or (u(3) shl 21) or (u(4) shl 13) or ((u(5) and 0xC0) shl 8)
        val z = ((u(5) and 0x3F) shl 26) or (u(6) shl 18) or (u(7) shl 10)
        out[0] = x shr 11; out[1] = y shr 11; out[2] = z shr 11
    }

    private fun pushHistory() {
        val p = histPos
        for (k in 0..2) { histGyro[k][p] = gyro[k]; histAcc[k][p] = accel[k] }
        histPos = (p + 1) % HIST
    }

    // ---------------------------------------------------------------- fuzja Madgwick (6 osi)

    private fun madgwick(gx: Float, gy: Float, gz: Float, ax0: Float, ay0: Float, az0: Float, dt: Float) {
        var q0 = q[0]; var q1 = q[1]; var q2 = q[2]; var q3 = q[3]
        var qd0 = 0.5f * (-q1 * gx - q2 * gy - q3 * gz)
        var qd1 = 0.5f * (q0 * gx + q2 * gz - q3 * gy)
        var qd2 = 0.5f * (q0 * gy - q1 * gz + q3 * gx)
        var qd3 = 0.5f * (q0 * gz + q1 * gy - q2 * gx)
        val an = sqrt(ax0 * ax0 + ay0 * ay0 + az0 * az0)
        if (an > 0.5f) {
            val ax = ax0 / an; val ay = ay0 / an; val az = az0 / an
            val _2q0 = 2f * q0; val _2q1 = 2f * q1; val _2q2 = 2f * q2; val _2q3 = 2f * q3
            val _4q0 = 4f * q0; val _4q1 = 4f * q1; val _4q2 = 4f * q2
            val _8q1 = 8f * q1; val _8q2 = 8f * q2
            val q0q0 = q0 * q0; val q1q1 = q1 * q1; val q2q2 = q2 * q2; val q3q3 = q3 * q3
            var s0 = _4q0 * q2q2 + _2q2 * ax + _4q0 * q1q1 - _2q1 * ay
            var s1 = _4q1 * q3q3 - _2q3 * ax + 4f * q0q0 * q1 - _2q0 * ay - _4q1 + _8q1 * q1q1 + _8q1 * q2q2 + _4q1 * az
            var s2 = 4f * q0q0 * q2 + _2q0 * ax + _4q2 * q3q3 - _2q3 * ay - _4q2 + _8q2 * q1q1 + _8q2 * q2q2 + _4q2 * az
            var s3 = 4f * q1q1 * q3 - _2q1 * ax + 4f * q2q2 * q3 - _2q2 * ay
            val sn = sqrt(s0 * s0 + s1 * s1 + s2 * s2 + s3 * s3)
            if (sn > 1e-9f) {
                s0 /= sn; s1 /= sn; s2 /= sn; s3 /= sn
                qd0 -= beta * s0; qd1 -= beta * s1; qd2 -= beta * s2; qd3 -= beta * s3
            }
        }
        q0 += qd0 * dt; q1 += qd1 * dt; q2 += qd2 * dt; q3 += qd3 * dt
        val n = sqrt(q0 * q0 + q1 * q1 + q2 * q2 + q3 * q3)
        if (n > 0f) { q[0] = q0 / n; q[1] = q1 / n; q[2] = q2 / n; q[3] = q3 / n }
    }

    // ---------------------------------------------------------------- orientacja względna

    fun center() { centerRequested = true }
    /** refF → q po najkrótszej drodze (nlerp), krok k ≪ 1 */
    private fun leakFace(k: Float) {
        val d = refF[0] * q[0] + refF[1] * q[1] + refF[2] * q[2] + refF[3] * q[3]
        val sg = if (d < 0f) -1f else 1f
        var n = 0f
        for (i in 0..3) { refF[i] += (sg * q[i] - refF[i]) * k; n += refF[i] * refF[i] }
        n = sqrt(n); if (n > 0f) for (i in 0..3) refF[i] /= n
    }

    /** Kwaternion względem pozycji „wyśrodkuj”: conj(ref) * q. */
    fun relative(out: FloatArray) = relTo(ref, out)
    private fun relTo(ref: FloatArray, out: FloatArray) {
        synchronized(this) {
            val aw = ref[0]; val ax = -ref[1]; val ay = -ref[2]; val az = -ref[3]
            val bw = q[0]; val bx = q[1]; val by = q[2]; val bz = q[3]
            out[0] = aw * bw - ax * bx - ay * by - az * bz
            out[1] = aw * bx + ax * bw + ay * bz - az * by
            out[2] = aw * by - ax * bz + ay * bw + az * bx
            out[3] = aw * bz + ax * by - ay * bx + az * bw
        }
    }

    /**
     * Kąty względne w stopniach: [odchylenie, pochylenie, przechył].
     * Układ urządzenia po mapowaniu osi: X = prawo, Y = przód (od ciebie), Z = góra.
     */
    fun euler(out: FloatArray) { val r = FloatArray(4); relative(r); eulerOf(r, out) }
    /** v0.23: kąty dla twarzy na ekranie – szybkie ruchy głowy widać, stałe przesunięcie samo znika */
    fun faceEuler(out: FloatArray) { val r = FloatArray(4); relTo(refF, r); eulerOf(r, out) }
    private fun eulerOf(r: FloatArray, out: FloatArray) {
        val w = r[0]; val x = r[1]; val y = r[2]; val z = r[3]
        // wektor „przód” (oś Y) i „prawo” (oś X) oraz „góra” (oś Z) po obrocie
        val fx = 2f * (x * y - w * z); val fy = 1f - 2f * (x * x + z * z); val fz = 2f * (y * z + w * x)
        val rz = 2f * (x * z - w * y)
        val uz = 1f - 2f * (x * x + y * y)
        out[0] = Math.toDegrees(atan2(fx.toDouble(), fy.toDouble())).toFloat()          // w prawo = +
        out[1] = Math.toDegrees(asin(fz.coerceIn(-1f, 1f).toDouble())).toFloat()      // przód w górę = +
        out[2] = Math.toDegrees(atan2(-rz.toDouble(), uz.toDouble())).toFloat()        // prawa strona w dół = +
    }

    /** Pochylenie i przechył z samego akcelerometru (poziomica), w stopniach: [pitch, roll]. */
    fun tilt(out: FloatArray) {
        val ax: Float; val ay: Float; val az: Float
        synchronized(this) { ax = accel[0]; ay = accel[1]; az = accel[2] }
        out[0] = Math.toDegrees(atan2(ay.toDouble(), sqrt((ax * ax + az * az).toDouble()))).toFloat()
        out[1] = Math.toDegrees(atan2(ax.toDouble(), az.toDouble())).toFloat()
    }

    // ---------------------------------------------------------------- mapowanie osi

    /** Kody osi: 0 +X, 1 −X, 2 +Y, 3 −Y, 4 +Z, 5 −Z. Kolejno: prawo, przód, góra. */
    val AXIS_NAMES = listOf("+X", "−X", "+Y", "−Y", "+Z", "−Z")
    private val axisMap = intArrayOf(0, 2, 4)
    @Volatile private var det = 1f
    private val rawAcc = FloatArray(3)
    /** v0.19: surowy akcelerometr DK2 [m/s²] (poziom głowy Robota X) */
    fun rawAccel(): FloatArray = synchronized(this) { rawAcc.copyOf() }
    private val rawGyro = FloatArray(3)
    private val gyroInt = FloatArray(3)
    @Volatile private var integrating = false

    fun axes(): IntArray = axisMap.copyOf()

    /** Ustawia mapowanie; zwraca false, jeśli osie się powtarzają. */
    fun setAxes(right: Int, forward: Int, up: Int): Boolean {
        if (setOf(right / 2, forward / 2, up / 2).size != 3) return false
        synchronized(this) {
            axisMap[0] = right; axisMap[1] = forward; axisMap[2] = up
            // wyznacznik macierzy (odbicie = −1): żyroskop to wektor osiowy, więc przy odbiciu zmienia znak
            val m = Array(3) { FloatArray(3) }
            for (i in 0..2) m[i][axisMap[i] / 2] = if (axisMap[i] % 2 == 0) 1f else -1f
            det = m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1]) - m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0]) +
                  m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0])
            q[0] = 1f; q[1] = 0f; q[2] = 0f; q[3] = 0f
        }
        center()
        return true
    }

    private fun remap(src: FloatArray, dst: FloatArray, sign: Float) {
        for (i in 0..2) {
            val c = axisMap[i]
            dst[i] = sign * (if (c % 2 == 0) src[c / 2] else -src[c / 2])
        }
    }

    // ---- kalibracja automatyczna: krok 1 pion z grawitacji, krok 2 oś obrotu z żyroskopu
    private var upCode = 4

    /** Krok 1: urządzenie w normalnej pozycji — oś „góra” = kierunek grawitacji (surowe dane). */
    fun calibCaptureUp(): Int {
        val a = synchronized(this) { rawAcc.copyOf() }
        var best = 0
        for (k in 1..2) if (abs(a[k]) > abs(a[best])) best = k
        upCode = best * 2 + (if (a[best] >= 0) 0 else 1)
        return upCode
    }

    fun calibCancel() { integrating = false }

    fun calibStartTilt() { synchronized(this) { gyroInt.fill(0f) }; integrating = true }

    /**
     * Krok 2: po pochyleniu górnej krawędzi od siebie. Obrót wokół osi „prawo” w kierunku ujemnym,
     * więc prawo = −(scałkowany żyroskop). Zwraca opis lub null przy błędzie.
     */
    fun calibFinish(): String? {
        integrating = false
        val v = synchronized(this) { gyroInt.copyOf() }
        val upAxis = upCode / 2
        var best = -1
        for (k in 0..2) if (k != upAxis && (best < 0 || abs(v[k]) > abs(v[best]))) best = k
        if (best < 0 || abs(v[best]) < 0.25f) return null   // za mały ruch (< ~15°)
        val rightCode = best * 2 + (if (-v[best] >= 0) 0 else 1)
        // przód = góra × prawo (X × Y = Z ⇒ Y = Z × X)
        val u = unit(upCode); val r = unit(rightCode)
        val f = floatArrayOf(u[1] * r[2] - u[2] * r[1], u[2] * r[0] - u[0] * r[2], u[0] * r[1] - u[1] * r[0])
        var fk = 0
        for (k in 1..2) if (abs(f[k]) > abs(f[fk])) fk = k
        val forwardCode = fk * 2 + (if (f[fk] >= 0) 0 else 1)
        if (!setAxes(rightCode, forwardCode, upCode)) return null
        return "prawo ${AXIS_NAMES[rightCode]}, przód ${AXIS_NAMES[forwardCode]}, góra ${AXIS_NAMES[upCode]}"
    }

    private fun unit(code: Int) = FloatArray(3).also { it[code / 2] = if (code % 2 == 0) 1f else -1f }

    // ---------------------------------------------------------------- zapis CSV (Pobrane/iX AI Software)

    @Volatile private var csv: OutputStream? = null
    private var csvT0 = 0L
    var csvName: String? = null
        private set
    val recording get() = csv != null

    fun startRecording(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val name = "IX_IMU_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".csv"
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/csv")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/iX AI Software")
        }
        return try {
            val uri: Uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: return false
            val os = ctx.contentResolver.openOutputStream(uri) ?: return false
            os.write("t_ms,ax,ay,az,gx,gy,gz,mx,my,mz,temp_c,yaw,pitch,roll\n".toByteArray())
            csvT0 = System.currentTimeMillis(); csvName = name; csv = os
            HmdBus.log("Zapis CSV: Pobrane/iX AI Software/$name")
            true
        } catch (e: Exception) { HmdBus.log("Zapis CSV: błąd ${e.message}"); false }
    }

    fun stopRecording() {
        val os = csv; csv = null
        try { os?.flush(); os?.close() } catch (_: Exception) {}
    }

    private val eul = FloatArray(3)
    private fun record() {
        val os = csv ?: return
        euler(eul)
        val line = String.format(Locale.US, "%d,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.4f,%.2f,%.2f,%.2f,%.2f\n",
            System.currentTimeMillis() - csvT0, accel[0], accel[1], accel[2], gyro[0], gyro[1], gyro[2],
            mag[0], mag[1], mag[2], temp, eul[0], eul[1], eul[2])
        try { os.write(line.toByteArray()) } catch (_: Exception) { csv = null }
    }

    // ---------------------------------------------------------------- UDP (ESP32 / PC / Pi / gimbal)

    @Volatile var udpOn = false
        private set
    @Volatile var udpHost = "192.168.1.50"
    @Volatile var udpPort = 4210
    @Volatile var udpRate = 50
    @Volatile var deadzone = 2f
    @Volatile var locked = false
    @Volatile var udpSent = 0L
    @Volatile var udpError: String? = null
    private var udpThread: Thread? = null

    fun startUdp() {
        if (udpOn) return
        udpOn = true; udpError = null
        udpThread = Thread({
            var sock: DatagramSocket? = null
            val e = FloatArray(3); val held = FloatArray(3)
            try {
                sock = DatagramSocket()
                var addr: InetAddress? = null; var lastHost = ""
                while (udpOn) {
                    if (udpHost != lastHost) { lastHost = udpHost; addr = InetAddress.getByName(lastHost) }
                    euler(e)
                    if (!locked) for (k in 0..2) held[k] = if (abs(e[k]) < deadzone) 0f else e[k]
                    val msg = String.format(Locale.US, "IX,%.2f,%.2f,%.2f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%d\n",
                        held[0], held[1], held[2], gyro[0], gyro[1], gyro[2], accel[0], accel[1], accel[2], if (locked) 1 else 0)
                    val bytes = msg.toByteArray()
                    sock.send(DatagramPacket(bytes, bytes.size, addr, udpPort))
                    udpSent++
                    Thread.sleep((1000L / udpRate.coerceIn(1, 200)))
                }
            } catch (ex: Exception) {
                udpError = ex.message ?: ex.javaClass.simpleName
                HmdBus.log("UDP: błąd $udpError")
                udpOn = false
            } finally { sock?.close() }
        }, "iX-UDP").also { it.start() }
        HmdBus.log("UDP: start → $udpHost:$udpPort, $udpRate Hz")
    }

    fun stopUdp() { udpOn = false; udpThread = null }
}
