package com.obd2scanner.app.transport

import kotlinx.coroutines.flow.StateFlow

enum class TransportType(val label: String) {
    BLUETOOTH_CLASSIC("BT Classic"),
    BLUETOOTH_BLE("BLE"),
    WIFI_TCP("Wi-Fi"),
    SIMULATOR("Simulator")
}

sealed class ConnectionState {
    data object Disconnected : ConnectionState()
    data class Connecting(val target: String) : ConnectionState()
    data class Connected(val target: String, val transportType: TransportType) : ConnectionState()
    data class Error(val message: String) : ConnectionState()
}

data class DiscoveredDevice(
    val name: String,
    val address: String,
    val transportType: TransportType,
    val rssi: Int? = null,
    val isLikelyObdAdapter: Boolean = false
)

interface ObdTransport {
    val type: TransportType
    val displayName: String
    val state: StateFlow<ConnectionState>

    suspend fun connect()
    suspend fun disconnect()

    /**
     * Sends a single AT or OBD hex command (CR will be appended if absent) and waits
     * until the ELM327 '>' prompt is received or [timeoutMs] expires.
     */
    suspend fun sendRaw(command: String, timeoutMs: Long = 3500L): String
}
