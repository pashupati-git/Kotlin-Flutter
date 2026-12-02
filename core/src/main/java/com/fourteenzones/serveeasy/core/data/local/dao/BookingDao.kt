package com.fourteenzones.serveeasy.core.data.local.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.fourteenzones.serveeasy.core.data.local.entity.BookingEntity
import com.fourteenzones.serveeasy.core.data.local.entity.BookingHistoryEntity
import com.fourteenzones.serveeasy.core.data.local.entity.BookingWithHistory
import com.fourteenzones.serveeasy.core.data.local.entity.TodayCountsRow
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.SyncStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface BookingDao {
    @Query(
        """
        SELECT
            COALESCE(SUM(CASE WHEN status = 'PENDING' THEN 1 ELSE 0 END), 0) AS pending,
            COALESCE(SUM(CASE WHEN status = 'CONFIRMED' THEN 1 ELSE 0 END), 0) AS confirmed,
            COALESCE(SUM(CASE WHEN status = 'IN_PROGRESS' THEN 1 ELSE 0 END), 0) AS inProgress,
            COALESCE(SUM(CASE WHEN status = 'COMPLETED' THEN 1 ELSE 0 END), 0) AS completed,
            COALESCE(SUM(CASE WHEN status = 'CANCELLED' THEN 1 ELSE 0 END), 0) AS cancelled
        FROM bookings
        WHERE scheduledDate = :todayDate
        """,
    )
    fun observeTodayCounts(todayDate: String): Flow<TodayCountsRow>

    @Transaction
    @Query("SELECT * FROM bookings WHERE scheduledDate = :todayDate ORDER BY slotLabel ASC")
    fun observeTodayBookings(todayDate: String): Flow<List<BookingWithHistory>>

    /**
     * Room Paging 3 PagingSource supporting optional status, inclusive date bounds,
     * and case-insensitive customer name search.
     * Room automatically invalidates this PagingSource whenever the `bookings` table changes.
     */
    @Transaction
    @Query(
        """
        SELECT * FROM bookings
        WHERE (:status IS NULL OR status = :status)
          AND (:fromDate IS NULL OR scheduledDate >= :fromDate)
          AND (:toDate IS NULL OR scheduledDate <= :toDate)
          AND (:query = '' OR customerName LIKE '%' || :query || '%' OR serviceName LIKE '%' || :query || '%')
        ORDER BY scheduledDate ASC, slotLabel ASC, updatedAtEpochMillis DESC
        """,
    )
    fun pagingSource(
        status: String?,
        fromDate: String?,
        toDate: String?,
        query: String,
    ): PagingSource<Int, BookingWithHistory>

    @Transaction
    @Query("SELECT * FROM bookings WHERE id = :bookingId")
    fun observeBookingById(bookingId: String): Flow<BookingWithHistory?>

    @Transaction
    @Query("SELECT * FROM bookings WHERE id = :bookingId")
    suspend fun getBookingByIdOnce(bookingId: String): BookingWithHistory?

    @Query("SELECT id FROM bookings WHERE syncStatus = 'PENDING_SYNC'")
    suspend fun getPendingSyncBookingIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookings(bookings: List<BookingEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBooking(booking: BookingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(history: List<BookingHistoryEntity>)

    @Query("DELETE FROM booking_history WHERE bookingId = :bookingId")
    suspend fun deleteHistoryForBooking(bookingId: String)

    @Query(
        """
        UPDATE bookings
        SET status = :status,
            version = :version,
            syncStatus = :syncStatus,
            updatedAtEpochMillis = :updatedAtMillis
        WHERE id = :bookingId
        """,
    )
    suspend fun updateBookingStatusLocal(
        bookingId: String,
        status: String,
        version: Int,
        syncStatus: String,
        updatedAtMillis: Long,
    )

    /**
     * Upserts remote bookings while protecting locally modified [SyncStatus.PENDING_SYNC] rows
     * from being overwritten before WorkManager flushes them.
     */
    @Transaction
    suspend fun upsertRemoteBookingsPreservingPending(
        bookings: List<BookingEntity>,
        historiesByBooking: Map<String, List<BookingHistoryEntity>>,
    ) {
        val pendingIds = getPendingSyncBookingIds().toSet()
        val safeBookings = bookings.filterNot { it.id in pendingIds }
        if (safeBookings.isNotEmpty()) {
            insertBookings(safeBookings)
        }
        historiesByBooking.forEach { (bookingId, items) ->
            if (bookingId !in pendingIds && items.isNotEmpty()) {
                deleteHistoryForBooking(bookingId)
                insertHistory(items)
            }
        }
    }

    /**
     * Atomically updates a single booking from a detail fetch or server response and replaces its history.
     */
    @Transaction
    suspend fun upsertBookingDetail(
        booking: BookingEntity,
        history: List<BookingHistoryEntity>,
    ) {
        insertBooking(booking)
        deleteHistoryForBooking(booking.id)
        if (history.isNotEmpty()) {
            insertHistory(history)
        }
    }

    /**
     * Applies an optimistic local status transition and appends a local history audit item.
     */
    @Transaction
    suspend fun applyOptimisticStatusTransition(
        bookingId: String,
        fromStatus: BookingStatus,
        targetStatus: BookingStatus,
        changedBy: String,
        changedAtIso: String,
        note: String?,
        updatedAtMillis: Long,
        syncStatus: SyncStatus,
        version: Int,
    ) {
        updateBookingStatusLocal(
            bookingId = bookingId,
            status = targetStatus.name,
            version = version,
            syncStatus = syncStatus.name,
            updatedAtMillis = updatedAtMillis,
        )
        insertHistory(
            listOf(
                BookingHistoryEntity(
                    id = "local_${bookingId}_$updatedAtMillis",
                    bookingId = bookingId,
                    fromStatus = fromStatus.name,
                    toStatus = targetStatus.name,
                    changedBy = changedBy,
                    changedAtIso = changedAtIso,
                    note = note,
                ),
            ),
        )
    }

    /**
     * Rolls back local optimistic status when the server rejects a queued mutation with 409 Conflict.
     */
    @Transaction
    suspend fun rollbackBookingStatus(
        bookingId: String,
        authoritativeStatus: BookingStatus,
        authoritativeVersion: Int,
        updatedAtMillis: Long,
    ) {
        updateBookingStatusLocal(
            bookingId = bookingId,
            status = authoritativeStatus.name,
            version = authoritativeVersion,
            syncStatus = SyncStatus.SYNCED.name,
            updatedAtMillis = updatedAtMillis,
        )
    }

    @Query("DELETE FROM bookings")
    suspend fun clearAll()
}
