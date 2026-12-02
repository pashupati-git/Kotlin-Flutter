package com.fourteenzones.serveeasy.core.domain.usecase

import androidx.paging.PagingData
import com.fourteenzones.serveeasy.core.domain.model.AppError
import com.fourteenzones.serveeasy.core.domain.model.AppResult
import com.fourteenzones.serveeasy.core.domain.model.Booking
import com.fourteenzones.serveeasy.core.domain.model.BookingFilter
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.ConflictAlert
import com.fourteenzones.serveeasy.core.domain.model.DashboardCounts
import com.fourteenzones.serveeasy.core.domain.model.StatusUpdateOutcome
import com.fourteenzones.serveeasy.core.domain.repository.BookingRepository
import com.fourteenzones.serveeasy.core.domain.rules.BookingStatusRules
import com.fourteenzones.serveeasy.core.domain.rules.TransitionResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import javax.inject.Inject

/**
 * Enforces [BookingStatusRules] in the domain layer before asking [BookingRepository]
 * to mutate local/remote state. This guarantees invalid transitions are blocked even
 * if triggered programmatically or from stale UI.
 */
class UpdateBookingStatusUseCase
    @Inject
    constructor(
        private val bookingRepository: BookingRepository,
    ) {
        suspend operator fun invoke(
            bookingId: String,
            targetStatus: BookingStatus,
            note: String? = null,
        ): AppResult<StatusUpdateOutcome> {
            val currentBooking =
                bookingRepository.observeBookingDetail(bookingId).firstOrNull()
                    ?: return AppResult.Error(AppError.NotFound("Booking $bookingId not found locally."))

            return when (val check = BookingStatusRules.validateTransition(currentBooking.status, targetStatus)) {
                is TransitionResult.Allowed -> {
                    bookingRepository.updateBookingStatus(
                        bookingId = bookingId,
                        targetStatus = targetStatus,
                        note = note,
                    )
                }
                is TransitionResult.Disallowed -> {
                    AppResult.Error(AppError.Validation(check.reason))
                }
            }
        }
    }

class SyncBookingsUseCase
    @Inject
    constructor(
        private val bookingRepository: BookingRepository,
    ) {
        suspend operator fun invoke(filter: BookingFilter = BookingFilter()): AppResult<Unit> = bookingRepository.refreshBookings(filter)

        suspend fun refreshDetail(bookingId: String): AppResult<Booking> = bookingRepository.refreshBookingDetail(bookingId)
    }

class ObserveBookingsUseCase
    @Inject
    constructor(
        private val bookingRepository: BookingRepository,
    ) {
        operator fun invoke(filter: BookingFilter): Flow<PagingData<Booking>> = bookingRepository.observePagedBookings(filter)

        fun observeTodayForMap(todayDate: String): Flow<List<Booking>> = bookingRepository.observeTodayBookings(todayDate)
    }

class ObserveBookingDetailUseCase
    @Inject
    constructor(
        private val bookingRepository: BookingRepository,
    ) {
        operator fun invoke(bookingId: String): Flow<Booking?> = bookingRepository.observeBookingDetail(bookingId)

        fun observeConflictAlerts(): Flow<ConflictAlert> = bookingRepository.observeConflictAlerts()
    }

class ObserveDashboardCountsUseCase
    @Inject
    constructor(
        private val bookingRepository: BookingRepository,
    ) {
        operator fun invoke(todayDate: String): Flow<DashboardCounts> = bookingRepository.observeTodayCounts(todayDate)
    }
