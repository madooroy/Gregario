package com.madooroy.gregario.trainer

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID

/**
 * A SmartSpin2K over Bluetooth, offered to [DirConLink] as a DirCon server on this tablet (127.0.0.1:[port]).
 *
 * Gregario's DirCon client already does everything the ride needs (control, ERG targets, the hand-back, reconnects, a
 * hand-back owed across a lost link), so Bluetooth doesn't get a second copy of that: this bridge only carries the
 * same FTMS messages over Bluetooth instead of Wi-Fi. A home Wi-Fi drop then can't touch the ride (Nov 29: it ruined
 * the SS2K ride), and an original Peloton Bike with a SmartSpin2K needs no Wi-Fi setup at all.
 *
 * - Finds the SmartSpin2K by itself: the last one used ([savedAddress]) is connected directly; otherwise a scan for
 *   the FTMS service picks a device named SmartSpin2K (never this tablet's own Grupetto).
 * - The DirCon port is open only while the SmartSpin2K is connected and ready, so the DirCon client sees "no answer"
 *   (and retries quietly) rather than a connection that drops at once.
 * - Notifications for bike data, the control point, machine status and heart rate are switched on as soon as it
 *   connects, and passed to the DirCon client as they come; control point writes go to the SmartSpin2K and their
 *   result goes back as DirCon's write reply.
 * - Losing the SmartSpin2K closes the DirCon connection (the client then owes the hand-back, as on Wi-Fi) and the
 *   bridge reconnects by itself, with a short wait between tries.
 *
 * Bluetooth calls run on the main thread, one at a time ([ops]); the DirCon side has its own two threads.
 */
@SuppressLint("MissingPermission")   // Gregario.kt only starts a bridge once the Bluetooth permissions are granted
class BleFtmsBridge(
    context: Context,
    private val log: (String) -> Unit,
    private val savedAddress: () -> String,
    private val onAddress: (String) -> Unit,
    val port: Int = PORT,
) {
    private val app = context.applicationContext
    private val adapter: BluetoothAdapter? =
        (app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    private val main = Handler(Looper.getMainLooper())

    /** What the bridge is doing, for the panel and settings ("Searching over Bluetooth…"). */
    @Volatile var status: String = "Off"; private set
    /** The SmartSpin2K is connected and its notifications are on. */
    @Volatile var ready = false; private set

    private var running = false
    private var gatt: BluetoothGatt? = null
    private var scanning = false
    private var generation = 0
    // Read by the DirCon thread too.
    private val characteristics = java.util.concurrent.ConcurrentHashMap<UUID, BluetoothGattCharacteristic>()

    // ---- Bluetooth: one operation at a time ----
    private sealed class Op {
        class Enable(val c: BluetoothGattCharacteristic) : Op()
        class Write(val c: BluetoothGattCharacteristic, val data: ByteArray, val seq: Int) : Op()
    }
    private val ops = ArrayDeque<Op>()
    private var current: Op? = null
    private val opTimeout = Runnable { finishOp(false) }

    fun start() {
        main.removeCallbacks(stopLater)
        if (running) return
        running = true
        generation++
        log("Bluetooth bridge: start")
        connectOrScan()
    }

    /** Stops after [delayMs]: the DirCon client sends its hand-back on its way out, through this bridge. */
    fun stop(delayMs: Long = 0) {
        main.removeCallbacks(stopLater)
        if (delayMs > 0) main.postDelayed(stopLater, delayMs) else stopNow()
    }
    private val stopLater = Runnable { stopNow() }

    private fun stopNow() {
        if (!running) return
        running = false
        generation++
        main.removeCallbacksAndMessages(null)
        stopScan()
        closeServer()
        runCatching { gatt?.disconnect() }; runCatching { gatt?.close() }
        gatt = null; ready = false; characteristics.clear(); ops.clear(); current = null
        status = "Off"
        log("Bluetooth bridge: stop")
    }

    // ---- Finding and connecting ----

    private fun connectOrScan() {
        if (!running) return
        val a = adapter
        if (a == null) { status = "This tablet has no Bluetooth"; return }
        if (!a.isEnabled) { status = "Bluetooth is off"; retry(5_000); return }
        val saved = savedAddress()
        if (BluetoothAdapter.checkBluetoothAddress(saved)) connect(a.getRemoteDevice(saved), fromScan = false)
        else scan()
    }

    private fun retry(ms: Long) {
        val gen = generation
        main.postDelayed({ if (gen == generation && running && gatt == null && !scanning) connectOrScan() }, ms)
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            main.post {
                if (!scanning) return@post
                val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull()
                if (!isSmartSpin(name)) return@post
                log("Bluetooth bridge: found $name (${result.device.address})")
                stopScan()
                connect(result.device, fromScan = true)
            }
        }
        override fun onScanFailed(errorCode: Int) {
            main.post { log("Bluetooth bridge: scan failed $errorCode"); scanning = false; status = "Bluetooth search failed ($errorCode)"; retry(5_000) }
        }
    }

    private fun scan() {
        val scanner = adapter?.bluetoothLeScanner ?: run { status = "Bluetooth is off"; retry(5_000); return }
        scanning = true
        status = "Searching over Bluetooth…"
        val filters = listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(FTMS_SERVICE)).build())
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        runCatching { scanner.startScan(filters, settings, scanCallback) }.onFailure {
            scanning = false; status = "Bluetooth search failed"; log("Bluetooth bridge: scan: ${it.message}"); retry(5_000); return
        }
        val gen = generation
        main.postDelayed({
            if (gen == generation && scanning) {
                stopScan()
                status = "No SmartSpin2K found over Bluetooth: is it on?"
                retry(5_000)
            }
        }, SCAN_MS)
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
    }

    private fun connect(device: BluetoothDevice, fromScan: Boolean) {
        status = "Connecting over Bluetooth…"
        val gen = generation
        val g = if (Build.VERSION.SDK_INT >= 23) device.connectGatt(app, false, callback(gen, fromScan), BluetoothDevice.TRANSPORT_LE)
            else device.connectGatt(app, false, callback(gen, fromScan))
        gatt = g
        // A saved device that's off never answers: give up on it after a while and search instead.
        main.postDelayed({
            if (gen == generation && running && gatt === g && !ready) {
                log("Bluetooth bridge: no answer from ${device.address}")
                drop(g)
                if (fromScan) retry(5_000) else { scan() }
            }
        }, CONNECT_MS)
    }

    /** Lets go of [g] (disconnected or given up on); the DirCon side closes with it. */
    private fun drop(g: BluetoothGatt) {
        if (gatt === g) { gatt = null; ready = false; characteristics.clear(); ops.clear(); current = null; main.removeCallbacks(opTimeout) }
        runCatching { g.disconnect() }; runCatching { g.close() }
        closeServer()
    }

    private fun callback(gen: Int, fromScan: Boolean) = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, st: Int, newState: Int) {
            main.post {
                if (gen != generation || gatt !== g) { runCatching { g.close() }; return@post }
                if (newState == BluetoothProfile.STATE_CONNECTED && st == BluetoothGatt.GATT_SUCCESS) {
                    status = "Connected over Bluetooth, setting up…"
                    // A bigger MTU lets a full bike-data record through in one piece; then the services.
                    if (!g.requestMtu(MTU)) g.discoverServices()
                } else {
                    val was = ready
                    log("Bluetooth bridge: disconnected (status $st)")
                    drop(g)
                    status = if (was) "Lost the SmartSpin2K over Bluetooth · reconnecting" else "SmartSpin2K didn't answer over Bluetooth"
                    retry(if (was) 1_000 else 3_000)
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, st: Int) {
            main.post { if (gen == generation && gatt === g) g.discoverServices() }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, st: Int) {
            main.post {
                if (gen != generation || gatt !== g) return@post
                val ftms = g.getService(FTMS_SERVICE)
                if (st != BluetoothGatt.GATT_SUCCESS || ftms == null || ftms.getCharacteristic(CONTROL_POINT) == null) {
                    log("Bluetooth bridge: no fitness machine service on ${g.device.address}")
                    drop(g); status = "That device isn't a SmartSpin2K"; retry(5_000)
                    return@post
                }
                characteristics.clear()
                for (u in listOf(INDOOR_BIKE_DATA, CONTROL_POINT, MACHINE_STATUS)) ftms.getCharacteristic(u)?.let { characteristics[u] = it }
                g.getService(HEART_RATE_SERVICE)?.getCharacteristic(HEART_RATE)?.let { characteristics[HEART_RATE] = it }
                characteristics.values.forEach { enqueue(Op.Enable(it)) }
                onAddress(g.device.address)
                if (!fromScan) log("Bluetooth bridge: reconnected to ${g.device.address}")
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, st: Int) {
            main.post { if (gen == generation && gatt === g) finishOp(st == BluetoothGatt.GATT_SUCCESS) }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, st: Int) {
            main.post { if (gen == generation && gatt === g) finishOp(st == BluetoothGatt.GATT_SUCCESS) }
        }

        // Android 13+ calls this one (overriding it stops it calling the old one: no double forwarding).
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (gen == generation) forward(c.uuid, value.copyOf())
        }

        @Deprecated("Before Android 13")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            val data = c.value ?: return
            if (gen == generation) forward(c.uuid, data.copyOf())
        }
    }

    private fun enqueue(op: Op) { ops.addLast(op); next() }

    private fun next() {
        if (current != null) return
        val g = gatt ?: return
        val op = ops.removeFirstOrNull() ?: run { becomeReady(); return }
        current = op
        val ok = when (op) {
            is Op.Enable -> {
                g.setCharacteristicNotification(op.c, true)
                val d = op.c.getDescriptor(CCCD)
                if (d == null) false else {
                    d.value = if (op.c.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0)
                        BluetoothGattDescriptor.ENABLE_INDICATION_VALUE else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    g.writeDescriptor(d)
                }
            }
            is Op.Write -> {
                op.c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                op.c.value = op.data
                g.writeCharacteristic(op.c)
            }
        }
        if (!ok) { finishOp(false); return }
        main.postDelayed(opTimeout, OP_TIMEOUT_MS)
    }

    private fun finishOp(success: Boolean) {
        main.removeCallbacks(opTimeout)
        val op = current ?: return
        current = null
        when (op) {
            is Op.Enable -> if (!success) log("Bluetooth bridge: notifications not switched on for ${op.c.uuid}")
            is Op.Write -> reply(MSG_WRITE, op.seq, if (success) 0 else 1, uuidBytes(op.c.uuid))
        }
        next()
    }

    /** All notifications on: open the DirCon port for Gregario's link. */
    private fun becomeReady() {
        if (ready || gatt == null) return
        ready = true
        status = "Connected over Bluetooth"
        log("Bluetooth bridge: ready")
        openServer()
    }

    // ---- The DirCon side, on this tablet only ----

    @Volatile private var server: ServerSocket? = null
    @Volatile private var client: Socket? = null
    private var clientOut: OutputStream? = null
    private val writeLock = Any()

    private fun openServer() {
        if (server != null) return
        val s = try {
            ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 1) }
        } catch (e: IOException) {
            // The bridge being replaced may still hold the port for a few seconds (it lets a hand-back through): retry.
            log("Bluetooth bridge: port $port: ${e.message}")
            val gen = generation
            main.postDelayed({ if (gen == generation && running && ready) openServer() }, 1_000)
            return
        }
        server = s
        Thread({ accept(s) }, "gregario-ble-accept").apply { isDaemon = true }.start()
    }

    private fun closeServer() {
        runCatching { server?.close() }; server = null
        closeClient()
    }

    private fun closeClient() {
        synchronized(writeLock) { runCatching { client?.close() }; client = null; clientOut = null }
    }

    private fun accept(s: ServerSocket) {
        while (!s.isClosed) {
            val c = try { s.accept() } catch (_: IOException) { return }
            c.tcpNoDelay = true
            synchronized(writeLock) { runCatching { client?.close() }; client = c; clientOut = c.getOutputStream() }
            Thread({ serve(c) }, "gregario-ble-dircon").apply { isDaemon = true }.start()
        }
    }

    /** Reads the DirCon client's messages: notification requests (all on already) and control point writes. */
    private fun serve(c: Socket) {
        try {
            val input = DataInputStream(c.getInputStream())
            val header = ByteArray(6)
            while (true) {
                input.readFully(header)
                val id = header[1].toInt() and 0xff
                val seq = header[2].toInt() and 0xff
                val length = ((header[4].toInt() and 0xff) shl 8) or (header[5].toInt() and 0xff)
                val payload = ByteArray(length)
                input.readFully(payload)
                if (length < 16) { if (client === c) reply(id, seq, ERR_INVALID, ByteArray(0)); continue }
                val uuid = uuidAt(payload)
                when (id) {
                    MSG_ENABLE_NOTIFICATIONS -> reply(id, seq, if (characteristics.containsKey(uuid)) 0 else ERR_NOT_FOUND, payload.copyOf(16))
                    MSG_WRITE -> {
                        val data = payload.copyOfRange(16, length)
                        main.post {
                            val ch = characteristics[uuid]
                            if (client !== c) return@post
                            if (ch == null || !ready) reply(MSG_WRITE, seq, ERR_NOT_FOUND, uuidBytes(uuid))
                            else enqueue(Op.Write(ch, data, seq))
                        }
                    }
                    else -> reply(id, seq, ERR_UNKNOWN, ByteArray(0))
                }
            }
        } catch (_: IOException) {
        } finally {
            synchronized(writeLock) { if (client === c) { client = null; clientOut = null } }
            runCatching { c.close() }
        }
    }

    private fun forward(uuid: UUID, data: ByteArray) = send(MSG_NOTIFICATION, 0, 0, uuidBytes(uuid) + data)

    private fun reply(id: Int, seq: Int, code: Int, payload: ByteArray) = send(id, seq, code, payload)

    private fun send(id: Int, seq: Int, code: Int, payload: ByteArray) {
        synchronized(writeLock) {
            val o = clientOut ?: return
            val msg = ByteArray(6 + payload.size)
            msg[0] = 1; msg[1] = id.toByte(); msg[2] = seq.toByte(); msg[3] = code.toByte()
            msg[4] = (payload.size shr 8).toByte(); msg[5] = payload.size.toByte()
            payload.copyInto(msg, 6)
            try { o.write(msg); o.flush() } catch (_: IOException) { runCatching { client?.close() }; client = null; clientOut = null }
        }
    }

    companion object {
        /** Gregario's own port on this tablet (Grupetto's DirCon is 8081). */
        const val PORT = 18081
        private const val MTU = 185
        private const val SCAN_MS = 12_000L
        private const val CONNECT_MS = 10_000L
        private const val OP_TIMEOUT_MS = 3_000L

        private const val MSG_WRITE = 0x04
        private const val MSG_ENABLE_NOTIFICATIONS = 0x05
        private const val MSG_NOTIFICATION = 0x06
        private const val ERR_UNKNOWN = 0x01
        private const val ERR_NOT_FOUND = 0x03
        private const val ERR_INVALID = 0x05

        private fun ble(short: Int): UUID = UUID.fromString(String.format("%08x-0000-1000-8000-00805f9b34fb", short))
        val FTMS_SERVICE: UUID = ble(0x1826)
        val HEART_RATE_SERVICE: UUID = ble(0x180D)
        val INDOOR_BIKE_DATA: UUID = ble(0x2AD2)
        val CONTROL_POINT: UUID = ble(0x2AD9)
        val MACHINE_STATUS: UUID = ble(0x2ADA)
        val HEART_RATE: UUID = ble(0x2A37)
        private val CCCD: UUID = ble(0x2902)

        /** A SmartSpin2K's Bluetooth name ("SmartSpin2k", or one with its own suffix); never Grupetto's own FTMS. */
        fun isSmartSpin(name: String?): Boolean {
            val n = name?.lowercase() ?: return false
            return ("smartspin" in n || "ss2k" in n) && "grupetto" !in n
        }

        fun uuidBytes(u: UUID): ByteArray {
            val b = ByteArray(16)
            for (i in 0 until 8) b[i] = (u.mostSignificantBits ushr (56 - 8 * i)).toByte()
            for (i in 0 until 8) b[8 + i] = (u.leastSignificantBits ushr (56 - 8 * i)).toByte()
            return b
        }

        fun uuidAt(p: ByteArray): UUID {
            var hi = 0L; var lo = 0L
            for (i in 0 until 8) hi = (hi shl 8) or (p[i].toLong() and 0xff)
            for (i in 8 until 16) lo = (lo shl 8) or (p[i].toLong() and 0xff)
            return UUID(hi, lo)
        }
    }
}
