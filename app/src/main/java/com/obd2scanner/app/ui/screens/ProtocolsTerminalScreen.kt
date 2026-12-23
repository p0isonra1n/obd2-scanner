package com.obd2scanner.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.obd2scanner.app.elm.ConsoleEntry
import com.obd2scanner.app.protocol.CustomProtocolSpec
import com.obd2scanner.app.protocol.DiagnosticProtocol
import com.obd2scanner.app.ui.ScannerUiState
import com.obd2scanner.app.ui.theme.ObdColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProtocolsTerminalScreen(
    uiState: ScannerUiState,
    isConnected: Boolean,
    consoleLog: List<ConsoleEntry>,
    onSelectProtocol: (DiagnosticProtocol) -> Unit,
    onAddCustomProtocol: (CustomProtocolSpec) -> Unit,
    onSendCommand: (String) -> Unit,
    onClearLog: () -> Unit
) {
    var subTab by remember { mutableIntStateOf(0) } // 0 = Special Protocols, 1 = Raw AT/Hex Terminal
    var showAddDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = subTab == 0,
                onClick = { subTab = 0 },
                label = { Text("Special Protocols") },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                label = { Text("ELM327 Terminal (${consoleLog.size})") },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(10.dp))

        if (subTab == 0) {
            SpecialProtocolsView(
                uiState = uiState,
                onSelectProtocol = onSelectProtocol,
                onOpenAddCustom = { showAddDialog = true }
            )
        } else {
            RawTerminalView(
                isConnected = isConnected,
                consoleLog = consoleLog,
                onSendCommand = onSendCommand,
                onClearLog = onClearLog
            )
        }
    }

    if (showAddDialog) {
        AddCustomProtocolDialog(
            onDismiss = { showAddDialog = false },
            onCreate = { spec ->
                showAddDialog = false
                onAddCustomProtocol(spec)
            }
        )
    }
}

@Composable
private fun SpecialProtocolsView(
    uiState: ScannerUiState,
    onSelectProtocol: (DiagnosticProtocol) -> Unit,
    onOpenAddCustom: () -> Unit
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Active Protocol Blueprint",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ObdColors.TextPrimary
                )
                OutlinedButton(
                    onClick = onOpenAddCustom,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Custom Protocol")
                }
            }
        }

        // Active ECU ELM327 Init Sequence Card
        item {
            val ecu = uiState.activeEcu
            Card(
                colors = CardDefaults.cardColors(containerColor = ObdColors.Surface),
                border = BorderStroke(1.dp, ObdColors.Primary.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "${uiState.activeProtocol.name} — ${ecu.name}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = ObdColors.Primary
                    )
                    Text(
                        text = ecu.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = ObdColors.TextSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "ELM327 Init Sequence:",
                        style = MaterialTheme.typography.labelSmall,
                        color = ObdColors.TextSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        color = ObdColors.Background,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = ecu.initCommands.joinToString("  →  "),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = ObdColors.Success,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }

        // ECU Map Table for active protocol
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = ObdColors.Surface),
                border = BorderStroke(1.dp, ObdColors.Border),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Configured ECU Modules (${uiState.activeProtocol.ecus.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ObdColors.TextPrimary
                    )
                    Spacer(Modifier.height(8.dp))
                    uiState.activeProtocol.ecus.forEach { ecu ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ecu.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ObdColors.TextPrimary
                                )
                                Text(
                                    text = "${ecu.pids.size} live PIDs",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ObdColors.TextSecondary
                                )
                            }
                            Text(
                                text = "TX:${ecu.txHeader} RX:${ecu.rxFilter.ifBlank { "ANY" }}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = ObdColors.Secondary
                            )
                        }
                    }
                }
            }
        }

        // Quick switch between all registered protocols
        item {
            Text(
                text = "Registered Protocols",
                style = MaterialTheme.typography.labelMedium,
                color = ObdColors.TextSecondary
            )
        }
        items(uiState.protocols) { proto ->
            val selected = proto.id == uiState.activeProtocol.id
            Surface(
                color = if (selected) ObdColors.Primary.copy(alpha = 0.14f) else ObdColors.Surface,
                border = BorderStroke(1.dp, if (selected) ObdColors.Primary else ObdColors.Border),
                shape = RoundedCornerShape(10.dp),
                onClick = { onSelectProtocol(proto) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = proto.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) ObdColors.Primary else ObdColors.TextPrimary
                    )
                    Text(
                        text = "${proto.busType.label} • ${proto.ecus.size} ECU(s)",
                        style = MaterialTheme.typography.labelSmall,
                        color = ObdColors.TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun RawTerminalView(
    isConnected: Boolean,
    consoleLog: List<ConsoleEntry>,
    onSendCommand: (String) -> Unit,
    onClearLog: () -> Unit
) {
    var inputCmd by remember { mutableStateOf("") }
    val quickCmds = listOf("ATI", "ATRV", "ATDP", "0100", "03", "1902FF", "2101", "1800FF00")

    Column(modifier = Modifier.fillMaxSize()) {
        // Quick AT / Hex command chips
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(quickCmds) { cmd ->
                AssistChip(
                    onClick = { onSendCommand(cmd) },
                    enabled = isConnected,
                    label = { Text(cmd, fontFamily = FontFamily.Monospace) }
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Command Input Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = inputCmd,
                onValueChange = { inputCmd = it.uppercase() },
                placeholder = { Text("AT or Hex (e.g. ATSH7D0, 2101)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    if (inputCmd.isNotBlank()) {
                        onSendCommand(inputCmd)
                        inputCmd = ""
                    }
                },
                enabled = isConnected && inputCmd.isNotBlank(),
                contentPadding = PaddingValues(14.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
            }
            IconButton(onClick = onClearLog) {
                Icon(Icons.Default.DeleteSweep, contentDescription = "Clear Log", tint = ObdColors.TextSecondary)
            }
        }

        Spacer(Modifier.height(8.dp))

        // Monospace TX/RX Log
        Surface(
            color = ObdColors.Background,
            border = BorderStroke(1.dp, ObdColors.Border),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            if (consoleLog.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "ELM327 TX / RX frames will appear here.",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = ObdColors.TextSecondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    reverseLayout = true
                ) {
                    items(consoleLog.asReversed(), key = { it.id }) { entry ->
                        Column {
                            Text(
                                text = "> ${entry.command}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = ObdColors.Secondary
                            )
                            Text(
                                text = "< ${entry.response}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = if (entry.isError) ObdColors.Danger else ObdColors.Success
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddCustomProtocolDialog(
    onDismiss: () -> Unit,
    onCreate: (CustomProtocolSpec) -> Unit
) {
    var name by remember { mutableStateOf("Suzuki ABS Alt (760)") }
    var manufacturer by remember { mutableStateOf("Suzuki") }
    var elmProto by remember { mutableStateOf("ATSP6") }
    var txHeader by remember { mutableStateOf("760") }
    var rxFilter by remember { mutableStateOf("768") }
    var dtcRead by remember { mutableStateOf("1902FF") }
    var dtcClear by remember { mutableStateOf("14FFFFFF") }
    var pidName by remember { mutableStateOf("Wheel Speed FL") }
    var pidCmd by remember { mutableStateOf("221301") }
    var pidPrefix by remember { mutableStateOf("621301") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObdColors.Surface,
        title = { Text("Add Special / Custom Protocol") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Protocol Name") }, singleLine = true)
                OutlinedTextField(value = manufacturer, onValueChange = { manufacturer = it }, label = { Text("Make / OEM") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = elmProto, onValueChange = { elmProto = it.uppercase() }, label = { Text("ELM Proto") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = txHeader, onValueChange = { txHeader = it.uppercase() }, label = { Text("TX Header") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = rxFilter, onValueChange = { rxFilter = it.uppercase() }, label = { Text("RX Filter") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = dtcRead, onValueChange = { dtcRead = it.uppercase() }, label = { Text("DTC Read Hex") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = dtcClear, onValueChange = { dtcClear = it.uppercase() }, label = { Text("DTC Clear Hex") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = pidName, onValueChange = { pidName = it }, label = { Text("Custom PID Name") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = pidCmd, onValueChange = { pidCmd = it.uppercase() }, label = { Text("PID Cmd") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = pidPrefix, onValueChange = { pidPrefix = it.uppercase() }, label = { Text("Resp Prefix") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val safeId = "custom_${System.currentTimeMillis()}"
                    onCreate(
                        CustomProtocolSpec(
                            id = safeId,
                            name = name.ifBlank { "Custom Protocol" },
                            manufacturer = manufacturer.ifBlank { "Custom" },
                            elmProtocolCmd = elmProto.ifBlank { "ATSP6" },
                            txHeader = txHeader,
                            rxFilter = rxFilter,
                            dtcReadCommand = dtcRead.ifBlank { "03" },
                            dtcClearCommand = dtcClear.ifBlank { "04" },
                            customPidName = pidName.ifBlank { "Custom PID" },
                            customPidCommand = pidCmd.ifBlank { "010C" },
                            customPidPrefix = pidPrefix.ifBlank { "410C" },
                            customPidByteOffset = (pidPrefix.length / 2).coerceAtLeast(2),
                            customPidByteCount = 1,
                            customPidScale = 0.5
                        )
                    )
                }
            ) {
                Text("Save Protocol")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
