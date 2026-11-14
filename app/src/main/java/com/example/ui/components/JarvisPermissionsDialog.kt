package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.system.JarvisPermissionRequirement
import com.example.data.system.JarvisPermissionsState
import com.example.ui.theme.JarvisAmber
import com.example.ui.theme.JarvisCyan
import com.example.ui.theme.JarvisEmerald

/**
 * First-launch and on-demand instructional Permissions Manager dialog explaining why each
 * Android permission (Microphone, Accessibility, Phone/Contacts, Scoped Storage, Camera, Overlay)
 * is required for J.A.R.V.I.S. functionality.
 */
@Composable
fun JarvisPermissionsInstructionDialog(
    permissionsState: JarvisPermissionsState,
    onGrantRuntimePermissions: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = JarvisCyan,
                    modifier = Modifier.size(24.dp)
                )
                Column {
                    Text(
                        text = "J.A.R.V.I.S. System Permissions",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${permissionsState.grantedCount} of ${permissionsState.totalCount} capabilities active",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (permissionsState.allRuntimeGranted && permissionsState.isAccessibilityEnabled)
                            JarvisEmerald
                        else
                            JarvisAmber
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Grant runtime permissions and enable Accessibility so J.A.R.V.I.S. can listen cleanly, place direct calls, capture screenshots, scroll, and send messages across apps:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                permissionsState.requirements.forEach { item ->
                    PermissionRequirementRow(
                        item = item,
                        onActionClick = {
                            when (item.id) {
                                "ACCESSIBILITY" -> onOpenAccessibilitySettings()
                                "OVERLAY_HUD" -> onOpenOverlaySettings()
                                "NOTIFICATION_REPLY" -> onOpenNotificationSettings()
                                else -> onGrantRuntimePermissions()
                            }
                        }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!permissionsState.allRuntimeGranted) {
                        onGrantRuntimePermissions()
                    } else if (!permissionsState.isAccessibilityEnabled) {
                        onOpenAccessibilitySettings()
                    } else {
                        onDismiss()
                    }
                },
                modifier = Modifier.testTag("permissions_dialog_primary_button")
            ) {
                Text(
                    text = when {
                        !permissionsState.allRuntimeGranted -> "Grant Runtime Permissions"
                        !permissionsState.isAccessibilityEnabled -> "Enable Accessibility"
                        else -> "All Systems Ready"
                    }
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("permissions_dialog_close_button")
            ) {
                Text("Continue to HUD")
            }
        }
    )
}

@Composable
private fun PermissionRequirementRow(
    item: JarvisPermissionRequirement,
    onActionClick: () -> Unit
) {
    val icon: ImageVector = when (item.id) {
        "MICROPHONE" -> Icons.Default.Mic
        "ACCESSIBILITY" -> Icons.Default.AccessibilityNew
        "PHONE_CONTACTS" -> Icons.Default.PhoneInTalk
        "STORAGE_MEDIA" -> Icons.Default.FolderSpecial
        "CAMERA_VISION" -> Icons.Default.CameraAlt
        "OVERLAY_HUD" -> Icons.Default.Layers
        else -> Icons.Default.NotificationsActive
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onActionClick() }
            .testTag("perm_item_${item.id.lowercase()}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        ),
        border = BorderStroke(
            1.dp,
            if (item.isGranted) JarvisEmerald.copy(alpha = 0.45f) else JarvisAmber.copy(alpha = 0.55f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            if (item.isGranted)
                                JarvisEmerald.copy(alpha = 0.18f)
                            else
                                JarvisAmber.copy(alpha = 0.18f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (item.isGranted) Icons.Default.CheckCircle else icon,
                        contentDescription = null,
                        tint = if (item.isGranted) JarvisEmerald else JarvisAmber,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = item.rationale,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (item.isGranted)
                    JarvisEmerald.copy(alpha = 0.2f)
                else
                    JarvisCyan.copy(alpha = 0.2f),
                border = BorderStroke(
                    1.dp,
                    if (item.isGranted) JarvisEmerald else JarvisCyan
                )
            ) {
                Text(
                    text = item.actionLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (item.isGranted) JarvisEmerald else JarvisCyan,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}
