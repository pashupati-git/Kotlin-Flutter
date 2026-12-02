package com.fourteenzones.serveeasy.feature.bookings.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fourteenzones.serveeasy.core.domain.model.AppResult
import com.fourteenzones.serveeasy.core.domain.model.Booking
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.StatusUpdateOutcome
import com.fourteenzones.serveeasy.core.domain.rules.BookingStatusRules
import com.fourteenzones.serveeasy.core.domain.usecase.ObserveBookingDetailUseCase
import com.fourteenzones.serveeasy.core.domain.usecase.SyncBookingsUseCase
import com.fourteenzones.serveeasy.core.domain.usecase.UpdateBookingStatusUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BookingDetailUiState(
    val booking: Booking? = null,
    val allowedNextStatuses: Set<BookingStatus> = emptySet(),
    val transitionNote: String = "",
    val isUpdating: Boolean = false,
    val isLoading: Boolean = true,
)

sealed interface BookingDetailEvent {
    data class ShowMessage(val message: String) : BookingDetailEvent

    data class StartLocationSharing(val bookingId: String) : BookingDetailEvent

    data class StopLocationSharing(val bookingId: String) : BookingDetailEvent
}

@HiltViewModel
class BookingDetailViewModel
    @Inject
    constructor(
        private val savedStateHandle: SavedStateHandle,
        private val observeBookingDetailUseCase: ObserveBookingDetailUseCase,
        private val syncBookingsUseCase: SyncBookingsUseCase,
        private val updateBookingStatusUseCase: UpdateBookingStatusUseCase,
    ) : ViewModel() {
        private val bookingIdFlow = MutableStateFlow(savedStateHandle.get<String>(ARG_BOOKING_ID))
        private val noteFlow = savedStateHandle.getStateFlow(KEY_TRANSITION_NOTE, "")
        private val isUpdating = MutableStateFlow(false)

        private val _events = Channel<BookingDetailEvent>(Channel.BUFFERED)
        val events = _events.receiveAsFlow()

        @OptIn(ExperimentalCoroutinesApi::class)
        private val bookingFlow =
            bookingIdFlow
                .filterNotNull()
                .flatMapLatest { id -> observeBookingDetailUseCase(id) }

        val uiState: StateFlow<BookingDetailUiState> =
            combine(
                bookingFlow,
                noteFlow,
                isUpdating,
            ) { booking, note, updating ->
                BookingDetailUiState(
                    booking = booking,
                    allowedNextStatuses = booking?.let { BookingStatusRules.allowedNextStatuses(it.status) }.orEmpty(),
                    transitionNote = note,
                    isUpdating = updating,
                    isLoading = booking == null,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = BookingDetailUiState(),
            )

        init {
            bookingIdFlow.value?.let { refreshDetail(it) }
            viewModelScope.launch {
                observeBookingDetailUseCase.observeConflictAlerts().collect { alert ->
                    _events.send(BookingDetailEvent.ShowMessage("${alert.bookingId}: ${alert.message}"))
                }
            }
        }

        fun setBookingId(bookingId: String) {
            if (bookingIdFlow.value != bookingId) {
                savedStateHandle[ARG_BOOKING_ID] = bookingId
                bookingIdFlow.value = bookingId
                refreshDetail(bookingId)
            }
        }

        fun onTransitionNoteChanged(note: String) {
            savedStateHandle[KEY_TRANSITION_NOTE] = note
        }

        fun refreshDetail(id: String? = bookingIdFlow.value) {
            if (id == null) return
            viewModelScope.launch {
                syncBookingsUseCase.refreshDetail(id)
            }
        }

        fun updateStatus(targetStatus: BookingStatus) {
            val id = bookingIdFlow.value ?: return
            if (isUpdating.value) return

            viewModelScope.launch {
                isUpdating.value = true
                val note = noteFlow.value.trim().takeIf { it.isNotEmpty() }
                when (val result = updateBookingStatusUseCase(id, targetStatus, note)) {
                    is AppResult.Success -> {
                        savedStateHandle[KEY_TRANSITION_NOTE] = ""
                        when (result.data) {
                            is StatusUpdateOutcome.Synced -> {
                                _events.send(BookingDetailEvent.ShowMessage("Updated to ${targetStatus.displayName}"))
                            }
                            is StatusUpdateOutcome.QueuedOffline -> {
                                _events.send(
                                    BookingDetailEvent.ShowMessage(
                                        "Saved offline — will sync ${targetStatus.displayName} when online",
                                    ),
                                )
                            }
                        }

                        // Trigger foreground location service lifecycle per Section 3.5
                        if (BookingStatusRules.shouldShareLocation(targetStatus)) {
                            _events.send(BookingDetailEvent.StartLocationSharing(id))
                        } else if (targetStatus == BookingStatus.COMPLETED || targetStatus == BookingStatus.CANCELLED) {
                            _events.send(BookingDetailEvent.StopLocationSharing(id))
                        }
                    }

                    is AppResult.Error -> {
                        _events.send(BookingDetailEvent.ShowMessage(result.error.message))
                    }
                }
                isUpdating.value = false
            }
        }

        companion object {
            const val ARG_BOOKING_ID = "bookingId"
            private const val KEY_TRANSITION_NOTE = "detail_transition_note"
        }
    }
