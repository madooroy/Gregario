package com.madooroy.gregario.trainer

import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue

/**
 * The DirCon half of [BleFtmsBridge]: a DirCon server on this tablet (127.0.0.1:[port]) for one client, Gregario's own
 * [DirConLink].
 *
 * Plain JVM, so the real [DirConLink] is unit-tested against it. Every socket write goes through one writer thread:
 * [notify] and the write replies are called from Android's main thread (Bluetooth callbacks), where any socket use
 * throws NetworkOnMainThreadException, loopback included (Fable review, Nov 30: the first control point reply would
 * have crashed Gregario, the same crash as the Nov 24 ride).
 *
 * - [knows]: whether the bike has this characteristic (enables are answered from it; all are on already).
 * - [onWrite]: a control point write for the bike; call the reply with the bike's answer (true = written) from any
 *   thread. A reply for a client that has since been replaced is dropped: the new client gets the answers to its own
 *   writes, and [DirConLink] takes a control point answer only for the op it sent (Codex review, Nov 30).
 */
class DirConServer(
    val port: Int,
    private val log: (String) -> Unit,
    private val knows: (UUID) -> Boolean,
    private val onWrite: (UUID, ByteArray, (Boolean) -> Unit) -> Unit,
    /** Tests only: told which thread each socket write runs on. */
    private val onSocketWrite: (Thread) -> Unit = {},
) {
    @Volatile private var server: ServerSocket? = null
    @Volatile private var client: Socket? = null
    private val lock = Any()

    /** One message for one client: dropped if that client has gone by the time it's written. */
    private class Out(val to: Socket, val bytes: ByteArray)
    private val queue = LinkedBlockingQueue<Out>()
    @Volatile private var writer: Thread? = null

    val isOpen: Boolean get() = server != null
    val hasClient: Boolean get() = client != null

    /** Opens the port; false if it's taken (the bridge being replaced may still hold it): try again later. */
    fun open(): Boolean {
        synchronized(lock) {
            if (server != null) return true
            val s = try {
                ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 1) }
            } catch (e: IOException) {
                log("Bluetooth bridge: port $port: ${e.message}")
                return false
            }
            server = s
            // A writer for this server's life: started here, ended by [shutdown] (Codex review: one torn down and
            // reopened under no lock could leave replies with nobody to write them).
            // Named the writer before it starts, or it could look, see another, and end at once.
            if (writer == null) Thread({ writeLoop() }, "gregario-ble-write").also { w -> w.isDaemon = true; writer = w; w.start() }
            Thread({ accept(s) }, "gregario-ble-accept").apply { isDaemon = true }.start()
            return true
        }
    }

    /** Closes the port and the client (the link then sees its connection lost at once). */
    fun close() {
        val s: ServerSocket?; val c: Socket?
        synchronized(lock) { s = server; c = client; server = null; client = null }
        // Closing a socket is no network use, but do it off the caller's thread anyway: it can block on a busy write.
        if (s != null || c != null) Thread({ runCatching { s?.close() }; runCatching { c?.close() } }, "gregario-ble-close")
            .apply { isDaemon = true }.start()
        queue.clear()
    }

    /** Stops for good: closes and ends the writer thread. */
    fun shutdown() {
        close()
        synchronized(lock) { writer = null }   // the old writer sees it and ends within [WRITER_POLL_MS]
    }

    /** A bike notification for the client (none connected: dropped). */
    fun notify(uuid: UUID, data: ByteArray) {
        val c = client ?: return
        enqueue(c, MSG_NOTIFICATION, 0, 0, uuidBytes(uuid) + data)
    }

    private fun accept(s: ServerSocket) {
        while (!s.isClosed) {
            val c = try { s.accept() } catch (_: IOException) { return }
            runCatching { c.tcpNoDelay = true }
            val old: Socket?
            synchronized(lock) {
                // Closed while accepting: this client belongs to nobody.
                if (server !== s) { runCatching { c.close() }; return }
                old = client; client = c
            }
            runCatching { old?.close() }
            Thread({ serve(c) }, "gregario-ble-dircon").apply { isDaemon = true }.start()
        }
    }

    /** The client's messages: notification requests (all on already) and control point writes. */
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
                if (length < 16) { enqueue(c, id, seq, ERR_INVALID, ByteArray(0)); continue }
                val uuid = uuidAt(payload)
                when (id) {
                    MSG_ENABLE_NOTIFICATIONS -> enqueue(c, id, seq, if (knows(uuid)) 0 else ERR_NOT_FOUND, payload.copyOf(16))
                    MSG_WRITE -> onWrite(uuid, payload.copyOfRange(16, length)) { ok ->
                        enqueue(c, MSG_WRITE, seq, if (ok) 0 else ERR_NOT_FOUND, uuidBytes(uuid))
                    }
                    else -> enqueue(c, id, seq, ERR_UNKNOWN, ByteArray(0))
                }
            }
        } catch (_: IOException) {
        } finally {
            synchronized(lock) { if (client === c) client = null }
            runCatching { c.close() }
        }
    }

    private fun enqueue(to: Socket, id: Int, seq: Int, code: Int, payload: ByteArray) {
        val msg = ByteArray(6 + payload.size)
        msg[0] = 1; msg[1] = id.toByte(); msg[2] = seq.toByte(); msg[3] = code.toByte()
        msg[4] = (payload.size shr 8).toByte(); msg[5] = payload.size.toByte()
        payload.copyInto(msg, 6)
        queue.offer(Out(to, msg))
    }

    /**
     * Writes until this thread is no longer the server's writer. Never interrupted (a write cut off mid-message would
     * corrupt the stream); writes are serialized under [writeLock], so a writer on its way out and a new one never interleave.
     */
    private fun writeLoop() {
        val me = Thread.currentThread()
        while (writer === me) {
            val m = try { queue.poll(WRITER_POLL_MS, java.util.concurrent.TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { return } ?: continue
            synchronized(writeLock) {
                if (m.to !== client) return@synchronized   // replaced or gone: its messages go nowhere
                onSocketWrite(me)
                try { m.to.getOutputStream().apply { write(m.bytes); flush() } }
                catch (_: IOException) { synchronized(lock) { if (client === m.to) client = null }; runCatching { m.to.close() } }
            }
        }
    }
    private val writeLock = Any()

    companion object {
        private const val MSG_WRITE = 0x04
        private const val MSG_ENABLE_NOTIFICATIONS = 0x05
        private const val MSG_NOTIFICATION = 0x06
        private const val ERR_UNKNOWN = 0x01
        private const val ERR_NOT_FOUND = 0x03
        private const val ERR_INVALID = 0x05
        private const val WRITER_POLL_MS = 250L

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
