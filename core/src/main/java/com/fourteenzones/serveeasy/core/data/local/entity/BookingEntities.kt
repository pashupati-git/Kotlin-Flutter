package com.fourteenzones.serveeasy.core.data.local.entity

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.fourteenzones.serveeasy.core.domain.model.Booking
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.DashboardCounts
import com.fourteenzones.serveeasy.core.domain.model.StatusHistoryItem
import com.fourteenzones.serveeasy.core.domain.model.SyncStatus

@Entity(
    tableName = "bookings",
    indices = [
        Index(value = ["status", "scheduledDate"]),
        Index(value = ["customerName"]),
    ],
)
data class BookingEntity(
    @PrimaryKey val id: String,
    val customerName: String,
    val customerPhone: String,
    val serviceId: String,
    val serviceName: String,
    val scheduledDate: String,
    val slotLabel: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val notes: String,
    val status: String,
    val version: Int,
    val updatedAtEpochMillis: Long,
    val syncStatus: String,
)

@Entity(
    tableName = "booking_history",
    foreignKeys = [
        ForeignKey(
            entity = BookingEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookingId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["bookingId"])],
)
data class BookingHistoryEntity(
    @PrimaryKey val id: String,
    val bookingId: String,
    val fromStatus: String?,
    val toStatus: String,
    val changedBy: String,
    val changedAtIso: String,
    val note: String?,
)

data class BookingWithHistory(
    @Embedded val booking: BookingEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "bookingId",
    )
    val history: List<BookingHistoryEntity>,
)

/**
 * Persistent FIFO queue for offline status transitions executed by WorkManager.
 * Stores [previousStatus] and [expectedVersion] so a 409 Conflict can cleanly roll back
 * local state when the server rejects a stale offline transition.
 */
@Entity(
    tableName = "pending_sync_ops",
    indices = [Index(value = ["bookingId"])],
)
data class PendingSyncOpEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val bookingId: String,
    val previousStatus: String,
    val targetStatus: String,
    val expectedVersion: Int,
    val note: String?,
    val createdAtEpochMillis: Long,
    val retryCount: Int = 0,
    val lastError: String? = null,
)

/**
 * Projection row for aggregated dashboard counts query.
 */
data class TodayCountsRow(
    val pending: Int,
    val confirmed: Int,
    val inProgress: Int,
    val completed: Int,
    val cancelled: Int,
) {
    fun toDomain(): DashboardCounts =
        DashboardCounts(
            pending = pending,
            confirmed = confirmed,
            inProgress = inProgress,
            completed = completed,
            cancelled = cancelled,
        )
}

fun BookingWithHistory.toDomain(): Booking =
    Booking(
        id = booking.id,
        customerName = booking.customerName,
        customerPhone = booking.customerPhone,
        serviceId = booking.serviceId,
        serviceName = booking.serviceName,
        scheduledDate = booking.scheduledDate,
        slotLabel = booking.slotLabel,
        address = booking.address,
        latitude = booking.latitude,
        longitude = booking.longitude,
        notes = booking.notes,
        status = BookingStatus.fromRaw(booking.status),
        version = booking.version,
        updatedAtEpochMillis = booking.updatedAtEpochMillis,
        syncStatus = SyncStatus.entries.firstOrNull { it.name == booking.syncStatus } ?: SyncStatus.SYNCED,
        history =
            history
                .sortedBy { it.changedAtIso }
                .map { item ->
                    StatusHistoryItem(
                        id = item.id,
                        fromStatus = item.fromStatus?.let { BookingStatus.fromRaw(it) },
                        toStatus = BookingStatus.fromRaw(item.toStatus),
                        changedBy = item.changedBy,
                        changedAtIso = item.changedAtIso,
                        note = item.note,
                    )
                },
    )
