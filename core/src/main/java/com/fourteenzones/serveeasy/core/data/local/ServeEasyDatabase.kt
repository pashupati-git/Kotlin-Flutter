package com.fourteenzones.serveeasy.core.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.fourteenzones.serveeasy.core.data.local.dao.BookingDao
import com.fourteenzones.serveeasy.core.data.local.dao.PendingSyncOpDao
import com.fourteenzones.serveeasy.core.data.local.entity.BookingEntity
import com.fourteenzones.serveeasy.core.data.local.entity.BookingHistoryEntity
import com.fourteenzones.serveeasy.core.data.local.entity.PendingSyncOpEntity

@Database(
    entities = [
        BookingEntity::class,
        BookingHistoryEntity::class,
        PendingSyncOpEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class ServeEasyDatabase : RoomDatabase() {
    abstract fun bookingDao(): BookingDao

    abstract fun pendingSyncOpDao(): PendingSyncOpDao
}
