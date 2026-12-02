package com.fourteenzones.serveeasy.feature.bookings.ui.bookings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.fourteenzones.serveeasy.core.domain.model.Booking
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.feature.bookings.ui.components.BookingStatusBadge
import com.fourteenzones.serveeasy.feature.bookings.ui.components.ConnectivityStatusBanner
import com.fourteenzones.serveeasy.feature.bookings.ui.components.LiveSyncHeaderRow
import com.fourteenzones.serveeasy.feature.bookings.ui.components.SyncStateChip
import com.fourteenzones.serveeasy.feature.bookings.ui.detail.BookingDetailPane
import java.time.Instant
import java.time.ZoneOffset

@Composable
fun BookingListRoute(
    onBack: () -> Unit,
    onOpenBookingDetail: (String) -> Unit,
    onBookingStatusChangedToInProgress: (String) -> Unit,
    onBookingStatusStoppedSharing: (String) -> Unit,
    viewModel: BookingListViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val pagingItems = viewModel.pagedBookings.collectAsLazyPagingItems()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is BookingListEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
            }
        }
    }

    BookingListScreen(
        uiState = uiState,
        pagingItems = pagingItems,
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        onRefresh = viewModel::refresh,
        onQueryChange = viewModel::onQueryChanged,
        onStatusSelected = viewModel::onStatusSelected,
        onDateRangeSelected = viewModel::onDateRangeSelected,
        onSelectTabletBooking = viewModel::onSelectTabletBooking,
        onOpenBookingDetail = onOpenBookingDetail,
        onBookingStatusChangedToInProgress = onBookingStatusChangedToInProgress,
        onBookingStatusStoppedSharing = onBookingStatusStoppedSharing,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookingListScreen(
    uiState: BookingListUiState,
    pagingItems: LazyPagingItems<Booking>,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onQueryChange: (String) -> Unit,
    onStatusSelected: (BookingStatus?) -> Unit,
    onDateRangeSelected: (String?, String?) -> Unit,
    onSelectTabletBooking: (String) -> Unit,
    onOpenBookingDetail: (String) -> Unit,
    onBookingStatusChangedToInProgress: (String) -> Unit,
    onBookingStatusStoppedSharing: (String) -> Unit,
) {
    var showDatePicker by rememberSaveable { mutableStateOf(false) }

    if (showDatePicker) {
        val pickerState = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val from = pickerState.selectedStartDateMillis?.toIsoLocalDate()
                        val to = pickerState.selectedEndDateMillis?.toIsoLocalDate() ?: from
                        onDateRangeSelected(from, to)
                        showDatePicker = false
                    },
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        onDateRangeSelected(null, null)
                        showDatePicker = false
                    },
                ) {
                    Text("Clear")
                }
            },
        ) {
            DateRangePicker(
                state = pickerState,
                modifier = Modifier.height(440.dp),
            )
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Bookings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showDatePicker = true }) {
                        Icon(Icons.Default.DateRange, contentDescription = "Filter date range")
                    }
                },
            )
        },
    ) { innerPadding ->
        // Bonus: Responsive two-pane layout on tablets/foldables (>= 840dp)
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        ) {
            val isExpandedTwoPane = maxWidth >= 840.dp

            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier =
                        if (isExpandedTwoPane) {
                            Modifier
                                .weight(0.45f)
                                .fillMaxHeight()
                        } else {
                            Modifier.fillMaxSize()
                        },
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LiveSyncHeaderRow(
                            webSocketState = uiState.webSocketState,
                            lastSyncedAtMillis = uiState.lastSyncedAtMillis,
                        )
                        ConnectivityStatusBanner(
                            isOnline = uiState.isOnline,
                            pendingSyncCount = uiState.pendingSyncCount,
                        )

                        OutlinedTextField(
                            value = uiState.query,
                            onValueChange = onQueryChange,
                            placeholder = { Text("Search customer or service...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = {
                                if (uiState.query.isNotEmpty()) {
                                    IconButton(onClick = { onQueryChange("") }) {
                                        Icon(Icons.Default.Clear, contentDescription = "Clear search")
                                    }
                                }
                            },
                            singleLine = true,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .testTag("booking_search_input"),
                        )

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item {
                                FilterChip(
                                    selected = uiState.selectedStatus == null,
                                    onClick = { onStatusSelected(null) },
                                    label = { Text("All") },
                                )
                            }
                            items(BookingStatus.entries) { status ->
                                FilterChip(
                                    selected = uiState.selectedStatus == status,
                                    onClick = {
                                        onStatusSelected(
                                            if (uiState.selectedStatus == status) null else status,
                                        )
                                    },
                                    label = { Text(status.displayName) },
                                )
                            }
                        }

                        if (uiState.fromDate != null || uiState.toDate != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Date filter: ${uiState.fromDate ?: "..."} → ${uiState.toDate ?: "..."}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                TextButton(onClick = { onDateRangeSelected(null, null) }) {
                                    Text("Reset")
                                }
                            }
                        }
                    }

                    HorizontalDivider()

                    PullToRefreshBox(
                        isRefreshing = uiState.isRefreshing,
                        onRefresh = onRefresh,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (pagingItems.itemCount == 0 && !uiState.isRefreshing) {
                            EmptyBookingsState(
                                onClearFilters = {
                                    onQueryChange("")
                                    onStatusSelected(null)
                                    onDateRangeSelected(null, null)
                                },
                            )
                        } else {
                            LazyColumn(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .testTag("booking_list_lazy"),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(
                                    count = pagingItems.itemCount,
                                    key = pagingItems.itemKey { it.id },
                                ) { index ->
                                    val booking = pagingItems[index]
                                    if (booking != null) {
                                        BookingRowCard(
                                            booking = booking,
                                            isSelected =
                                                isExpandedTwoPane &&
                                                    uiState.selectedBookingIdForTablet == booking.id,
                                            onClick = {
                                                if (isExpandedTwoPane) {
                                                    onSelectTabletBooking(booking.id)
                                                } else {
                                                    onOpenBookingDetail(booking.id)
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (isExpandedTwoPane) {
                    VerticalDivider()
                    Box(
                        modifier =
                            Modifier
                                .weight(0.55f)
                                .fillMaxHeight(),
                    ) {
                        val selectedId = uiState.selectedBookingIdForTablet
                        if (selectedId == null) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "Select a booking to view details",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            BookingDetailPane(
                                bookingId = selectedId,
                                onMovedToInProgress = onBookingStatusChangedToInProgress,
                                onMovedOutOfInProgress = onBookingStatusStoppedSharing,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BookingRowCard(
    booking: Booking,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    androidx.compose.material3.Card(
        onClick = onClick,
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("booking_card_${booking.id}"),
        elevation = androidx.compose.material3.CardDefaults.elevatedCardElevation(),
        border =
            if (isSelected) {
                androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            } else {
                null
            },
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = booking.customerName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${booking.id} · ${booking.serviceName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                }
                BookingStatusBadge(status = booking.status)
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "${booking.scheduledDate} · ${booking.slotLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Place,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = booking.address,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                SyncStateChip(syncStatus = booking.syncStatus)
            }
        }
    }
}

@Composable
private fun EmptyBookingsState(onClearFilters: () -> Unit) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Default.EventBusy,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "No matching bookings",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "Try adjusting your search or filter criteria.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(12.dp))
        TextButton(onClick = onClearFilters) {
            Text("Reset Filters")
        }
    }
}

private fun Long.toIsoLocalDate(): String = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate().toString()
