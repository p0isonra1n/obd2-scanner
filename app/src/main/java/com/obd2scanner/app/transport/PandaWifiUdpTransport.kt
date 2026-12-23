package com.obd2scanner.app.transport

import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class PandaCanFrame(
    val canId: Int,
    val bus: Int,
    val dlc: Int,
    val data: ByteArray
)

/**
 * Decoder for the comma.ai Panda / CANserver / Enhance S3XY Commander Wi-Fi UDP protocol (port 1338).
 *
 * Each UDP datagram contains 1..48 packed 16-byte little-endian CAN records:
 *   bytes 0..3:  u32 f1 -> standard 11-bit CAN ID = (f1 ushr 21) and 0x7FF
 *   bytes 4..7:  u32 f2 -> dlc = f2 and 0x0F, bus = (f2 ushr 4) and 0x0F
 *   bytes 8..15: 8 CAN payload bytes
 */
object PandaFrameDecoder {
    const val RECORD_SIZE = 16
    const val BUS_INTERNAL = 15
    const val ID_ACK = 0x006

    fun decodeDatagram(
        buffer: ByteArray,
        length: Int,
        includeInternalAck: Boolean = false
    ): List<PandaCanFrame> {
        if (length < RECORD_SIZE) return emptyList()
        val count = length / RECORD_SIZE
        val frames = ArrayList<PandaCanFrame>(count)
        for (i in 0 until count) {
            val base = i * RECORD_SIZE
            val f1 = readLeUInt32(buffer, base)
            val f2 = readLeUInt32(buffer, base + 4)

            val isExtended = (f1 and 0x04L) != 0L
            val canId = if (isExtended) {
                ((f1 ushr 3) and 0x1FFFFFFFL).toInt()
            } else {
                ((f1 ushr 21) and 0x7FFL).toInt()
            }
            val dlc = (f2 and 0x0FL).toInt().coerceIn(0, 8)
            val bus = ((f2 ushr 4) and 0x0FL).toInt()

            if (bus == BUS_INTERNAL && !includeInternalAck) continue

            val data = ByteArray(dlc)
            System.arraycopy(buffer, base + 8, data, 0, dlc)
            frames.add(PandaCanFrame(canId = canId, bus = bus, dlc = dlc, data = data))
        }
        return frames
    }

    fun encodeFrame(canId: Int, bus: Int, data: ByteArray): ByteArray {
        val rec = ByteArray(RECORD_SIZE)
        val dlc = data.size.coerceAtMost(8)
        val f1 = (canId.toLong() and 0x7FFL) shl 21
        val f2 = (dlc.toLong() and 0x0FL) or ((bus.toLong() and 0x0FL) shl 4)
        for (i in 0 until 4) {
            rec[i] = ((f1 ushr (8 * i)) and 0xFFL).toByte()
            rec[4 + i] = ((f2 ushr (8 * i)) and 0xFFL).toByte()
        }
        System.arraycopy(data, 0, rec, 8, dlc)
        return rec
    }

    /**
     * Builds a Panda v2 filter subscription packet: `0x0F {0xFF, id_hi, id_lo}*`.
     */
    fun buildFilterPacket(canIds: List<Int>): ByteArray {
        val out = ByteArray(1 + canIds.size * 3)
        out[0] = 0x0F
        canIds.forEachIndexed { idx, id ->
            val off = 1 + idx * 3
            out[off] = 0xFF.toByte() // any bus
            out[off + 1] = ((id shr 8) and 0xFF).toByte()
            out[off + 2] = (id and 0xFF).toByte()
        }
        return out
    }

    private fun readLeUInt32(buf: ByteArray, offset: Int): Long =
        (buf[offset].toLong() and 0xFFL) or
            ((buf[offset + 1].toLong() and 0xFFL) shl 8) or
            ((buf[offset + 2].toLong() and 0xFFL) shl 16) or
            ((buf[offset + 3].toLong() and 0xFFL) shl 24)
}

/**
 * Panda Wi-Fi UDP transport for Enhance S3XY Commander (`S3XY_OBD`), CANserver, and comma.ai Panda
 * on UDP port 1338 (default `192.168.4.1:1338`).
 *
 * Uses Android's `WifiNetworkSpecifier` (when not already on `192.168.4.x`) so Android connects to
 * `S3XY_OBD` cleanly without dropping the no-internet AP, then speaks the Panda v2 (`ehllo` +
 * `0x18`/`0x0F` filter subscription) and v1 (`hello`) protocol over UDP port 1338.
 */
class PandaWifiUdpTransport(
    private val context: Context?,
    val host: String = DEFAULT_HOST,
    val port: Int = DEFAULT_PORT,
    val wifiSsid: String? = DEFAULT_SSID,
    val wifiPassword: String? = DEFAULT_PASSWORD
) : ObdTransport {

    companion object {
        const val DEFAULT_HOST = "192.168.4.1"
        const val DEFAULT_PORT = 1338
        const val DEFAULT_SSID = "S3XY_OBD"
        const val DEFAULT_PASSWORD = "12345678"

        private val EHLLO_BYTES = "ehllo".toByteArray(Charsets.US_ASCII)
        private val HELLO_BYTES = "hello".toByteArray(Charsets.US_ASCII)
        private val CLEAR_FILTERS_BYTES = byteArrayOf(0x18)
        private val STREAM_ALL_BYTES = byteArrayOf(0x0C)
        private val BYE_BYTES = "bye".toByteArray(Charsets.US_ASCII)

        // Core Tesla Model 3/Y/S/X broadcast CAN IDs decoded by TeslaBroadcastProtocol
        val TESLA_SUBSCRIBED_IDS = listOf(
            0x132, // HV Battery Voltage & Current
            0x292, // BMS SOC Status
            0x352, // BMS Energy Status (Full / Remaining kWh)
            0x332, // Cell Min/Max Voltage & Temp
            0x257, // Vehicle Speed
            0x266, // Rear Inverter Power
            0x2E5, // Front Inverter Power (AWD)
            0x3B6  // Odometer
        )
    }

    override val type: TransportType = TransportType.WIFI_TCP
    override val displayName: String = "Panda WiFi ($host:$port)"

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private var socket: DatagramSocket? = null
    private var targetAddress: InetAddress? = null
    private var heldNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var ioScope: CoroutineScope? = null
    private var rxJob: Job? = null
    private var keepaliveJob: Job? = null

    private val latestFrames = ConcurrentHashMap<Int, ByteArray>()
    private val totalFramesReceived = AtomicLong(0L)
    @Volatile
    private var rxFilterCanId: Int? = null

    override suspend fun connect() = withContext(Dispatchers.IO) {
        _state.value = ConnectionState.Connecting(displayName)
        try {
            val expectedSubnet = if (host.startsWith("192.168.4.")) "192.168.4." else null
            val (wifiNetwork, callback) = WifiTcpTransport.acquireWifiNetwork(
                context = context,
                timeoutMs = 3500L,
                ssid = if (host == DEFAULT_HOST) wifiSsid else null,
                password = if (host == DEFAULT_HOST) wifiPassword else null,
                expectedSubnetPrefix = expectedSubnet
            )
            heldNetworkCallback = callback

            if (context != null && wifiNetwork == null) {
                throw IOException(
                    "Could not join $wifiSsid Wi-Fi. Make sure Wi-Fi is ON, 'ScanMyTesla support' is enabled in S3XY Commander, and approve the Android Wi-Fi dialog."
                )
            }

            val udp = DatagramSocket()
            if (wifiNetwork != null) {
                wifiNetwork.bindSocket(udp)
            }
            udp.soTimeout = 900

            val addr = InetAddress.getByName(host)
            socket = udp
            targetAddress = addr
            latestFrames.clear()
            totalFramesReceived.set(0L)

            val filterPacket = PandaFrameDecoder.buildFilterPacket(TESLA_SUBSCRIBED_IDS)

            // Handshake: send Panda v2 ("ehllo" + filter subscribe) and also v1 ("hello") fallback
            val rxBuf = ByteArray(2048)
            val rxPacket = DatagramPacket(rxBuf, rxBuf.size)
            var handshakeOk = false

            for (attempt in 0 until 6) {
                // Panda v2 (S3XY Commander / CANserver v2): ehllo + clear + subscribe our Tesla CAN IDs
                udp.send(DatagramPacket(EHLLO_BYTES, EHLLO_BYTES.size, addr, port))
                udp.send(DatagramPacket(CLEAR_FILTERS_BYTES, CLEAR_FILTERS_BYTES.size, addr, port))
                udp.send(DatagramPacket(filterPacket, filterPacket.size, addr, port))
                if (attempt >= 2) {
                    // Fallback: also try v1 "hello" + stream-all 0x0C for older Panda servers
                    udp.send(DatagramPacket(STREAM_ALL_BYTES, STREAM_ALL_BYTES.size, addr, port))
                    udp.send(DatagramPacket(HELLO_BYTES, HELLO_BYTES.size, addr, port))
                }
                try {
                    udp.receive(rxPacket)
                    if (rxPacket.length >= PandaFrameDecoder.RECORD_SIZE) {
                        ingestDatagram(rxBuf, rxPacket.length)
                        handshakeOk = true
                        break
                    }
                } catch (_: SocketTimeoutException) {
                    // Retry handshake
                }
            }

            if (!handshakeOk) {
                throw IOException(
                    "No Panda UDP response from $host:$port. Check that 'ScanMyTesla support' is ON in S3XY Commander, the car is awake, and any VPN (shield icon) is disabled."
                )
            }

            // Start continuous RX + 2.5-second keepalive loops
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            ioScope = scope

            rxJob = scope.launch {
                val buf = ByteArray(2048)
                val pkt = DatagramPacket(buf, buf.size)
                while (isActive) {
                    try {
                        udp.receive(pkt)
                        if (pkt.length >= PandaFrameDecoder.RECORD_SIZE) {
                            ingestDatagram(buf, pkt.length)
                        }
                    } catch (_: SocketTimeoutException) {
                        // Normal receive poll timeout
                    } catch (_: Exception) {
                        break
                    }
                }
            }

            keepaliveJob = scope.launch {
                var tick = 0
                while (isActive) {
                    delay(2500L)
                    tick++
                    runCatching {
                        udp.send(DatagramPacket(EHLLO_BYTES, EHLLO_BYTES.size, addr, port))
                        if (tick % 4 == 0) {
                            udp.send(DatagramPacket(filterPacket, filterPacket.size, addr, port))
                        }
                    }
                }
            }

            _state.value = ConnectionState.Connected(displayName, type)
        } catch (e: Exception) {
            closeQuietly()
            val msg = "Panda Wi-Fi ($host:$port) failed: ${e.message ?: "Unreachable"}"
            _state.value = ConnectionState.Error(msg)
            throw IOException(msg, e)
        }
    }

    override suspend fun disconnect() = withContext(Dispatchers.IO) {
        val udp = socket
        val addr = targetAddress
        if (udp != null && addr != null && !udp.isClosed) {
            runCatching {
                udp.send(DatagramPacket(BYE_BYTES, BYE_BYTES.size, addr, port))
            }
        }
        closeQuietly()
        _state.value = ConnectionState.Disconnected
    }

    override suspend fun sendRaw(command: String, timeoutMs: Long): String {
        val compact = command.trim().replace(" ", "").uppercase()
        val response = when {
            compact.isEmpty() -> "OK"
            compact == "ATZ" || compact == "ATI" -> "Panda WiFi UDP (S3XY / CANserver)"
            compact == "ATDP" -> "Tesla CAN 500k (Panda UDP :$port • ${latestFrames.size} IDs)"
            compact == "ATDPN" -> "A6"
            compact == "ATRV" -> {
                val f132 = latestFrames[0x132]
                if (f132 != null && f132.size >= 2) {
                    val v = (((f132[1].toInt() and 0xFF) shl 8) or (f132[0].toInt() and 0xFF)) * 0.01
                    String.format("%.1fV HV", v)
                } else {
                    "${totalFramesReceived.get()} frames"
                }
            }
            compact.startsWith("ATCRA") -> {
                val idHex = compact.removePrefix("ATCRA")
                rxFilterCanId = idHex.toIntOrNull(16)
                "OK"
            }
            compact == "ATMA" -> {
                val id = rxFilterCanId
                if (id != null) {
                    val data = latestFrames[id]
                    if (data != null) {
                        val hexData = data.joinToString("") { "%02X".format(it.toInt() and 0xFF) }
                        "%03X%s".format(id, hexData)
                    } else {
                        "NO DATA"
                    }
                } else {
                    latestFrames.entries.take(5).joinToString("\r") { (cid, bytes) ->
                        val hexData = bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }
                        "%03X %s".format(cid, hexData)
                    }.ifBlank { "NO DATA" }
                }
            }
            compact.startsWith("AT") -> "OK"
            else -> "NO DATA"
        }
        return "$response\r\r>"
    }

    private fun ingestDatagram(buf: ByteArray, len: Int) {
        val frames = PandaFrameDecoder.decodeDatagram(buf, len, includeInternalAck = false)
        for (f in frames) {
            latestFrames[f.canId] = f.data
            totalFramesReceived.incrementAndGet()
        }
    }

    private fun closeQuietly() {
        rxJob?.cancel()
        keepaliveJob?.cancel()
        ioScope?.cancel()
        rxJob = null
        keepaliveJob = null
        ioScope = null
        runCatching { socket?.close() }
        socket = null
        targetAddress = null
        WifiTcpTransport.releaseWifiNetwork(context, heldNetworkCallback)
        heldNetworkCallback = null
    }
}
