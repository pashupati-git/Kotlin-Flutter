package com.fourteenzones.serveeasy.core.data.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import com.fourteenzones.serveeasy.core.data.local.PreferencesDataStore
import com.fourteenzones.serveeasy.core.data.local.dao.BookingDao
import com.fourteenzones.serveeasy.core.data.local.dao.PendingSyncOpDao
import com.fourteenzones.serveeasy.core.data.local.entity.BookingEntity
import com.fourteenzones.serveeasy.core.data.local.entity.BookingHistoryEntity
import com.fourteenzones.serveeasy.core.data.local.entity.PendingSyncOpEntity
import com.fourteenzones.serveeasy.core.data.local.entity.toDomain
import com.fourteenzones.serveeasy.core.data.remote.ServeEasyApi
import com.fourteenzones.serveeasy.core.data.remote.dto.ApiErrorResponseDto
import com.fourteenzones.serveeasy.core.data.remote.dto.BookingDto
import com.fourteenzones.serveeasy.core.data.remote.dto.UpdateBookingStatusRequestDto
import com.fourteenzones.serveeasy.core.data.remote.dto.toEntity
import com.fourteenzones.serveeasy.core.data.remote.websocket.BookingsWebSocketClient
import com.fourteenzones.serveeasy.core.data.security.TokenManager
import com.fourteenzones.serveeasy.core.data.sync.ConflictEventBus
import com.fourteenzones.serveeasy.core.data.sync.SyncScheduler
import com.fourteenzones.serveeasy.core.data.sync.WidgetRefresher
import com.fourteenzones.serveeasy.core.data.telemetry.AnalyticsTracker
import com.fourteenzones.serveeasy.core.data.telemetry.ConnectivityObserver
import com.fourteenzones.serveeasy.core.data.telemetry.CrashReporter
import com.fourteenzones.serveeasy.core.domain.model.AppError
import com.fourteenzones.serveeasy.core.domain.model.AppResult
import com.fourteenzones.serveeasy.core.domain.model.Booking
import com.fourteenzones.serveeasy.core.domain.model.BookingFilter
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.ConflictAlert
import com.fourteenzones.serveeasy.core.domain.model.DashboardCounts
import com.fourteenzones.serveeasy.core.domain.model.StatusUpdateOutcome
import com.fourteenzones.serveeasy.core.domain.model.SyncStatus
import com.fourteenzones.serveeasy.core.domain.model.WebSocketState
import com.fourteenzones.serveeasy.core.domain.repository.BookingRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single Source of Truth (SSOT) repository for Bookings:
 * - Reads always stream reactively from Room ([BookingDao]).
 * - Syncs originate from REST pulls, live WebSocket events, FCM data payloads, and WorkManager queue flushes.
 */
@Singleton
class BookingRepositoryImpl
    @Inject
    constructor(
        private val bookingDao: BookingDao,
        private val pendingSyncOpDao: PendingSyncOpDao,
        private val api: ServeEasyApi,
        private val preferencesDataStore: PreferencesDataStore,
        private val webSocketClient: BookingsWebSocketClient,
        private val syncScheduler: SyncScheduler,
        private val connectivityObserver: ConnectivityObserver,
        private val conflictEventBus: ConflictEventBus,
        private val tokenManager: TokenManager,
        private val analyticsTracker: AnalyticsTracker,
        private val crashReporter: CrashReporter,
        private val widgetRefresher: WidgetRefresher,
        private val json: Json,
    ) : BookingRepository {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var liveCollectorJob: Job? = null

        init {
            // Automatically flush offline queue when connectivity flips back online (including simulated offline toggle).
            scope.launch {
                connectivityObserver.isOnline
                    .drop(1)
                    .collect { online ->
                        if (online && tokenManager.getCurrentSession() != null) {
                            requestOfflineQueueFlush()
                            webSocketClient.connect()
                        }
                    }
            }
        }

        override fun observeTodayCounts(todayDate: String): Flow<DashboardCounts> =
            bookingDao.observeTodayCounts(todayDate).map { it.toDomain() }

        override fun observeTodayBookings(todayDate: String): Flow<List<Booking>> =
            bookingDao.observeTodayBookings(todayDate).map { rows -> rows.map { it.toDomain() } }

        override fun observePagedBookings(filter: BookingFilter): Flow<PagingData<Booking>> =
            Pager(
                config =
                    PagingConfig(
                        pageSize = 20,
                        prefetchDistance = 5,
                        enablePlaceholders = false,
                    ),
                pagingSourceFactory = {
                    bookingDao.pagingSource(
                        status = filter.status?.name,
                        fromDate = filter.fromDate,
                        toDate = filter.toDate,
                        query = filter.query.trim(),
                    )
                },
            ).flow.map { pagingData -> pagingData.map { it.toDomain() } }

        override fun observeBookingDetail(bookingId: String): Flow<Booking?> =
            bookingDao.observeBookingById(
                bookingId,
            ).map { it?.toDomain() }

        override fun observeLastSyncedAt(): Flow<Long?> = preferencesDataStore.lastSyncedAt

        override fun observePendingSyncCount(): Flow<Int> = pendingSyncOpDao.observePendingCount()

        override fun observeWebSocketState(): Flow<WebSocketState> = webSocketClient.connectionState

        override fun observeConflictAlerts(): Flow<ConflictAlert> = conflictEventBus.alerts

        override suspend fun refreshBookings(filter: BookingFilter): AppResult<Unit> {
            if (!connectivityObserver.isOnline.value) {
                return AppResult.Error(AppError.Network("Offline — showing cached bookings from device."))
            }

            return try {
                val allItems = mutableListOf<BookingDto>()
                var page = 1
                var hasMore = true

                // Fetch paginated results up to a sensible cap so local Room cache holds complete filterable dataset.
                while (hasMore && page <= MAX_REFRESH_PAGES) {
                    val response =
                        api.getBookings(
                            status = filter.status?.name,
                            from = filter.fromDate,
                            to = filter.toDate,
                            query = filter.query.trim().takeIf { it.isNotEmpty() },
                            page = page,
                        )
                    if (!response.isSuccessful || response.body() == null) {
                        val code = response.code()
                        val msg = parseErrorMessage(response.errorBody()?.string(), "Failed to sync bookings (HTTP $code).")
                        crashReporter.recordNonFatal(IllegalStateException(msg), "BookingRepository.refreshBookings")
                        return mapHttpError(code, msg)
                    }
                    val body = response.body()!!
                    allItems += body.items
                    hasMore = body.hasMore
                    page++
                }

                val entities = allItems.map { it.toEntity(SyncStatus.SYNCED) }
                val histories =
                    allItems.associate { dto ->
                        dto.id to dto.history.map { it.toEntity(dto.id) }
                    }
                bookingDao.upsertRemoteBookingsPreservingPending(entities, histories)
                preferencesDataStore.setLastSyncedAt(System.currentTimeMillis())
                widgetRefresher.refreshWidgets()
                AppResult.Success(Unit)
            } catch (io: IOException) {
                crashReporter.recordNonFatal(io, "BookingRepository.refreshBookings IO")
                AppResult.Error(AppError.Network("Network error while syncing bookings. Showing cached data."))
            } catch (t: Throwable) {
                crashReporter.recordNonFatal(t, "BookingRepository.refreshBookings")
                AppResult.Error(AppError.Unknown(t.message ?: "Unable to refresh bookings."))
            }
        }

        override suspend fun refreshBookingDetail(bookingId: String): AppResult<Booking> {
            if (!connectivityObserver.isOnline.value) {
                val cached = bookingDao.getBookingByIdOnce(bookingId)?.toDomain()
                return if (cached != null) {
                    AppResult.Success(cached)
                } else {
                    AppResult.Error(AppError.Network("Offline and booking $bookingId is not cached."))
                }
            }

            return try {
                val response = api.getBookingDetail(bookingId)
                if (response.isSuccessful && response.body() != null) {
                    val dto = response.body()!!
                    val pendingIds = bookingDao.getPendingSyncBookingIds().toSet()
                    if (dto.id !in pendingIds) {
                        bookingDao.upsertBookingDetail(
                            booking = dto.toEntity(SyncStatus.SYNCED),
                            history = dto.history.map { it.toEntity(dto.id) },
                        )
                    }
                    val latest = bookingDao.getBookingByIdOnce(bookingId)?.toDomain()
                    if (latest != null) {
                        AppResult.Success(latest)
                    } else {
                        AppResult.Error(AppError.NotFound("Booking $bookingId not found."))
                    }
                } else {
                    val msg = parseErrorMessage(response.errorBody()?.string(), "Failed to load booking detail.")
                    crashReporter.recordNonFatal(IllegalStateException(msg), "BookingRepository.refreshBookingDetail")
                    mapHttpError(response.code(), msg)
                }
            } catch (io: IOException) {
                crashReporter.recordNonFatal(io, "BookingRepository.refreshBookingDetail IO")
                val cached = bookingDao.getBookingByIdOnce(bookingId)?.toDomain()
                if (cached != null) {
                    AppResult.Success(cached)
                } else {
                    AppResult.Error(AppError.Network("Network error loading booking detail."))
                }
            }
        }

        override suspend fun updateBookingStatus(
            bookingId: String,
            targetStatus: BookingStatus,
            note: String?,
        ): AppResult<StatusUpdateOutcome> {
            val currentWithHistory =
                bookingDao.getBookingByIdOnce(bookingId)
                    ?: return AppResult.Error(AppError.NotFound("Booking $bookingId not found."))
            val current = currentWithHistory.toDomain()
            val nowMillis = System.currentTimeMillis()
            val nowIso = Instant.ofEpochMilli(nowMillis).toString()
            val operatorName = tokenManager.getCurrentSession()?.user?.name ?: "Field Staff"

            // 1. Optimistic local update in Room (single source of truth updates all screens instantly)
            bookingDao.applyOptimisticStatusTransition(
                bookingId = bookingId,
                fromStatus = current.status,
                targetStatus = targetStatus,
                changedBy = operatorName,
                changedAtIso = nowIso,
                note = note,
                updatedAtMillis = nowMillis,
                syncStatus = SyncStatus.PENDING_SYNC,
                version = current.version,
            )
            widgetRefresher.refreshWidgets()

            // 2. If offline right now, enqueue WorkManager job and return QueuedOffline
            if (!connectivityObserver.isOnline.value) {
                enqueueAndSchedule(
                    bookingId = bookingId,
                    previousStatus = current.status,
                    targetStatus = targetStatus,
                    expectedVersion = current.version,
                    note = note,
                    nowMillis = nowMillis,
                )
                val localUpdated =
                    bookingDao.getBookingByIdOnce(bookingId)?.toDomain() ?: current.copy(
                        status = targetStatus,
                        syncStatus = SyncStatus.PENDING_SYNC,
                    )
                return AppResult.Success(StatusUpdateOutcome.QueuedOffline(localUpdated))
            }

            // 3. Online path: send PATCH /admin/bookings/{id}/status immediately
            return try {
                val response =
                    api.updateBookingStatus(
                        id = bookingId,
                        request =
                            UpdateBookingStatusRequestDto(
                                status = targetStatus.name,
                                expectedVersion = current.version,
                                note = note,
                            ),
                    )

                when {
                    response.isSuccessful && response.body() != null -> {
                        val serverDto = response.body()!!
                        bookingDao.upsertBookingDetail(
                            booking = serverDto.toEntity(SyncStatus.SYNCED),
                            history = serverDto.history.map { it.toEntity(serverDto.id) },
                        )
                        pendingSyncOpDao.deleteForBooking(bookingId)
                        preferencesDataStore.setLastSyncedAt(System.currentTimeMillis())
                        analyticsTracker.logBookingStatusChanged(
                            bookingId = bookingId,
                            fromStatus = current.status.name,
                            toStatus = targetStatus.name,
                        )
                        widgetRefresher.refreshWidgets()
                        val saved = bookingDao.getBookingByIdOnce(bookingId)?.toDomain() ?: current
                        AppResult.Success(StatusUpdateOutcome.Synced(saved))
                    }

                    response.code() == 409 -> {
                        val errorRaw = response.errorBody()?.string()
                        val errorDto =
                            errorRaw?.let {
                                runCatching { json.decodeFromString(ApiErrorResponseDto.serializer(), it) }.getOrNull()
                            }
                        val serverDetail = runCatching { api.getBookingDetail(bookingId) }.getOrNull()
                        val authoritativeStatus =
                            if (serverDetail?.isSuccessful == true && serverDetail.body() != null) {
                                val dto = serverDetail.body()!!
                                bookingDao.upsertBookingDetail(
                                    booking = dto.toEntity(SyncStatus.SYNCED),
                                    history = dto.history.map { it.toEntity(dto.id) },
                                )
                                BookingStatus.fromRaw(dto.status)
                            } else {
                                val fallbackStatus =
                                    errorDto?.currentStatus?.let { BookingStatus.fromRaw(it) }
                                        ?: current.status
                                bookingDao.rollbackBookingStatus(
                                    bookingId = bookingId,
                                    authoritativeStatus = fallbackStatus,
                                    authoritativeVersion = errorDto?.currentVersion ?: current.version,
                                    updatedAtMillis = System.currentTimeMillis(),
                                )
                                fallbackStatus
                            }
                        widgetRefresher.refreshWidgets()
                        val message =
                            errorDto?.message?.takeIf { it.isNotBlank() }
                                ?: "Server conflict (409): Booking is currently ${authoritativeStatus.displayName}."
                        crashReporter.recordNonFatal(IllegalStateException(message), "BookingRepository.updateBookingStatus 409")
                        AppResult.Error(AppError.Conflict(message, authoritativeStatus))
                    }

                    response.code() in 400..499 -> {
                        // Roll back local optimistic change on permanent 4xx rejection
                        bookingDao.rollbackBookingStatus(
                            bookingId = bookingId,
                            authoritativeStatus = current.status,
                            authoritativeVersion = current.version,
                            updatedAtMillis = System.currentTimeMillis(),
                        )
                        widgetRefresher.refreshWidgets()
                        val msg = parseErrorMessage(response.errorBody()?.string(), "Status update rejected (HTTP ${response.code()}).")
                        crashReporter.recordNonFatal(IllegalStateException(msg), "BookingRepository.updateBookingStatus")
                        mapHttpError(response.code(), msg)
                    }

                    else -> {
                        // 5xx server failure -> queue for WorkManager retry
                        crashReporter.recordNonFatal(
                            IllegalStateException("HTTP ${response.code()} updating status; queued offline"),
                            "BookingRepository.updateBookingStatus",
                        )
                        enqueueAndSchedule(bookingId, current.status, targetStatus, current.version, note, nowMillis)
                        val localUpdated = bookingDao.getBookingByIdOnce(bookingId)?.toDomain() ?: current
                        AppResult.Success(StatusUpdateOutcome.QueuedOffline(localUpdated))
                    }
                }
            } catch (io: IOException) {
                crashReporter.recordNonFatal(io, "BookingRepository.updateBookingStatus IO; queued offline")
                enqueueAndSchedule(bookingId, current.status, targetStatus, current.version, note, nowMillis)
                val localUpdated = bookingDao.getBookingByIdOnce(bookingId)?.toDomain() ?: current
                AppResult.Success(StatusUpdateOutcome.QueuedOffline(localUpdated))
            }
        }

        override suspend fun applyPushUpdate(
            bookingId: String,
            status: BookingStatus?,
            customerName: String?,
            serviceName: String?,
            scheduledDate: String?,
            slotLabel: String?,
            address: String?,
            latitude: Double?,
            longitude: Double?,
        ) {
            val existing = bookingDao.getBookingByIdOnce(bookingId)
            val pendingIds = bookingDao.getPendingSyncBookingIds().toSet()
            if (bookingId in pendingIds) return

            val now = System.currentTimeMillis()
            if (existing != null) {
                val newStatus = status ?: BookingStatus.fromRaw(existing.booking.status)
                bookingDao.insertBooking(
                    existing.booking.copy(
                        status = newStatus.name,
                        updatedAtEpochMillis = now,
                        syncStatus = SyncStatus.SYNCED.name,
                    ),
                )
                if (status != null && status.name != existing.booking.status) {
                    bookingDao.insertHistory(
                        listOf(
                            BookingHistoryEntity(
                                id = "fcm_${bookingId}_$now",
                                bookingId = bookingId,
                                fromStatus = existing.booking.status,
                                toStatus = status.name,
                                changedBy = "Push Notification",
                                changedAtIso = Instant.ofEpochMilli(now).toString(),
                                note = "Updated via FCM data message",
                            ),
                        ),
                    )
                }
            } else {
                // Insert lightweight booking record from FCM data message so list is immediately fresh on open
                val initialStatus = status ?: BookingStatus.PENDING
                bookingDao.insertBooking(
                    BookingEntity(
                        id = bookingId,
                        customerName = customerName ?: "New Customer",
                        customerPhone = "",
                        serviceId = "srv_push",
                        serviceName = serviceName ?: "Service Booking",
                        scheduledDate = scheduledDate ?: java.time.LocalDate.now().toString(),
                        slotLabel = slotLabel ?: "Upcoming Slot",
                        address = address ?: "Address syncing...",
                        latitude = latitude ?: 27.7172,
                        longitude = longitude ?: 85.3240,
                        notes = "Received via FCM push",
                        status = initialStatus.name,
                        version = 1,
                        updatedAtEpochMillis = now,
                        syncStatus = SyncStatus.SYNCED.name,
                    ),
                )
            }
            widgetRefresher.refreshWidgets()
        }

        override fun startLiveUpdates() {
            if (liveCollectorJob == null) {
                liveCollectorJob =
                    scope.launch {
                        webSocketClient.events.collect { envelope ->
                            val dto = envelope.booking
                            val pendingIds = bookingDao.getPendingSyncBookingIds().toSet()
                            if (dto.id !in pendingIds) {
                                bookingDao.upsertBookingDetail(
                                    booking = dto.toEntity(SyncStatus.SYNCED),
                                    history = dto.history.map { it.toEntity(dto.id) },
                                )
                                preferencesDataStore.setLastSyncedAt(System.currentTimeMillis())
                                widgetRefresher.refreshWidgets()
                            }
                        }
                    }
            }
            webSocketClient.connect()
        }

        override fun stopLiveUpdates() {
            liveCollectorJob?.cancel()
            liveCollectorJob = null
            webSocketClient.disconnect()
        }

        override fun requestOfflineQueueFlush() {
            syncScheduler.scheduleBookingSync()
        }

        private suspend fun enqueueAndSchedule(
            bookingId: String,
            previousStatus: BookingStatus,
            targetStatus: BookingStatus,
            expectedVersion: Int,
            note: String?,
            nowMillis: Long,
        ) {
            pendingSyncOpDao.enqueue(
                PendingSyncOpEntity(
                    bookingId = bookingId,
                    previousStatus = previousStatus.name,
                    targetStatus = targetStatus.name,
                    expectedVersion = expectedVersion,
                    note = note,
                    createdAtEpochMillis = nowMillis,
                ),
            )
            syncScheduler.scheduleBookingSync()
        }

        private fun mapHttpError(
            code: Int,
            message: String,
        ): AppResult<Nothing> =
            when (code) {
                400 -> AppResult.Error(AppError.Validation(message))
                401 -> AppResult.Error(AppError.Unauthorized(message))
                403 -> AppResult.Error(AppError.ForbiddenRole(message))
                404 -> AppResult.Error(AppError.NotFound(message))
                409 -> AppResult.Error(AppError.Conflict(message))
                else -> AppResult.Error(AppError.Server(code, message))
            }

        private fun parseErrorMessage(
            raw: String?,
            fallback: String,
        ): String {
            if (raw.isNullOrBlank()) return fallback
            return runCatching {
                json.decodeFromString(ApiErrorResponseDto.serializer(), raw).message.ifBlank { fallback }
            }.getOrDefault(fallback)
        }

        private companion object {
            const val MAX_REFRESH_PAGES = 10
        }
    }
