package com.obd2scanner.app

import com.obd2scanner.app.elm.Elm327Session
import com.obd2scanner.app.protocol.TeslaBroadcastProtocol
import com.obd2scanner.app.transport.PandaFrameDecoder
import com.obd2scanner.app.transport.PandaWifiUdpTransport
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import kotlin.concurrent.thread

class PandaWifiUdpTest {

    @Test
    fun decodesPacked16BytePandaRecordsAndSkipsInternalAck() {
        val f132 = PandaFrameDecoder.encodeFrame(
            canId = 0x132,
            bus = 0,
            data = byteArrayOf(0xE8.toByte(), 0x8F.toByte(), 0xC2.toByte(), 0x01, 0, 0, 0, 0) // 368.40V, 45.0A
        )
        val ack = PandaFrameDecoder.encodeFrame(
            canId = 0x006,
            bus = PandaFrameDecoder.BUS_INTERNAL,
            data = ByteArray(0)
        )
        val f292 = PandaFrameDecoder.encodeFrame(
            canId = 0x292,
            bus = 0,
            data = byteArrayOf(0x00, 0x40, 0x0C, 0, 0, 0, 0, 0) // UI SOC 78.4%
        )
        val combined = f132 + ack + f292
        val decoded = PandaFrameDecoder.decodeDatagram(combined, combined.size)

        assertEquals(2, decoded.size)
        assertEquals(0x132, decoded[0].canId)
        assertEquals(8, decoded[0].dlc)
        assertEquals(0x292, decoded[1].canId)
    }

    @Test
    fun pandaWifiUdpTransportHandshakesAndFeedsTeslaBroadcastProtocol() = runTest {
        val server = DatagramSocket(0)
        val serverPort = server.localPort
        server.soTimeout = 3000

        // Mock S3XY Commander / CANserver UDP responder on localhost
        val f132 = PandaFrameDecoder.encodeFrame(
            canId = 0x132,
            bus = 0,
            data = byteArrayOf(0xE8.toByte(), 0x8F.toByte(), 0xC2.toByte(), 0x01, 0, 0, 0, 0) // 368.40V, 45.0A
        )
        val f292 = PandaFrameDecoder.encodeFrame(
            canId = 0x292,
            bus = 0,
            data = byteArrayOf(0x00, 0x40, 0x0C, 0, 0, 0, 0, 0) // 78.4%
        )
        val payload = f132 + f292
        var sawEhllo = false

        val serverThread = thread(start = true) {
            try {
                val rxBuf = ByteArray(128)
                val rx = DatagramPacket(rxBuf, rxBuf.size)
                server.receive(rx)
                val msg = String(rxBuf, 0, rx.length, Charsets.US_ASCII)
                if (msg == "ehllo" || msg == "hello") {
                    sawEhllo = (msg == "ehllo")
                    server.send(DatagramPacket(payload, payload.size, rx.address, rx.port))
                }
            } catch (_: Exception) {
            } finally {
                server.close()
            }
        }

        val transport = PandaWifiUdpTransport(context = null, host = "127.0.0.1", port = serverPort)
        val session = Elm327Session()
        val info = session.attachAndInitialize(transport).getOrThrow()
        assertTrue(info.elmVersion.contains("Panda WiFi UDP"))

        val proto = TeslaBroadcastProtocol()
        val ecu = proto.ecus.first()
        val targetPids = ecu.pids.filter { it.id in setOf("tsla_132_volt", "tsla_132_curr", "tsla_292_soc") }
        val readings = proto.readBatchPids(session, ecu, targetPids).associateBy { it.pid.id }

        assertEquals(368.4, readings["tsla_132_volt"]!!.value, 0.1)
        assertEquals(45.0, readings["tsla_132_curr"]!!.value, 0.1)
        assertEquals(78.4, readings["tsla_292_soc"]!!.value, 0.1)

        session.disconnect()
        serverThread.join(2000)
        assertTrue(sawEhllo)
        assertEquals(1 + 3 * 2, PandaFrameDecoder.buildFilterPacket(listOf(0x132, 0x292)).size)
    }
}
