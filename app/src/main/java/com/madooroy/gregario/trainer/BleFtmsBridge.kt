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
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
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
 * - The DirCon port ([DirConServer]) is open only while the SmartSpin2K is connected and ready, so the DirCon client
 *   sees "no answer" (and retries quietly) rather than a connection that drops at once.
 * - Notifications for bike data, the control point, machine status and heart rate are switched on as soon as it
 *   connects, and passed to the DirCon client as they come; control point writes go to the SmartSpin2K and their
 *   result goes back as DirCon's write reply.
 * - Anything that leaves the link half-working is treated as lost (Fable review, Nov 30): bike data or the control
 *   point not switched on, a Bluetooth operation that never finishes, Bluetooth switched off, or Android no longer
 *   counting the SmartSpin2K as connected. Losing it closes the DirCon connection (the client then owes the hand-back,
 *   as on Wi-Fi; with no silence timeout over Bluetooth, this is how it learns) and the bridge reconnects by itself.
 *
 * Bluetooth calls run on the main thread, one at a time ([ops]); every socket write is on [DirConServer]'s own thread.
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
    private val manager = app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = manager?.adapter
    private val main = Handler(Looper.getMainLooper())

    /** What the bridge is doing, for the panel and settings ("Searching over Bluetooth…"). */
    @Volatile var status: String = "Off"; private set
    /** The SmartSpin2K is connected and its notifications are on. */
    @Volatile var ready = false; private set

    private var running = false
    private var gatt: BluetoothGatt? = null
    /** Setup already begun on [gatt]: Android can report "connected" and the MTU twice on a link already up (Dec 1). */
    private var settingUp = false
    private var discovering = false
    /** Discovery went out on the MTU wait, before the MTU answer: Android may have dropped it silently (review, Dec 2). */
    private var discoveredEarly = false
    /** When bike data last came, and when the bridge became ready (elapsedRealtime). */
    @Volatile private var lastDataAt = 0L
    @Volatile private var readyAt = 0L
    /** Connections in a row that brought no bike data. */
    private var deafCount = 0
    /** A lasting problem to show the rider even while a retry is connected (cleared when bike data comes). */
    @Volatile var problem: String? = null; private set
    /** Ready, but no bike data since: the panel says it is waiting rather than "ready" (review, Dec 1). */
    val waitingForData: Boolean get() = ready && lastDataAt <= readyAt
    private var scanning = false
    private var generation = 0
    // Read by the DirCon threads too.
    private val characteristics = java.util.concurrent.ConcurrentHashMap<UUID, BluetoothGattCharacteristic>()

    private val server = DirConServer(port, log,
        knows = { characteristics.containsKey(it) },
        onWrite = { uuid, data, reply ->
            main.post {
                val ch = characteristics[uuid]
                if (ch == null || !ready || ops.size >= MAX_QUEUED) reply(false) else enqueue(Op.Write(ch, data, reply))
            }
        })

    // ---- Bluetooth: one operation at a time ----
    private sealed class Op {
        class Enable(val c: BluetoothGattCharacteristic) : Op()
        class Write(val c: BluetoothGattCharacteristic, val data: ByteArray, val reply: (Boolean) -> Unit) : Op()
    }
    private val ops = ArrayDeque<Op>()
    private var current: Op? = null
    private val opTimeout = Runnable {
        // The Bluetooth stack stays busy after an operation that never finishes (before Android 13 every later one is
        // refused): start the connection again rather than carrying on half-working.
        val g = gatt ?: return@Runnable
        log("Bluetooth bridge: no answer to a Bluetooth operation · reconnecting")
        // A fresh BluetoothGatt has its own busy state, but give the stack a moment to let go of the old one (Codex review).
        lose(g, "SmartSpin2K stopped answering over Bluetooth · reconnecting", 2_500)
    }

    fun start() {
        main.removeCallbacks(stopLater)
        if (running) return
        running = true
        generation++
        log("Bluetooth bridge: start")
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(app, adapterState,
                IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        }.onFailure { log("Bluetooth bridge: no Bluetooth on/off updates: ${it.message}") }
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
        problem = null; deafCount = 0
        if (owner === this) owner = null
        generation++
        main.removeCallbacksAndMessages(null)
        runCatching { app.unregisterReceiver(adapterState) }
        stopScan()
        server.shutdown()
        runCatching { gatt?.disconnect() }; runCatching { gatt?.close() }
        gatt = null; ready = false; characteristics.clear(); ops.clear(); current = null
        status = "Off"
        log("Bluetooth bridge: stop")
    }

    /** Bluetooth switched off (no disconnect callback may come) or back on. */
    private val adapterState = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val state = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            main.post {
                if (!running) return@post
                when (state) {
                    BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                        stopScan()
                        gatt?.let { drop(it) }
                        status = "Bluetooth is off"
                        problem = null; deafCount = 0
                        log("Bluetooth bridge: Bluetooth switched off")
                    }
                    BluetoothAdapter.STATE_ON -> if (gatt == null && !scanning) { log("Bluetooth bridge: Bluetooth on"); connectOrScan() }
                }
            }
        }
    }

    // ---- Finding and connecting ----

    private fun connectOrScan() {
        if (!running) return
        // One bridge talks to the SmartSpin2K at a time: one being replaced still sends the old link's hand-back for a few
        // seconds. Two at once share Android's one link to it and stall each other's setup (Dec 1: a second bridge at ride
        // start, "no answer to a Bluetooth operation"). Wait for it.
        val other = owner
        if (other != null && other !== this) { status = "Waiting for the previous Bluetooth connection to close…"; retry(500); return }
        owner = this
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
            main.post { log("Bluetooth bridge: scan failed $errorCode"); stopScan(); status = "Bluetooth search failed ($errorCode)"; retry(5_000) }
        }
    }

    /** Ends a search that found nothing. Kept so [stopScan] cancels it: an old timer cut later searches short (review). */
    private val scanTimeout = Runnable {
        if (!scanning) return@Runnable
        stopScan()
        // Android 6-11 hands search results only to an app on screen (location in the foreground): from the panel
        // alone a first search finds nothing. Once found, the SmartSpin2K is reconnected by address, no search needed.
        status = if (Build.VERSION.SDK_INT < 31)
            "No SmartSpin2K found over Bluetooth: is it on? The first time, open Gregario's screen so Android lets it search"
        else "No SmartSpin2K found over Bluetooth: is it on?"
        retry(5_000)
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
        main.postDelayed(scanTimeout, SCAN_MS)
    }

    private fun stopScan() {
        main.removeCallbacks(scanTimeout)
        if (!scanning) return
        scanning = false
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
    }

    private var setupTimeout: Runnable? = null

    /** Gives up on [g] if it isn't ready after [ms]: a saved device that's off is searched for instead. */
    private fun giveUpAfter(g: BluetoothGatt, ms: Long, fromScan: Boolean) {
        setupTimeout?.let { main.removeCallbacks(it) }
        val gen = generation
        val r = Runnable {
            if (gen == generation && running && gatt === g && !ready) {
                log("Bluetooth bridge: no answer from ${g.device.address}")
                problem = null   // off or out of range now: not the no-data problem
                drop(g)
                status = "SmartSpin2K didn't answer over Bluetooth"
                if (fromScan) retry(5_000) else scan()
            }
        }
        setupTimeout = r
        main.postDelayed(r, ms)
    }

    private fun connect(device: BluetoothDevice, fromScan: Boolean) {
        gatt?.let { drop(it) }   // never two connections from one bridge
        settingUp = false; discovering = false; discoveredEarly = false
        status = "Connecting over Bluetooth…"
        val gen = generation
        val g = if (Build.VERSION.SDK_INT >= 23) device.connectGatt(app, false, callback(gen, fromScan), BluetoothDevice.TRANSPORT_LE)
            else device.connectGatt(app, false, callback(gen, fromScan))
        if (g == null) { status = "Bluetooth connection failed"; retry(3_000); return }
        gatt = g
        giveUpAfter(g, CONNECT_MS, fromScan)
    }

    /** Lets go of [g] (disconnected or given up on); the DirCon side closes with it. */
    private fun drop(g: BluetoothGatt) {
        if (gatt === g) {
            gatt = null; ready = false; characteristics.clear(); ops.clear(); current = null; settingUp = false; discovering = false; discoveredEarly = false
            main.removeCallbacks(opTimeout); main.removeCallbacks(watch)
            setupTimeout?.let { main.removeCallbacks(it) }; setupTimeout = null
        }
        runCatching { g.disconnect() }; runCatching { g.close() }
        server.close()
    }

    /** Lost (or half-working): drop it, say why, and connect again after [retryMs]. */
    private fun lose(g: BluetoothGatt, why: String, retryMs: Long) {
        drop(g)
        status = why
        retry(retryMs)
    }

    /** While ready: Android still counts the SmartSpin2K as connected (a disconnect callback can go missing). */
    private val watch: Runnable = object : Runnable {
        override fun run() {
            val g = gatt ?: return
            if (!ready) return
            val state = runCatching { manager?.getConnectionState(g.device, BluetoothProfile.GATT) }.getOrNull()
            if (state != null && state != BluetoothProfile.STATE_CONNECTED) {
                log("Bluetooth bridge: SmartSpin2K no longer connected (state $state)")
                lose(g, "Lost the SmartSpin2K over Bluetooth · reconnecting", 1_000)
                return
            }
            // A SmartSpin2K sends bike data twice a second, pedaling or not (only an update in progress stops it). None for a while: connected but
            // deaf, as on Dec 1 (a Bike+ whose SmartSpin2K reads its power from this tablet, on firmware before the fix
            // for clients on its own link). Say so and try again, slowly, rather than showing "Connected" with nothing.
            val now = android.os.SystemClock.elapsedRealtime()
            if (lastDataAt > readyAt) { deafCount = 0; problem = null }
            if (now - maxOf(readyAt, lastDataAt) > NO_DATA_MS) {
                deafCount++
                problem = "sends no data over Bluetooth: update its firmware, or use Wi-Fi"
                // First switch bike data on again over the same connection. Dropping it can take Android's whole link to
                // the SmartSpin2K down when it is the SmartSpin2K's own link to this tablet (it reads its power over it),
                // so reconnect only after DEAF_REENABLES tries, then once a minute (an update in progress sends nothing too).
                val bikeData = characteristics[INDOOR_BIKE_DATA]
                if (deafCount <= DEAF_REENABLES && bikeData != null) {
                    log("Bluetooth bridge: no bike data for ${NO_DATA_MS / 1000} s · switching it on again ($deafCount)")
                    readyAt = now
                    enqueue(Op.Enable(bikeData))
                    main.postDelayed(this, WATCH_MS)
                    return
                }
                log("Bluetooth bridge: no bike data for ${NO_DATA_MS / 1000} s · reconnecting ($deafCount)")
                lose(g, "SmartSpin2K ${problem}", 60_000)
                return
            }
            main.postDelayed(this, WATCH_MS)
        }
    }

    private fun callback(gen: Int, fromScan: Boolean) = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, st: Int, newState: Int) {
            main.post {
                if (gen != generation || gatt !== g) { runCatching { g.close() }; return@post }
                if (newState == BluetoothProfile.STATE_CONNECTED && st == BluetoothGatt.GATT_SUCCESS) {
                    if (settingUp) return@post   // reported twice: set up once
                    settingUp = true
                    status = "Connected over Bluetooth, setting up…"
                    // The connect timer covered the connection only; setup (MTU, services, notifications) gets its own
                    // (review: a link that connected at 9 s was dropped mid-setup).
                    giveUpAfter(g, SETUP_MS, fromScan)
                    // A bigger MTU lets a full bike-data record through in one piece; then the services.
                    // Some links never report the MTU (it was already exchanged): go on without it after MTU_WAIT_MS. Not
                    // sooner: on the Bike+ the answer takes ~1.6 s, and anything sent while it is pending is silently lost
                    // (Dec 1 evening: discovery or the bike-data switch-on at 1.5 s never answered, every connection).
                    if (!g.requestMtu(MTU)) discover(g)
                    else main.postDelayed({ if (gen == generation && gatt === g && settingUp) discover(g, afterMtuWait = true) }, MTU_WAIT_MS)
                } else {
                    val was = ready
                    log("Bluetooth bridge: disconnected (status $st)")
                    lose(g, if (was) "Lost the SmartSpin2K over Bluetooth · reconnecting" else "SmartSpin2K didn't answer over Bluetooth",
                        if (was) 1_000 else 3_000)
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, st: Int) {
            main.post {
                if (gen != generation || gatt !== g || !settingUp) return@post
                // A discovery sent on the MTU wait while the exchange was still pending is accepted and silently lost:
                // now that the MTU has answered, ask again (a second answer is ignored by onServicesDiscovered).
                if (discovering && discoveredEarly && characteristics.isEmpty()) {
                    discoveredEarly = false
                    log("Bluetooth bridge: MTU answered after the wait · discovering again")
                    g.discoverServices()
                } else discover(g)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, st: Int) {
            main.post {
                if (gen != generation || gatt !== g || ready || characteristics.isNotEmpty()) return@post   // once per connection
                val ftms = g.getService(FTMS_SERVICE)
                if (st != BluetoothGatt.GATT_SUCCESS || ftms == null || ftms.getCharacteristic(CONTROL_POINT) == null) {
                    log("Bluetooth bridge: no fitness machine service on ${g.device.address}")
                    lose(g, "That device isn't a SmartSpin2K", 5_000)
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
            if (gen == generation) { if (c.uuid == INDOOR_BIKE_DATA) lastDataAt = android.os.SystemClock.elapsedRealtime(); server.notify(c.uuid, value.copyOf()) }
        }

        @Deprecated("Before Android 13")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            val data = c.value ?: return
            if (gen == generation) { if (c.uuid == INDOOR_BIKE_DATA) lastDataAt = android.os.SystemClock.elapsedRealtime(); server.notify(c.uuid, data.copyOf()) }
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
        if (!ok) {
            // Android refused to start it: with one operation at a time that means the link is busy or broken, so the
            // write would fail every time. Reconnect, as for an operation that never finishes (Codex review, Nov 30).
            // An enable refused goes through finishOp: bike data and the control point reconnect, the extras carry on.
            if (op is Op.Write) {
                current = null
                log("Bluetooth bridge: a control point write wouldn't start · reconnecting")
                lose(g, "SmartSpin2K stopped answering over Bluetooth · reconnecting", 2_500)
                return
            }
            finishOp(false); return
        }
        main.postDelayed(opTimeout, OP_TIMEOUT_MS)
    }

    private fun finishOp(success: Boolean) {
        main.removeCallbacks(opTimeout)
        val op = current ?: return
        current = null
        when (op) {
            is Op.Enable -> if (!success) {
                log("Bluetooth bridge: notifications not switched on for ${op.c.uuid}")
                // Without bike data or the control point's answers the ride can't work: connect again. Heart rate and
                // machine status are extras.
                if (op.c.uuid == INDOOR_BIKE_DATA || op.c.uuid == CONTROL_POINT) {
                    gatt?.let { lose(it, "SmartSpin2K's Bluetooth setup failed · trying again", 3_000) }
                    return
                }
            }
            is Op.Write -> op.reply(success)   // queued: DirConServer writes it on its own thread
        }
        next()
    }

    private fun discover(g: BluetoothGatt, afterMtuWait: Boolean = false) {
        if (discovering) return   // the MTU can be reported twice too
        discovering = true
        discoveredEarly = afterMtuWait
        if (!g.discoverServices()) {
            // Probably still busy with a slow MTU request: give it one more MTU_WAIT_MS (its answer may start discovery
            // first), then a second refusal reconnects instead of waiting out the setup timer (Codex review).
            if (afterMtuWait) {
                discovering = false
                val gen = generation
                main.postDelayed({ if (gen == generation && gatt === g && settingUp && !discovering) discover(g) }, MTU_WAIT_MS)
                return
            }
            log("Bluetooth bridge: service discovery wouldn't start")
            lose(g, "SmartSpin2K's Bluetooth setup failed · trying again", 3_000)
        }
    }

    /** All notifications on: open the DirCon port for Gregario's link. */
    private fun becomeReady() {
        if (ready || gatt == null) return
        ready = true
        readyAt = android.os.SystemClock.elapsedRealtime()
        setupTimeout?.let { main.removeCallbacks(it) }; setupTimeout = null
        status = "Connected over Bluetooth"
        log("Bluetooth bridge: ready")
        main.removeCallbacks(watch); main.postDelayed(watch, WATCH_MS)
        openServer()
    }

    private fun openServer() {
        if (server.open()) return
        // The bridge being replaced may still hold the port for a few seconds (it lets a hand-back through): retry.
        val gen = generation
        main.postDelayed({ if (gen == generation && running && ready) openServer() }, 1_000)
    }

    companion object {
        /** Gregario's own port on this tablet (Grupetto's DirCon is 8081). */
        const val PORT = 18081
        private const val MTU = 185
        private const val SCAN_MS = 12_000L
        private const val CONNECT_MS = 10_000L
        private const val SETUP_MS = 15_000L
        private const val OP_TIMEOUT_MS = 3_000L
        private const val WATCH_MS = 5_000L
        private const val NO_DATA_MS = 10_000L
        /** No-data periods answered by switching bike data on again before reconnecting. */
        private const val DEAF_REENABLES = 3
        private const val MTU_WAIT_MS = 5_000L

        /** The bridge talking to the SmartSpin2K now (main thread only): a new one waits for the old one to stop. */
        private var owner: BleFtmsBridge? = null
        /** Control point writes waiting for Bluetooth: more means it's stuck (DirConLink retries, it doesn't pile up). */
        private const val MAX_QUEUED = 8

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

        fun uuidBytes(u: UUID): ByteArray = DirConServer.uuidBytes(u)
        fun uuidAt(p: ByteArray): UUID = DirConServer.uuidAt(p)
    }
}
