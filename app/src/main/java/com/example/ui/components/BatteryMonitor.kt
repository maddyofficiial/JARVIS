package com.example.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.JarvisAmber
import com.example.ui.theme.JarvisCyan
import com.example.ui.theme.JarvisEmerald
import com.example.ui.theme.JarvisRose

/**
 * Snapshot of device battery level, charging status, power source, and thermal telemetry
 * retrieved via Android's [BatteryManager] API.
 */
data class BatteryMonitorState(
    val levelPercent: Int = 100,
    val statusLabel: String = "Nominal",
    val isCharging: Boolean = false,
    val powerSourceLabel: String = "Battery",
    val temperatureCelsius: Float = 28.0f,
    val voltageMillivolts: Int = 4100,
    val isBatterySaverOn: Boolean = false
)

/**
 * Reads the current [BatteryMonitorState] using Android's [BatteryManager] system service
 * and optional sticky [Intent.ACTION_BATTERY_CHANGED] extras.
 */
fun queryBatteryMonitorState(context: Context, batteryIntent: Intent? = null): BatteryMonitorState {
    val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager

    val stickyIntent = batteryIntent ?: runCatching {
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }.getOrNull()

    val bmCapacity = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        ?.takeIf { it in 0..100 }

    val intentLevel = stickyIntent?.let { intent ->
        val rawLevel = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (rawLevel >= 0 && scale > 0) ((rawLevel * 100f) / scale).toInt().coerceIn(0, 100) else null
    }

    val levelPercent = bmCapacity ?: intentLevel ?: 100

    val statusInt = stickyIntent?.getIntExtra(
        BatteryManager.EXTRA_STATUS,
        BatteryManager.BATTERY_STATUS_UNKNOWN
    ) ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS)
            ?: BatteryManager.BATTERY_STATUS_UNKNOWN
    } else {
        BatteryManager.BATTERY_STATUS_UNKNOWN
    }

    val bmCharging = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        batteryManager?.isCharging == true
    } else {
        false
    }

    val isCharging = bmCharging ||
        statusInt == BatteryManager.BATTERY_STATUS_CHARGING ||
        statusInt == BatteryManager.BATTERY_STATUS_FULL

    val statusLabel = when (statusInt) {
        BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
        BatteryManager.BATTERY_STATUS_FULL -> "Full"
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Plugged"
        BatteryManager.BATTERY_STATUS_DISCHARGING -> if (levelPercent <= 20) "Low" else "Discharging"
        else -> if (isCharging) "Charging" else "Active"
    }

    val pluggedInt = stickyIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
    val powerSourceLabel = when (pluggedInt) {
        BatteryManager.BATTERY_PLUGGED_AC -> "AC Fast"
        BatteryManager.BATTERY_PLUGGED_USB -> "USB"
        BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
        else -> if (isCharging) "External" else "Internal"
    }

    val rawTempTenths = stickyIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 280) ?: 280
    val tempC = (rawTempTenths / 10f).coerceIn(0f, 95f)
    val voltageMv = stickyIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 4100) ?: 4100
    val isSaver = powerManager?.isPowerSaveMode == true

    return BatteryMonitorState(
        levelPercent = levelPercent,
        statusLabel = statusLabel,
        isCharging = isCharging,
        powerSourceLabel = powerSourceLabel,
        temperatureCelsius = tempC,
        voltageMillivolts = voltageMv,
        isBatterySaverOn = isSaver
    )
}

/**
 * Observes real-time battery updates from Android's [BatteryManager] API and [Intent.ACTION_BATTERY_CHANGED].
 */
@Composable
fun rememberBatteryMonitorState(): State<BatteryMonitorState> {
    val context = LocalContext.current
    val state = remember { mutableStateOf(queryBatteryMonitorState(context)) }

    DisposableEffect(context) {
        state.value = queryBatteryMonitorState(context)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (ctx != null) {
                    state.value = queryBatteryMonitorState(ctx, intent)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        runCatching {
            context.registerReceiver(receiver, filter)
        }
        onDispose {
            runCatching {
                context.unregisterReceiver(receiver)
            }
        }
    }
    return state
}

/**
 * Unobtrusive HUD status indicator that displays the device's real-time battery level and status
 * via Android's [BatteryManager] API. Tapping the pill expands compact voltage/thermal diagnostics.
 */
@Composable
fun BatteryMonitor(
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val batteryState by rememberBatteryMonitorState()
    var showDetails by rememberSaveable { mutableStateOf(false) }

    val indicatorColor: Color = when {
        batteryState.isCharging -> JarvisEmerald
        batteryState.levelPercent <= 20 -> JarvisRose
        batteryState.isBatterySaverOn || batteryState.levelPercent <= 35 -> JarvisAmber
        else -> JarvisCyan
    }

    val batteryIcon = when {
        batteryState.isCharging -> Icons.Default.BatteryChargingFull
        batteryState.isBatterySaverOn -> Icons.Default.BatterySaver
        batteryState.levelPercent <= 20 -> Icons.Default.BatteryAlert
        batteryState.levelPercent >= 90 -> Icons.Default.BatteryFull
        else -> Icons.Default.BatteryStd
    }

    Surface(
        modifier = modifier
            .animateContentSize()
            .clip(RoundedCornerShape(10.dp))
            .clickable { showDetails = !showDetails }
            .semantics {
                contentDescription =
                    "Battery Monitor: ${batteryState.levelPercent}% ${batteryState.statusLabel}"
            }
            .testTag("hud_battery_monitor"),
        shape = RoundedCornerShape(10.dp),
        color = indicatorColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, indicatorColor.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = if (compact) 8.dp else 10.dp,
                vertical = if (compact) 4.dp else 5.dp
            )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = batteryIcon,
                    contentDescription = null,
                    tint = indicatorColor,
                    modifier = Modifier.size(if (compact) 14.dp else 16.dp)
                )

                Text(
                    text = "${batteryState.levelPercent}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = indicatorColor,
                    fontWeight = FontWeight.Bold
                )

                if (!compact) {
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(indicatorColor.copy(alpha = 0.7f))
                    )
                    Text(
                        text = batteryState.statusLabel.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(visible = showDetails) {
                Column(modifier = Modifier.padding(top = 4.dp)) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${batteryState.statusLabel} (${batteryState.powerSourceLabel}) · ${batteryState.temperatureCelsius}°C · ${batteryState.voltageMillivolts}mV",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
