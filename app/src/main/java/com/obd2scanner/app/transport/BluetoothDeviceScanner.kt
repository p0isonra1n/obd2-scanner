package com.obd2scanner.app.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Discovers both paired Bluetooth Classic (SPP) devices and nearby BLE ELM327 adapters.
 */
class BluetoothDeviceScanner(
    private val bluetoothAdapter: BluetoothAdapter?
) {
    companion object {
        private val OBD_NAME_KEYWORDS = listOf(
            "obd", "elm", "vgate", "icar", "veepeak", "vlinker",
            "obdlink", "konnwei", "bafx", "carista", "bluedriver", "sz", "diag",
            "tesla", "smt", "s3xy", "enhance", "panda", "canserver"
        )

        fun isLikelyObdName(name: String?): Boolean {
            val lower = name?.lowercase() ?: return false
            return OBD_NAME_KEYWORDS.any { lower.contains(it) }
        }
    }

    private val _pairedClassicDevices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val pairedClassicDevices: StateFlow<List<DiscoveredDevice>> = _pairedClassicDevices.asStateFlow()

    private val _scannedBleDevices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val scannedBleDevices: StateFlow<List<DiscoveredDevice>> = _scannedBleDevices.asStateFlow()

    private val _isScanningBle = MutableStateFlow(false)
    val isScanningBle: StateFlow<Boolean> = _isScanningBle.asStateFlow()

    private val bleMap = LinkedHashMap<String, DiscoveredDevice>()

    private val bleCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val name = result.scanRecord?.deviceName ?: device.name ?: return
            if (name.isBlank()) return
            val entry = DiscoveredDevice(
                name = name,
                address = device.address,
                transportType = TransportType.BLUETOOTH_BLE,
                rssi = result.rssi,
                isLikelyObdAdapter = isLikelyObdName(name)
            )
            bleMap[device.address] = entry
            _scannedBleDevices.value = bleMap.values.sortedWith(
                compareByDescending<DiscoveredDevice> { it.isLikelyObdAdapter }
                    .thenByDescending { it.rssi ?: Int.MIN_VALUE }
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun refreshPairedClassicDevices() {
        val adapter = bluetoothAdapter ?: run {
            _pairedClassicDevices.value = emptyList()
            return
        }
        val bonded: Set<BluetoothDevice> = runCatching { adapter.bondedDevices }.getOrDefault(emptySet())
        _pairedClassicDevices.value = bonded
            .filter { it.type != BluetoothDevice.DEVICE_TYPE_LE }
            .map { dev ->
                val name = dev.name ?: dev.address
                DiscoveredDevice(
                    name = name,
                    address = dev.address,
                    transportType = TransportType.BLUETOOTH_CLASSIC,
                    isLikelyObdAdapter = isLikelyObdName(name)
                )
            }
            .sortedByDescending { it.isLikelyObdAdapter }
    }

    @SuppressLint("MissingPermission")
    fun startBleScan() {
        val scanner = bluetoothAdapter?.bluetoothLeScanner ?: return
        if (_isScanningBle.value) return
        bleMap.clear()
        _scannedBleDevices.value = emptyList()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        runCatching {
            scanner.startScan(null, settings, bleCallback)
            _isScanningBle.value = true
        }
    }

    @SuppressLint("MissingPermission")
    fun stopBleScan() {
        if (!_isScanningBle.value) return
        runCatching { bluetoothAdapter?.bluetoothLeScanner?.stopScan(bleCallback) }
        _isScanningBle.value = false
    }
}
