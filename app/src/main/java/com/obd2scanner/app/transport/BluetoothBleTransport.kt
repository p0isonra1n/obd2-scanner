package com.obd2scanner.app.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.UUID

/**
 * Bluetooth Low Energy (BLE) GATT transport supporting common ELM327 BLE profiles:
 * - FFF0 (Veepeak, Vgate iCar Pro, generic BLE ELM327): FFF1 notify, FFF2 write
 * - FFE0 (HM-10 / generic serial): FFE1 notify + write
 * - 18F0 (OBDLink CX / vLinker MC+): 2AF0 notify, 2AF1 write
 * - Nordic UART Service (NUS): 6E400001 -> 6E400002 write, 6E400003 notify
 * - Plus automatic discovery fallback for any writable + notifiable characteristic pair.
 */
class BluetoothBleTransport(
    private val context: Context,
    private val bluetoothAdapter: BluetoothAdapter?,
    private val deviceAddress: String,
    private val deviceName: String
) : ObdTransport {

    companion object {
        private val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private data class GattProfile(
            val serviceUuid: UUID,
            val notifyUuid: UUID,
            val writeUuid: UUID
        )

        private val KNOWN_PROFILES = listOf(
            // Veepeak / Vgate iCar Pro / Generic BLE ELM327
            GattProfile(
                serviceUuid = UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb"),
                notifyUuid = UUID.fromString("0000fff1-0000-1000-8000-00805f9b34fb"),
                writeUuid = UUID.fromString("0000fff2-0000-1000-8000-00805f9b34fb")
            ),
            // OBDLink CX / vLinker BLE
            GattProfile(
                serviceUuid = UUID.fromString("000018f0-0000-1000-8000-00805f9b34fb"),
                notifyUuid = UUID.fromString("00002af0-0000-1000-8000-00805f9b34fb"),
                writeUuid = UUID.fromString("00002af1-0000-1000-8000-00805f9b34fb")
            ),
            // HM-10 / Single-characteristic serial
            GattProfile(
                serviceUuid = UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb"),
                notifyUuid = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb"),
                writeUuid = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")
            ),
            // Nordic UART Service (NUS)
            GattProfile(
                serviceUuid = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e"),
                notifyUuid = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e"),
                writeUuid = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
            )
        )
    }

    override val type: TransportType = TransportType.BLUETOOTH_BLE
    override val displayName: String = deviceName.ifBlank { deviceAddress }

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private var gatt: BluetoothGatt? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null
    private var notifyCharacteristic: BluetoothGattCharacteristic? = null
    private var negotiatedMtu: Int = 20

    private var connectDeferred: CompletableDeferred<Unit>? = null
    private var descriptorDeferred: CompletableDeferred<Unit>? = null
    private var writeDeferred: CompletableDeferred<Unit>? = null
    private val rxChannel = Channel<String>(capacity = Channel.UNLIMITED)

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_DISCONNECTED) {
                connectDeferred?.completeExceptionally(
                    IOException("BLE GATT connection error (status=$status)")
                )
                _state.value = ConnectionState.Error("BLE disconnected (status=$status)")
                closeGatt()
                return
            }

            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    // Request larger MTU for faster multi-frame ISO-TP transfers
                    g.requestMtu(512)
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    connectDeferred?.completeExceptionally(IOException("BLE adapter disconnected"))
                    _state.value = ConnectionState.Disconnected
                    closeGatt()
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS && mtu > 23) {
                negotiatedMtu = mtu - 3
            }
            g.discoverServices()
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                connectDeferred?.completeExceptionally(
                    IOException("Failed to discover BLE services (status=$status)")
                )
                return
            }

            val pair = resolveCharacteristics(g)
            if (pair == null) {
                connectDeferred?.completeExceptionally(
                    IOException("No compatible BLE serial/ELM327 GATT service found on $displayName")
                )
                return
            }

            notifyCharacteristic = pair.first
            writeCharacteristic = pair.second

            val notifyOk = g.setCharacteristicNotification(pair.first, true)
            if (!notifyOk) {
                connectDeferred?.completeExceptionally(IOException("Unable to enable BLE notifications"))
                return
            }

            val cccd = pair.first.getDescriptor(CCCD_UUID)
            if (cccd != null) {
                val enableValue = if (
                    (pair.first.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                ) {
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                } else {
                    BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                }
                writeDescriptorCompat(g, cccd, enableValue)
            } else {
                connectDeferred?.complete(Unit)
            }
        }

        override fun onDescriptorWrite(
            g: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (descriptor.uuid == CCCD_UUID) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    descriptorDeferred?.complete(Unit)
                    connectDeferred?.complete(Unit)
                } else {
                    val err = IOException("Failed to subscribe to BLE notifications (status=$status)")
                    descriptorDeferred?.completeExceptionally(err)
                    connectDeferred?.completeExceptionally(err)
                }
            }
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                writeDeferred?.complete(Unit)
            } else {
                writeDeferred?.completeExceptionally(IOException("BLE write failed (status=$status)"))
            }
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            rxChannel.trySend(String(value, Charsets.US_ASCII))
        }

        @Deprecated("Deprecated in API 33, kept for Android 8-12 compatibility")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            @Suppress("DEPRECATION")
            val bytes = characteristic.value ?: return
            rxChannel.trySend(String(bytes, Charsets.US_ASCII))
        }
    }

    @SuppressLint("MissingPermission")
    override suspend fun connect() = withContext(Dispatchers.IO) {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) {
            val msg = "Bluetooth is unavailable or disabled"
            _state.value = ConnectionState.Error(msg)
            throw IOException(msg)
        }

        _state.value = ConnectionState.Connecting(displayName)
        val deferred = CompletableDeferred<Unit>()
        connectDeferred = deferred

        try {
            val device: BluetoothDevice = bluetoothAdapter.getRemoteDevice(deviceAddress)
            gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            withTimeout(12_000L) {
                deferred.await()
            }
            _state.value = ConnectionState.Connected(displayName, type)
        } catch (e: Exception) {
            closeGatt()
            val msg = "BLE connection failed: ${e.message ?: "Timeout"}"
            _state.value = ConnectionState.Error(msg)
            throw IOException(msg, e)
        }
    }

    @SuppressLint("MissingPermission")
    override suspend fun disconnect() = withContext(Dispatchers.IO) {
        closeGatt()
        _state.value = ConnectionState.Disconnected
    }

    @SuppressLint("MissingPermission")
    override suspend fun sendRaw(command: String, timeoutMs: Long): String = withContext(Dispatchers.IO) {
        val g = gatt ?: throw IOException("BLE adapter not connected")
        val wChar = writeCharacteristic ?: throw IOException("BLE write characteristic unavailable")

        // Drain stale chunks
        while (rxChannel.tryReceive().isSuccess) { /* discard */ }

        val payload = (if (command.endsWith("\r")) command else "$command\r")
            .toByteArray(Charsets.US_ASCII)

        // Chunk payload by negotiated MTU
        val chunkSize = negotiatedMtu.coerceAtLeast(20)
        var offset = 0
        while (offset < payload.size) {
            val end = (offset + chunkSize).coerceAtMost(payload.size)
            val slice = payload.copyOfRange(offset, end)
            val wd = CompletableDeferred<Unit>()
            writeDeferred = wd
            writeCharacteristicCompat(g, wChar, slice)
            withTimeout(2_000L) { wd.await() }
            offset = end
        }

        val sb = StringBuilder()
        try {
            withTimeout(timeoutMs) {
                while (true) {
                    val chunk = rxChannel.receive()
                    sb.append(chunk)
                    if (sb.indexOf('>') >= 0) break
                }
            }
        } catch (e: Exception) {
            if (sb.isEmpty()) {
                throw IOException("BLE timeout waiting for ELM327 response to '$command'", e)
            }
        }
        sb.toString()
    }

    private fun resolveCharacteristics(
        g: BluetoothGatt
    ): Pair<BluetoothGattCharacteristic, BluetoothGattCharacteristic>? {
        for (profile in KNOWN_PROFILES) {
            val svc = g.getService(profile.serviceUuid) ?: continue
            val notify = svc.getCharacteristic(profile.notifyUuid)
            val write = svc.getCharacteristic(profile.writeUuid)
            if (notify != null && write != null) {
                return notify to write
            }
        }
        // Fallback: search custom vendor services for a notify + write pair
        for (svc in g.services) {
            val uuidStr = svc.uuid.toString().lowercase()
            // Skip standard GAP/GATT/Device Info services
            if (uuidStr.startsWith("00001800") || uuidStr.startsWith("00001801") || uuidStr.startsWith("0000180a")) {
                continue
            }
            var notifyChar: BluetoothGattCharacteristic? = null
            var writeChar: BluetoothGattCharacteristic? = null
            for (c in svc.characteristics) {
                val p = c.properties
                if (notifyChar == null &&
                    ((p and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0 ||
                        (p and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0)
                ) {
                    notifyChar = c
                }
                if (writeChar == null &&
                    ((p and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                        (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0)
                ) {
                    writeChar = c
                }
            }
            if (notifyChar != null && writeChar != null) {
                return notifyChar to writeChar
            }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun writeDescriptorCompat(
        g: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(descriptor, value)
        } else {
            descriptor.value = value
            g.writeDescriptor(descriptor)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun writeCharacteristicCompat(
        g: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray
    ) {
        val writeType = if (
            (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
        ) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(characteristic, value, writeType)
        } else {
            characteristic.writeType = writeType
            characteristic.value = value
            g.writeCharacteristic(characteristic)
        }
    }

    @SuppressLint("MissingPermission")
    private fun closeGatt() {
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        writeCharacteristic = null
        notifyCharacteristic = null
    }
}
