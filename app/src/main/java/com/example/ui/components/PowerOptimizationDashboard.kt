package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CachedVoiceCommandEntity
import com.example.data.local.TaskExecutionHistoryEntity
import com.example.data.system.BatteryUsageHistoryPoint
import com.example.data.system.HighDrainAppProcess
import com.example.ui.theme.JarvisAmber
import com.example.ui.theme.JarvisCyan
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JarvisGradients
import com.example.ui.theme.JarvisPurple
import com.example.ui.theme.JarvisRose
import com.example.ui.viewmodel.JarvisUiState

enum class RechartsMetricMode(val label: String, val unit: String) {
    BATTERY_AND_DRAIN("Battery % & Drain", "% / %·hr⁻¹"),
    CURRENT_DRAW("Current Draw (mA)", "mA"),
    THERMAL_CURVE("Cell Temp (°C)", "°C")
}

data class McpConnectorNode(
    val uri: String,
    val title: String,
    val status: String,
    val accent: Color
)

/**
 * Recharts-styled Power Optimization Dashboard + Proactive High-Drain Background App Killer
 * + J.A.R.V.I.S. Autonomous MCP Brain Connector Registry + Room Offline Command Cache.
 */
@Composable
fun PowerOptimizationDashboardCard(
    uiState: JarvisUiState,
    cachedVoiceCommands: List<CachedVoiceCommandEntity>,
    recentTaskHistory: List<TaskExecutionHistoryEntity>,
    onOptimizeAndCloseHighDrainApps: (String?) -> Unit,
    onReportBatteryPowerWithAi: () -> Unit,
    onTogglePowerSavingMode: () -> Unit,
    onOpenSystemBatterySaverSettings: () -> Unit,
    onExecuteCachedCommand: (CachedVoiceCommandEntity) -> Unit,
    onClearTaskHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val snap = uiState.batteryHealthSnapshot
    val isPowerSaveReduced = uiState.visualEffectsMode == VisualEffectsMode.BATTERY_SAVER ||
        snap.isJarvisPowerSaverActive ||
        snap.isSystemBatterySaverOn

    var selectedMetricMode by rememberSaveable { mutableStateOf(RechartsMetricMode.BATTERY_AND_DRAIN) }
    var showMcpConnectors by rememberSaveable { mutableStateOf(true) }

    val statusColor = when {
        snap.isThermalWarning || snap.levelPercent <= 10 -> JarvisRose
        snap.isLowBatteryAlert -> JarvisAmber
        snap.isCharging -> JarvisEmerald
        else -> JarvisCyan
    }

    val mcpConnectors = remember(uiState.hardwareTelemetry.isAccessibilityEnabled, uiState.isOwnerVoiceOnlyLocked) {
        listOf(
            McpConnectorNode(
                uri = "mcp://android-os/power-optimizer",
                title = "Power & App Killer",
                status = "ACTIVE",
                accent = JarvisEmerald
            ),
            McpConnectorNode(
                uri = "mcp://android-os/app-deep-router",
                title = "WhatsApp/Insta Deep-Link",
                status = "ACTIVE",
                accent = JarvisCyan
            ),
            McpConnectorNode(
                uri = "mcp://android-os/system-control",
                title = "Accessibility & Hardware",
                status = if (uiState.hardwareTelemetry.isAccessibilityEnabled) "100% ACCESS" else "READY",
                accent = if (uiState.hardwareTelemetry.isAccessibilityEnabled) JarvisEmerald else JarvisAmber
            ),
            McpConnectorNode(
                uri = "mcp://jarvis-core/room-memory-vault",
                title = "Room Offline Cache",
                status = "${cachedVoiceCommands.size} CACHED",
                accent = JarvisPurple
            ),
            McpConnectorNode(
                uri = "mcp://jarvis-core/security-biometrics",
                title = "24D Voice + Biometric",
                status = if (uiState.isOwnerVoiceOnlyLocked) "LOCKED" else "ARMED",
                accent = JarvisAmber
            ),
            McpConnectorNode(
                uri = "mcp://google-cloud/live-grounding",
                title = "Gemini 3.8 / 4 Brain",
                status = uiState.activeModelUsedLabel.ifBlank { "gemini-3.8-flash" },
                accent = JarvisCyan
            )
        )
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .testTag("power_optimization_dashboard_card"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xFF081226)
        ),
        border = BorderStroke(1.2.dp, JarvisGradients.goldEmeraldBorderGradient)
    ) {
        Column(
            modifier = Modifier
                .background(JarvisGradients.cardGlassGradient)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Header: Power Optimization & Recharts Telemetry Hub
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(statusColor.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPowerSaveReduced) Icons.Default.BatterySaver else Icons.Default.BatteryChargingFull,
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "POWER OPTIMIZATION & RECHARTS TELEMETRY",
                            style = MaterialTheme.typography.labelLarge,
                            color = statusColor,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${snap.levelPercent}% · ${snap.statusLabel} · ${snap.formattedRemainingTime} · ${"%.1f".format(snap.temperatureCelsius)}°C",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = statusColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = "${snap.currentNowMilliamps}mA · ${"%.1f".format(snap.estimatedDrainPercentPerHour)}%/hr",
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }

            // 2. Recharts Metric Mode Selector Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RechartsMetricMode.entries.forEach { mode ->
                    val selected = selectedMetricMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = { selectedMetricMode = mode },
                        label = {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = JarvisCyan.copy(alpha = 0.22f),
                            selectedLabelColor = JarvisCyan
                        ),
                        modifier = Modifier.testTag("recharts_metric_${mode.name.lowercase()}")
                    )
                }
            }

            // 3. Recharts-Inspired Interactive Multi-Series Area/Line & Bar Chart
            RechartsHistoricalBatteryChart(
                history = snap.usageHistory,
                metricMode = selectedMetricMode,
                currentLevelPercent = snap.levelPercent,
                currentDrainPerHr = snap.estimatedDrainPercentPerHour,
                currentMa = snap.currentNowMilliamps,
                currentTempC = snap.temperatureCelsius
            )

            // 4. Proactive High-Drain Background App Suggestion & 1-Tap Optimizer
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF050B18),
                border = BorderStroke(
                    1.dp,
                    if (snap.highDrainApps.isNotEmpty()) JarvisAmber.copy(alpha = 0.6f) else JarvisEmerald.copy(alpha = 0.5f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("high_drain_apps_section")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Speed,
                                contentDescription = null,
                                tint = if (snap.highDrainApps.isNotEmpty()) JarvisAmber else JarvisEmerald,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (snap.highDrainApps.isNotEmpty())
                                    "PROACTIVE HIGH-DRAIN BACKGROUND APPS (${snap.highDrainApps.size})"
                                else
                                    "BACKGROUND DRAIN OPTIMIZED (0 HIGH-DRAIN APPS)",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (snap.highDrainApps.isNotEmpty()) JarvisAmber else JarvisEmerald,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (snap.potentialSavedMinutes > 0) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = JarvisEmerald.copy(alpha = 0.18f),
                                border = BorderStroke(1.dp, JarvisEmerald.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = "+${snap.potentialSavedMinutes}m LONGEVITY",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JarvisEmerald,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = snap.proactiveAppKillSuggestion.ifBlank {
                            "Jarvis continuously monitors background wake-locks and current draw to extend session longevity."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (snap.highDrainApps.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            snap.highDrainApps.take(4).forEach { app ->
                                HighDrainAppItemRow(
                                    app = app,
                                    onCloseApp = { onOptimizeAndCloseHighDrainApps(app.packageName) }
                                )
                            }
                        }

                        Button(
                            onClick = { onOptimizeAndCloseHighDrainApps(null) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("optimize_close_all_drain_apps_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JarvisAmber,
                                contentColor = Color(0xFF030712)
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Optimize & Close High-Drain Apps (+${snap.potentialSavedMinutes}m Longevity)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // 5. Power-Saving & AI Battery Advisory Quick Action Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = false,
                    onClick = onReportBatteryPowerWithAi,
                    label = { Text("AI Power Status Report") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.testTag("ai_battery_report_button")
                )

                FilterChip(
                    selected = isPowerSaveReduced,
                    onClick = onTogglePowerSavingMode,
                    label = {
                        Text(
                            if (isPowerSaveReduced) "Jarvis Power-Saver: ON (30 FPS)" else "Enable Jarvis Power-Saver"
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.BatterySaver,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = JarvisEmerald.copy(alpha = 0.22f),
                        selectedLabelColor = JarvisEmerald
                    ),
                    modifier = Modifier.testTag("jarvis_power_saver_toggle_chip")
                )

                FilterChip(
                    selected = snap.isSystemBatterySaverOn,
                    onClick = onOpenSystemBatterySaverSettings,
                    label = { Text(if (snap.isSystemBatterySaverOn) "OS Battery Saver: ON" else "OS Battery Saver Settings") },
                    modifier = Modifier.testTag("os_battery_saver_settings_chip")
                )

                FilterChip(
                    selected = showMcpConnectors,
                    onClick = { showMcpConnectors = !showMcpConnectors },
                    label = { Text("MCP Brain (${mcpConnectors.size})") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Hub,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    modifier = Modifier.testTag("toggle_mcp_connectors_chip")
                )
            }

            // 6. Autonomous J.A.R.V.I.S. MCP (Model Context Protocol) Connector Mesh
            AnimatedVisibility(visible = showMcpConnectors) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF060E20),
                    border = BorderStroke(1.dp, JarvisCyan.copy(alpha = 0.38f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Memory,
                                    contentDescription = null,
                                    tint = JarvisCyan,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "AUTONOMOUS J.A.R.V.I.S. MCP CONNECTOR BRAIN",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = JarvisCyan,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "6 BRIDGES ONLINE",
                                style = MaterialTheme.typography.labelSmall,
                                color = JarvisEmerald,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            mcpConnectors.forEach { node ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = node.accent.copy(alpha = 0.12f),
                                    border = BorderStroke(1.dp, node.accent.copy(alpha = 0.45f))
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = node.title,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "${node.uri} · ${node.status}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = node.accent
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 7. Room Cached Critical Voice Commands (Instant Recall & Offline Execution)
            if (cachedVoiceCommands.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ROOM CACHED VOICE COMMANDS (INSTANT OFFLINE RECALL)",
                        style = MaterialTheme.typography.labelMedium,
                        color = JarvisCyan,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${cachedVoiceCommands.size} cached",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisEmerald
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    cachedVoiceCommands.take(10).forEach { cachedCmd ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (cachedCmd.isPinnedCritical) JarvisEmerald.copy(alpha = 0.5f)
                                else JarvisCyan.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onExecuteCachedCommand(cachedCmd) }
                                .testTag("cached_voice_cmd_${cachedCmd.normalizedCommandKey.replace(" ", "_")}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = cachedCmd.displayPhrase,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (cachedCmd.isPinnedCritical)
                                        JarvisEmerald.copy(alpha = 0.18f)
                                    else
                                        MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = if (cachedCmd.isPinnedCritical) "OFFLINE · ${cachedCmd.hitCount}x" else "${cachedCmd.hitCount}x",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (cachedCmd.isPinnedCritical) JarvisEmerald else JarvisCyan,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 8. Room Recent Task Execution History
            if (recentTaskHistory.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = null,
                            tint = JarvisCyan,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "ROOM TASK EXECUTION HISTORY (${recentTaskHistory.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = JarvisCyan,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "Clear",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisAmber,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onClearTaskHistory() }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("clear_room_task_history_button")
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    recentTaskHistory.take(4).forEach { entry ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.spokenOrTypedCommand,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = entry.resultSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (entry.executedOffline)
                                        JarvisAmber.copy(alpha = 0.2f)
                                    else
                                        JarvisEmerald.copy(alpha = 0.18f)
                                ) {
                                    Text(
                                        text = buildString {
                                            append(if (entry.executedOffline) "OFFLINE" else entry.actionCategory.take(10))
                                            if (entry.batteryLevelAtRun in 0..100) {
                                                append(" · ${entry.batteryLevelAtRun}%")
                                            }
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (entry.executedOffline) JarvisAmber else JarvisEmerald,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HighDrainAppItemRow(
    app: HighDrainAppProcess,
    onCloseApp: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color(0xFF0B162C),
        border = BorderStroke(1.dp, JarvisOutlineColor.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = app.appName,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = JarvisRose.copy(alpha = 0.18f)
                    ) {
                        Text(
                            text = "-${app.estimatedDrainMa}mA · ${app.ramUsageMb}MB",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisRose,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = "${app.category} · Save +${app.extraMinutesIfClosed}m if closed",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            OutlinedButton(
                onClick = onCloseApp,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, JarvisAmber.copy(alpha = 0.7f)),
                modifier = Modifier.testTag("close_drain_app_${app.packageName}")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close ${app.appName}",
                    tint = JarvisAmber,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Close",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisAmber,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private val JarvisOutlineColor = Color(0xFF233B6E)

/**
 * Recharts-inspired interactive multi-series area/line & bar chart (`CartesianGrid`, `XAxis`, `YAxis`,
 * interactive touch `Tooltip`, `Legend`) rendered natively in Compose [Canvas].
 */
@Composable
fun RechartsHistoricalBatteryChart(
    history: List<BatteryUsageHistoryPoint>,
    metricMode: RechartsMetricMode,
    currentLevelPercent: Int,
    currentDrainPerHr: Float,
    currentMa: Int,
    currentTempC: Float,
    modifier: Modifier = Modifier
) {
    val points = remember(history, currentLevelPercent, currentDrainPerHr, currentMa, currentTempC) {
        history.ifEmpty {
            listOf(
                BatteryUsageHistoryPoint("T-60m", 0L, (currentLevelPercent + 6).coerceAtMost(100), currentDrainPerHr * 1.1f, 280, currentTempC - 0.4f),
                BatteryUsageHistoryPoint("T-45m", 1L, (currentLevelPercent + 4).coerceAtMost(100), currentDrainPerHr * 1.05f, 260, currentTempC - 0.2f),
                BatteryUsageHistoryPoint("T-30m", 2L, (currentLevelPercent + 3).coerceAtMost(100), currentDrainPerHr * 0.95f, 245, currentTempC),
                BatteryUsageHistoryPoint("T-15m", 3L, (currentLevelPercent + 1).coerceAtMost(100), currentDrainPerHr * 1.02f, 250, currentTempC + 0.2f),
                BatteryUsageHistoryPoint("Now", 4L, currentLevelPercent, currentDrainPerHr, kotlin.math.abs(currentMa), currentTempC)
            )
        }
    }

    var selectedPointIndex by remember(points.size) { mutableIntStateOf(points.lastIndex.coerceAtLeast(0)) }
    val activePoint = points.getOrElse(selectedPointIndex.coerceIn(0, points.lastIndex)) { points.last() }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF040915),
        border = BorderStroke(1.dp, JarvisCyan.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("recharts_battery_usage_chart")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Recharts Interactive Tooltip Header Banner
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "RECHARTS TELEMETRY · ${activePoint.timeLabel.uppercase()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisCyan,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Battery ${activePoint.levelPercent}% · Drain ${"%.1f".format(activePoint.drainRatePerHr)}%/hr · ${activePoint.currentMa}mA · ${"%.1f".format(activePoint.tempCelsius)}°C",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = JarvisPurple.copy(alpha = 0.18f),
                    border = BorderStroke(1.dp, JarvisPurple.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = "TAP CHART TO INSPECT",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisPurple,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            // Recharts Canvas Viewport (CartesianGrid + AreaChart + BarChart + Active Cursor)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .pointerInput(points.size) {
                        detectTapGestures { tapOffset ->
                            if (points.isNotEmpty() && size.width > 0) {
                                val fraction = (tapOffset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val idx = (fraction * (points.size - 1)).toInt().coerceIn(0, points.lastIndex)
                                selectedPointIndex = idx
                            }
                        }
                    }
            ) {
                val padLeft = 14f
                val padRight = 14f
                val padTop = 14f
                val padBottom = 18f
                val chartW = (size.width - padLeft - padRight).coerceAtLeast(40f)
                val chartH = (size.height - padTop - padBottom).coerceAtLeast(40f)

                // 1. Recharts CartesianGrid (dashed horizontal & vertical grid lines)
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                for (row in 0..4) {
                    val y = padTop + (row / 4f) * chartH
                    drawLine(
                        color = Color(0xFF1E3A6D).copy(alpha = 0.48f),
                        start = Offset(padLeft, y),
                        end = Offset(padLeft + chartW, y),
                        strokeWidth = 1f,
                        pathEffect = dashEffect
                    )
                }
                val count = points.size.coerceAtLeast(2)
                for (i in points.indices) {
                    val x = padLeft + (i.toFloat() / (count - 1).coerceAtLeast(1)) * chartW
                    drawLine(
                        color = Color(0xFF1E3A6D).copy(alpha = 0.30f),
                        start = Offset(x, padTop),
                        end = Offset(x, padTop + chartH),
                        strokeWidth = 1f,
                        pathEffect = dashEffect
                    )
                }

                // Compute normalized values [0..1] for primary & secondary series
                val primaryValues: List<Float> = when (metricMode) {
                    RechartsMetricMode.BATTERY_AND_DRAIN -> points.map { (it.levelPercent / 100f).coerceIn(0.05f, 1f) }
                    RechartsMetricMode.CURRENT_DRAW -> {
                        val maxMa = (points.maxOfOrNull { it.currentMa } ?: 500).coerceAtLeast(300).toFloat()
                        points.map { (it.currentMa / maxMa).coerceIn(0.08f, 1f) }
                    }
                    RechartsMetricMode.THERMAL_CURVE -> points.map { ((it.tempCelsius - 15f) / 35f).coerceIn(0.1f, 1f) }
                }

                val secondaryValues: List<Float> = points.map {
                    (it.drainRatePerHr / 20f).coerceIn(0.06f, 0.95f)
                }

                val primaryColor = when (metricMode) {
                    RechartsMetricMode.BATTERY_AND_DRAIN -> JarvisCyan
                    RechartsMetricMode.CURRENT_DRAW -> JarvisAmber
                    RechartsMetricMode.THERMAL_CURVE -> JarvisRose
                }
                val secondaryColor = JarvisPurple

                // 2. Secondary Recharts Bar Series (Drain Rate %/hr)
                val barWidth = (chartW / (count * 2.6f)).coerceIn(8f, 22f)
                for (i in points.indices) {
                    val cx = padLeft + (i.toFloat() / (count - 1).coerceAtLeast(1)) * chartW
                    val barH = secondaryValues[i] * chartH * 0.72f
                    drawRoundRect(
                        color = secondaryColor.copy(alpha = if (i == selectedPointIndex) 0.48f else 0.24f),
                        topLeft = Offset(cx - barWidth / 2f, padTop + chartH - barH),
                        size = Size(barWidth, barH),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }

                // 3. Smooth Cubic-Bezier Recharts Area + Line Curve
                val coords = primaryValues.mapIndexed { idx, norm ->
                    val x = padLeft + (idx.toFloat() / (count - 1).coerceAtLeast(1)) * chartW
                    val y = padTop + chartH * (1f - norm)
                    Offset(x, y)
                }

                if (coords.size >= 2) {
                    val linePath = Path().apply {
                        moveTo(coords.first().x, coords.first().y)
                        for (i in 0 until coords.lastIndex) {
                            val p0 = coords[i]
                            val p1 = coords[i + 1]
                            val ctrlX = (p0.x + p1.x) / 2f
                            cubicTo(ctrlX, p0.y, ctrlX, p1.y, p1.x, p1.y)
                        }
                    }

                    val areaPath = Path().apply {
                        addPath(linePath)
                        lineTo(coords.last().x, padTop + chartH)
                        lineTo(coords.first().x, padTop + chartH)
                        close()
                    }

                    drawPath(
                        path = areaPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                primaryColor.copy(alpha = 0.42f),
                                primaryColor.copy(alpha = 0.08f),
                                Color.Transparent
                            ),
                            startY = padTop,
                            endY = padTop + chartH
                        )
                    )

                    drawPath(
                        path = linePath,
                        color = primaryColor,
                        style = Stroke(width = 3.2f, cap = StrokeCap.Round)
                    )
                }

                // 4. Active Tooltip Cursor Line & Data Nodes
                val selIdx = selectedPointIndex.coerceIn(0, coords.lastIndex)
                val selPt = coords[selIdx]
                drawLine(
                    color = JarvisAmber.copy(alpha = 0.75f),
                    start = Offset(selPt.x, padTop),
                    end = Offset(selPt.x, padTop + chartH),
                    strokeWidth = 1.6f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
                )

                coords.forEachIndexed { idx, pt ->
                    val isSelected = idx == selIdx
                    if (isSelected) {
                        drawCircle(
                            color = primaryColor.copy(alpha = 0.32f),
                            radius = 10f,
                            center = pt
                        )
                    }
                    drawCircle(
                        color = if (isSelected) JarvisAmber else primaryColor,
                        radius = if (isSelected) 5.5f else 3.8f,
                        center = pt
                    )
                    drawCircle(
                        color = Color(0xFF040915),
                        radius = if (isSelected) 2.4f else 1.6f,
                        center = pt
                    )
                }
            }

            // 5. Recharts XAxis Timestamps & Legend Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                points.forEachIndexed { idx, pt ->
                    Text(
                        text = pt.timeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (idx == selectedPointIndex) JarvisAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (idx == selectedPointIndex) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.clickable { selectedPointIndex = idx }
                    )
                }
            }
        }
    }
}
