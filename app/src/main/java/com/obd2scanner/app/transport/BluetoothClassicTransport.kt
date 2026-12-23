package com.obd2scanner.app.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Bluetooth Classic SPP (RFCOMM) transport for standard ELM327 / OBDLink MX / vLinker FD adapters.
 */
class BluetoothClassicTransport(
    private val bluetoothAdapter: BluetoothAdapter?,
    private val deviceAddress: String,
    private val deviceName: String
) : ObdTransport {

    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }

    override val type: TransportType = TransportType.BLUETOOTH_CLASSIC
    override val displayName: String = deviceName.ifBlank { deviceAddress }

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private var socket: BluetoothSocket? = null
    private var inputStream: InputStream? = null
    private var outputStream: OutputStream? = null

    @SuppressLint("MissingPermission")
    override suspend fun connect() = withContext(Dispatchers.IO) {
        if (bluetoothAdapter == null) {
            val msg = "Bluetooth is not supported on this device"
            _state.value = ConnectionState.Error(msg)
            throw IOException(msg)
        }
        if (!bluetoothAdapter.isEnabled) {
            val msg = "Bluetooth is turned off"
            _state.value = ConnectionState.Error(msg)
            throw IOException(msg)
        }

        _state.value = ConnectionState.Connecting(displayName)
        try {
            if (bluetoothAdapter.isDiscovering) {
                bluetoothAdapter.cancelDiscovery()
            }
            val device: BluetoothDevice = bluetoothAdapter.getRemoteDevice(deviceAddress)
            val btSocket = openRfcommSocket(device)
            socket = btSocket
            inputStream = btSocket.inputStream
            outputStream = btSocket.outputStream
            _state.value = ConnectionState.Connected(displayName, type)
        } catch (e: Exception) {
            closeQuietly()
            val msg = "Bluetooth Classic connection failed: ${e.message ?: "Unable to connect"}"
            _state.value = ConnectionState.Error(msg)
            throw IOException(msg, e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun openRfcommSocket(device: BluetoothDevice): BluetoothSocket {
        // Primary: standard insecure/secure SPP socket
        return try {
            val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
            s.connect()
            s
        } catch (primaryError: Exception) {
            // Fallback 1: insecure RFCOMM (helps with some ELM327 v1.5/v2.1 clones)
            try {
                val insecure = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
                insecure.connect()
                insecure
            } catch (insecureError: Exception) {
                // Fallback 2: direct channel 1 via reflection (classic Android SPP workaround)
                val fallbackMethod = device.javaClass.getMethod(
                    "createRfcommSocket",
                    Int::class.javaPrimitiveType
                )
                val fallbackSocket = fallbackMethod.invoke(device, 1) as BluetoothSocket
                fallbackSocket.connect()
                fallbackSocket
            }
        }
    }

    override suspend fun disconnect() = withContext(Dispatchers.IO) {
        closeQuietly()
        _state.value = ConnectionState.Disconnected
    }

    override suspend fun sendRaw(command: String, timeoutMs: Long): String = withContext(Dispatchers.IO) {
        val out = outputStream ?: throw IOException("Not connected to Bluetooth Classic adapter")
        val input = inputStream ?: throw IOException("Not connected to Bluetooth Classic adapter")

        // Drain any stale unread bytes before issuing a new command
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
            if (input.available() > 0) {
                val read = input.read(buffer)
                if (read > 0) {
                    val chunk = String(buffer, 0, read, Charsets.US_ASCII)
                    sb.append(chunk)
                    if (sb.indexOf('>') >= 0) {
                        break
                    }
                }
            } else {
                Thread.sleep(10)
            }
        }

        if (sb.isEmpty()) {
            throw IOException("Timeout waiting for ELM327 response to '$command'")
        }
        sb.toString()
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
