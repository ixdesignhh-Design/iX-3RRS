package design.ix.imudisplaypro

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbConstants
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlin.math.roundToInt

/**
 * Sterownik komunikacji USB z GT2560 Rev A przez FT232R (VID 0x0403 / PID 0x6001).
 * Czysty Android USB Host API — zero zewnętrznych bibliotek. — iX AI Software
 *
 * Protokół: ASCII linie \n, 115200 8N1.
 * App→FW: HELLO | HOME | STOP | MOTORS on/off | POSE nod tilt dz yaw |
 *          LOOK nod tilt | JOG axis deg | EMO idx | FLAP l r ms |
 *          LED mode r g b bright | OUT ch pct | SAVE | PING | STREAM Hz
 * FW→App: ST ... (14 pól) | EV HOMED | EV ERR msg | PONG
 */
object RobotX {

    // ------------------------------------------------------------------ stałe FT232R
    private const val FTDI_VID = 0x0403
    private const val FTDI_PID_232R = 0x6001
    private const val FTDI_PID_232H = 0x6014   // zapasowo

    // FT232R request types / values (USB control transfers)
    private const val FTDI_DEVICE_OUT_REQTYPE = 0x40
    private const val FTDI_SIO_SET_BAUD_RATE  = 3
    private const val FTDI_SIO_SET_DATA       = 4   // 8N1
    private const val FTDI_SIO_SET_FLOW_CTRL  = 2   // brak flow control
    private const val FTDI_SIO_SET_MODEM_CTRL = 1

    // divisor dla 115200 @ 48 MHz (FT232R standard)
    private const val BAUD_115200 = 0x001A

    // ------------------------------------------------------------------ stany
    enum class ConnState { IDLE, CONNECTING, CONNECTED, ERROR }

    // ------------------------------------------------------------------ stan publiczny
    @Volatile var state = ConnState.IDLE
    @Volatile var firmwareVer = ""       // z odpowiedzi HELLO (jeśli firmware ją wyśle)
    @Volatile var appLock = false        // flaga z Settings (pobrana przez STATUS)
    @Volatile var homed = false
    @Volatile var busy = false
    @Volatile var errorMsg = ""

    // ostatni STATUS
    data class Status(
        val homed: Boolean = false,
        val nod: Float = 0f, val tilt: Float = 0f, val dz: Float = 0f, val yaw: Float = 0f,
        val k1: Float = 0f, val k2: Float = 0f, val k3: Float = 0f, val yawJoint: Float = 0f,
        val fL: Int = 90, val fR: Int = 90,
        val endstops: Int = 0,
        val busy: Boolean = false,
        val emotion: Int = 0
    )
    @Volatile var status = Status()

    // callbacki dla UI
    var onStatusChanged: (() -> Unit)? = null
    var onConnectionChanged: (() -> Unit)? = null
    var onEvent: ((String) -> Unit)? = null    // EV HOMED / EV ERR ...

    // ------------------------------------------------------------------ prywatne USB
    private var usbManager: UsbManager? = null
    private var connection: UsbDeviceConnection? = null
    private var usbIface: UsbInterface? = null
    private var epOut: UsbEndpoint? = null
    private var epIn: UsbEndpoint? = null
    private var readThread: Thread? = null
    @Volatile private var running = false
    private val rxBuf = StringBuilder()
    private val main = Handler(Looper.getMainLooper())

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action != ACTION_PERMISSION) return
            val device = if (Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            else
                @Suppress("DEPRECATION") intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            // v0.20: przy niektórych wersjach Androida brak dodatków w intencji – sprawdzamy zgodę bezpośrednio
            val mgr = usbManager
            val dev = device ?: mgr?.deviceList?.values?.firstOrNull { isFtdi(it) }
            val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) || (dev != null && mgr?.hasPermission(dev) == true)
            if (granted && dev != null) openDevice(dev)
            else { setState(ConnState.ERROR, "Brak zgody na FT232R") }
        }
    }

    /** v0.20: odłączenie kabla robota → stan „rozłączone” (wcześniej aplikacja dalej pokazywała „połączone”) */
    private val detachReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action != UsbManager.ACTION_USB_DEVICE_DETACHED) return
            val d = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    else @Suppress("DEPRECATION") intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            if (d != null && isFtdi(d) && state != ConnState.IDLE) { closeAll(); setState(ConnState.ERROR, "Kabel robota odłączony") }
        }
    }
    private var receiversOn = false
    private var appCtx: Context? = null

    // v0.20: wysyłanie w osobnym wątku (wcześniej blokowało ekran do 0,2 s przy każdej komendzie)
    private val outQ = java.util.concurrent.LinkedBlockingQueue<String>()
    private var writer: Thread? = null

    @Volatile var lastErr = ""            // ostatnia odmowa robota (np. pozycja poza zasięgiem)
    @Volatile var lastErrAt = 0L

    private const val ACTION_PERMISSION = "design.ix.imudisplaypro.USB_PERMISSION"

    // ------------------------------------------------------------------ publiczne API

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        appCtx = app
        usbManager = app.getSystemService(Context.USB_SERVICE) as UsbManager
        if (!receiversOn) {
            receiversOn = true
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(permissionReceiver, IntentFilter(ACTION_PERMISSION), Context.RECEIVER_NOT_EXPORTED)
                app.registerReceiver(detachReceiver, IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED), Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag") app.registerReceiver(permissionReceiver, IntentFilter(ACTION_PERMISSION))
                @Suppress("UnspecifiedRegisterReceiverFlag") app.registerReceiver(detachReceiver, IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED))
            }
        }
    }

    fun ftdiPresent(): Boolean = usbManager?.deviceList?.values?.any { isFtdi(it) } == true

    /** v0.20: połącz sam, jeśli kabel robota (FT232R) jest podłączony */
    fun autoConnect(ctx: Context) {
        init(ctx)
        if (state == ConnState.CONNECTED || state == ConnState.CONNECTING) return
        if (usbManager?.deviceList?.values?.any { isFtdi(it) } == true) connect(ctx)
    }

    /** Podłącz do pierwszego FT232R na liście USB. */
    fun connect(ctx: Context) {
        if (state == ConnState.CONNECTED || state == ConnState.CONNECTING) return
        setState(ConnState.CONNECTING)
        val mgr = usbManager ?: run { setState(ConnState.ERROR, "Brak UsbManager"); return }
        val allDevs = mgr.deviceList.values.joinToString { "${it.vendorId}:${it.productId}" }
        val dev = mgr.deviceList.values.firstOrNull { isFtdi(it) }
        if (dev == null) { setState(ConnState.ERROR, "Brak FT232R. USB: $allDevs"); return }
        if (!mgr.hasPermission(dev)) {
            init(ctx)
            // jawna intencja + MUTABLE: system może dopisać wynik zgody (z IMMUTABLE dodatki ginęły)
            val flags = if (Build.VERSION.SDK_INT >= 31) android.app.PendingIntent.FLAG_MUTABLE else 0
            val pi = android.app.PendingIntent.getBroadcast(ctx, 0,
                Intent(ACTION_PERMISSION).setPackage(ctx.packageName), flags)
            mgr.requestPermission(dev, pi)
            return
        }
        openDevice(dev)
    }

    fun disconnect() { closeAll(); setState(ConnState.IDLE) }

    private fun closeAll() {
        running = false; helloOk = false
        readThread?.interrupt(); readThread = null
        writer?.interrupt(); writer = null; outQ.clear()
        try { connection?.releaseInterface(usbIface) } catch (_: Exception) {}
        try { connection?.close() } catch (_: Exception) {}
        connection = null; epOut = null; epIn = null; usbIface = null
    }

    fun send(cmd: String) {
        if (connection == null || flashing || System.currentTimeMillis() < quietUntil) return
        if (outQ.size > 50) outQ.poll()   // przy zatkanym łączu nie zbieraj starych komend
        // v0.41: ruch na żywo (strona WWW, joystick) – w kolejce zostaje tylko NAJNOWSZA pozycja, bez narastającego opóźnienia
        val key = cmd.substringBefore(' ')
        if ((key == "POSE" || key == "LOOK" || key == "GAZE" || (key == "FLAP" && !cmd.startsWith("FLAP FREE"))) && outQ.isNotEmpty())
            outQ.removeIf { it.startsWith("$key ") && !it.startsWith("FLAP FREE") }
        outQ.offer(cmd)
    }

    /** co 2 s: informacja dla robota, czy aplikacja prostuje głowę czujnikiem IMU (też jako „jestem połączona”) */
    private val keepAlive = object : Runnable {
        override fun run() {
            if (state != ConnState.CONNECTED) return
            appCtx?.let { send(if (RobotConfig.imuOn(Prefs(it))) "IMU 1" else "IMU 0") }
            main.postDelayed(this, 2000)
        }
    }
    private fun startKeepAlive() { main.removeCallbacks(keepAlive); main.post(keepAlive) }

    // v0.24: suwaki – do robota idzie tylko ostatnia wartość (bez zalewania łącza przy przesuwaniu)
    private val pending = HashMap<String, Runnable>()
    fun sendLatest(key: String, cmd: String) {
        pending.remove(key)?.let { main.removeCallbacks(it) }
        val r = Runnable { pending.remove(key); send(cmd) }
        pending[key] = r; main.postDelayed(r, 150)
    }

    // ------------------------------------------------------------------ v0.24: łączenie BEZ resetu płyty
    // Wcześniej każde połączenie ustawiało DTR → GT2560 się resetował, a komendy wysłane w czasie startu
    // „łapał” bootloader i płyta wisiała (pomagał dopiero ręczny reset). Teraz: robot pracuje dalej i zostaje
    // zbazowany. Reset tylko, gdy robot nie odpowiada – i wtedy 3 s ciszy, aż program wystartuje.
    @Volatile private var quietUntil = 0L
    @Volatile var helloOk = false; private set
    private fun startHandshake() {
        helloOk = false
        send("HELLO")
        main.postDelayed({ if (!helloOk && state == ConnState.CONNECTED && !flashing) send("HELLO") }, 700)
        main.postDelayed({ if (!helloOk && state == ConnState.CONNECTED && !flashing) resetAndWait() }, 2000)
    }
    private fun resetAndWait() {
        val c = connection ?: return
        HmdBus.log("Robot: nie odpowiada – reset płyty i 3 s ciszy")
        outQ.clear(); quietUntil = System.currentTimeMillis() + 3200
        Thread {
            try {
                c.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, FTDI_SIO_SET_MODEM_CTRL, 0x0300, 0, null, 0, 500)
                Thread.sleep(100)
                c.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, 0, 1, 0, null, 0, 500)
                c.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, FTDI_SIO_SET_MODEM_CTRL, 0x0303, 0, null, 0, 500)   // impuls resetu
                Thread.sleep(120)
                c.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, FTDI_SIO_SET_MODEM_CTRL, 0x0300, 0, null, 0, 500)
            } catch (_: Exception) {}
        }.start()
        main.postDelayed({
            if (state != ConnState.CONNECTED || helloOk) return@postDelayed
            send("HELLO")
            main.postDelayed({ if (!helloOk && state == ConnState.CONNECTED) setState(ConnState.CONNECTED, "Robot nie odpowiada – sprawdź zasilanie 12 V") }, 1500)
        }, 3300)
    }
    /** pierwsza odpowiedź robota: dopiero teraz strumień statusu, ustawienia i „życie” */
    private fun onHello() {
        if (helloOk) return
        helloOk = true; errorMsg = ""
        cmdStream(10); RobotConfig.loaded = false; send("GET"); startKeepAlive()
        appCtx?.let { RobotLife.start(it) }
        main.post { onConnectionChanged?.invoke() }
    }

    private fun startWriter() {
        writer = Thread {
            try {
                while (running) {
                    val cmd = outQ.take()
                    val conn = connection ?: continue
                    val ep = epOut ?: continue
                    val bytes = (cmd + "\n").toByteArray(Charsets.US_ASCII)
                    conn.bulkTransfer(ep, bytes, bytes.size, 200)
                }
            } catch (_: InterruptedException) {}
        }.also { it.isDaemon = true; it.start() }
    }

    // ------------------------------------------------------------------ komendy wg protokołu v0.5

    fun cmdHello()                    = send("HELLO")
    fun cmdHome()                     = send("HOME")
    fun cmdStop()                     = send("STOP")
    fun cmdMotors(on: Boolean)        = send("MOTORS ${if (on) "on" else "off"}")
    fun cmdSave()                     = send("SAVE")
    fun cmdPing()                     = send("PING")
    fun cmdStream(hz: Int = 10)       = send("STREAM $hz")

    fun cmdPose(nod: Float, tilt: Float, dz: Float, yaw: Float) =
        send("POSE ${fmt(nod)} ${fmt(tilt)} ${fmt(dz)} ${fmt(yaw)}")

    fun cmdLook(nod: Float, tilt: Float) =
        send("LOOK ${fmt(nod)} ${fmt(tilt)}")

    fun cmdJog(axis: Int, deg: Float) = send("JOG $axis ${fmt(deg)}")

    fun cmdEmo(idx: Int)              = send("EMO $idx")
    fun cmdEmoStop()                  = send("EMO STOP")

    fun cmdFlap(l: Int, r: Int, ms: Int = 500) = send("FLAP $l $r $ms")

    /** mode: 0=off 1=static 2=breath 3=rainbow 4=audio 5=beat */
    fun cmdLed(mode: Int, r: Int, g: Int, b: Int, bright: Int) =
        send("LED $mode $r $g $b $bright")

    fun cmdOut(ch: Int, pct: Int) = send("OUT $ch $pct")

    // v0.6 opcje firmware
    fun cmdSpeed(pct: Int)        = send("SPEED $pct")
    fun cmdMotorHold(on: Boolean) = send("MOTORHOLD ${if (on) 1 else 0}")
    fun cmdEmoHome(on: Boolean)   = send("EMOHOME ${if (on) 1 else 0}")
    fun cmdEmoScale(pct: Int)     = send("ESCALE $pct")

    // v0.7 – układ platformy
    fun cmdDzLim(lo: Int, hi: Int)      = send("DZLIM $lo $hi")
    fun cmdDzBase(mm: Int)              = send("DZBASE $mm")
    fun cmdMount(deg: Float)            = send("MOUNT ${fmt(deg)}")
    fun cmdInv(nod: Boolean, tilt: Boolean) = send("INV ${if (nod) 1 else 0} ${if (tilt) 1 else 0}")
    fun cmdYawOfs(deg: Float)           = send("YAWOFS ${fmt(deg)}")
    fun cmdYawZ(teeth: Int)             = send("YAWZ $teeth")

    // v0.8: płynne, zsynchronizowane emocje
    fun cmdEmoTempo(pct: Int)   = send("ETEMPO $pct")
    fun cmdEmoVmax(dps: Int)    = send("EVMAX $dps")
    fun cmdEmoDzV(mmps: Int)    = send("EDZV $mmps")
    fun cmdEmoYawV(dps: Int)    = send("EYAWV $dps")
    // v0.9
    fun cmdEmoAmax(dps2: Int)   = send("EAMAX $dps2")
    fun cmdLevel(dn: Float, dt: Float) = send("LVL ${fmt(dn)} ${fmt(dt)}")
    // v0.10 (aplikacja v0.20)
    fun cmdQuickHome()          = send("QHOME")
    fun cmdEmoPrep(mode: Int)   = send("EMOPREP $mode")
    fun cmdYawOn(on: Boolean)   = send("YAWON ${if (on) 1 else 0}")
    fun cmdShell(on: Boolean)   = send("SHELL ${if (on) 1 else 0}")
    fun cmdEmoWow()             = send("EMO WOW")
    // v0.12 (aplikacja v0.22)
    fun cmdEmoAmp(i: Int, amp: Int) = send("EMO $i $amp")
    fun cmdHomeSpeed(p: Int)    = send("HSPEED $p")
    fun cmdTiltMax(d: Int)      = send("TMAX $d")
    fun cmdLife(on: Boolean)    = send("LIFE ${if (on) 1 else 0}")
    fun cmdLifeAmp(p: Int)      = send("LAMP $p")
    // v0.24 (firmware 0.14)
    fun cmdSleep()              = send("SLEEP")
    fun cmdWake()               = send("WAKE")
    fun cmdSens()               = send("SENS")
    fun cmdStartle()            = send("STARTLE")
    // v0.27 (firmware 0.17): taśma RGB, powrót do „Życia”
    fun cmdRgb(r: Int, g: Int, b: Int, fx: Int = 0, sec: Int = 60) = send("RGB $r $g $b $fx $sec")
    fun cmdRgbAuto()            = send("RGB AUTO")
    fun cmdRgbMode(rgb: Boolean) = send("RGBMODE ${if (rgb) 1 else 0}")
    fun cmdCalm(r: Int, g: Int, b: Int) = send("CALM $r $g $b")
    fun cmdHoldT(sec: Int)      = send("HOLDT $sec")
    fun cmdRgbSec(sec: Int)     = send("RGBSEC $sec")
    fun cmdKeep(on: Boolean)    = send("KEEP ${if (on) 1 else 0}")

    // ------------------------------------------------------------------ v0.23: wyłączny dostęp (aktualizacja firmware)
    @Volatile var flashing = false; private set

    /** zatrzymuje zwykłą komunikację i oddaje surowy port; null = brak połączenia */
    fun beginRaw(): RawPort? {
        val conn = connection ?: return null
        val ei = epIn ?: return null; val eo = epOut ?: return null
        flashing = true
        main.removeCallbacks(keepAlive)
        running = false
        readThread?.let { it.interrupt(); try { it.join(800) } catch (_: InterruptedException) {} }; readThread = null
        writer?.let { it.interrupt(); try { it.join(300) } catch (_: InterruptedException) {} }; writer = null
        outQ.clear()
        return FtdiPort(conn, ei, eo)
    }

    /** po wgraniu: robot startuje z nowym programem – wracamy do zwykłej pracy */
    fun endRaw() {
        val conn = connection
        flashing = false
        rxBuf.setLength(0); firmwareVer = ""; homed = false; outQ.clear()
        if (conn == null) { setState(ConnState.ERROR, "Brak połączenia"); return }
        conn.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, 9, 16, 0, null, 0, 500)   // opóźnienie FT232R z powrotem 16 ms
        startReading(); startWriter()
        try { conn.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, FTDI_SIO_SET_MODEM_CTRL, 0x0300, 0, null, 0, 500) } catch (_: Exception) {}   // DTR zwolnione (bez kolejnego resetu)
        main.postDelayed({ startHandshake() }, 1500)
    }

    /** surowy port FT232R dla bootloadera (reset przez DTR jak w Arduino IDE) */
    private class FtdiPort(val c: UsbDeviceConnection, val ei: UsbEndpoint, val eo: UsbEndpoint) : RawPort {
        private val mps = ei.maxPacketSize.coerceAtLeast(8)
        private val tmp = ByteArray(512)
        init { c.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, 9, 2, 0, null, 0, 500) }   // opóźnienie 2 ms – szybciej
        override fun write(b: ByteArray) {
            var o = 0
            while (o < b.size) {
                val n = c.bulkTransfer(eo, b, o, minOf(b.size - o, 4096), 1000)
                if (n <= 0) throw java.io.IOException("Błąd zapisu USB")
                o += n
            }
        }
        override fun read(buf: ByteArray, timeoutMs: Int): Int {
            val n = c.bulkTransfer(ei, tmp, tmp.size, timeoutMs.coerceAtLeast(1))
            if (n <= 2) return 0
            var k = 0; var o = 0
            while (o < n) {   // 2 bajty statusu na początku każdego pakietu
                val end = minOf(o + mps, n)
                for (i in o + 2 until end) if (k < buf.size) buf[k++] = tmp[i]
                o = end
            }
            return k
        }
        override fun resetBoard() {
            c.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, FTDI_SIO_SET_MODEM_CTRL, 0x0300, 0, null, 0, 500)   // DTR/RTS wył.
            Thread.sleep(250)
            c.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, 0, 1, 0, null, 0, 500)   // wyczyść RX
            c.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, 0, 2, 0, null, 0, 500)   // wyczyść TX
            c.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, FTDI_SIO_SET_MODEM_CTRL, 0x0303, 0, null, 0, 500)   // DTR wł. → reset płyty
            Thread.sleep(50)
            while (c.bulkTransfer(ei, tmp, tmp.size, 20) > 2) { }   // resztki starego programu
        }
    }

    fun cmdAppLock(on: Boolean) {
        // AppLock nie ma własnej komendy — zapisywane przez SAVE z ustawieniem w firmware;
        // firmware odczytuje appLock z Settings. Tu tylko informacja lokalna.
        appLock = on
    }

    // ------------------------------------------------------------------ wewnętrzne

    private fun isFtdi(d: UsbDevice) =
        d.vendorId == FTDI_VID && (d.productId == FTDI_PID_232R || d.productId == FTDI_PID_232H)

    private fun openDevice(dev: UsbDevice) {
        val mgr = usbManager ?: return
        val conn = mgr.openDevice(dev) ?: run { setState(ConnState.ERROR, "Nie mogę otworzyć FT232R"); return }

        // FT232R ma 1 interfejs z 2 endpointami bulk (IN + OUT) — interfejs 0
        val iface = dev.getInterface(0)
        if (!conn.claimInterface(iface, true)) {
            conn.close(); setState(ConnState.ERROR, "Nie mogę przejąć interfejsu FT232R"); return
        }

        var eIn: UsbEndpoint? = null
        var eOut: UsbEndpoint? = null
        for (i in 0 until iface.endpointCount) {
            val ep = iface.getEndpoint(i)
            if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                if (ep.direction == UsbConstants.USB_DIR_IN) eIn = ep
                else eOut = ep
            }
        }
        if (eIn == null || eOut == null) {
            conn.releaseInterface(iface); conn.close()
            setState(ConnState.ERROR, "Brak endpointów bulk w FT232R"); return
        }

        // reset FT232R przed konfiguracją
        conn.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, 0,    0, 0, null, 0, 500)   // SIO_RESET
        Thread.sleep(50)
        // konfiguracja FT232R: 115200 8N1
        conn.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, FTDI_SIO_SET_BAUD_RATE, BAUD_115200, 0, null, 0, 500)
        conn.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, FTDI_SIO_SET_DATA, 0x0008, 0, null, 0, 500)   // 8 bitów, brak parzystości, 1 stop
        conn.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, FTDI_SIO_SET_FLOW_CTRL, 0x0000, 0, null, 0, 500)  // brak flow control
        conn.controlTransfer(FTDI_DEVICE_OUT_REQTYPE, FTDI_SIO_SET_MODEM_CTRL, 0x0300, 0, null, 0, 500) // v0.24: DTR/RTS wył. = BEZ resetu płyty

        connection = conn; usbIface = iface; epOut = eOut; epIn = eIn
        setState(ConnState.CONNECTED)
        startReading()
        startWriter()

        // v0.24: powitanie; strumień i ustawienia dopiero po odpowiedzi robota
        main.postDelayed({ startHandshake() }, 150)
    }

    private fun startReading() {
        running = true
        val ep = epIn ?: return
        val conn = connection ?: return
        readThread = Thread {
            // FT232R dorzuca 2 bajty statusu modem na początku każdego pakietu bulk
            val buf = ByteArray(512)
            val mps = ep.maxPacketSize.coerceAtLeast(8)
            var fails = 0
            while (running) {
                val n = conn.bulkTransfer(ep, buf, buf.size, 200)
                if (n < 0) { if (++fails > 50 && usbManager?.deviceList?.values?.none { isFtdi(it) } == true) { main.post { closeAll(); setState(ConnState.ERROR, "Kabel robota odłączony") }; break }; continue }
                fails = 0
                if (n > 2) {
                    // v0.20: FT232R wstawia 2 bajty statusu na początku KAŻDEGO pakietu (co maxPacketSize),
                    // a nie tylko pierwszego – wcześniej przy długich odczytach psuło to linie statusu
                    val sb = StringBuilder()
                    var o = 0
                    while (o < n) {
                        val end = minOf(o + mps, n)
                        if (end - o > 2) sb.append(String(buf, o + 2, end - o - 2, Charsets.US_ASCII))
                        o = end
                    }
                    rxBuf.append(sb)
                    var nl = rxBuf.indexOf('\n')
                    while (nl >= 0) {
                        val line = rxBuf.substring(0, nl).trim()
                        rxBuf.delete(0, nl + 1)
                        if (line.isNotEmpty()) main.post { parseLine(line) }
                        nl = rxBuf.indexOf('\n')
                    }
                }
            }
        }.also { it.isDaemon = true; it.start() }
    }

    private fun parseLine(line: String) {
        when {
            line.startsWith("ST ") -> parseStatus(line)
            line.startsWith("EV ") -> {
                val ev = line.removePrefix("EV ").trim()
                when {
                    ev == "HOMED" -> { homed = true; onEvent?.invoke("HOMED") }
                    ev == "CFG" -> send("GET")   // v0.21: ustawienie zmienione na LCD robota → odśwież
                    // v0.24
                    ev == "BOOT" -> { homed = false; status = status.copy(homed = false); HmdBus.log("Robot: program wystartował – trzeba zbazować")
                        if (helloOk) { send("GET") } else onHello(); onEvent?.invoke("BOOT") }
                    ev.startsWith("LOOK") -> { val t = ev.split(' ')
                        val x = t.getOrNull(1)?.toFloatOrNull() ?: 0f; val y = t.getOrNull(2)?.toFloatOrNull() ?: 0f
                        val sx = if (appCtx?.let { Prefs(it).rxGazeInv } == true) -1f else 1f
                        RobotBus.robotLook(x / 100f * sx, y / 100f); RobotBus.imuQuietUntil = System.currentTimeMillis() + 2000 }
                    ev == "ANNOYED" -> { RobotBus.flashEmotion(3, 3000); RobotBus.say("Przestań!", 1500); if (appCtx?.let { Prefs(it).flag("rxChirps") } == true) Chirp.play(Chirp.ANGRY) }   // v0.26: za dużo szturchania
                    ev == "SLEEP" -> RobotLife.onRobotSleep(true)
                    ev == "WAKE" -> RobotLife.onRobotSleep(false)
                    ev == "KNOCK" -> { RobotBus.flashEmotion(4, 1500); RobotBus.say("Ojej!", 1200) }
                    ev == "FEED" -> { RobotBus.flashEmotion(1, 3000); RobotBus.say("Mniam! 😋", 2000) }
                    ev == "SHADOW" -> RobotBus.flashEmotion(4, 1200)
                    ev == "BACK" -> { RobotBus.robotLook(0f, 0f); onEvent?.invoke(ev) }                    // v0.27: pozycja wróciła do „Życia”
                    ev.startsWith("RGB") -> { RobotLight.query(50); onEvent?.invoke(ev) }               // v0.27: kolor ręczny wygasł
                    ev.startsWith("WARN") -> { lastErr = ev.removePrefix("WARN").trim(); lastErrAt = System.currentTimeMillis(); HmdBus.log("Robot: $lastErr"); onEvent?.invoke(ev) }
                    else -> onEvent?.invoke(ev)
                }
            }
            line == "PONG" -> { /* keepalive OK */ }
            line.startsWith("SET ") -> appCtx?.let { RobotConfig.parse(line, Prefs(it)) }
            line.startsWith("ERR") -> { lastErr = errText(line); lastErrAt = System.currentTimeMillis(); onStatusChanged?.invoke() }
            line.startsWith("IX ROBOTX") -> { firmwareVer = line.removePrefix("IX ROBOTX").trim(); onHello() }
            line.startsWith("RGB ") -> RobotLight.parse(line)   // v0.27: odpowiedź na RGBQ
            line.startsWith("SENS ") -> { RobotConfig.sens = line; RobotConfig.onSens?.invoke() }
            line.startsWith("OK") -> { /* zwykłe ACK */ }
        }
    }

    private fun parseStatus(line: String) {
        // ST homed nod tilt dz yaw k1 k2 k3 yawJoint fL fR endstops busy emotion
        val t = line.split(" ")
        if (t.size < 15) return
        try {
            val s = Status(
                homed    = t[1].trim() == "1",
                nod      = t[2].trim().toFloat(),
                tilt     = t[3].trim().toFloat(),
                dz       = t[4].trim().toFloat(),
                yaw      = t[5].trim().toFloat(),
                k1       = t[6].trim().toFloat(),
                k2       = t[7].trim().toFloat(),
                k3       = t[8].trim().toFloat(),
                yawJoint = t[9].trim().toFloat(),
                fL       = t[10].trim().toFloat().roundToInt(),
                fR       = t[11].trim().toFloat().roundToInt(),
                endstops = t[12].trim().toInt(),
                busy     = t[13].trim() == "1",
                emotion  = t[14].trim().toInt()
            )
            status = s
            RobotLevel.onStatus()   // v0.20: poziomowanie działa też, gdy otwarty jest brzuch
            homed = s.homed
            busy  = s.busy
            onStatusChanged?.invoke()
        } catch (_: Exception) {}
    }

    private fun setState(s: ConnState, err: String = "") {
        state = s
        if (err.isNotEmpty()) errorMsg = err
        else if (s != ConnState.ERROR) errorMsg = ""
        main.post { onConnectionChanged?.invoke() }
    }

    /** v0.20: zawsze kropka dziesiętna (polski telefon pisał „1,5”, a robot czytał 1) */
    private fun fmt(f: Float): String {
        val i = f.roundToInt()
        return if ((f - i) == 0f) i.toString() else String.format(java.util.Locale.US, "%.1f", f)
    }

    private fun errText(line: String): String {
        val t = line.removePrefix("ERR").trim()
        return when {
            t.startsWith("9") -> "Najpierw bazowanie"
            t.startsWith("6") || t.contains("SKORUP") -> "Poza zasięgiem (obudowa)"
            t.startsWith("1") || t.contains("ZASIEG") -> "Poza zasięgiem"
            t.startsWith("2") -> "Limit korby"
            t.startsWith("3") -> "Limit przegubu kulowego"
            t.startsWith("4") -> "Za duże wychylenie"
            t.startsWith("7") -> "Robot w ruchu"
            t.startsWith("8") -> "Za duży błąd poziomu"
            t.startsWith("0") -> "Nieznana komenda (stary firmware?)"
            else -> t
        }
    }
}
