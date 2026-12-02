package com.fourteenzones.serveeasy.feature.bookings.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.ConflictAlert
import com.fourteenzones.serveeasy.core.domain.model.SyncStatus
import com.fourteenzones.serveeasy.core.domain.model.WebSocketState
import com.fourteenzones.serveeasy.feature.bookings.ui.theme.statusColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BookingStatusBadge(
    status: BookingStatus,
    modifier: Modifier = Modifier,
) {
    val color = status.statusColor()
    Surface(
        modifier = modifier,
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(999.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(color),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = status.displayName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = color,
            )
        }
    }
}

@Composable
fun SyncStateChip(
    syncStatus: SyncStatus,
    modifier: Modifier = Modifier,
) {
    if (syncStatus == SyncStatus.SYNCED) return
    val (label, tint) =
        when (syncStatus) {
            SyncStatus.PENDING_SYNC -> "Queued Offline" to Color(0xFFD97706)
            SyncStatus.CONFLICT -> "Sync Conflict" to Color(0xFFDC2626)
            SyncStatus.SYNCED -> return
        }
    Surface(
        modifier = modifier,
        color = tint.copy(alpha = 0.14f),
        shape = RoundedCornerShape(6.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Sync,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(13.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
fun ConnectivityStatusBanner(
    isOnline: Boolean,
    pendingSyncCount: Int,
    modifier: Modifier = Modifier,
) {
    if (isOnline && pendingSyncCount == 0) return
    val containerColor =
        if (!isOnline) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.tertiaryContainer
        }
    val contentColor =
        if (!isOnline) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onTertiaryContainer
        }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = containerColor,
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (!isOnline) Icons.Default.CloudOff else Icons.Default.Sync,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text =
                    if (!isOnline) {
                        "Offline mode — changes are cached locally" +
                            if (pendingSyncCount > 0) " ($pendingSyncCount queued)" else ""
                    } else {
                        "Syncing $pendingSyncCount queued offline update(s)..."
                    },
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = contentColor,
            )
        }
    }
}

@Composable
fun LiveSyncHeaderRow(
    webSocketState: WebSocketState,
    lastSyncedAtMillis: Long?,
    modifier: Modifier = Modifier,
) {
    val (wsLabel, wsColor) =
        when (webSocketState) {
            WebSocketState.CONNECTED -> "Live WS" to Color(0xFF16A34A)
            WebSocketState.CONNECTING -> "Connecting WS" to Color(0xFFD97706)
            WebSocketState.RECONNECTING -> "Reconnecting WS" to Color(0xFFD97706)
            WebSocketState.DISCONNECTED -> "WS Offline" to Color(0xFF6B7280)
        }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Schedule,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "Last synced: ${formatLastSynced(lastSyncedAtMillis)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Surface(
            color = wsColor.copy(alpha = 0.14f),
            shape = RoundedCornerShape(999.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(wsColor),
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = wsLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = wsColor,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
fun ConflictAlertCard(
    alert: ConflictAlert,
    onDismiss: () -> Unit,
    onOpenBooking: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = "Conflict",
                tint = MaterialTheme.colorScheme.onErrorContainer,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "${alert.customerName} (${alert.bookingId}): ${alert.message}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { onOpenBooking(alert.bookingId) }) {
                Text("View")
            }
            TextButton(onClick = onDismiss) {
                Text("Dismiss")
            }
        }
    }
}

fun formatLastSynced(epochMillis: Long?): String {
    if (epochMillis == null) return "Never"
    val formatter = SimpleDateFormat("hh:mm:ss a", Locale.getDefault())
    return formatter.format(Date(epochMillis))
}
