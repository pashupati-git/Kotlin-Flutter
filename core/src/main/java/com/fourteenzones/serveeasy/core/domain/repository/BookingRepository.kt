package com.fourteenzones.serveeasy.core.domain.repository

import androidx.paging.PagingData
import com.fourteenzones.serveeasy.core.domain.model.AppResult
import com.fourteenzones.serveeasy.core.domain.model.Booking
import com.fourteenzones.serveeasy.core.domain.model.BookingFilter
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.ConflictAlert
import com.fourteenzones.serveeasy.core.domain.model.DashboardCounts
import com.fourteenzones.serveeasy.core.domain.model.StatusUpdateOutcome
import com.fourteenzones.serveeasy.core.domain.model.WebSocketState
import kotlinx.coroutines.flow.Flow

interface BookingRepository {
    /** Reactive dashboard counts for today's bookings, backed directly by Room. */
    fun observeTodayCounts(todayDate: String): Flow<DashboardCounts>

    /** Reactive list of today's bookings for the Google Maps screen. */
    fun observeTodayBookings(todayDate: String): Flow<List<Booking>>

    /** Paged, filtered, and searchable bookings stream backed by Room PagingSource. */
    fun observePagedBookings(filter: BookingFilter): Flow<PagingData<Booking>>

    /** Reactive single booking detail including its status history timeline. */
    fun observeBookingDetail(bookingId: String): Flow<Booking?>

    /** Last successful sync timestamp (epoch millis, or null if never synced). */
    fun observeLastSyncedAt(): Flow<Long?>

    /** Count of offline status mutations waiting in the WorkManager queue. */
    fun observePendingSyncCount(): Flow<Int>

    /** Live WebSocket connection state. */
    fun observeWebSocketState(): Flow<WebSocketState>

    /** Emits conflict alerts when WorkManager rolls back a stale offline mutation (HTTP 409). */
    fun observeConflictAlerts(): Flow<ConflictAlert>

    /** Pulls latest bookings from REST API and updates Room (plus fetches detail if needed). */
    suspend fun refreshBookings(filter: BookingFilter = BookingFilter()): AppResult<Unit>

    /** Fetches latest detail & history for a single booking and persists into Room. */
    suspend fun refreshBookingDetail(bookingId: String): AppResult<Booking>

    /**
     * Applies a validated status update:
     * - Optimistically updates Room
     * - Attempts immediate PATCH; if offline/unreachable, enqueues WorkManager sync
     * - On 409 Conflict, rolls back Room to the server's authoritative state.
     */
    suspend fun updateBookingStatus(
        bookingId: String,
        targetStatus: BookingStatus,
        note: String? = null,
    ): AppResult<StatusUpdateOutcome>

    /** Applies an incoming FCM data payload directly into Room so lists stay fresh even offline/killed. */
    suspend fun applyPushUpdate(
        bookingId: String,
        status: BookingStatus?,
        customerName: String?,
        serviceName: String?,
        scheduledDate: String?,
        slotLabel: String?,
        address: String?,
        latitude: Double?,
        longitude: Double?,
    )

    /** Starts/restarts the live WebSocket stream when a user session is active. */
    fun startLiveUpdates()

    /** Stops the live WebSocket stream (e.g., on logout). */
    fun stopLiveUpdates()

    /** Triggers immediate WorkManager flush if any pending offline operations exist. */
    fun requestOfflineQueueFlush()
}
