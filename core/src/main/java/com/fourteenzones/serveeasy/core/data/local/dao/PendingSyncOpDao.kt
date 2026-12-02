package com.fourteenzones.serveeasy.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.fourteenzones.serveeasy.core.data.local.entity.PendingSyncOpEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingSyncOpDao {
    @Query("SELECT COUNT(*) FROM pending_sync_ops")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT * FROM pending_sync_ops ORDER BY createdAtEpochMillis ASC, id ASC")
    suspend fun getAllPendingFifo(): List<PendingSyncOpEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(op: PendingSyncOpEntity): Long

    @Query("DELETE FROM pending_sync_ops WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM pending_sync_ops WHERE bookingId = :bookingId")
    suspend fun deleteForBooking(bookingId: String)

    @Query("UPDATE pending_sync_ops SET retryCount = retryCount + 1, lastError = :error WHERE id = :id")
    suspend fun recordRetry(
        id: Long,
        error: String?,
    )

    @Query("DELETE FROM pending_sync_ops")
    suspend fun clearAll()
}
