package com.madooroy.gregario.trainer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * The real [DirConLink] against [DirConServer] (the DirCon half of the Bluetooth bridge), with a stand-in SmartSpin2K
 * behind it: what the link sees over Bluetooth, minus Android's Bluetooth calls.
 *
 * The stand-in answers on its own "main" thread, as the bridge's Bluetooth callbacks do; the server must never write
 * its socket there (Fable review, Nov 30: Android throws NetworkOnMainThreadException, and the first control point
 * reply would have crashed Gregario).
 */
class DirConServerTest {
    private fun clock() = System.nanoTime() / 1_000_000

    private fun waitFor(ms: Long = 3_000, ok: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { if (ok()) return true; Thread.sleep(20) }
        return ok()
    }

    private fun freePort() = ServerSocket(0).use { it.localPort }

    /** A SmartSpin2K over Bluetooth, as the bridge sees it: writes answered on "main", bike data notified. */
    private class Ss2k {
        val main = Executors.newSingleThreadExecutor { Thread(it, "fake-main").apply { isDaemon = true } }
        val commands = CopyOnWriteArrayList<String>()
        val socketWriteThreads = CopyOnWriteArrayList<String>()
        @Volatile var quiet = false
        @Volatile var answers = true
        lateinit var server: DirConServer
        private val known = setOf(DirConLink.INDOOR_BIKE_DATA, DirConLink.CONTROL_POINT, DirConLink.MACHINE_STATUS, DirConLink.HEART_RATE)

        fun open(port: Int) {
            server = DirConServer(port, log = {}, knows = { it in known },
                onWrite = { uuid, data, reply ->
                    main.execute {
                        if (!answers) return@execute   // a Bluetooth write that never finishes
                        val op = data[0].toInt() and 0xff
                        commands += data.joinToString(" ") { "%02x".format(it) }
                        reply(true)   // on "main", like finishOp
                        if (uuid == DirConLink.CONTROL_POINT)
                            server.notify(DirConLink.CONTROL_POINT, byteArrayOf(0x80.toByte(), op.toByte(), 0x01))
                    }
                },
                onSocketWrite = { socketWriteThreads += it.name })
            assertTrue(server.open())
            Thread {
                while (true) {
                    val b = ByteBuffer.allocate(11).order(ByteOrder.LITTLE_ENDIAN)
                    b.putShort((0x0004 or 0x0020 or 0x0040).toShort()).putShort(3000).putShort(170).putShort(40).putShort(150)
                    if (!quiet) main.execute { server.notify(DirConLink.INDOOR_BIKE_DATA, b.array()) }
                    Thread.sleep(50)
                }
            }.apply { isDaemon = true }.start()
        }
    }

    private fun ss2kLink(port: Int) = DirConLink("127.0.0.1", port, ::clock, retryMs = 100, name = "SmartSpin2K",
        handBackCommand = byteArrayOf(0x11, 0, 0, 0, 0, 0, 0), holdsAfterDisconnect = true, holdsThroughStops = true,
        followsShifts = true, readTimeoutMs = DirConLink.NO_READ_TIMEOUT).also {
        it.start(); assertTrue("connected", waitFor { it.connected && it.freshSample() != null })
    }

    @Test fun ergGoesThroughAndNoSocketIsWrittenOnTheBluetoothThread() {
        val port = freePort(); val bike = Ss2k().apply { open(port) }
        val link = ss2kLink(port)
        try {
            assertEquals(150f, link.freshSample()!!.power)
            assertTrue(link.setErg(200))
            assertTrue("control + target: ${bike.commands}", waitFor { bike.commands.toList() == listOf("00", "05 c8 00") })
            assertTrue(waitFor { link.status()!!.erg && link.status()!!.targetWatts == 200 })
            assertTrue(bike.socketWriteThreads.isNotEmpty())
            assertTrue("socket writes on: ${bike.socketWriteThreads.toSet()}", bike.socketWriteThreads.all { it == "gregario-ble-write" })
        } finally { link.stop(); bike.server.shutdown() }
    }

    /** Nov 30: an idle SS2K sends nothing over Bluetooth; the link stays up through the quiet. */
    @Test fun aQuietBikeStaysConnected() {
        val port = freePort(); val bike = Ss2k().apply { open(port) }
        val link = ss2kLink(port)
        try {
            bike.quiet = true
            Thread.sleep(1_500)
            assertTrue(link.connected)
        } finally { link.stop(); bike.server.shutdown() }
    }

    /** Bluetooth lost (the bridge closes its port): the link knows at once, owes the hand-back, and restores the target. */
    @Test fun aLostBikeIsNoticedAtOnceAndTheTargetComesBack() {
        val port = freePort(); val bike = Ss2k().apply { open(port) }
        val link = ss2kLink(port)
        try {
            assertTrue(link.setErg(200))
            assertTrue(waitFor { bike.commands.contains("05 c8 00") })
            bike.server.close()
            assertTrue("noticed", waitFor(1_000) { !link.connected })
            bike.commands.clear()
            assertTrue("reopened", waitFor { bike.server.open() })
            assertTrue("reconnected", waitFor { link.connected })
            // The SS2K held 200 W through the drop: restored, never handed back to neutral in between.
            assertTrue("restored: ${bike.commands}", waitFor { bike.commands.contains("05 c8 00") })
            assertFalse(bike.commands.any { it.startsWith("11") })
        } finally { link.stop(); bike.server.shutdown() }
    }

    /** Stopping hands the SmartSpin2K back through the bridge. */
    @Test fun stoppingHandsTheBikeBack() {
        val port = freePort(); val bike = Ss2k().apply { open(port) }
        val link = ss2kLink(port)
        try {
            assertTrue(link.setErg(200))
            assertTrue(waitFor { bike.commands.contains("05 c8 00") })
            link.stop()
            assertTrue("handed back: ${bike.commands}", waitFor { bike.commands.any { it.startsWith("11") } })
        } finally { bike.server.shutdown() }
    }

    /** A second client takes over; replies meant for the first one go nowhere. */
    @Test fun aNewClientReplacesTheOld() {
        val port = freePort(); val bike = Ss2k().apply { open(port) }
        val first = Socket("127.0.0.1", port).apply { soTimeout = 2_000 }
        try {
            assertTrue(waitFor { bike.server.hasClient })
            val link = ss2kLink(port)
            try {
                // Bike data reaches it until it's replaced; then the end of its stream.
                assertTrue("old client closed", runCatching { val i = first.getInputStream(); while (i.read() != -1) {}; true }.getOrDefault(false))
                assertTrue(link.setErg(180))
                assertTrue(waitFor { bike.commands.contains("05 b4 00") })
            } finally { link.stop() }
        } finally { runCatching { first.close() }; bike.server.shutdown() }
    }

    /** Codex review: the bridge stopped and started again (Bluetooth chosen, left, chosen again) still answers. */
    @Test fun aServerShutDownAndOpenedAgainStillAnswers() {
        val port = freePort(); val bike = Ss2k().apply { open(port) }
        bike.server.shutdown()
        Thread.sleep(50)   // reopened while the old writer may still be on its way out
        assertTrue("reopened", waitFor { bike.server.open() })
        val link = ss2kLink(port)
        try {
            assertTrue(link.setErg(210))
            assertTrue("through: ${bike.commands}", waitFor { bike.commands.contains("05 d2 00") })
            assertTrue(waitFor { link.status()!!.erg })
            Thread.sleep(400)   // past the old writer's last poll: still exactly one writer answering
            assertTrue(link.setErg(220))
            assertTrue(waitFor { bike.commands.contains("05 dc 00") })
        } finally { link.stop(); bike.server.shutdown() }
    }

    @Test fun anUnknownCharacteristicIsRefused() {
        val port = freePort(); val bike = Ss2k().apply { open(port) }
        Socket("127.0.0.1", port).use { s ->
            val uuid = DirConServer.uuidBytes(UUID.fromString("00002a00-0000-1000-8000-00805f9b34fb"))
            s.getOutputStream().write(byteArrayOf(1, 5, 7, 0, 0, 17) + uuid + byteArrayOf(1))
            // Bike data comes too: read up to the answer.
            val input = java.io.DataInputStream(s.getInputStream())
            val h = ByteArray(6)
            while (true) {
                input.readFully(h)
                input.readFully(ByteArray(((h[4].toInt() and 0xff) shl 8) or (h[5].toInt() and 0xff)))
                if (h[1].toInt() == 5) break
            }
            assertEquals(7, h[2].toInt()); assertEquals(3, h[3].toInt())
        }
        bike.server.shutdown()
    }
}
