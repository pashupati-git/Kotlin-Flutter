package com.fourteenzones.serveeasy.core.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.fourteenzones.serveeasy.core.data.local.PreferencesDataStore
import com.fourteenzones.serveeasy.core.data.local.dao.BookingDao
import com.fourteenzones.serveeasy.core.data.local.dao.PendingSyncOpDao
import com.fourteenzones.serveeasy.core.data.remote.ServeEasyApi
import com.fourteenzones.serveeasy.core.data.remote.dto.ApiErrorResponseDto
import com.fourteenzones.serveeasy.core.data.remote.dto.UpdateBookingStatusRequestDto
import com.fourteenzones.serveeasy.core.data.remote.dto.toEntity
import com.fourteenzones.serveeasy.core.data.telemetry.AnalyticsTracker
import com.fourteenzones.serveeasy.core.data.telemetry.ConnectivityObserver
import com.fourteenzones.serveeasy.core.data.telemetry.CrashReporter
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.ConflictAlert
import com.fourteenzones.serveeasy.core.domain.model.SyncStatus
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.serialization.json.Json
import java.io.IOException

/**
 * WorkManager worker that drains the Room `pending_sync_ops` FIFO queue once connectivity returns.
 *
 * Conflict Resolution (Requirement 3.4):
 * - On 200 OK: writes authoritative server booking into Room (`SyncStatus.SYNCED`) and removes queue entry.
 * - On 409 Conflict: fetches the server's authoritative state (or uses the error payload's `current_status`),
 *   rolls back the local Room booking status, deletes the conflicted operation, and emits a [ConflictAlert]
 *   so the UI informs the staff member immediately.
 * - On 5xx / IOException: records retry metadata and returns [Result.retry] with exponential backoff.
 */
@HiltWorker
class BookingSyncWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted workerParams: WorkerParameters,
        private val pendingSyncOpDao: PendingSyncOpDao,
        private val bookingDao: BookingDao,
        private val api: ServeEasyApi,
        private val preferencesDataStore: PreferencesDataStore,
        private val connectivityObserver: ConnectivityObserver,
        private val conflictEventBus: ConflictEventBus,
        private val foregroundEventBus: ForegroundEventBus,
        private val analyticsTracker: AnalyticsTracker,
        private val crashReporter: CrashReporter,
        private val widgetRefresher: WidgetRefresher,
        private val json: Json,
    ) : CoroutineWorker(appContext, workerParams) {
        override suspend fun doWork(): Result {
            // Respect simulated offline toggle in mock builds so reviewers can test offline queuing reliably.
            if (!connectivityObserver.isOnline.value) {
                return Result.retry()
            }

            val pendingOps = pendingSyncOpDao.getAllPendingFifo()
            if (pendingOps.isEmpty()) {
                return Result.success()
            }

            var syncedCount = 0
            for (op in pendingOps) {
                try {
                    val response =
                        api.updateBookingStatus(
                            id = op.bookingId,
                            request =
                                UpdateBookingStatusRequestDto(
                                    status = op.targetStatus,
                                    expectedVersion = op.expectedVersion,
                                    note = op.note,
                                ),
                        )

                    when {
                        response.isSuccessful && response.body() != null -> {
                            val updated = response.body()!!
                            bookingDao.upsertBookingDetail(
                                booking = updated.toEntity(SyncStatus.SYNCED),
                                history = updated.history.map { it.toEntity(updated.id) },
                            )
                            pendingSyncOpDao.deleteById(op.id)
                            preferencesDataStore.setLastSyncedAt(System.currentTimeMillis())
                            analyticsTracker.logBookingStatusChanged(
                                bookingId = op.bookingId,
                                fromStatus = op.previousStatus,
                                toStatus = op.targetStatus,
                            )
                            syncedCount++
                        }

                        response.code() == 409 -> {
                            handleConflictRollback(op, response.errorBody()?.string())
                            pendingSyncOpDao.deleteById(op.id)
                        }

                        response.code() in 400..499 -> {
                            // Non-retryable client error (e.g. 400/404): roll back to previous local state
                            val previousStatus = BookingStatus.fromRaw(op.previousStatus)
                            bookingDao.rollbackBookingStatus(
                                bookingId = op.bookingId,
                                authoritativeStatus = previousStatus,
                                authoritativeVersion = op.expectedVersion,
                                updatedAtMillis = System.currentTimeMillis(),
                            )
                            pendingSyncOpDao.deleteById(op.id)
                            crashReporter.recordNonFatal(
                                IllegalStateException("Queued sync rejected with HTTP ${response.code()}"),
                                "BookingSyncWorker op=${op.id} booking=${op.bookingId}",
                            )
                        }

                        else -> {
                            pendingSyncOpDao.recordRetry(op.id, "HTTP ${response.code()}")
                            crashReporter.recordNonFatal(
                                IllegalStateException("Transient HTTP ${response.code()} during offline sync"),
                                "BookingSyncWorker op=${op.id}",
                            )
                            return Result.retry()
                        }
                    }
                } catch (io: IOException) {
                    pendingSyncOpDao.recordRetry(op.id, io.message)
                    return Result.retry()
                } catch (t: Throwable) {
                    pendingSyncOpDao.recordRetry(op.id, t.message)
                    crashReporter.recordNonFatal(t, "Unexpected error in BookingSyncWorker")
                    return if (runAttemptCount < 3) Result.retry() else Result.failure()
                }
            }

            widgetRefresher.refreshWidgets()
            if (syncedCount > 0) {
                foregroundEventBus.emitNotice(
                    AppForegroundNotice(
                        title = "Offline Sync Completed",
                        message = "Synced $syncedCount queued status update(s) to server.",
                    ),
                )
            }
            return Result.success()
        }

        private suspend fun handleConflictRollback(
            op: com.fourteenzones.serveeasy.core.data.local.entity.PendingSyncOpEntity,
            rawErrorBody: String?,
        ) {
            val errorDto =
                rawErrorBody?.let {
                    runCatching { json.decodeFromString(ApiErrorResponseDto.serializer(), it) }.getOrNull()
                }

            // Attempt to pull authoritative booking detail from server; fallback to error DTO / previous status
            val serverBookingResp = runCatching { api.getBookingDetail(op.bookingId) }.getOrNull()
            val existingLocal = bookingDao.getBookingByIdOnce(op.bookingId)

            val authoritativeStatus =
                when {
                    serverBookingResp?.isSuccessful == true && serverBookingResp.body() != null -> {
                        val serverDto = serverBookingResp.body()!!
                        bookingDao.upsertBookingDetail(
                            booking = serverDto.toEntity(SyncStatus.SYNCED),
                            history = serverDto.history.map { it.toEntity(serverDto.id) },
                        )
                        BookingStatus.fromRaw(serverDto.status)
                    }
                    else -> {
                        val fallbackStatus =
                            errorDto?.currentStatus?.let { BookingStatus.fromRaw(it) }
                                ?: BookingStatus.fromRaw(op.previousStatus)
                        val fallbackVersion = errorDto?.currentVersion ?: op.expectedVersion
                        bookingDao.rollbackBookingStatus(
                            bookingId = op.bookingId,
                            authoritativeStatus = fallbackStatus,
                            authoritativeVersion = fallbackVersion,
                            updatedAtMillis = System.currentTimeMillis(),
                        )
                        fallbackStatus
                    }
                }

            val attempted = BookingStatus.fromRaw(op.targetStatus)
            val message =
                errorDto?.message?.takeIf { it.isNotBlank() }
                    ?: "Conflict: Booking was already ${authoritativeStatus.displayName} on server. Rolled back from ${attempted.displayName}."

            analyticsTracker.logEvent(
                "offline_sync_conflict",
                mapOf(
                    "booking_id" to op.bookingId,
                    "attempted_status" to attempted.name,
                    "server_status" to authoritativeStatus.name,
                ),
            )
            crashReporter.recordNonFatal(
                IllegalStateException("409 Conflict for booking ${op.bookingId}: $message"),
                "BookingSyncWorker conflict rollback",
            )

            conflictEventBus.emitConflict(
                ConflictAlert(
                    bookingId = op.bookingId,
                    customerName = existingLocal?.booking?.customerName ?: op.bookingId,
                    attemptedStatus = attempted,
                    serverStatus = authoritativeStatus,
                    message = message,
                ),
            )
        }
    }
