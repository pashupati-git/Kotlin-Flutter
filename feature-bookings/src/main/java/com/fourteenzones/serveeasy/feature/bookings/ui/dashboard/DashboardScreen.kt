package com.fourteenzones.serveeasy.feature.bookings.ui.dashboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.feature.bookings.ui.components.ConflictAlertCard
import com.fourteenzones.serveeasy.feature.bookings.ui.components.ConnectivityStatusBanner
import com.fourteenzones.serveeasy.feature.bookings.ui.components.LiveSyncHeaderRow
import com.fourteenzones.serveeasy.feature.bookings.ui.theme.statusColor

@Composable
fun DashboardRoute(
    onOpenBookings: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenServiceCatalogue: () -> Unit,
    onOpenBookingDetail: (String) -> Unit,
    onStopLocationSharing: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    refreshSignal: Int = 0,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(refreshSignal) {
        if (refreshSignal > 0) {
            viewModel.refresh()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is DashboardEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is DashboardEvent.CopyFcmToken -> {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("FCM Token", event.token))
                    snackbarHostState.showSnackbar("FCM Token copied (${event.token.take(18)}...)")
                }
                DashboardEvent.RequestNotificationPermission -> onRequestNotificationPermission()
            }
        }
    }

    DashboardScreen(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onRefresh = viewModel::refresh,
        onOpenBookings = onOpenBookings,
        onOpenMap = onOpenMap,
        onOpenServiceCatalogue = onOpenServiceCatalogue,
        onOpenBookingDetail = onOpenBookingDetail,
        onDismissConflict = viewModel::dismissConflictAlert,
        onStopLocationSharing = onStopLocationSharing,
        onLogout = viewModel::logout,
        onToggleSimulatedOffline = viewModel::toggleSimulatedOffline,
        onSimulateNewBooking = viewModel::simulateIncomingWebSocketBooking,
        onSimulateConflict = viewModel::simulateServerConflict,
        onSimulate401 = viewModel::simulateNext401,
        onSimulate401SignOut = viewModel::simulateSessionRevoked401,
        onSimulate500 = viewModel::simulateNext500,
        onCopyFcmToken = viewModel::fetchAndCopyFcmToken,
        onTriggerTestCrash = viewModel::triggerDebugTestCrash,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    uiState: DashboardUiState,
    snackbarHostState: SnackbarHostState,
    onRefresh: () -> Unit,
    onOpenBookings: () -> Unit,
    onOpenMap: () -> Unit,
    onOpenServiceCatalogue: () -> Unit,
    onOpenBookingDetail: (String) -> Unit,
    onDismissConflict: () -> Unit,
    onStopLocationSharing: () -> Unit,
    onLogout: () -> Unit,
    onToggleSimulatedOffline: () -> Unit,
    onSimulateNewBooking: () -> Unit,
    onSimulateConflict: () -> Unit,
    onSimulate401: () -> Unit,
    onSimulate401SignOut: () -> Unit,
    onSimulate500: () -> Unit,
    onCopyFcmToken: () -> Unit,
    onTriggerTestCrash: () -> Unit,
) {
    var debugToolsExpanded by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "ServeEasy Ops",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        uiState.user?.let { user ->
                            Text(
                                text = "${user.name} · ${user.role.name}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(onClick = onLogout) {
                        Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = "Sign out")
                    }
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = onRefresh,
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    LiveSyncHeaderRow(
                        webSocketState = uiState.webSocketState,
                        lastSyncedAtMillis = uiState.lastSyncedAtMillis,
                    )
                }

                item {
                    ConnectivityStatusBanner(
                        isOnline = uiState.isOnline,
                        pendingSyncCount = uiState.pendingSyncCount,
                    )
                }

                uiState.activeConflictAlert?.let { alert ->
                    item {
                        ConflictAlertCard(
                            alert = alert,
                            onDismiss = onDismissConflict,
                            onOpenBooking = onOpenBookingDetail,
                        )
                    }
                }

                uiState.activeLocationBookingId?.let { activeId ->
                    item {
                        Card(
                            colors =
                                CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                        ) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Live location sharing active",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text =
                                            buildString {
                                                append("Booking $activeId · pinging every 60s")
                                                uiState.lastLocationPingSummary?.let {
                                                    append("\nLast ping: $it")
                                                }
                                            },
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                TextButton(onClick = onStopLocationSharing) {
                                    Text("Stop")
                                }
                            }
                        }
                    }
                }

                item {
                    Text(
                        text = "Today's Bookings",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StatusCountCard(
                            title = "Pending",
                            count = uiState.counts.pending,
                            accent = BookingStatus.PENDING.statusColor(),
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .testTag("dashboard_count_pending"),
                            onClick = onOpenBookings,
                        )
                        StatusCountCard(
                            title = "Confirmed",
                            count = uiState.counts.confirmed,
                            accent = BookingStatus.CONFIRMED.statusColor(),
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .testTag("dashboard_count_confirmed"),
                            onClick = onOpenBookings,
                        )
                        StatusCountCard(
                            title = "In Progress",
                            count = uiState.counts.inProgress,
                            accent = BookingStatus.IN_PROGRESS.statusColor(),
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .testTag("dashboard_count_in_progress"),
                            onClick = onOpenBookings,
                        )
                    }
                }

                item {
                    Text(
                        text = "Operations",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OperationTile(
                            icon = Icons.AutoMirrored.Filled.ListAlt,
                            title = "All Bookings",
                            subtitle = "Filter by status, date range, or customer name",
                            onClick = onOpenBookings,
                        )
                        OperationTile(
                            icon = Icons.Default.Map,
                            title = "Today's Field Map",
                            subtitle = "View status-coloured pins & live staff GPS",
                            onClick = onOpenMap,
                        )
                        OperationTile(
                            icon = Icons.Default.Category,
                            title = "Service Catalogue (Flutter)",
                            subtitle = "Browse, create, edit & toggle active services",
                            onClick = onOpenServiceCatalogue,
                        )
                    }
                }

                if (uiState.isDebugBuild || uiState.isMockBuild) {
                    item {
                        Card(
                            colors =
                                CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                ),
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.BugReport,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "QA & Mock Simulation Tools",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    IconButton(onClick = { debugToolsExpanded = !debugToolsExpanded }) {
                                        Icon(
                                            imageVector =
                                                if (debugToolsExpanded) {
                                                    Icons.Default.ExpandLess
                                                } else {
                                                    Icons.Default.ExpandMore
                                                },
                                            contentDescription = "Toggle debug tools",
                                        )
                                    }
                                }

                                AnimatedVisibility(visible = debugToolsExpanded) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(top = 8.dp),
                                    ) {
                                        if (uiState.isMockBuild) {
                                            AssistChip(
                                                onClick = onToggleSimulatedOffline,
                                                label = {
                                                    Text(
                                                        if (uiState.isSimulatedOffline) {
                                                            "Go Back Online"
                                                        } else {
                                                            "Simulate Offline"
                                                        },
                                                    )
                                                },
                                            )
                                            AssistChip(
                                                onClick = onSimulateNewBooking,
                                                label = { Text("Push WS New Booking") },
                                            )
                                            AssistChip(
                                                onClick = onSimulateConflict,
                                                label = { Text("Mutate Server (409)") },
                                            )
                                            AssistChip(
                                                onClick = onSimulate500,
                                                label = { Text("Trigger API 500") },
                                            )
                                            AssistChip(
                                                onClick = onSimulate401,
                                                label = { Text("Trigger 401 Refresh") },
                                            )
                                            AssistChip(
                                                onClick = onSimulate401SignOut,
                                                label = { Text("Force 401 Sign-Out") },
                                            )
                                        }
                                        if (uiState.isDebugBuild) {
                                            OutlinedButton(onClick = onCopyFcmToken) {
                                                Text("Copy FCM Token")
                                            }
                                            OutlinedButton(onClick = onTriggerTestCrash) {
                                                Text("Test Crashlytics Crash")
                                            }
                                        }
                                    }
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
private fun StatusCountCard(
    title: String,
    count: Int,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    ElevatedCard(
        onClick = onClick,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = accent,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OperationTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    ElevatedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(10.dp),
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
