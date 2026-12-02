package com.fourteenzones.serveeasy.feature.bookings.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.StatusHistoryItem
import com.fourteenzones.serveeasy.feature.bookings.ui.components.BookingStatusBadge
import com.fourteenzones.serveeasy.feature.bookings.ui.components.SyncStateChip

@Composable
fun BookingDetailRoute(
    onBack: () -> Unit,
    onMovedToInProgress: (String) -> Unit,
    onMovedOutOfInProgress: (String) -> Unit,
    viewModel: BookingDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is BookingDetailEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is BookingDetailEvent.StartLocationSharing -> onMovedToInProgress(event.bookingId)
                is BookingDetailEvent.StopLocationSharing -> onMovedOutOfInProgress(event.bookingId)
            }
        }
    }

    BookingDetailScaffold(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        onRefresh = { viewModel.refreshDetail() },
        onNoteChange = viewModel::onTransitionNoteChanged,
        onStatusAction = viewModel::updateStatus,
    )
}

/**
 * Reusable detail pane for Tablet/Foldable two-pane layouts.
 */
@Composable
fun BookingDetailPane(
    bookingId: String,
    onMovedToInProgress: (String) -> Unit,
    onMovedOutOfInProgress: (String) -> Unit,
    viewModel: BookingDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(bookingId) {
        viewModel.setBookingId(bookingId)
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is BookingDetailEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is BookingDetailEvent.StartLocationSharing -> onMovedToInProgress(event.bookingId)
                is BookingDetailEvent.StopLocationSharing -> onMovedOutOfInProgress(event.bookingId)
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            BookingDetailContent(
                uiState = uiState,
                onNoteChange = viewModel::onTransitionNoteChanged,
                onStatusAction = viewModel::updateStatus,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookingDetailScaffold(
    uiState: BookingDetailUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onNoteChange: (String) -> Unit,
    onStatusAction: (BookingStatus) -> Unit,
) {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(uiState.booking?.id ?: "Booking Detail") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh detail")
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        ) {
            BookingDetailContent(
                uiState = uiState,
                onNoteChange = onNoteChange,
                onStatusAction = onStatusAction,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookingDetailContent(
    uiState: BookingDetailUiState,
    onNoteChange: (String) -> Unit,
    onStatusAction: (BookingStatus) -> Unit,
) {
    var pendingCancelConfirm by remember { mutableStateOf(false) }

    if (pendingCancelConfirm) {
        AlertDialog(
            onDismissRequest = { pendingCancelConfirm = false },
            title = { Text("Cancel Booking?") },
            text = { Text("Cancellation is final and cannot be undone. Proceed?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingCancelConfirm = false
                        onStatusAction(BookingStatus.CANCELLED)
                    },
                ) {
                    Text("Confirm Cancel", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCancelConfirm = false }) {
                    Text("Keep Booking")
                }
            },
        )
    }

    val booking = uiState.booking
    if (booking == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    LazyColumn(
        modifier =
            Modifier
                .fillMaxSize()
                .testTag("booking_detail_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = booking.id,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SyncStateChip(syncStatus = booking.syncStatus)
                            BookingStatusBadge(status = booking.status)
                        }
                    }

                    DetailInfoRow(Icons.Default.Person, "Customer", booking.customerName)
                    if (booking.customerPhone.isNotBlank()) {
                        DetailInfoRow(Icons.Default.Phone, "Phone", booking.customerPhone)
                    }
                    DetailInfoRow(Icons.Default.Build, "Service", booking.serviceName)
                    DetailInfoRow(
                        Icons.Default.Schedule,
                        "Scheduled Slot",
                        "${booking.scheduledDate} · ${booking.slotLabel}",
                    )
                    DetailInfoRow(Icons.Default.Place, "Address", booking.address)
                    if (booking.notes.isNotBlank()) {
                        DetailInfoRow(Icons.AutoMirrored.Filled.Notes, "Notes", booking.notes)
                    }
                }
            }
        }

        if (uiState.allowedNextStatuses.isNotEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Update Status",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        OutlinedTextField(
                            value = uiState.transitionNote,
                            onValueChange = onNoteChange,
                            label = { Text("Transition note (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            uiState.allowedNextStatuses.forEach { target ->
                                if (target == BookingStatus.CANCELLED) {
                                    OutlinedButton(
                                        onClick = { pendingCancelConfirm = true },
                                        enabled = !uiState.isUpdating,
                                        colors =
                                            ButtonDefaults.outlinedButtonColors(
                                                contentColor = MaterialTheme.colorScheme.error,
                                            ),
                                        modifier = Modifier.testTag("action_status_${target.name}"),
                                    ) {
                                        Text("Cancel Booking")
                                    }
                                } else {
                                    Button(
                                        onClick = { onStatusAction(target) },
                                        enabled = !uiState.isUpdating,
                                        modifier = Modifier.testTag("action_status_${target.name}"),
                                    ) {
                                        Text(actionLabelFor(target))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Status History",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (booking.history.isEmpty()) {
            item {
                Text(
                    text = "No history entries yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(booking.history, key = { it.id }) { item ->
                HistoryTimelineRow(item = item)
                HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun DetailInfoRow(
    icon: ImageVector,
    label: String,
    value: String,
) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier =
                Modifier
                    .padding(top = 2.dp)
                    .size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun HistoryTimelineRow(item: StatusHistoryItem) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val from = item.fromStatus
        val transitionLabel =
            if (from != null) {
                "${from.displayName} → ${item.toStatus.displayName}"
            } else {
                "Created as ${item.toStatus.displayName}"
            }
        Text(
            text = transitionLabel,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "By ${item.changedBy} · ${item.changedAtIso}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!item.note.isNullOrBlank()) {
            Text(
                text = item.note!!,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun actionLabelFor(target: BookingStatus): String =
    when (target) {
        BookingStatus.CONFIRMED -> "Confirm Booking"
        BookingStatus.IN_PROGRESS -> "Start Job (Share Location)"
        BookingStatus.COMPLETED -> "Mark Completed"
        BookingStatus.CANCELLED -> "Cancel Booking"
        BookingStatus.PENDING -> "Reopen"
    }
