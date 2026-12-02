package com.fourteenzones.serveeasy.feature.bookings.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fourteenzones.serveeasy.core.data.local.PreferencesDataStore
import com.fourteenzones.serveeasy.core.data.telemetry.AnalyticsTracker
import com.fourteenzones.serveeasy.core.domain.model.Booking
import com.fourteenzones.serveeasy.core.domain.usecase.ObserveBookingsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import javax.inject.Inject

data class BookingsMapUiState(
    val todayBookings: List<Booking> = emptyList(),
    val selectedBooking: Booking? = null,
    val activeLocationBookingId: String? = null,
)

@HiltViewModel
class BookingsMapViewModel
    @Inject
    constructor(
        observeBookingsUseCase: ObserveBookingsUseCase,
        preferencesDataStore: PreferencesDataStore,
        private val analyticsTracker: AnalyticsTracker,
    ) : ViewModel() {
        private val todayDate = LocalDate.now().toString()
        private val selectedBookingId = MutableStateFlow<String?>(null)
        private var loggedMapOpened = false

        val uiState: StateFlow<BookingsMapUiState> =
            combine(
                observeBookingsUseCase.observeTodayForMap(todayDate),
                selectedBookingId,
                preferencesDataStore.activeLocationBookingId,
            ) { bookings, selectedId, activeSharingId ->
                if (!loggedMapOpened) {
                    loggedMapOpened = true
                    analyticsTracker.logMapOpened(bookings.size)
                }
                BookingsMapUiState(
                    todayBookings = bookings,
                    selectedBooking = bookings.firstOrNull { it.id == selectedId },
                    activeLocationBookingId = activeSharingId,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = BookingsMapUiState(),
            )

        fun selectBooking(bookingId: String?) {
            selectedBookingId.value = bookingId
        }
    }
