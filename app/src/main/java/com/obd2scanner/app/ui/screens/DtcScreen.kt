package com.obd2scanner.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.ManageSearch
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.obd2scanner.app.protocol.DtcCode
import com.obd2scanner.app.protocol.DtcStatus
import com.obd2scanner.app.protocol.EcuModule
import com.obd2scanner.app.ui.ScannerUiState
import com.obd2scanner.app.ui.theme.ObdColors

@Composable
fun DtcScreen(
    uiState: ScannerUiState,
    isConnected: Boolean,
    onSelectEcu: (EcuModule) -> Unit,
    onReadCodes: () -> Unit,
    onScanAllEcus: () -> Unit,
    onClearCurrentEcu: () -> Unit,
    onClearAllEcus: () -> Unit
) {
    var showClearDialog by remember { mutableStateOf(false) }
    val hasMultiEcu = uiState.activeProtocol.ecus.size > 1

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        // Multi-ECU quick selector (Suzuki CAN / K-Line)
        if (hasMultiEcu) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(uiState.activeProtocol.ecus) { ecu ->
                    val selected = ecu.id == uiState.activeEcu.id
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectEcu(ecu) },
                        label = { Text(ecu.shortName) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ObdColors.Secondary.copy(alpha = 0.2f),
                            selectedLabelColor = ObdColors.Secondary
                        )
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // Action Buttons Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onReadCodes,
                enabled = isConnected && !uiState.isBusyDtc,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Read ${uiState.activeEcu.shortName}")
            }

            OutlinedButton(
                onClick = { showClearDialog = true },
                enabled = isConnected && !uiState.isBusyDtc,
                border = BorderStroke(1.dp, ObdColors.Danger.copy(alpha = 0.6f))
            ) {
                Icon(
                    Icons.Default.DeleteForever,
                    contentDescription = null,
                    tint = ObdColors.Danger,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("Reset", color = ObdColors.Danger)
            }
        }

        if (hasMultiEcu) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onScanAllEcus,
                enabled = isConnected && !uiState.isBusyDtc,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, ObdColors.Primary.copy(alpha = 0.6f))
            ) {
                Icon(
                    Icons.Default.ManageSearch,
                    contentDescription = null,
                    tint = ObdColors.Primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Scan All ${uiState.activeProtocol.ecus.size} ${uiState.activeProtocol.manufacturer} ECUs",
                    color = ObdColors.Primary
                )
            }
        }

        // Progress Indicator
        if (uiState.isBusyDtc) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = ObdColors.Primary,
                trackColor = ObdColors.SurfaceElevated
            )
            uiState.scanProgressText?.let { txt ->
                Spacer(Modifier.height(4.dp))
                Text(txt, style = MaterialTheme.typography.labelSmall, color = ObdColors.TextSecondary)
            }
        }

        Spacer(Modifier.height(12.dp))

        // Summary / Results List
        if (uiState.lastDtcScanTimeMs == null && uiState.dtcCodes.isEmpty()) {
            Surface(
                color = ObdColors.Surface,
                border = BorderStroke(1.dp, ObdColors.Border),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "Diagnostic Trouble Codes",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ObdColors.TextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (isConnected) {
                            "Tap 'Read ${uiState.activeEcu.shortName}' to query stored/pending codes, or 'Scan All ECUs' to run an SZ Viewer-style full vehicle scan."
                        } else {
                            "Connect an adapter or start the built-in Simulator on the Connect tab first."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = ObdColors.TextSecondary
                    )
                }
            }
        } else if (uiState.dtcCodes.isEmpty()) {
            Surface(
                color = ObdColors.Success.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, ObdColors.Success.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = ObdColors.Success,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "No Fault Codes Found",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = ObdColors.Success
                        )
                        Text(
                            text = "Scanned ECU(s) reported zero stored, pending, or UDS fault codes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ObdColors.TextSecondary
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(uiState.dtcCodes) { dtc ->
                    DtcCard(dtc = dtc)
                }
            }
        }
    }

    // Clear / Reset Confirmation Dialog
    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = ObdColors.Surface,
            icon = {
                Icon(Icons.Default.Warning, contentDescription = null, tint = ObdColors.Danger)
            },
            title = { Text("Reset / Clear Trouble Codes?") },
            text = {
                Text(
                    text = "This sends the ECU Clear Diagnostic Information command (OBD2 Mode 04 / UDS 0x14 / KWP 0x14), resets the Check Engine Light (MIL), and clears readiness monitors.\n\nEnsure ignition is ON and the engine is OFF.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ObdColors.TextSecondary
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hasMultiEcu) {
                        TextButton(
                            onClick = {
                                showClearDialog = false
                                onClearAllEcus()
                            }
                        ) {
                            Text("Clear All ECUs", color = ObdColors.Danger)
                        }
                    }
                    Button(
                        onClick = {
                            showClearDialog = false
                            onClearCurrentEcu()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ObdColors.Danger)
                    ) {
                        Text("Clear ${uiState.activeEcu.shortName}", color = ObdColors.Background)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun DtcCard(dtc: DtcCode) {
    val badgeColor = when (dtc.status) {
        DtcStatus.STORED, DtcStatus.UDS_CONFIRMED, DtcStatus.PERMANENT -> ObdColors.Danger
        DtcStatus.PENDING, DtcStatus.UDS_PENDING -> ObdColors.Warning
        DtcStatus.UDS_HISTORIC -> ObdColors.Secondary
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = ObdColors.Surface),
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = dtc.code,
                        style = MaterialTheme.typography.titleLarge,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = badgeColor
                    )
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = ObdColors.SurfaceElevated,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = dtc.ecuName,
                            style = MaterialTheme.typography.labelSmall,
                            color = ObdColors.Secondary,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }

                Surface(
                    color = badgeColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = dtc.status.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            Text(
                text = dtc.description,
                style = MaterialTheme.typography.bodyMedium,
                color = ObdColors.TextPrimary
            )

            if (dtc.rawHex.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Raw: ${dtc.rawHex}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = ObdColors.TextSecondary
                )
            }
        }
    }
}
