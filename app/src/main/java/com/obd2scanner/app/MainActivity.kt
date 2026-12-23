package com.obd2scanner.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.obd2scanner.app.transport.ConnectionState
import com.obd2scanner.app.ui.ScannerViewModel
import com.obd2scanner.app.ui.screens.ConnectScreen
import com.obd2scanner.app.ui.screens.DtcScreen
import com.obd2scanner.app.ui.screens.LiveDataScreen
import com.obd2scanner.app.ui.screens.ProtocolsTerminalScreen
import com.obd2scanner.app.ui.theme.Obd2ScannerTheme
import com.obd2scanner.app.ui.theme.ObdColors

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Obd2ScannerTheme {
                ObdScannerApp()
            }
        }
    }
}

private enum class NavTab(val label: String, val icon: ImageVector) {
    CONNECT("Connect", Icons.Default.Link),
    LIVE("Live Data", Icons.Default.Speed),
    CODES("Codes", Icons.Default.Warning),
    PROTOCOLS("Protocols", Icons.Default.Code)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ObdScannerApp(vm: ScannerViewModel = viewModel()) {
    val context = LocalContext.current
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val connectionState by vm.connectionState.collectAsStateWithLifecycle()
    val adapterInfo by vm.adapterInfo.collectAsStateWithLifecycle()
    val pairedDevices by vm.pairedClassicDevices.collectAsStateWithLifecycle()
    val bleDevices by vm.scannedBleDevices.collectAsStateWithLifecycle()
    val isScanningBle by vm.isScanningBle.collectAsStateWithLifecycle()
    val consoleLog by vm.consoleLog.collectAsStateWithLifecycle()

    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }

    val requiredBtPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    var hasBluetoothPermissions by remember {
        mutableStateOf(
            requiredBtPermissions.all {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            }
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasBluetoothPermissions = grants.values.all { it }
        if (hasBluetoothPermissions) {
            vm.refreshBluetoothDevices()
        }
    }

    LaunchedEffect(hasBluetoothPermissions) {
        if (hasBluetoothPermissions) {
            vm.refreshBluetoothDevices()
        }
    }

    Scaffold(
        containerColor = ObdColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ObdColors.Surface,
                    titleContentColor = ObdColors.TextPrimary
                ),
                title = {
                    Column {
                        Text(
                            text = "OBD2 Scanner",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${uiState.activeProtocol.name} • ${uiState.activeEcu.shortName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ObdColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    ConnectionStatusPill(connectionState = connectionState)
                    Spacer(Modifier.width(12.dp))
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = ObdColors.Surface) {
                NavTab.entries.forEachIndexed { idx, tab ->
                    NavigationBarItem(
                        selected = selectedTabIndex == idx,
                        onClick = { selectedTabIndex = idx },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = ObdColors.Primary,
                            selectedTextColor = ObdColors.Primary,
                            indicatorColor = ObdColors.Primary.copy(alpha = 0.16f),
                            unselectedIconColor = ObdColors.TextSecondary,
                            unselectedTextColor = ObdColors.TextSecondary
                        )
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Transient feedback banner
            uiState.statusBanner?.let { msg ->
                val accent = if (uiState.isErrorBanner) ObdColors.Danger else ObdColors.Primary
                Surface(
                    color = accent.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = msg,
                            color = if (uiState.isErrorBanner) ObdColors.Danger else ObdColors.TextPrimary,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { vm.dismissBanner() },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Dismiss",
                                tint = ObdColors.TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                when (NavTab.entries[selectedTabIndex]) {
                    NavTab.CONNECT -> ConnectScreen(
                        uiState = uiState,
                        connectionState = connectionState,
                        adapterInfo = adapterInfo,
                        pairedClassicDevices = pairedDevices,
                        scannedBleDevices = bleDevices,
                        isScanningBle = isScanningBle,
                        hasBluetoothPermissions = hasBluetoothPermissions,
                        onRequestBluetoothPermissions = {
                            permissionLauncher.launch(requiredBtPermissions)
                        },
                        onSelectTransportTab = vm::selectTransportTab,
                        onRefreshClassic = vm::refreshBluetoothDevices,
                        onToggleBleScan = vm::toggleBleScan,
                        onConnectBluetoothDevice = vm::connectBluetoothDevice,
                        onWifiHostChange = vm::updateWifiHost,
                        onWifiPortChange = vm::updateWifiPort,
                        onConnectWifi = vm::connectWifi,
                        onProbeWifi = vm::probeWifiAdapter,
                        onConnectSimulator = vm::connectSimulator,
                        onResetSimFaults = vm::resetSimulatedFaults,
                        onDisconnect = vm::disconnect,
                        onSelectProtocol = vm::selectProtocol,
                        onSelectEcu = vm::selectEcu
                    )

                    NavTab.LIVE -> LiveDataScreen(
                        uiState = uiState,
                        isConnected = connectionState is ConnectionState.Connected,
                        onTogglePolling = vm::toggleLivePolling,
                        onSelectEcu = vm::selectEcu,
                        onTogglePid = vm::togglePidSelection
                    )

                    NavTab.CODES -> DtcScreen(
                        uiState = uiState,
                        isConnected = connectionState is ConnectionState.Connected,
                        onSelectEcu = vm::selectEcu,
                        onReadCodes = vm::readDtcsCurrentEcu,
                        onScanAllEcus = vm::scanAllEcus,
                        onClearCurrentEcu = vm::clearDtcsCurrentEcu,
                        onClearAllEcus = vm::clearDtcsAllEcus
                    )

                    NavTab.PROTOCOLS -> ProtocolsTerminalScreen(
                        uiState = uiState,
                        isConnected = connectionState is ConnectionState.Connected,
                        consoleLog = consoleLog,
                        onSelectProtocol = vm::selectProtocol,
                        onAddCustomProtocol = vm::addCustomProtocol,
                        onSendCommand = vm::sendManualCommand,
                        onClearLog = vm::clearConsoleLog
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectionStatusPill(connectionState: ConnectionState) {
    val (label, dotColor) = when (connectionState) {
        is ConnectionState.Connected -> connectionState.transportType.label to ObdColors.Success
        is ConnectionState.Connecting -> "Connecting" to ObdColors.Warning
        is ConnectionState.Error -> "Error" to ObdColors.Danger
        ConnectionState.Disconnected -> "Offline" to ObdColors.TextSecondary
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = dotColor.copy(alpha = 0.16f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = dotColor
            )
        }
    }
}
