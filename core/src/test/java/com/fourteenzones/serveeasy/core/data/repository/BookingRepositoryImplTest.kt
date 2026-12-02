package com.fourteenzones.serveeasy.core.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fourteenzones.serveeasy.core.data.local.PreferencesDataStore
import com.fourteenzones.serveeasy.core.data.local.ServeEasyDatabase
import com.fourteenzones.serveeasy.core.data.local.entity.BookingEntity
import com.fourteenzones.serveeasy.core.data.remote.ServeEasyApi
import com.fourteenzones.serveeasy.core.data.remote.dto.BookingDto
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
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.StatusUpdateOutcome
import com.fourteenzones.serveeasy.core.domain.model.SyncStatus
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
class BookingRepositoryImplTest {
    private lateinit var database: ServeEasyDatabase
    private lateinit var api: ServeEasyApi
    private lateinit var syncScheduler: SyncScheduler
    private lateinit var connectivityObserver: ConnectivityObserver
    private lateinit var repository: BookingRepositoryImpl

    private val isOnlineFlow = MutableStateFlow(true)

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database =
            Room.inMemoryDatabaseBuilder(context, ServeEasyDatabase::class.java)
                .allowMainThreadQueries()
                .build()

        api = mockk(relaxed = true)
        syncScheduler = mockk(relaxed = true)
        connectivityObserver = mockk(relaxed = true)
        every { connectivityObserver.isOnline } returns isOnlineFlow

        val webSocketClient = mockk<BookingsWebSocketClient>(relaxed = true)
        every { webSocketClient.events } returns MutableSharedFlow()

        val tokenManager = mockk<TokenManager>(relaxed = true)
        every { tokenManager.getCurrentSession() } returns null

        repository =
            BookingRepositoryImpl(
                bookingDao = database.bookingDao(),
                pendingSyncOpDao = database.pendingSyncOpDao(),
                api = api,
                preferencesDataStore = PreferencesDataStore(context),
                webSocketClient = webSocketClient,
                syncScheduler = syncScheduler,
                connectivityObserver = connectivityObserver,
                conflictEventBus = ConflictEventBus(),
                tokenManager = tokenManager,
                analyticsTracker = mockk<AnalyticsTracker>(relaxed = true),
                crashReporter = mockk<CrashReporter>(relaxed = true),
                widgetRefresher =
                    object : WidgetRefresher {
                        override suspend fun refreshWidgets() = Unit
                    },
                json = Json { ignoreUnknownKeys = true },
            )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `offline status update saves optimistically to Room and schedules WorkManager`() =
        runTest {
            seedBooking("BK-101", BookingStatus.PENDING, version = 1)
            isOnlineFlow.value = false

            val result = repository.updateBookingStatus("BK-101", BookingStatus.CONFIRMED, "On my way")

            assertTrue(result is AppResult.Success)
            val outcome = (result as AppResult.Success).data
            assertTrue(outcome is StatusUpdateOutcome.QueuedOffline)

            val stored = database.bookingDao().getBookingByIdOnce("BK-101")!!
            assertEquals("CONFIRMED", stored.booking.status)
            assertEquals(SyncStatus.PENDING_SYNC.name, stored.booking.syncStatus)

            val queue = database.pendingSyncOpDao().getAllPendingFifo()
            assertEquals(1, queue.size)
            assertEquals("CONFIRMED", queue.first().targetStatus)
            verify(exactly = 1) { syncScheduler.scheduleBookingSync() }
        }

    @Test
    fun `online 409 conflict rolls back Room to server authoritative status`() =
        runTest {
            seedBooking("BK-101", BookingStatus.PENDING, version = 1)
            isOnlineFlow.value = true

            val conflictJson = """{"error":"CONFLICT","message":"Already cancelled","current_status":"CANCELLED","current_version":2}"""
            coEvery { api.updateBookingStatus("BK-101", any()) } returns
                Response.error(
                    409,
                    conflictJson.toResponseBody("application/json".toMediaType()),
                )
            coEvery { api.getBookingDetail("BK-101") } returns
                Response.success(
                    BookingDto(
                        id = "BK-101",
                        customerName = "Ananya",
                        serviceName = "Cleaning",
                        scheduledDate = "2026-12-02",
                        slotLabel = "09:00 AM",
                        address = "Kathmandu",
                        lat = 27.7,
                        lng = 85.3,
                        status = "CANCELLED",
                        version = 2,
                    ),
                )

            val result = repository.updateBookingStatus("BK-101", BookingStatus.CONFIRMED)

            assertTrue(result is AppResult.Error)
            assertTrue((result as AppResult.Error).error is AppError.Conflict)

            val rolledBack = database.bookingDao().getBookingByIdOnce("BK-101")!!
            assertEquals("CANCELLED", rolledBack.booking.status)
            assertEquals(2, rolledBack.booking.version)
            assertEquals(SyncStatus.SYNCED.name, rolledBack.booking.syncStatus)
        }

    private suspend fun seedBooking(
        id: String,
        status: BookingStatus,
        version: Int,
    ) {
        database.bookingDao().insertBooking(
            BookingEntity(
                id = id,
                customerName = "Ananya",
                customerPhone = "9800000000",
                serviceId = "SRV-01",
                serviceName = "Cleaning",
                scheduledDate = "2026-12-02",
                slotLabel = "09:00 AM",
                address = "Kathmandu",
                latitude = 27.7,
                longitude = 85.3,
                notes = "",
                status = status.name,
                version = version,
                updatedAtEpochMillis = 1_000L,
                syncStatus = SyncStatus.SYNCED.name,
            ),
        )
    }
}
