package com.fourteenzones.serveeasy.core.data.local

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fourteenzones.serveeasy.core.data.local.dao.BookingDao
import com.fourteenzones.serveeasy.core.data.local.entity.BookingEntity
import com.fourteenzones.serveeasy.core.data.local.entity.BookingHistoryEntity
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.SyncStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BookingDaoTest {
    private lateinit var database: ServeEasyDatabase
    private lateinit var dao: BookingDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database =
            Room.inMemoryDatabaseBuilder(context, ServeEasyDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        dao = database.bookingDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `upsertRemoteBookingsPreservingPending keeps locally queued PENDING_SYNC rows intact`() =
        runTest {
            val today = "2026-12-02"
            dao.insertBookings(
                listOf(
                    sampleEntity("BK-1", "Alice", BookingStatus.CONFIRMED, today, SyncStatus.PENDING_SYNC),
                    sampleEntity("BK-2", "Bob", BookingStatus.PENDING, today, SyncStatus.SYNCED),
                ),
            )

            // Remote refresh still thinks BK-1 is PENDING
            dao.upsertRemoteBookingsPreservingPending(
                bookings =
                    listOf(
                        sampleEntity("BK-1", "Alice", BookingStatus.PENDING, today, SyncStatus.SYNCED),
                        sampleEntity("BK-2", "Bob", BookingStatus.CONFIRMED, today, SyncStatus.SYNCED),
                    ),
                historiesByBooking =
                    mapOf(
                        "BK-2" to
                            listOf(
                                BookingHistoryEntity("H-2", "BK-2", "PENDING", "CONFIRMED", "Admin", "2026-12-02T09:00:00Z", null),
                            ),
                    ),
            )

            val bk1 = dao.getBookingByIdOnce("BK-1")!!
            val bk2 = dao.getBookingByIdOnce("BK-2")!!
            assertEquals("CONFIRMED", bk1.booking.status)
            assertEquals(SyncStatus.PENDING_SYNC.name, bk1.booking.syncStatus)
            assertEquals("CONFIRMED", bk2.booking.status)
            assertEquals(1, bk2.history.size)

            val counts = dao.observeTodayCounts(today).first()
            assertEquals(2, counts.confirmed)
            assertEquals(0, counts.pending)
        }

    @Test
    fun `pagingSource filters by status and customer query`() =
        runTest {
            val today = "2026-12-02"
            dao.insertBookings(
                listOf(
                    sampleEntity("BK-1", "Ananya Koirala", BookingStatus.PENDING, today, SyncStatus.SYNCED),
                    sampleEntity("BK-2", "Bikash Thapa", BookingStatus.CONFIRMED, today, SyncStatus.SYNCED),
                    sampleEntity("BK-3", "Ananya Sharma", BookingStatus.CONFIRMED, today, SyncStatus.SYNCED),
                ),
            )

            val pagingSource =
                dao.pagingSource(
                    status = BookingStatus.CONFIRMED.name,
                    fromDate = today,
                    toDate = today,
                    query = "Ananya",
                )
            val loadResult =
                pagingSource.load(
                    PagingSource.LoadParams.Refresh(key = null, loadSize = 10, placeholdersEnabled = false),
                ) as PagingSource.LoadResult.Page

            assertEquals(1, loadResult.data.size)
            assertEquals("BK-3", loadResult.data.first().booking.id)
        }

    private fun sampleEntity(
        id: String,
        customer: String,
        status: BookingStatus,
        date: String,
        syncStatus: SyncStatus,
    ) = BookingEntity(
        id = id,
        customerName = customer,
        customerPhone = "9800000000",
        serviceId = "SRV-01",
        serviceName = "Cleaning",
        scheduledDate = date,
        slotLabel = "09:00 AM",
        address = "Kathmandu",
        latitude = 27.7,
        longitude = 85.3,
        notes = "",
        status = status.name,
        version = 1,
        updatedAtEpochMillis = 1_000L,
        syncStatus = syncStatus.name,
    )
}
