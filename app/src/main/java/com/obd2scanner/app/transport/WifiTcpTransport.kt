package com.obd2scanner.app.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

data class WifiProbeResult(
    val foundHost: String? = null,
    val foundPort: Int? = null,
    val isPandaUdp: Boolean = false,
    val localWifiIp: String? = null,
    val gatewayIp: String? = null,
    val message: String
)

/**
 * Wi-Fi TCP transport for ELM327, OBDLink MX Wi-Fi, and ScanMyTesla / CANserver / ESP32 Wi-Fi adapters.
 *
 * Uses ConnectivityManager.requestNetwork() with TRANSPORT_WIFI and WITHOUT NET_CAPABILITY_INTERNET,
 * then explicitly binds the TCP socket via wifiNetwork.bindSocket(socket). This prevents Android 10+
 * from routing private IPv4 adapter traffic over IPv6 cellular (which causes ENETUNREACH).
 */
class WifiTcpTransport(
    private val context: Context?,
    val host: String = DEFAULT_HOST,
    val port: Int = DEFAULT_PORT
) : ObdTransport {

    companion object {
        const val DEFAULT_HOST = "192.168.0.10"
        const val DEFAULT_PORT = 35000

        /**
         * Acquires the active Wi-Fi Network (including no-internet adapter APs).
         * Caller must unregister the returned callback when done.
         */
        suspend fun acquireWifiNetwork(
            context: Context?,
            timeoutMs: Long = 2500L
        ): Pair<Network?, ConnectivityManager.NetworkCallback?> {
            val cm = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return null to null

            val deferred = CompletableDeferred<Network>()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (!deferred.isCompleted) deferred.complete(network)
                }
            }

            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()

            val registered = runCatching {
                cm.requestNetwork(request, callback)
                true
            }.getOrDefault(false)

            if (registered) {
                val net = withTimeoutOrNull(timeoutMs) { deferred.await() }
                if (net != null) {
                    return net to callback
                }
                runCatching { cm.unregisterNetworkCallback(callback) }
            }

            // Fallback: check activeNetwork if it is Wi-Fi
            val active = cm.activeNetwork
            if (active != null) {
                val caps = cm.getNetworkCapabilities(active)
                if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                    return active to null
                }
            }
            return null to null
        }

        /**
         * Inspects the phone's Wi-Fi network (local IP & gateway) and probes common OBD2 /
         * ScanMyTesla / OBDLink TCP ports to auto-detect the adapter's IP & port.
         */
        suspend fun probeWifiAdapter(context: Context?): WifiProbeResult = withContext(Dispatchers.IO) {
            val cm = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@withContext WifiProbeResult(message = "Connectivity service unavailable")

            val (wifiNetwork, callback) = acquireWifiNetwork(context, timeoutMs = 2500L)
            try {
                if (wifiNetwork == null) {
                    return@withContext WifiProbeResult(
                        message = "Not connected to a Wi-Fi network. Connect your phone to the adapter's Wi-Fi AP first."
                    )
                }

                val linkProps = cm.getLinkProperties(wifiNetwork)
                val localIp = linkProps?.linkAddresses
                    ?.map { it.address }
                    ?.filterIsInstance<Inet4Address>()
                    ?.firstOrNull { !it.isLoopbackAddress }
                    ?.hostAddress

                val gatewayIp = linkProps?.routes
                    ?.mapNotNull { it.gateway }
                    ?.filterIsInstance<Inet4Address>()
                    ?.firstOrNull { !it.isAnyLocalAddress && !it.isLoopbackAddress }
                    ?.hostAddress

                // 1) Probe Panda WiFi UDP (port 1338) used by S3XY Commander (S3XY_OBD) & CANserver
                val pandaHosts = LinkedHashSet<String>().apply {
                    if (!gatewayIp.isNullOrBlank()) add(gatewayIp)
                    add("192.168.4.1")
                    add("192.168.0.10")
                }
                val hello = "hello".toByteArray(Charsets.US_ASCII)
                val bye = "bye".toByteArray(Charsets.US_ASCII)
                for (pHost in pandaHosts) {
                    val pandaFound = runCatching {
                        val udp = java.net.DatagramSocket()
                        try {
                            wifiNetwork.bindSocket(udp)
                            udp.soTimeout = 900
                            val addr = InetAddress.getByName(pHost)
                            udp.send(java.net.DatagramPacket(hello, hello.size, addr, PandaWifiUdpTransport.DEFAULT_PORT))
                            val buf = ByteArray(1024)
                            val resp = java.net.DatagramPacket(buf, buf.size)
                            udp.receive(resp)
                            runCatching {
                                udp.send(java.net.DatagramPacket(bye, bye.size, addr, PandaWifiUdpTransport.DEFAULT_PORT))
                            }
                            resp.length >= PandaFrameDecoder.RECORD_SIZE
                        } finally {
                            udp.close()
                        }
                    }.getOrDefault(false)

                    if (pandaFound) {
                        return@withContext WifiProbeResult(
                            foundHost = pHost,
                            foundPort = PandaWifiUdpTransport.DEFAULT_PORT,
                            isPandaUdp = true,
                            localWifiIp = localIp,
                            gatewayIp = gatewayIp,
                            message = "Found S3XY / Panda WiFi UDP at $pHost:1338 (Phone IP: ${localIp ?: "?"})"
                        )
                    }
                }

                // 2) Probe ELM327 / OBDLink Wi-Fi TCP ports
                val candidates = LinkedHashSet<Pair<String, Int>>().apply {
                    if (!gatewayIp.isNullOrBlank()) {
                        add(gatewayIp to 35000)
                        add(gatewayIp to 23)
                        add(gatewayIp to 2000)
                    }
                    add("192.168.0.10" to 35000)
                    add("192.168.0.10" to 23)
                    add("192.168.4.1" to 35000)
                    add("192.168.4.1" to 23)
                    add("192.168.1.1" to 35000)
                }

                for ((candHost, candPort) in candidates) {
                    val reachable = runCatching {
                        val s = Socket()
                        wifiNetwork.bindSocket(s)
                        s.connect(InetSocketAddress(InetAddress.getByName(candHost), candPort), 900)
                        s.close()
                        true
                    }.getOrDefault(false)

                    if (reachable) {
                        return@withContext WifiProbeResult(
                            foundHost = candHost,
                            foundPort = candPort,
                            isPandaUdp = false,
                            localWifiIp = localIp,
                            gatewayIp = gatewayIp,
                            message = "Found Wi-Fi OBD adapter at $candHost:$candPort (Phone IP: ${localIp ?: "?"})"
                        )
                    }
                }

                WifiProbeResult(
                    foundHost = gatewayIp,
                    localWifiIp = localIp,
                    gatewayIp = gatewayIp,
                    message = buildString {
                        append("No Panda UDP (1338) or ELM327 TCP port responded on Wi-Fi")
                        if (localIp != null) append(" (Phone: $localIp")
                        if (gatewayIp != null) append(", Gateway: $gatewayIp")
                        if (localIp != null) append(")")
                        append(". If using S3XY_OBD, disable any VPN and verify ScanMyTesla support is ON.")
                    }
                )
            } finally {
                if (callback != null) {
                    runCatching { cm.unregisterNetworkCallback(callback) }
                }
            }
        }
    }

    override val type: TransportType = TransportType.WIFI_TCP
    override val displayName: String = "$host:$port"

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private var socket: Socket? = null
    private var inputStream: InputStream? = null
    private var outputStream: OutputStream? = null
    private var heldNetworkCallback: ConnectivityManager.NetworkCallback? = null

    override suspend fun connect() = withContext(Dispatchers.IO) {
        _state.value = ConnectionState.Connecting(displayName)
        var detectedGateway: String? = null
        var detectedLocalIp: String? = null
        try {
            val (wifiNetwork, callback) = acquireWifiNetwork(context, timeoutMs = 3000L)
            heldNetworkCallback = callback

            val cm = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (wifiNetwork != null && cm != null) {
                val lp = cm.getLinkProperties(wifiNetwork)
                detectedLocalIp = lp?.linkAddresses
                    ?.map { it.address }
                    ?.filterIsInstance<Inet4Address>()
                    ?.firstOrNull { !it.isLoopbackAddress }
                    ?.hostAddress
                detectedGateway = lp?.routes
                    ?.mapNotNull { it.gateway }
                    ?.filterIsInstance<Inet4Address>()
                    ?.firstOrNull { !it.isAnyLocalAddress && !it.isLoopbackAddress }
                    ?.hostAddress
            }

            val tcpSocket = Socket()
            if (wifiNetwork != null) {
                wifiNetwork.bindSocket(tcpSocket)
            }
            tcpSocket.tcpNoDelay = true
            tcpSocket.soTimeout = 4000
            tcpSocket.connect(InetSocketAddress(InetAddress.getByName(host), port), 5000)

            socket = tcpSocket
            inputStream = tcpSocket.getInputStream()
            outputStream = tcpSocket.getOutputStream()
            _state.value = ConnectionState.Connected(displayName, type)
        } catch (e: Exception) {
            closeQuietly()
            val hint = buildString {
                if (detectedGateway != null && detectedGateway != host) {
                    append(" (Your Wi-Fi gateway is $detectedGateway, phone IP is ${detectedLocalIp ?: "?"} — try $detectedGateway or tap Auto-Detect)")
                } else if (detectedLocalIp == null) {
                    append(" (Make sure your phone is connected to the adapter's Wi-Fi AP)")
                }
            }
            val msg = "Wi-Fi connection to $host:$port failed: ${e.message ?: "Unreachable"}$hint"
            _state.value = ConnectionState.Error(msg)
            throw IOException(msg, e)
        }
    }

    override suspend fun disconnect() = withContext(Dispatchers.IO) {
        closeQuietly()
        _state.value = ConnectionState.Disconnected
    }

    override suspend fun sendRaw(command: String, timeoutMs: Long): String = withContext(Dispatchers.IO) {
        val sock = socket ?: throw IOException("Wi-Fi adapter not connected")
        val out = outputStream ?: throw IOException("Wi-Fi adapter not connected")
        val input = inputStream ?: throw IOException("Wi-Fi adapter not connected")

        sock.soTimeout = timeoutMs.toInt().coerceAtLeast(1000)

        while (input.available() > 0) {
            input.read()
        }

        val payload = if (command.endsWith("\r")) command else "$command\r"
        out.write(payload.toByteArray(Charsets.US_ASCII))
        out.flush()

        val sb = StringBuilder()
        val deadline = System.currentTimeMillis() + timeoutMs
        val buffer = ByteArray(256)

        while (System.currentTimeMillis() < deadline) {
            try {
                val read = input.read(buffer)
                if (read == -1) {
                    throw IOException("Wi-Fi adapter closed connection")
                }
                if (read > 0) {
                    sb.append(String(buffer, 0, read, Charsets.US_ASCII))
                    if (sb.indexOf('>') >= 0) break
                }
            } catch (timeout: java.net.SocketTimeoutException) {
                if (sb.isNotEmpty()) break
                throw IOException("Wi-Fi timeout waiting for response to '$command'", timeout)
            }
        }

        if (sb.isEmpty()) {
            throw IOException("Empty response from Wi-Fi adapter for '$command'")
        }
        sb.toString()
    }

    private fun closeQuietly() {
        runCatching { inputStream?.close() }
        runCatching { outputStream?.close() }
        runCatching { socket?.close() }
        heldNetworkCallback?.let { cb ->
            val cm = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            runCatching { cm?.unregisterNetworkCallback(cb) }
        }
        heldNetworkCallback = null
        inputStream = null
        outputStream = null
        socket = null
    }
}
