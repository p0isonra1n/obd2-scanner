package com.obd2scanner.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.obd2scanner.app.protocol.EcuModule
import com.obd2scanner.app.ui.LiveSensorState
import com.obd2scanner.app.ui.ScannerUiState
import com.obd2scanner.app.ui.theme.ObdColors

@Composable
fun LiveDataScreen(
    uiState: ScannerUiState,
    isConnected: Boolean,
    onTogglePolling: () -> Unit,
    onSelectEcu: (EcuModule) -> Unit,
    onTogglePid: (String) -> Unit
) {
    var showPidPicker by remember { mutableStateOf(false) }

    val displayedSensors = uiState.activeEcu.pids
        .filter { it.id in uiState.selectedPidIds }
        .map { pid -> uiState.liveSensors[pid.id] ?: LiveSensorState(pid = pid) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        // Control Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onTogglePolling,
                enabled = isConnected,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (uiState.isPollingLive) ObdColors.Warning else ObdColors.Primary
                ),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (uiState.isPollingLive) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = ObdColors.Background,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (uiState.isPollingLive) {
                        "Pause (${String.format("%.1f", uiState.pollRateHz)} Hz)"
                    } else {
                        "Start Live Data"
                    },
                    color = ObdColors.Background,
                    fontWeight = FontWeight.SemiBold
                )
            }

            OutlinedButton(
                onClick = { showPidPicker = true },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("PIDs (${displayedSensors.size})")
            }
        }

        // Quick ECU switcher strip for multi-ECU protocols (Suzuki CAN / K-Line)
        if (uiState.activeProtocol.ecus.size > 1) {
            Spacer(Modifier.height(8.dp))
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
        }

        Spacer(Modifier.height(10.dp))

        if (!isConnected) {
            Surface(
                color = ObdColors.Surface,
                border = BorderStroke(1.dp, ObdColors.Border),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Connect an ELM327 Bluetooth/Wi-Fi adapter or launch the Simulator on the Connect tab to stream live sensor data.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ObdColors.TextSecondary,
                    modifier = Modifier.padding(14.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
        }

        // Live Sensor Grid
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(displayedSensors, key = { it.pid.id }) { sensor ->
                LiveSensorCard(sensor = sensor)
            }
        }
    }

    if (showPidPicker) {
        AlertDialog(
            onDismissRequest = { showPidPicker = false },
            containerColor = ObdColors.Surface,
            title = {
                Text(
                    text = "Select ${uiState.activeEcu.shortName} PIDs",
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                ) {
                    items(uiState.activeEcu.pids) { pid ->
                        val checked = pid.id in uiState.selectedPidIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { onTogglePid(pid.id) }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pid.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ObdColors.TextPrimary
                                )
                                Text(
                                    text = "CMD ${pid.command} • ${pid.unit.ifBlank { "state" }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = ObdColors.TextSecondary
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPidPicker = false }) {
                    Text("Done")
                }
            }
        )
    }
}

@Composable
private fun LiveSensorCard(sensor: LiveSensorState) {
    val pid = sensor.pid
    val valueStr = sensor.latest?.formattedValue ?: "--"

    Card(
        colors = CardDefaults.cardColors(containerColor = ObdColors.Surface),
        border = BorderStroke(1.dp, ObdColors.Border),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = pid.name,
                    style = MaterialTheme.typography.labelMedium,
                    color = ObdColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = pid.command,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = ObdColors.TextSecondary.copy(alpha = 0.65f)
                )
            }

            Spacer(Modifier.height(6.dp))

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = valueStr,
                    style = MaterialTheme.typography.headlineMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = if (sensor.latest != null) ObdColors.Primary else ObdColors.TextSecondary,
                    maxLines = 1
                )
                if (pid.unit.isNotBlank()) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = pid.unit,
                        style = MaterialTheme.typography.labelMedium,
                        color = ObdColors.TextSecondary,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // Compact live sparkline
            SparklineChart(
                values = sensor.history,
                minBound = pid.minValue,
                maxBound = pid.maxValue,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
            )

            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Min ${sensor.minValue?.let { pid.format(it) } ?: "--"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = ObdColors.TextSecondary
                )
                Text(
                    text = "Max ${sensor.maxValue?.let { pid.format(it) } ?: "--"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = ObdColors.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun SparklineChart(
    values: List<Double>,
    minBound: Double,
    maxBound: Double,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Subtle baseline
            drawLine(
                color = ObdColors.Border,
                start = Offset(0f, size.height),
                end = Offset(size.width, size.height),
                strokeWidth = 1f
            )
            if (values.size < 2) return@Canvas

            val dataMin = minOf(minBound, values.min())
            val dataMax = maxOf(maxBound, values.max())
            val span = (dataMax - dataMin).takeIf { it > 0.0001 } ?: 1.0
            val stepX = size.width / (values.size - 1).coerceAtLeast(1)

            val path = Path()
            values.forEachIndexed { idx, v ->
                val x = idx * stepX
                val norm = ((v - dataMin) / span).coerceIn(0.0, 1.0).toFloat()
                val y = size.height - (norm * (size.height - 6f)) - 3f
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                color = ObdColors.Primary,
                style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}
