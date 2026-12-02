package com.fourteenzones.serveeasy.feature.bookings.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.fourteenzones.serveeasy.core.domain.model.Booking
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.rules.BookingStatusRules
import com.fourteenzones.serveeasy.feature.bookings.ui.detail.BookingDetailContent
import com.fourteenzones.serveeasy.feature.bookings.ui.detail.BookingDetailUiState
import com.fourteenzones.serveeasy.feature.bookings.ui.login.LoginScreen
import com.fourteenzones.serveeasy.feature.bookings.ui.login.LoginUiState
import com.fourteenzones.serveeasy.feature.bookings.ui.theme.ServeEasyTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ComposeScreensUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `LoginScreen renders validation error banner and sign in button`() {
        composeRule.setContent {
            ServeEasyTheme {
                LoginScreen(
                    uiState =
                        LoginUiState(
                            email = "bad",
                            errorMessage = "Please enter a valid work email address.",
                            showMockQuickFill = true,
                        ),
                    snackbarHostState = SnackbarHostState(),
                    onEmailChange = {},
                    onPasswordChange = {},
                    onTogglePasswordVisibility = {},
                    onFillDemo = { _, _ -> },
                    onSubmit = {},
                )
            }
        }

        composeRule.onNodeWithTag("login_error_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("login_submit_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Admin").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `BookingDetailContent displays only allowed transition buttons for PENDING status`() {
        val pendingBooking =
            Booking(
                id = "BK-101",
                customerName = "Ananya Koirala",
                customerPhone = "+977-9841223344",
                serviceId = "SRV-01",
                serviceName = "Deep Home Cleaning",
                scheduledDate = "2026-12-02",
                slotLabel = "09:00 AM - 11:00 AM",
                address = "Lazimpat Ward 2",
                latitude = 27.7215,
                longitude = 85.3204,
                notes = "Gate #4421",
                status = BookingStatus.PENDING,
                version = 1,
                updatedAtEpochMillis = 1_000L,
            )

        composeRule.setContent {
            ServeEasyTheme {
                BookingDetailContent(
                    uiState =
                        BookingDetailUiState(
                            booking = pendingBooking,
                            allowedNextStatuses = BookingStatusRules.allowedNextStatuses(BookingStatus.PENDING),
                            isLoading = false,
                        ),
                    onNoteChange = {},
                    onStatusAction = {},
                )
            }
        }

        composeRule.onNodeWithTag("booking_detail_list")
            .performScrollToNode(hasTestTag("action_status_CONFIRMED"))
        composeRule.onNodeWithTag("action_status_CONFIRMED").assertIsDisplayed()
        composeRule.onNodeWithTag("action_status_CANCELLED").assertIsDisplayed()
        composeRule.onNodeWithTag("action_status_COMPLETED").assertDoesNotExist()
    }
}
