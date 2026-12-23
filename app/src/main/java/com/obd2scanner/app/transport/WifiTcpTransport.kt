package com.obd2scanner.app.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Wi-Fi TCP transport for ELM327 Wi-Fi adapters (typically 192.168.0.10:35000).
 * Uses the active Wi-Fi Network's SocketFactory when available so Android routes traffic
 * to the adapter AP even when the adapter Wi-Fi has no internet access and cellular is active.
 */
class WifiTcpTransport(
    private val context: Context?,
    val host: String = DEFAULT_HOST,
    val port: Int = DEFAULT_PORT
) : ObdTransport {

    companion object {
        const val DEFAULT_HOST = "192.168.0.10"
        const val DEFAULT_PORT = 35000
    }

    override val type: TransportType = TransportType.WIFI_TCP
    override val displayName: String = "$host:$port"

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private var socket: Socket? = null
    private var inputStream: InputStream? = null
    private var outputStream: OutputStream? = null

    override suspend fun connect() = withContext(Dispatchers.IO) {
        _state.value = ConnectionState.Connecting(displayName)
        try {
            val wifiNetwork = findWifiNetwork()
            val tcpSocket = wifiNetwork?.socketFactory?.createSocket() ?: Socket()
            tcpSocket.tcpNoDelay = true
            tcpSocket.soTimeout = 4000
            tcpSocket.connect(InetSocketAddress(host, port), 5000)

            socket = tcpSocket
            inputStream = tcpSocket.getInputStream()
            outputStream = tcpSocket.getOutputStream()
            _state.value = ConnectionState.Connected(displayName, type)
        } catch (e: Exception) {
            closeQuietly()
            val msg = "Wi-Fi connection to $host:$port failed: ${e.message ?: "Unreachable"}"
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

    private fun findWifiNetwork(): Network? {
        val cm = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null
        return cm.allNetworks.firstOrNull { network ->
            val caps = cm.getNetworkCapabilities(network)
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    private fun closeQuietly() {
        runCatching { inputStream?.close() }
        runCatching { outputStream?.close() }
        runCatching { socket?.close() }
        inputStream = null
        outputStream = null
        socket = null
    }
}
