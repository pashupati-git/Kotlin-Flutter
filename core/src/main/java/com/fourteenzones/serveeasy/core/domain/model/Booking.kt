package com.fourteenzones.serveeasy.core.domain.model

/**
 * Lifecycle states of a booking in ServeEasy Ops.
 * State transitions are strictly governed by [com.fourteenzones.serveeasy.core.domain.rules.BookingStatusRules].
 */
enum class BookingStatus(val displayName: String) {
    PENDING("Pending"),
    CONFIRMED("Confirmed"),
    IN_PROGRESS("In Progress"),
    COMPLETED("Completed"),
    CANCELLED("Cancelled"),
    ;

    companion object {
        fun fromRaw(raw: String?): BookingStatus = entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PENDING
    }
}

/**
 * Tracks whether a booking's latest local state has been acknowledged by the server.
 * When offline, mutations set [PENDING_SYNC] until WorkManager flushes the queue.
 */
enum class SyncStatus {
    SYNCED,
    PENDING_SYNC,
    CONFLICT,
}

/**
 * Audit entry representing a single status transition on a booking.
 */
data class StatusHistoryItem(
    val id: String,
    val fromStatus: BookingStatus?,
    val toStatus: BookingStatus,
    val changedBy: String,
    val changedAtIso: String,
    val note: String? = null,
)

/**
 * Core domain entity representing a customer service booking.
 * Stored in Room as the Single Source of Truth (SSOT) so UI screens react automatically
 * to REST refreshes, WebSocket events, FCM data pushes, and offline WorkManager syncs.
 */
data class Booking(
    val id: String,
    val customerName: String,
    val customerPhone: String,
    val serviceId: String,
    val serviceName: String,
    // ISO date yyyy-MM-dd for deterministic filtering & today's counts
    val scheduledDate: String,
    // Human-readable slot e.g. "09:30 AM - 11:00 AM"
    val slotLabel: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val notes: String,
    val status: BookingStatus,
    // Optimistic concurrency version to detect stale 409 conflicts
    val version: Int,
    val updatedAtEpochMillis: Long,
    val syncStatus: SyncStatus = SyncStatus.SYNCED,
    val history: List<StatusHistoryItem> = emptyList(),
)

/**
 * Aggregated counts for today's bookings displayed on the native Dashboard and Glance widget,
 * and streamed to the Flutter header via EventChannel.
 */
data class DashboardCounts(
    val pending: Int = 0,
    val confirmed: Int = 0,
    val inProgress: Int = 0,
    val completed: Int = 0,
    val cancelled: Int = 0,
) {
    val activeTotal: Int get() = pending + confirmed + inProgress
}

/**
 * Filter criteria applied to the Booking List query in Room.
 */
data class BookingFilter(
    val status: BookingStatus? = null,
    // yyyy-MM-dd inclusive
    val fromDate: String? = null,
    // yyyy-MM-dd inclusive
    val toDate: String? = null,
    val query: String = "",
)

/**
 * Emitted when a queued offline status mutation is rejected by the backend with HTTP 409 Conflict
 * and the local Room state has been rolled back to the server's authoritative state.
 */
data class ConflictAlert(
    val bookingId: String,
    val customerName: String,
    val attemptedStatus: BookingStatus,
    val serverStatus: BookingStatus,
    val message: String,
    val timestampMillis: Long = System.currentTimeMillis(),
)

/**
 * Connection state of the live `/ws/admin/bookings` WebSocket stream.
 */
enum class WebSocketState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
}
