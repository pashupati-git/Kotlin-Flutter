package com.fourteenzones.serveeasy.feature.bookings.ui.bookings

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.fourteenzones.serveeasy.core.data.telemetry.ConnectivityObserver
import com.fourteenzones.serveeasy.core.domain.model.AppResult
import com.fourteenzones.serveeasy.core.domain.model.Booking
import com.fourteenzones.serveeasy.core.domain.model.BookingFilter
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.WebSocketState
import com.fourteenzones.serveeasy.core.domain.repository.BookingRepository
import com.fourteenzones.serveeasy.core.domain.usecase.ObserveBookingsUseCase
import com.fourteenzones.serveeasy.core.domain.usecase.SyncBookingsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BookingListUiState(
    val selectedStatus: BookingStatus? = null,
    val fromDate: String? = null,
    val toDate: String? = null,
    val query: String = "",
    val selectedBookingIdForTablet: String? = null,
    val isRefreshing: Boolean = false,
    val isOnline: Boolean = true,
    val pendingSyncCount: Int = 0,
    val lastSyncedAtMillis: Long? = null,
    val webSocketState: WebSocketState = WebSocketState.DISCONNECTED,
)

sealed interface BookingListEvent {
    data class ShowMessage(val message: String) : BookingListEvent
}

@HiltViewModel
class BookingListViewModel
    @Inject
    constructor(
        private val savedStateHandle: SavedStateHandle,
        private val observeBookingsUseCase: ObserveBookingsUseCase,
        private val syncBookingsUseCase: SyncBookingsUseCase,
        private val bookingRepository: BookingRepository,
        connectivityObserver: ConnectivityObserver,
    ) : ViewModel() {
        private val queryFlow = savedStateHandle.getStateFlow(KEY_QUERY, "")
        private val statusFlow = savedStateHandle.getStateFlow<String?>(KEY_STATUS, null)
        private val fromDateFlow = savedStateHandle.getStateFlow<String?>(KEY_FROM_DATE, null)
        private val toDateFlow = savedStateHandle.getStateFlow<String?>(KEY_TO_DATE, null)
        private val selectedTabletBookingFlow = savedStateHandle.getStateFlow<String?>(KEY_TABLET_BOOKING_ID, null)
        private val isRefreshing = MutableStateFlow(false)

        private val _events = Channel<BookingListEvent>(Channel.BUFFERED)
        val events = _events.receiveAsFlow()

        private val filterFlow: Flow<BookingFilter> =
            combine(
                statusFlow,
                fromDateFlow,
                toDateFlow,
                queryFlow,
            ) { statusRaw, from, to, q ->
                BookingFilter(
                    status = statusRaw?.let { BookingStatus.fromRaw(it) },
                    fromDate = from,
                    toDate = to,
                    query = q,
                )
            }

        @OptIn(ExperimentalCoroutinesApi::class)
        val pagedBookings: Flow<PagingData<Booking>> =
            filterFlow
                .flatMapLatest { filter -> observeBookingsUseCase(filter) }
                .cachedIn(viewModelScope)

        val uiState: StateFlow<BookingListUiState> =
            combine(
                filterFlow,
                selectedTabletBookingFlow,
                isRefreshing,
                connectivityObserver.isOnline,
                bookingRepository.observePendingSyncCount(),
                bookingRepository.observeLastSyncedAt(),
                bookingRepository.observeWebSocketState(),
            ) { values ->
                val filter = values[0] as BookingFilter
                val tabletId = values[1] as String?
                val refreshing = values[2] as Boolean
                val online = values[3] as Boolean
                val pendingCount = values[4] as Int
                val lastSynced = values[5] as Long?
                val wsState = values[6] as WebSocketState

                BookingListUiState(
                    selectedStatus = filter.status,
                    fromDate = filter.fromDate,
                    toDate = filter.toDate,
                    query = filter.query,
                    selectedBookingIdForTablet = tabletId,
                    isRefreshing = refreshing,
                    isOnline = online,
                    pendingSyncCount = pendingCount,
                    lastSyncedAtMillis = lastSynced,
                    webSocketState = wsState,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = BookingListUiState(),
            )

        init {
            viewModelScope.launch {
                bookingRepository.observeConflictAlerts().collect { alert ->
                    _events.send(BookingListEvent.ShowMessage("${alert.bookingId}: ${alert.message}"))
                }
            }
        }

        fun onQueryChanged(query: String) {
            savedStateHandle[KEY_QUERY] = query
        }

        fun onStatusSelected(status: BookingStatus?) {
            savedStateHandle[KEY_STATUS] = status?.name
        }

        fun onDateRangeSelected(
            fromDate: String?,
            toDate: String?,
        ) {
            savedStateHandle[KEY_FROM_DATE] = fromDate
            savedStateHandle[KEY_TO_DATE] = toDate
        }

        fun onSelectTabletBooking(bookingId: String) {
            savedStateHandle[KEY_TABLET_BOOKING_ID] = bookingId
        }

        fun refresh() {
            viewModelScope.launch {
                isRefreshing.value = true
                when (val result = syncBookingsUseCase()) {
                    is AppResult.Success -> Unit
                    is AppResult.Error -> _events.send(BookingListEvent.ShowMessage(result.error.message))
                }
                isRefreshing.value = false
            }
        }

        private companion object {
            const val KEY_QUERY = "bookings_query"
            const val KEY_STATUS = "bookings_status"
            const val KEY_FROM_DATE = "bookings_from_date"
            const val KEY_TO_DATE = "bookings_to_date"
            const val KEY_TABLET_BOOKING_ID = "bookings_tablet_selected_id"
        }
    }
