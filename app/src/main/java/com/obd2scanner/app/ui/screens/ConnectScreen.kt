package com.obd2scanner.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.obd2scanner.app.elm.AdapterInfo
import com.obd2scanner.app.protocol.DiagnosticProtocol
import com.obd2scanner.app.protocol.EcuModule
import com.obd2scanner.app.transport.ConnectionState
import com.obd2scanner.app.transport.DiscoveredDevice
import com.obd2scanner.app.transport.TransportType
import com.obd2scanner.app.ui.ScannerUiState
import com.obd2scanner.app.ui.theme.ObdColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConnectScreen(
    uiState: ScannerUiState,
    connectionState: ConnectionState,
    adapterInfo: AdapterInfo,
    pairedClassicDevices: List<DiscoveredDevice>,
    scannedBleDevices: List<DiscoveredDevice>,
    isScanningBle: Boolean,
    hasBluetoothPermissions: Boolean,
    onRequestBluetoothPermissions: () -> Unit,
    onSelectTransportTab: (TransportType) -> Unit,
    onRefreshClassic: () -> Unit,
    onToggleBleScan: () -> Unit,
    onConnectBluetoothDevice: (DiscoveredDevice) -> Unit,
    onWifiHostChange: (String) -> Unit,
    onWifiPortChange: (String) -> Unit,
    onConnectWifi: () -> Unit,
    onProbeWifi: () -> Unit,
    onConnectSimulator: () -> Unit,
    onResetSimFaults: () -> Unit,
    onDisconnect: () -> Unit,
    onSelectProtocol: (DiagnosticProtocol) -> Unit,
    onSelectEcu: (EcuModule) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Active Connection Summary Card
        item {
            AdapterStatusCard(
                connectionState = connectionState,
                adapterInfo = adapterInfo,
                onDisconnect = onDisconnect
            )
        }

        // Adapter Transport Selector (Bluetooth Classic / BLE / Wi-Fi / Simulator)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ObdColors.Surface),
                border = BorderStroke(1.dp, ObdColors.Border),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Adapter Connection",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ObdColors.TextPrimary
                    )
                    Spacer(Modifier.height(10.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TransportType.entries.forEach { tab ->
                            val selected = uiState.selectedTransportTab == tab
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectTransportTab(tab) },
                                label = { Text(tab.label) },
                                leadingIcon = {
                                    val icon = when (tab) {
                                        TransportType.BLUETOOTH_CLASSIC -> Icons.Default.Bluetooth
                                        TransportType.BLUETOOTH_BLE -> Icons.Default.BluetoothSearching
                                        TransportType.WIFI_TCP -> Icons.Default.Wifi
                                        TransportType.SIMULATOR -> Icons.Default.DeveloperBoard
                                    }
                                    Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ObdColors.Primary.copy(alpha = 0.2f),
                                    selectedLabelColor = ObdColors.Primary,
                                    selectedLeadingIconColor = ObdColors.Primary
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    when (uiState.selectedTransportTab) {
                        TransportType.BLUETOOTH_CLASSIC -> BluetoothClassicPanel(
                            hasPermissions = hasBluetoothPermissions,
                            devices = pairedClassicDevices,
                            onRequestPermissions = onRequestBluetoothPermissions,
                            onRefresh = onRefreshClassic,
                            onConnect = onConnectBluetoothDevice
                        )

                        TransportType.BLUETOOTH_BLE -> BluetoothBlePanel(
                            hasPermissions = hasBluetoothPermissions,
                            isScanning = isScanningBle,
                            devices = scannedBleDevices,
                            onRequestPermissions = onRequestBluetoothPermissions,
                            onToggleScan = onToggleBleScan,
                            onConnect = onConnectBluetoothDevice
                        )

                        TransportType.WIFI_TCP -> WifiConnectPanel(
                            host = uiState.wifiHost,
                            port = uiState.wifiPort,
                            isProbing = uiState.isProbingWifi,
                            probeInfo = uiState.wifiProbeInfo,
                            onHostChange = onWifiHostChange,
                            onPortChange = onWifiPortChange,
                            onProbe = onProbeWifi,
                            onConnect = onConnectWifi
                        )

                        TransportType.SIMULATOR -> SimulatorPanel(
                            isConnectedToSim = (connectionState as? ConnectionState.Connected)
                                ?.transportType == TransportType.SIMULATOR,
                            onConnect = onConnectSimulator,
                            onResetFaults = onResetSimFaults
                        )
                    }
                }
            }
        }

        // Vehicle Protocol & Special Protocol Selector (Standard OBD2 + Suzuki CAN/K-Line + Custom)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ObdColors.Surface),
                border = BorderStroke(1.dp, ObdColors.Border),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Vehicle Protocol Profile",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ObdColors.TextPrimary
                    )
                    Text(
                        text = "Switch between generic OBD2 and special manufacturer protocols (Suzuki SZ Viewer CAN & K-Line).",
                        style = MaterialTheme.typography.bodySmall,
                        color = ObdColors.TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))

                    uiState.protocols.forEach { protocol ->
                        val isSelected = protocol.id == uiState.activeProtocol.id
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) ObdColors.Primary.copy(alpha = 0.14f) else ObdColors.SurfaceElevated,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) ObdColors.Primary else ObdColors.Border
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clickable { onSelectProtocol(protocol) }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = protocol.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isSelected) ObdColors.Primary else ObdColors.TextPrimary
                                    )
                                    Text(
                                        text = protocol.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ObdColors.TextSecondary
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = ObdColors.Primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }

                    // ECU Module selector when the active protocol supports multiple ECUs
                    if (uiState.activeProtocol.ecus.size > 1) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Target ECU Module",
                            style = MaterialTheme.typography.labelMedium,
                            color = ObdColors.TextSecondary
                        )
                        Spacer(Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            uiState.activeProtocol.ecus.forEach { ecu ->
                                val selected = ecu.id == uiState.activeEcu.id
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectEcu(ecu) },
                                    label = { Text("${ecu.shortName} (${ecu.txHeader})") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ObdColors.Secondary.copy(alpha = 0.2f),
                                        selectedLabelColor = ObdColors.Secondary
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdapterStatusCard(
    connectionState: ConnectionState,
    adapterInfo: AdapterInfo,
    onDisconnect: () -> Unit
) {
    val (title, subtitle, accent) = when (connectionState) {
        is ConnectionState.Connected -> Triple(
            "Connected: ${connectionState.target}",
            "${adapterInfo.elmVersion} • ${adapterInfo.activeProtocol}",
            ObdColors.Success
        )
        is ConnectionState.Connecting -> Triple(
            "Connecting to ${connectionState.target}...",
            "Initializing ELM327 interface",
            ObdColors.Warning
        )
        is ConnectionState.Error -> Triple(
            "Connection Error",
            connectionState.message,
            ObdColors.Danger
        )
        ConnectionState.Disconnected -> Triple(
            "No Adapter Connected",
            "Select Bluetooth Classic, BLE, Wi-Fi, or Simulator below",
            ObdColors.TextSecondary
        )
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = ObdColors.Surface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = ObdColors.TextSecondary
                    )
                }
                if (connectionState is ConnectionState.Connecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = ObdColors.Warning
                    )
                } else if (connectionState is ConnectionState.Connected) {
                    OutlinedButton(
                        onClick = onDisconnect,
                        border = BorderStroke(1.dp, ObdColors.Danger.copy(alpha = 0.6f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.LinkOff,
                            contentDescription = null,
                            tint = ObdColors.Danger,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Disconnect", color = ObdColors.Danger)
                    }
                }
            }

            if (connectionState is ConnectionState.Connected) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    InfoMiniBadge(
                        label = "Battery",
                        value = adapterInfo.batteryVoltage,
                        modifier = Modifier.weight(1f)
                    )
                    InfoMiniBadge(
                        label = "VIN",
                        value = adapterInfo.vin ?: "Unavailable",
                        modifier = Modifier.weight(2f)
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoMiniBadge(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = ObdColors.SurfaceElevated,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = ObdColors.TextSecondary)
            Text(
                value,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = ObdColors.TextPrimary
            )
        }
    }
}

@Composable
private fun BluetoothClassicPanel(
    hasPermissions: Boolean,
    devices: List<DiscoveredDevice>,
    onRequestPermissions: () -> Unit,
    onRefresh: () -> Unit,
    onConnect: (DiscoveredDevice) -> Unit
) {
    if (!hasPermissions) {
        PermissionPromptBox(
            text = "Bluetooth permission is required to list paired ELM327 adapters.",
            onGrant = onRequestPermissions
        )
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "Paired Bluetooth Classic (SPP) Devices",
            style = MaterialTheme.typography.labelMedium,
            color = ObdColors.TextSecondary
        )
        IconButton(onClick = onRefresh, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = ObdColors.Primary)
        }
    }
    if (devices.isEmpty()) {
        Text(
            text = "No paired Classic Bluetooth devices found. Pair your ELM327 / OBDLink adapter in Android Settings (PIN 1234 or 0000), then tap Refresh.",
            style = MaterialTheme.typography.bodySmall,
            color = ObdColors.TextSecondary
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            devices.forEach { dev ->
                DeviceRow(device = dev, onConnect = { onConnect(dev) })
            }
        }
    }
}

@Composable
private fun BluetoothBlePanel(
    hasPermissions: Boolean,
    isScanning: Boolean,
    devices: List<DiscoveredDevice>,
    onRequestPermissions: () -> Unit,
    onToggleScan: () -> Unit,
    onConnect: (DiscoveredDevice) -> Unit
) {
    if (!hasPermissions) {
        PermissionPromptBox(
            text = "Bluetooth Scan & Connect permissions are required to discover BLE OBD2 adapters.",
            onGrant = onRequestPermissions
        )
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "Nearby BLE Adapters (Veepeak / Vgate / OBDLink CX)",
            style = MaterialTheme.typography.labelMedium,
            color = ObdColors.TextSecondary,
            modifier = Modifier.weight(1f)
        )
        Button(
            onClick = onToggleScan,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(if (isScanning) "Stop Scan" else "Scan BLE")
        }
    }
    Spacer(Modifier.height(8.dp))
    if (devices.isEmpty()) {
        Text(
            text = if (isScanning) "Scanning for nearby BLE ELM327 adapters..."
            else "Tap 'Scan BLE' with your adapter plugged into the vehicle's OBD2 port.",
            style = MaterialTheme.typography.bodySmall,
            color = ObdColors.TextSecondary
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            devices.forEach { dev ->
                DeviceRow(device = dev, onConnect = { onConnect(dev) })
            }
        }
    }
}

@Composable
private fun DeviceRow(device: DiscoveredDevice, onConnect: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = ObdColors.SurfaceElevated,
        border = BorderStroke(
            1.dp,
            if (device.isLikelyObdAdapter) ObdColors.Primary.copy(alpha = 0.5f) else ObdColors.Border
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ObdColors.TextPrimary
                    )
                    if (device.isLikelyObdAdapter) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            color = ObdColors.Primary.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = "OBD",
                                style = MaterialTheme.typography.labelSmall,
                                color = ObdColors.Primary,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Text(
                    text = buildString {
                        append(device.address)
                        device.rssi?.let { append(" • ${it} dBm") }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = ObdColors.TextSecondary
                )
            }
            Button(
                onClick = onConnect,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text("Connect")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WifiConnectPanel(
    host: String,
    port: String,
    isProbing: Boolean,
    probeInfo: String?,
    onHostChange: (String) -> Unit,
    onPortChange: (String) -> Unit,
    onProbe: () -> Unit,
    onConnect: () -> Unit
) {
    Text(
        text = "Connect your phone to the adapter's Wi-Fi AP (e.g., WiFi_OBDII, ScanMyTesla, or CANserver), then tap Auto-Detect or Connect.",
        style = MaterialTheme.typography.bodySmall,
        color = ObdColors.TextSecondary
    )
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = host,
            onValueChange = onHostChange,
            label = { Text("IP Address") },
            singleLine = true,
            modifier = Modifier.weight(2f)
        )
        OutlinedTextField(
            value = port,
            onValueChange = onPortChange,
            label = { Text("Port") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f)
        )
    }
    Spacer(Modifier.height(8.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        FilterChip(
            selected = host == "192.168.0.10" && port == "35000",
            onClick = { onHostChange("192.168.0.10"); onPortChange("35000") },
            label = { Text("ELM327 / OBDLink (:35000)") }
        )
        FilterChip(
            selected = host == "192.168.4.1" && port == "35000",
            onClick = { onHostChange("192.168.4.1"); onPortChange("35000") },
            label = { Text("ScanMyTesla (192.168.4.1:35000)") }
        )
        FilterChip(
            selected = host == "192.168.4.1" && port == "23",
            onClick = { onHostChange("192.168.4.1"); onPortChange("23") },
            label = { Text("CANserver (192.168.4.1:23)") }
        )
        FilterChip(
            selected = host == "192.168.0.10" && port == "23",
            onClick = { onHostChange("192.168.0.10"); onPortChange("23") },
            label = { Text("Telnet (192.168.0.10:23)") }
        )
    }
    if (!probeInfo.isNullOrBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(
            text = probeInfo,
            style = MaterialTheme.typography.labelSmall,
            color = ObdColors.Secondary
        )
    }
    Spacer(Modifier.height(10.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = onProbe,
            enabled = !isProbing,
            modifier = Modifier.weight(1f)
        ) {
            if (isProbing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = ObdColors.Primary
                )
                Spacer(Modifier.width(6.dp))
                Text("Probing...")
            } else {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Auto-Detect")
            }
        }
        Button(
            onClick = onConnect,
            modifier = Modifier.weight(1.3f)
        ) {
            Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Connect Wi-Fi")
        }
    }
}

@Composable
private fun SimulatorPanel(
    isConnectedToSim: Boolean,
    onConnect: () -> Unit,
    onResetFaults: () -> Unit
) {
    Text(
        text = "Test live gauges, DTC reading/clearing, Suzuki CAN (ECM/TCM/ABS/BCM/SRS/EPS), and Suzuki K-Line (KWP2000/SDL) without a physical adapter.",
        style = MaterialTheme.typography.bodySmall,
        color = ObdColors.TextSecondary
    )
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = onConnect,
            modifier = Modifier.weight(1f)
        ) {
            Text(if (isConnectedToSim) "Restart Simulator" else "Start ELM327 Simulator")
        }
        if (isConnectedToSim) {
            OutlinedButton(onClick = onResetFaults) {
                Text("Restore DTCs")
            }
        }
    }
}

@Composable
private fun PermissionPromptBox(text: String, onGrant: () -> Unit) {
    Surface(
        color = ObdColors.Warning.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, ObdColors.Warning.copy(alpha = 0.4f)),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text, style = MaterialTheme.typography.bodySmall, color = ObdColors.TextPrimary)
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onGrant,
                colors = ButtonDefaults.buttonColors(containerColor = ObdColors.Warning)
            ) {
                Text("Grant Bluetooth Permissions", color = ObdColors.Background)
            }
        }
    }
}
