package design.ix.imudisplaypro

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper

/**
 * Budzenie ekranu gogli Oculus Rift DK2 przez USB HID — iX AI Software.
 *
 * Płytka DK2 (HDMI → MIPI) włącza panel, gdy host regularnie wysyła komendę keep-alive
 * (raport Feature 0x11, format jak w OpenHMD). Wysyłamy ją co 3 s. Licznik pakietów IMU
 * potwierdza, że gogle „żyją” i przyjęły komendę.
 */
class Dk2Hmd(private val ctx: Context) {

    companion object {
        const val VID = 0x2833
        const val PID_DK2 = 0x0021
        const val PID_DK1 = 0x0001
        const val ACTION_PERM = "design.ix.imudisplaypro.HMD_PERMISSION"
        private const val KEEP_ALIVE_MS = 3000L
        private const val POLL_MS = 1000L

        /** DK2: raport 0x11, interwał 10000 ms (0x2710, little-endian). */
        val KEEP_ALIVE_DK2 = byteArrayOf(0x11, 0x00, 0x00, 0x0B, 0x10, 0x27)
        /** Zapas: format DK1 (raport 0x08). */
        val KEEP_ALIVE_DK1 = byteArrayOf(0x08, 0x00, 0x00, 0x10, 0x27)

        fun isHmd(d: UsbDevice) = d.vendorId == VID && (d.productId == PID_DK2 || d.productId == PID_DK1)
        fun hex(b: ByteArray, n: Int = b.size) = (0 until n).joinToString(" ") { "%02X".format(b[it]) }
    }

    private val usb = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
    private val main = Handler(Looper.getMainLooper())
    private var io: HandlerThread? = null
    private var ioH: Handler? = null

    private var dev: UsbDevice? = null
    @Volatile private var conn: UsbDeviceConnection? = null
    private var intf: UsbInterface? = null
    private var epIn: UsbEndpoint? = null
    private var asked: String? = null
    private var running = false

    @Volatile private var imuPackets = 0
    @Volatile private var reading = false
    private var readerThread: Thread? = null
    @Volatile private var firstPacketLogged = false
    private var sent = 0
    private var fails = 0
    private var imuHz = 0
    private var lastImuCheck = 0L
    private var found = false
    private var text = "Szukam gogli…"
    private var useDk1Format = false

    // ------------------------------------------------------------------ start / stop

    fun start() {
        if (running) return
        running = true
        val f = IntentFilter(ACTION_PERM).apply { addAction(UsbManager.ACTION_USB_DEVICE_DETACHED) }
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED)
        else ctx.registerReceiver(receiver, f)
        io = HandlerThread("iX-DK2").also { it.start(); ioH = Handler(it.looper) }
        Dk2Ctl.onChange = { ioH?.post(hwTask) }
        HmdBus.log("Budzenie: start")
        report("Szukam gogli DK2 (2833:0021)…")
        main.post(poll)
    }

    fun stop() {
        if (!running) return
        running = false
        main.removeCallbacks(poll)
        try { ctx.unregisterReceiver(receiver) } catch (_: Exception) {}
        val t = io
        ioH?.let { h -> h.removeCallbacksAndMessages(null); h.post { closeUsb() } }
        t?.quitSafely()
        try { t?.join(800) } catch (_: Exception) {}
        io = null; ioH = null
        Dk2Ctl.onChange = null
        HmdBus.log("Budzenie: stop")
        HmdBus.post(HmdBus.State(text = "Budzenie wyłączone"))
    }

    /** Ręczne „Obudź teraz”: ponowna prośba o zgodę i natychmiastowa komenda. */
    fun wakeNow() {
        asked = null
        main.post(poll)
        ioH?.let { h -> h.removeCallbacks(keepAliveTask); h.post(keepAliveTask) }
    }

    /** Diagnostyka: deskryptor HID i wszystkie raporty Feature 0x01–0x1F do logu. */
    fun dumpReports() {
        val h = ioH
        if (h == null || conn == null) { HmdBus.log("Odczyt raportów: gogle nie są otwarte (włącz budzenie)"); return }
        h.post {
            val c = conn ?: return@post
            val i = intf ?: return@post
            val desc = ByteArray(512)
            val n = c.controlTransfer(0x81, 0x06, 0x2200, i.id, desc, desc.size, 500)
            HmdBus.log(if (n > 0) "Deskryptor HID ($n B): ${hex(desc, n)}" else "Deskryptor HID: błąd ($n)")
            for (id in 0x01..0x1F) {
                val buf = ByteArray(64)
                val r = c.controlTransfer(0xA1, 0x01, (0x03 shl 8) or id, i.id, buf, buf.size, 300)
                if (r > 0) HmdBus.log("Raport 0x%02X (%d B): %s".format(id, r, hex(buf, r)))
            }
            HmdBus.log("Odczyt raportów: koniec")
        }
    }

    private val keepAliveTask = Runnable { sendKeepAlive() }

    // ------------------------------------------------------------------ wyszukiwanie i zgoda

    private val poll = object : Runnable {
        override fun run() {
            if (!running) return
            val d = usb.deviceList.values.firstOrNull { isHmd(it) }
            found = d != null
            when {
                d == null -> {
                    if (dev != null) ioH?.post { closeUsb() }
                    report("Nie widzę gogli. Podłącz mini-USB płytki DK2.")
                }
                conn == null && !usb.hasPermission(d) -> {
                    if (asked != d.deviceName) {
                        asked = d.deviceName
                        HmdBus.log("Proszę o zgodę USB: ${d.deviceName}")
                        report("Proszę o dostęp do USB gogli…")
                        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                        val pi = PendingIntent.getBroadcast(ctx, 7, Intent(ACTION_PERM).setPackage(ctx.packageName), flags)
                        usb.requestPermission(d, pi)
                    }
                }
                conn == null -> ioH?.post { openUsb(d) }
                else -> updateImuRate()
            }
            main.postDelayed(this, POLL_MS)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val d: UsbDevice? = if (Build.VERSION.SDK_INT >= 33)
                i.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            else @Suppress("DEPRECATION") i.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
            if (d == null || !isHmd(d)) return
            when (i.action) {
                ACTION_PERM -> {
                    if (i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) || usb.hasPermission(d)) {
                        HmdBus.log("Zgoda USB: TAK")
                        ioH?.post { openUsb(d) }
                    } else {
                        HmdBus.log("Zgoda USB: NIE")
                        report("Brak zgody na USB. Naciśnij „Obudź teraz”.")
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    HmdBus.log("Gogle odłączone")
                    ioH?.post { closeUsb() }
                    asked = null
                }
            }
        }
    }

    // ------------------------------------------------------------------ USB (wątek io)

    private fun openUsb(d: UsbDevice) {
        if (conn != null) return
        HmdBus.log("Otwieram ${d.deviceName}  %04X:%04X, interfejsów: %d".format(d.vendorId, d.productId, d.interfaceCount))
        val c = try { usb.openDevice(d) } catch (e: Exception) { null }
        if (c == null) { HmdBus.log("openDevice = null"); report("Nie można otworzyć gogli"); return }
        var hid: UsbInterface? = null
        for (k in 0 until d.interfaceCount) {
            val ifc = d.getInterface(k)
            HmdBus.log("  interfejs ${ifc.id}: klasa ${ifc.interfaceClass}, punktów końcowych ${ifc.endpointCount}")
            if (hid == null && ifc.interfaceClass == UsbConstants.USB_CLASS_HID) hid = ifc
        }
        if (hid == null && d.interfaceCount > 0) hid = d.getInterface(0)
        if (hid == null || !c.claimInterface(hid, true)) {
            c.close(); HmdBus.log("claimInterface: błąd"); report("Nie udało się przejąć interfejsu HID"); return
        }
        var inEp: UsbEndpoint? = null
        for (k in 0 until hid.endpointCount) {
            val e = hid.getEndpoint(k)
            if (e.direction == UsbConstants.USB_DIR_IN) { inEp = e; break }
        }
        dev = d; conn = c; intf = hid; epIn = inEp
        sent = 0; fails = 0; useDk1Format = false; firstPacketLogged = false
        HmdBus.log("Interfejs HID ${hid.id} przejęty, IN ep=0x%02X".format(inEp?.address ?: 0))
        startReader()
        readHw()
        if (Dk2Ctl.brightness >= 0 || Dk2Ctl.targetPersistence() < 100) Dk2Ctl.displayDirty = true
        applyHw()
        ioH?.removeCallbacks(keepAliveTask)
        sendKeepAlive()
    }

    private fun closeUsb() {
        reading = false
        readerThread?.let { try { it.join(400) } catch (_: Exception) {} }
        readerThread = null
        try { intf?.let { conn?.releaseInterface(it) } } catch (_: Exception) {}
        try { conn?.close() } catch (_: Exception) {}
        if (conn != null) HmdBus.log("USB zamknięte")
        conn = null; intf = null; epIn = null; dev = null
        imuPackets = 0; imuHz = 0; sent = 0
        report(if (running) "Czekam na gogle…" else "Budzenie wyłączone")
    }

    /** HID SET_REPORT (Feature) przez punkt końcowy 0. */
    private fun setFeature(data: ByteArray): Int {
        val c = conn ?: return -1
        val i = intf ?: return -1
        val value = (0x03 shl 8) or (data[0].toInt() and 0xFF)
        return c.controlTransfer(0x21, 0x09, value, i.id, data, data.size, 500)
    }

    /** HID GET_REPORT (Feature). */
    private fun getFeature(id: Int, buf: ByteArray): Int {
        val c = conn ?: return -1
        val i = intf ?: return -1
        return c.controlTransfer(0xA1, 0x01, (0x03 shl 8) or id, i.id, buf, buf.size, 300)
    }

    private fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    /** Odczyt stanu sprzętu: jasność i persystencja (0x0D), port USB-A (0x02). */
    private fun readHw() {
        val d = ByteArray(16)
        if (getFeature(0x0D, d) >= 16) {
            Dk2Ctl.curBrightness = d[3].toInt() and 0xFF
            Dk2Ctl.curPersistRows = u16(d, 8)
            Dk2Ctl.totalRows = u16(d, 14)
        }
        val c = ByteArray(7)
        if (getFeature(0x02, c) >= 4) Dk2Ctl.usbPortOn = (c[3].toInt() and 0x80) != 0
        HmdBus.log("Płytka: jasność ${Dk2Ctl.curBrightness}, świecenie ${Dk2Ctl.curPersistRows}/${Dk2Ctl.totalRows} wierszy, port USB-A ${if (Dk2Ctl.usbPortOn == true) "wł." else "wył."}")
    }

    private val hwTask = Runnable { applyHw() }

    /** Zapis zmian: odczyt → modyfikacja → zapis (pozostałe pola bez zmian). */
    private fun applyHw() {
        if (conn == null) return
        if (Dk2Ctl.displayDirty) {
            Dk2Ctl.displayDirty = false
            val d = ByteArray(16)
            if (getFeature(0x0D, d) >= 16) {
                if (Dk2Ctl.brightness >= 0) d[3] = Dk2Ctl.brightness.coerceIn(0, 255).toByte()
                val total = u16(d, 14)
                if (total > 10) {
                    val rows = (total * Dk2Ctl.targetPersistence().coerceIn(5, 100) / 100).coerceIn(1, total)
                    d[8] = (rows and 0xFF).toByte(); d[9] = (rows shr 8).toByte()
                    d[4] = (d[4].toInt() or 0x40).toByte()   // tryb rolling — wymagany, żeby persystencja działała
                }
                val r = setFeature(d)
                HmdBus.log("Ekran DK2: jasność ${Dk2Ctl.brightness}, świecenie ${Dk2Ctl.targetPersistence()}% → $r")
                readHw()
            }
        }
        val want = Dk2Ctl.usbPortWanted
        if (want != null) {
            Dk2Ctl.usbPortWanted = null
            val c = ByteArray(7)
            if (getFeature(0x02, c) >= 7) {
                c[3] = (if (want) (c[3].toInt() or 0x80) else (c[3].toInt() and 0x7F)).toByte()
                val r = setFeature(c)
                HmdBus.log("Port USB-A: ${if (want) "włącz" else "wyłącz"} → $r (zadziała po ponownym podłączeniu zasilania płytki)")
                readHw()
            }
        }
    }

    private fun sendKeepAlive() {
        if (conn == null) return
        var r = if (useDk1Format) -1 else setFeature(KEEP_ALIVE_DK2)
        if (r < 0) {
            r = setFeature(KEEP_ALIVE_DK1)
            if (r >= 0 && !useDk1Format) { useDk1Format = true; HmdBus.log("Format 0x11 odrzucony — używam formatu DK1 (0x08)") }
        }
        if (r >= 0) { sent++; fails = 0 } else fails++
        if (sent <= 3 || r < 0) HmdBus.log("Keep-alive ${if (useDk1Format) "0x08" else "0x11"} → $r")
        when {
            r >= 0 -> report("Komenda budzenia wysłana ✓ (${sent}×)")
            fails >= 3 -> report("Płytka nie przyjmuje komendy. Odłącz i podłącz gogle.")
            else -> report("Ponawiam komendę…")
        }
        ioH?.let { h -> h.removeCallbacks(keepAliveTask); h.postDelayed(keepAliveTask, KEEP_ALIVE_MS) }
    }

    /** Czyta pakiety IMU (~1000/s) i przekazuje je do fuzji orientacji (Imu). */
    private fun startReader() {
        val ep = epIn ?: return
        val c = conn ?: return
        reading = true
        readerThread = Thread({
            val buf = ByteArray(ep.maxPacketSize.coerceAtLeast(64))
            while (reading) {
                val n = try { c.bulkTransfer(ep, buf, buf.size, 200) } catch (_: Exception) { -1 }
                if (n > 0) {
                    imuPackets++
                    Imu.onPacket(buf, n)
                    if (!firstPacketLogged) { firstPacketLogged = true; HmdBus.log("Pierwszy pakiet IMU ($n B): ${hex(buf, n)}") }
                }
            }
        }, "iX-DK2-IMU").also { it.start() }
    }

    private fun updateImuRate() {
        val now = System.currentTimeMillis()
        if (lastImuCheck != 0L) {
            val dt = (now - lastImuCheck).coerceAtLeast(1)
            imuHz = (imuPackets * 1000L / dt).toInt()
        }
        imuPackets = 0; lastImuCheck = now
        report(text)
    }

    private fun report(t: String) {
        text = t
        HmdBus.post(HmdBus.State(running = running, found = found, opened = conn != null,
            sent = sent, fails = fails, imuHz = imuHz, text = t))
    }
}
