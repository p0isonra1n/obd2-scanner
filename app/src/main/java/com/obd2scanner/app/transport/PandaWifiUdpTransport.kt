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

    fun decodeDatagram(buffer: ByteArray, length: Int): List<PandaCanFrame> {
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

            // Skip internal protocol ACK records (bus 15, id 0x006)
            if (bus == BUS_INTERNAL) continue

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
 * Streams live Tesla CAN frames in the background and exposes them through the standard
 * [ObdTransport] interface (`ATCRA <id>` + `ATMA`) so [TeslaBroadcastProtocol] works seamlessly
 * at high refresh rates without blocking.
 */
class PandaWifiUdpTransport(
    private val context: Context?,
    val host: String = DEFAULT_HOST,
    val port: Int = DEFAULT_PORT
) : ObdTransport {

    companion object {
        const val DEFAULT_HOST = "192.168.4.1"
        const val DEFAULT_PORT = 1338
        private val HELLO_BYTES = "hello".toByteArray(Charsets.US_ASCII)
        private val BYE_BYTES = "bye".toByteArray(Charsets.US_ASCII)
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
            val (wifiNetwork, callback) = WifiTcpTransport.acquireWifiNetwork(context, timeoutMs = 3000L)
            heldNetworkCallback = callback

            val udp = DatagramSocket()
            if (wifiNetwork != null) {
                wifiNetwork.bindSocket(udp)
            }
            udp.soTimeout = 700

            val addr = InetAddress.getByName(host)
            socket = udp
            targetAddress = addr
            latestFrames.clear()
            totalFramesReceived.set(0L)

            // Handshake: send "hello" and verify we receive at least one Panda UDP datagram
            val rxBuf = ByteArray(2048)
            val rxPacket = DatagramPacket(rxBuf, rxBuf.size)
            var handshakeOk = false

            for (attempt in 0 until 5) {
                udp.send(DatagramPacket(HELLO_BYTES, HELLO_BYTES.size, addr, port))
                try {
                    udp.receive(rxPacket)
                    if (rxPacket.length >= PandaFrameDecoder.RECORD_SIZE) {
                        ingestDatagram(rxBuf, rxPacket.length)
                        handshakeOk = true
                        break
                    }
                } catch (_: SocketTimeoutException) {
                    // Retry hello
                }
            }

            if (!handshakeOk) {
                throw IOException(
                    "No Panda UDP CAN stream received from $host:$port. " +
                        "Ensure 'ScanMyTesla support' is ON in S3XY Commander, your phone is on 'S3XY_OBD' Wi-Fi, and any VPN is disabled."
                )
            }

            // Start continuous RX + 3-second keepalive loops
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
                while (isActive) {
                    delay(3000L)
                    runCatching {
                        udp.send(DatagramPacket(HELLO_BYTES, HELLO_BYTES.size, addr, port))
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
                    // Return up to 5 latest CAN IDs as a quick bus preview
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
        val frames = PandaFrameDecoder.decodeDatagram(buf, len)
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
        heldNetworkCallback?.let { cb ->
            val cm = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            runCatching { cm?.unregisterNetworkCallback(cb) }
        }
        heldNetworkCallback = null
    }
}
