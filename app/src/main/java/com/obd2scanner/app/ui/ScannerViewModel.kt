package com.obd2scanner.app.ui

import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.obd2scanner.app.elm.AdapterInfo
import com.obd2scanner.app.elm.ConsoleEntry
import com.obd2scanner.app.elm.Elm327Session
import com.obd2scanner.app.protocol.CustomProtocolSpec
import com.obd2scanner.app.protocol.DiagnosticProtocol
import com.obd2scanner.app.protocol.DtcCode
import com.obd2scanner.app.protocol.EcuModule
import com.obd2scanner.app.protocol.PidDefinition
import com.obd2scanner.app.protocol.PidReading
import com.obd2scanner.app.protocol.ProtocolRegistry
import com.obd2scanner.app.transport.BluetoothBleTransport
import com.obd2scanner.app.transport.BluetoothClassicTransport
import com.obd2scanner.app.transport.BluetoothDeviceScanner
import com.obd2scanner.app.transport.ConnectionState
import com.obd2scanner.app.transport.DiscoveredDevice
import com.obd2scanner.app.transport.ObdTransport
import com.obd2scanner.app.transport.SimulatedElm327Transport
import com.obd2scanner.app.transport.TransportType
import com.obd2scanner.app.transport.WifiTcpTransport
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class LiveSensorState(
    val pid: PidDefinition,
    val latest: PidReading? = null,
    val minValue: Double? = null,
    val maxValue: Double? = null,
    val history: List<Double> = emptyList()
)

data class ScannerUiState(
    val selectedTransportTab: TransportType = TransportType.BLUETOOTH_CLASSIC,
    val wifiHost: String = WifiTcpTransport.DEFAULT_HOST,
    val wifiPort: String = WifiTcpTransport.DEFAULT_PORT.toString(),
    val isProbingWifi: Boolean = false,
    val wifiProbeInfo: String? = null,
    val protocols: List<DiagnosticProtocol> = emptyList(),
    val activeProtocol: DiagnosticProtocol,
    val activeEcu: EcuModule,
    val selectedPidIds: Set<String> = emptySet(),
    val liveSensors: Map<String, LiveSensorState> = emptyMap(),
    val isPollingLive: Boolean = false,
    val pollRateHz: Double = 0.0,
    val dtcCodes: List<DtcCode> = emptyList(),
    val isBusyDtc: Boolean = false,
    val scanProgressText: String? = null,
    val lastDtcScanTimeMs: Long? = null,
    val statusBanner: String? = null,
    val isErrorBanner: Boolean = false
)

class ScannerViewModel(application: Application) : AndroidViewModel(application) {

    private val bluetoothManager =
        application.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter = bluetoothManager?.adapter

    val session = Elm327Session()
    val protocolRegistry = ProtocolRegistry()
    val deviceScanner = BluetoothDeviceScanner(bluetoothAdapter)

    val connectionState: StateFlow<ConnectionState> = session.connectionState
    val adapterInfo: StateFlow<AdapterInfo> = session.adapterInfo
    val consoleLog: StateFlow<List<ConsoleEntry>> = session.consoleLog
    val pairedClassicDevices: StateFlow<List<DiscoveredDevice>> = deviceScanner.pairedClassicDevices
    val scannedBleDevices: StateFlow<List<DiscoveredDevice>> = deviceScanner.scannedBleDevices
    val isScanningBle: StateFlow<Boolean> = deviceScanner.isScanningBle

    private val initialProtocol = protocolRegistry.protocols.first()
    private val initialEcu = initialProtocol.ecus.first()

    private val _uiState = MutableStateFlow(
        ScannerUiState(
            protocols = protocolRegistry.protocols,
            activeProtocol = initialProtocol,
            activeEcu = initialEcu,
            selectedPidIds = defaultPidsFor(initialEcu),
            liveSensors = buildInitialSensorMap(initialEcu)
        )
    )
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    private var pollingJob: Job? = null
    private var lastSimulator: SimulatedElm327Transport? = null

    private fun defaultPidsFor(ecu: EcuModule): Set<String> =
        ecu.pids.filter { it.defaultSelected }.map { it.id }.toSet()
            .ifEmpty { ecu.pids.take(6).map { it.id }.toSet() }

    private fun buildInitialSensorMap(ecu: EcuModule): Map<String, LiveSensorState> =
        ecu.pids.associate { it.id to LiveSensorState(pid = it) }

    fun selectTransportTab(tab: TransportType) {
        _uiState.value = _uiState.value.copy(selectedTransportTab = tab)
    }

    fun updateWifiHost(host: String) {
        _uiState.value = _uiState.value.copy(wifiHost = host)
    }

    fun updateWifiPort(port: String) {
        _uiState.value = _uiState.value.copy(wifiPort = port.filter { it.isDigit() })
    }

    fun refreshBluetoothDevices() {
        deviceScanner.refreshPairedClassicDevices()
    }

    fun toggleBleScan() {
        if (deviceScanner.isScanningBle.value) {
            deviceScanner.stopBleScan()
        } else {
            deviceScanner.startBleScan()
        }
    }

    fun connectBluetoothDevice(device: DiscoveredDevice) {
        deviceScanner.stopBleScan()
        val transport: ObdTransport = when (device.transportType) {
            TransportType.BLUETOOTH_CLASSIC -> BluetoothClassicTransport(
                bluetoothAdapter = bluetoothAdapter,
                deviceAddress = device.address,
                deviceName = device.name
            )
            TransportType.BLUETOOTH_BLE -> BluetoothBleTransport(
                context = getApplication(),
                bluetoothAdapter = bluetoothAdapter,
                deviceAddress = device.address,
                deviceName = device.name
            )
            else -> return
        }
        connectWithTransport(transport)
    }

    fun connectWifi() {
        val host = _uiState.value.wifiHost.trim()
        val port = _uiState.value.wifiPort.toIntOrNull() ?: WifiTcpTransport.DEFAULT_PORT
        if (host.isBlank()) {
            showBanner("Enter a valid Wi-Fi adapter IP address (e.g. 192.168.4.1 or 192.168.0.10)", isError = true)
            return
        }
        if (port == com.obd2scanner.app.transport.PandaWifiUdpTransport.DEFAULT_PORT) {
            // Auto-select Tesla CAN Bus (Scan My Tesla) protocol for Panda UDP / S3XY_OBD
            protocolRegistry.findById("tesla_can_broadcast")?.let { teslaProto ->
                if (_uiState.value.activeProtocol.id != teslaProto.id) {
                    val firstEcu = teslaProto.ecus.first()
                    _uiState.value = _uiState.value.copy(
                        activeProtocol = teslaProto,
                        activeEcu = firstEcu,
                        selectedPidIds = defaultPidsFor(firstEcu),
                        liveSensors = buildInitialSensorMap(firstEcu)
                    )
                }
            }
            connectWithTransport(
                com.obd2scanner.app.transport.PandaWifiUdpTransport(getApplication(), host, port)
            )
        } else {
            connectWithTransport(WifiTcpTransport(getApplication(), host, port))
        }
    }

    fun probeWifiAdapter() {
        if (_uiState.value.isProbingWifi) return
        _uiState.value = _uiState.value.copy(isProbingWifi = true, wifiProbeInfo = "Scanning Wi-Fi gateway & OBD2 ports...")
        viewModelScope.launch {
            val result = WifiTcpTransport.probeWifiAdapter(getApplication())
            _uiState.value = _uiState.value.copy(
                isProbingWifi = false,
                wifiProbeInfo = result.message,
                wifiHost = result.foundHost ?: _uiState.value.wifiHost,
                wifiPort = result.foundPort?.toString() ?: _uiState.value.wifiPort
            )
            showBanner(result.message, isError = result.foundPort == null)
        }
    }

    fun connectSimulator() {
        val sim = SimulatedElm327Transport(simulatedLatencyMs = 20L)
        lastSimulator = sim
        connectWithTransport(sim)
    }

    fun resetSimulatedFaults() {
        lastSimulator?.resetSimulatedFaults()
        showBanner("Simulated DTC faults restored for re-testing")
    }

    private fun connectWithTransport(transport: ObdTransport) {
        stopLivePolling()
        viewModelScope.launch {
            showBanner("Connecting to ${transport.displayName}...")
            val res = session.attachAndInitialize(transport)
            if (res.isSuccess) {
                val info = res.getOrThrow()
                // Initialize currently selected protocol & ECU right away
                val state = _uiState.value
                state.activeProtocol.initEcu(session, state.activeEcu)
                showBanner("Connected: ${info.elmVersion} (${info.batteryVoltage})")
            } else {
                showBanner(res.exceptionOrNull()?.message ?: "Connection failed", isError = true)
            }
        }
    }

    fun disconnect() {
        stopLivePolling()
        deviceScanner.stopBleScan()
        viewModelScope.launch {
            session.disconnect()
            _uiState.value = _uiState.value.copy(
                dtcCodes = emptyList(),
                lastDtcScanTimeMs = null,
                pollRateHz = 0.0
            )
            showBanner("Disconnected from adapter")
        }
    }

    fun selectProtocol(protocol: DiagnosticProtocol) {
        val firstEcu = protocol.ecus.first()
        val wasPolling = _uiState.value.isPollingLive
        stopLivePolling()
        _uiState.value = _uiState.value.copy(
            activeProtocol = protocol,
            activeEcu = firstEcu,
            selectedPidIds = defaultPidsFor(firstEcu),
            liveSensors = buildInitialSensorMap(firstEcu),
            dtcCodes = emptyList(),
            lastDtcScanTimeMs = null
        )
        if (connectionState.value is ConnectionState.Connected) {
            viewModelScope.launch {
                val initRes = protocol.initEcu(session, firstEcu)
                if (initRes.isSuccess) {
                    showBanner("Switched to ${protocol.name} • ${firstEcu.shortName}")
                    if (wasPolling) startLivePolling()
                } else {
                    showBanner(
                        "Init warning for ${firstEcu.shortName}: ${initRes.exceptionOrNull()?.message}",
                        isError = true
                    )
                }
            }
        }
    }

    fun selectEcu(ecu: EcuModule) {
        val wasPolling = _uiState.value.isPollingLive
        stopLivePolling()
        _uiState.value = _uiState.value.copy(
            activeEcu = ecu,
            selectedPidIds = defaultPidsFor(ecu),
            liveSensors = buildInitialSensorMap(ecu)
        )
        if (connectionState.value is ConnectionState.Connected) {
            viewModelScope.launch {
                val res = _uiState.value.activeProtocol.initEcu(session, ecu)
                if (res.isSuccess) {
                    showBanner("Active ECU: ${ecu.name} (${ecu.txHeader})")
                    if (wasPolling) startLivePolling()
                } else {
                    showBanner(
                        "ECU ${ecu.shortName} init failed: ${res.exceptionOrNull()?.message}",
                        isError = true
                    )
                }
            }
        }
    }

    fun togglePidSelection(pidId: String) {
        val current = _uiState.value.selectedPidIds
        val updated = if (pidId in current) {
            if (current.size > 1) current - pidId else current
        } else {
            current + pidId
        }
        _uiState.value = _uiState.value.copy(selectedPidIds = updated)
    }

    fun toggleLivePolling() {
        if (_uiState.value.isPollingLive) {
            stopLivePolling()
        } else {
            startLivePolling()
        }
    }

    fun startLivePolling() {
        if (connectionState.value !is ConnectionState.Connected) {
            showBanner("Connect to an adapter (or Simulator) first", isError = true)
            return
        }
        if (pollingJob?.isActive == true) return
        _uiState.value = _uiState.value.copy(isPollingLive = true)

        pollingJob = viewModelScope.launch {
            while (isActive) {
                val state = _uiState.value
                val selectedPids = state.activeEcu.pids.filter { it.id in state.selectedPidIds }
                if (selectedPids.isEmpty()) {
                    delay(300)
                    continue
                }
                val cycleStart = System.currentTimeMillis()
                val readings = state.activeProtocol.readBatchPids(session, state.activeEcu, selectedPids)
                val cycleMs = (System.currentTimeMillis() - cycleStart).coerceAtLeast(1L)

                if (readings.isNotEmpty()) {
                    val updatedMap = _uiState.value.liveSensors.toMutableMap()
                    for (r in readings) {
                        val prev = updatedMap[r.pid.id] ?: LiveSensorState(pid = r.pid)
                        val newMin = prev.minValue?.let { minOf(it, r.value) } ?: r.value
                        val newMax = prev.maxValue?.let { maxOf(it, r.value) } ?: r.value
                        val newHistory = (prev.history + r.value).takeLast(32)
                        updatedMap[r.pid.id] = prev.copy(
                            latest = r,
                            minValue = newMin,
                            maxValue = newMax,
                            history = newHistory
                        )
                    }
                    _uiState.value = _uiState.value.copy(
                        liveSensors = updatedMap,
                        pollRateHz = 1000.0 / cycleMs
                    )
                }
                delay(120)
            }
        }
    }

    fun stopLivePolling() {
        pollingJob?.cancel()
        pollingJob = null
        _uiState.value = _uiState.value.copy(isPollingLive = false, pollRateHz = 0.0)
    }

    fun readDtcsCurrentEcu() {
        if (connectionState.value !is ConnectionState.Connected) {
            showBanner("Connect to an adapter first to read codes", isError = true)
            return
        }
        val wasPolling = _uiState.value.isPollingLive
        stopLivePolling()
        viewModelScope.launch {
            val state = _uiState.value
            _uiState.value = state.copy(
                isBusyDtc = true,
                scanProgressText = "Reading ${state.activeEcu.shortName}..."
            )
            state.activeProtocol.initEcu(session, state.activeEcu)
            val result = state.activeProtocol.readDtcs(session, state.activeEcu)
            if (result.isSuccess) {
                val codes = result.getOrThrow()
                _uiState.value = _uiState.value.copy(
                    dtcCodes = codes,
                    isBusyDtc = false,
                    scanProgressText = null,
                    lastDtcScanTimeMs = System.currentTimeMillis()
                )
                showBanner(
                    if (codes.isEmpty()) "No DTCs found in ${state.activeEcu.shortName}"
                    else "Found ${codes.size} DTC(s) in ${state.activeEcu.shortName}"
                )
            } else {
                _uiState.value = _uiState.value.copy(isBusyDtc = false, scanProgressText = null)
                showBanner(
                    "DTC read failed: ${result.exceptionOrNull()?.message}",
                    isError = true
                )
            }
            if (wasPolling) startLivePolling()
        }
    }

    /**
     * SZ Viewer-style full vehicle scan: iterates every ECU in the active protocol
     * (e.g. ECM -> TCM -> ABS/ESP -> BCM -> SRS -> EPS), initializes its header/filter,
     * reads DTCs, and restores the originally selected ECU afterwards.
     */
    fun scanAllEcus() {
        if (connectionState.value !is ConnectionState.Connected) {
            showBanner("Connect to an adapter first to scan all ECUs", isError = true)
            return
        }
        stopLivePolling()
        viewModelScope.launch {
            val protocol = _uiState.value.activeProtocol
            val originalEcu = _uiState.value.activeEcu
            val aggregated = mutableListOf<DtcCode>()
            var respondedCount = 0

            _uiState.value = _uiState.value.copy(isBusyDtc = true, dtcCodes = emptyList())

            for ((index, ecu) in protocol.ecus.withIndex()) {
                _uiState.value = _uiState.value.copy(
                    scanProgressText = "Scanning ${ecu.shortName} (${index + 1}/${protocol.ecus.size})..."
                )
                val initRes = protocol.initEcu(session, ecu)
                if (initRes.isSuccess) {
                    val dtcRes = protocol.readDtcs(session, ecu)
                    if (dtcRes.isSuccess) {
                        respondedCount++
                        aggregated += dtcRes.getOrThrow()
                    }
                }
            }

            // Restore previously selected ECU
            protocol.initEcu(session, originalEcu)

            _uiState.value = _uiState.value.copy(
                dtcCodes = aggregated,
                isBusyDtc = false,
                scanProgressText = null,
                lastDtcScanTimeMs = System.currentTimeMillis()
            )
            showBanner(
                "Scanned $respondedCount/${protocol.ecus.size} ECUs • ${aggregated.size} total DTC(s)"
            )
        }
    }

    fun clearDtcsCurrentEcu() {
        if (connectionState.value !is ConnectionState.Connected) {
            showBanner("Connect to an adapter first to clear codes", isError = true)
            return
        }
        stopLivePolling()
        viewModelScope.launch {
            val state = _uiState.value
            _uiState.value = state.copy(
                isBusyDtc = true,
                scanProgressText = "Clearing codes on ${state.activeEcu.shortName}..."
            )
            state.activeProtocol.initEcu(session, state.activeEcu)
            val clearRes = state.activeProtocol.clearDtcs(session, state.activeEcu)
            if (clearRes.isSuccess) {
                val remaining = _uiState.value.dtcCodes.filterNot { it.ecuId == state.activeEcu.id }
                _uiState.value = _uiState.value.copy(
                    dtcCodes = remaining,
                    isBusyDtc = false,
                    scanProgressText = null,
                    lastDtcScanTimeMs = System.currentTimeMillis()
                )
                showBanner("Cleared DTCs on ${state.activeEcu.shortName} successfully")
            } else {
                _uiState.value = _uiState.value.copy(isBusyDtc = false, scanProgressText = null)
                showBanner(
                    "Clear DTCs failed: ${clearRes.exceptionOrNull()?.message}",
                    isError = true
                )
            }
        }
    }

    fun clearDtcsAllEcus() {
        if (connectionState.value !is ConnectionState.Connected) {
            showBanner("Connect to an adapter first", isError = true)
            return
        }
        stopLivePolling()
        viewModelScope.launch {
            val protocol = _uiState.value.activeProtocol
            val originalEcu = _uiState.value.activeEcu
            var cleared = 0
            _uiState.value = _uiState.value.copy(isBusyDtc = true)
            for ((idx, ecu) in protocol.ecus.withIndex()) {
                _uiState.value = _uiState.value.copy(
                    scanProgressText = "Clearing ${ecu.shortName} (${idx + 1}/${protocol.ecus.size})..."
                )
                if (protocol.initEcu(session, ecu).isSuccess && protocol.clearDtcs(session, ecu).isSuccess) {
                    cleared++
                }
            }
            protocol.initEcu(session, originalEcu)
            _uiState.value = _uiState.value.copy(
                dtcCodes = emptyList(),
                isBusyDtc = false,
                scanProgressText = null,
                lastDtcScanTimeMs = System.currentTimeMillis()
            )
            showBanner("Cleared DTCs across $cleared/${protocol.ecus.size} ECUs")
        }
    }

    fun addCustomProtocol(spec: CustomProtocolSpec) {
        val created = protocolRegistry.registerCustomProtocol(spec)
        _uiState.value = _uiState.value.copy(protocols = protocolRegistry.protocols)
        selectProtocol(created)
        showBanner("Registered custom protocol '${created.name}'")
    }

    fun sendManualCommand(command: String) {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return
        if (connectionState.value !is ConnectionState.Connected) {
            showBanner("Connect to an adapter before sending raw commands", isError = true)
            return
        }
        viewModelScope.launch {
            session.sendCommand(trimmed)
        }
    }

    fun clearConsoleLog() {
        session.clearConsoleLog()
    }

    fun dismissBanner() {
        _uiState.value = _uiState.value.copy(statusBanner = null)
    }

    private fun showBanner(message: String, isError: Boolean = false) {
        _uiState.value = _uiState.value.copy(statusBanner = message, isErrorBanner = isError)
    }

    override fun onCleared() {
        super.onCleared()
        stopLivePolling()
        deviceScanner.stopBleScan()
    }
}
