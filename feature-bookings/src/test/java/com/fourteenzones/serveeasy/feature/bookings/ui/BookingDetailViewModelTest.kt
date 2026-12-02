package com.fourteenzones.serveeasy.feature.bookings.ui

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.fourteenzones.serveeasy.core.domain.model.AppResult
import com.fourteenzones.serveeasy.core.domain.model.Booking
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.StatusUpdateOutcome
import com.fourteenzones.serveeasy.core.domain.repository.BookingRepository
import com.fourteenzones.serveeasy.core.domain.usecase.ObserveBookingDetailUseCase
import com.fourteenzones.serveeasy.core.domain.usecase.SyncBookingsUseCase
import com.fourteenzones.serveeasy.core.domain.usecase.UpdateBookingStatusUseCase
import com.fourteenzones.serveeasy.feature.bookings.ui.detail.BookingDetailEvent
import com.fourteenzones.serveeasy.feature.bookings.ui.detail.BookingDetailViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BookingDetailViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var bookingRepository: BookingRepository
    private lateinit var viewModel: BookingDetailViewModel

    private val sampleBooking =
        Booking(
            id = "BK-102",
            customerName = "Bikash Thapa",
            customerPhone = "+977-9851109988",
            serviceId = "SRV-02",
            serviceName = "AC Split Servicing",
            scheduledDate = "2026-12-02",
            slotLabel = "11:00 AM - 12:00 PM",
            address = "Jhamsikhel, Lalitpur",
            latitude = 27.6809,
            longitude = 85.3081,
            notes = "",
            status = BookingStatus.CONFIRMED,
            version = 2,
            updatedAtEpochMillis = 1_000L,
        )

    private val bookingFlow = MutableStateFlow<Booking?>(sampleBooking)

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        bookingRepository = mockk(relaxed = true)
        every { bookingRepository.observeBookingDetail("BK-102") } returns bookingFlow
        coEvery { bookingRepository.refreshBookingDetail("BK-102") } returns AppResult.Success(sampleBooking)

        viewModel =
            BookingDetailViewModel(
                savedStateHandle = SavedStateHandle(mapOf(BookingDetailViewModel.ARG_BOOKING_ID to "BK-102")),
                observeBookingDetailUseCase = ObserveBookingDetailUseCase(bookingRepository),
                syncBookingsUseCase = SyncBookingsUseCase(bookingRepository),
                updateBookingStatusUseCase = UpdateBookingStatusUseCase(bookingRepository),
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `uiState exposes allowed transitions from CONFIRMED and starts location sharing on IN_PROGRESS`() =
        runTest {
            val updated = sampleBooking.copy(status = BookingStatus.IN_PROGRESS, version = 3)
            coEvery {
                bookingRepository.updateBookingStatus("BK-102", BookingStatus.IN_PROGRESS, null)
            } returns AppResult.Success(StatusUpdateOutcome.Synced(updated))

            viewModel.uiState.test {
                // initial -> loaded
                val initial = awaitItem()
                val state = if (initial.booking == null) awaitItem() else initial
                assertEquals(
                    setOf(BookingStatus.IN_PROGRESS, BookingStatus.CANCELLED),
                    state.allowedNextStatuses,
                )
                cancelAndIgnoreRemainingEvents()
            }

            viewModel.events.test {
                viewModel.updateStatus(BookingStatus.IN_PROGRESS)
                advanceUntilIdle()
                val messageEvent = awaitItem() as BookingDetailEvent.ShowMessage
                assertEquals("Updated to In Progress", messageEvent.message)
                val startLocEvent = awaitItem()
                assertEquals(BookingDetailEvent.StartLocationSharing("BK-102"), startLocEvent)
            }
        }
}
