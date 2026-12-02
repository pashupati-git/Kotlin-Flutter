package com.fourteenzones.serveeasy.core.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Abstracts WorkManager scheduling so [com.fourteenzones.serveeasy.core.data.repository.BookingRepositoryImpl]
 * can be unit-tested cleanly without needing a live WorkManager instance.
 */
interface SyncScheduler {
    fun scheduleBookingSync()

    fun cancelPendingSync()
}

@Singleton
class WorkManagerSyncScheduler
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : SyncScheduler {
        override fun scheduleBookingSync() {
            val constraints =
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()

            val request =
                OneTimeWorkRequestBuilder<BookingSyncWorker>()
                    .setConstraints(constraints)
                    .setBackoffCriteria(
                        BackoffPolicy.EXPONENTIAL,
                        15L,
                        TimeUnit.SECONDS,
                    )
                    .build()

            // KEEP avoids resetting an in-flight sync; if already queued, it will drain all pending rows.
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_SYNC_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }

        override fun cancelPendingSync() {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_SYNC_WORK_NAME)
        }

        companion object {
            const val UNIQUE_SYNC_WORK_NAME = "serveeasy_offline_booking_sync"
        }
    }
