package com.fourteenzones.serveeasy.feature.bookings.ui

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.fourteenzones.serveeasy.core.data.config.EnvironmentConfig
import com.fourteenzones.serveeasy.core.domain.model.AppError
import com.fourteenzones.serveeasy.core.domain.model.AppResult
import com.fourteenzones.serveeasy.core.domain.model.AuthSession
import com.fourteenzones.serveeasy.core.domain.model.User
import com.fourteenzones.serveeasy.core.domain.model.UserRole
import com.fourteenzones.serveeasy.core.domain.repository.AuthRepository
import com.fourteenzones.serveeasy.core.domain.usecase.LoginUseCase
import com.fourteenzones.serveeasy.feature.bookings.ui.login.LoginEvent
import com.fourteenzones.serveeasy.feature.bookings.ui.login.LoginViewModel
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var authRepository: AuthRepository
    private lateinit var viewModel: LoginViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        authRepository = mockk()
        viewModel =
            LoginViewModel(
                savedStateHandle = SavedStateHandle(),
                loginUseCase = LoginUseCase(authRepository),
                environmentConfig = EnvironmentConfig("http://127.0.0.1:8080/", "ws://127.0.0.1:8080/ws/admin/bookings", true, true),
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `invalid email updates error state via StateFlow`() =
        runTest {
            viewModel.uiState.test {
                awaitItem() // initial
                viewModel.onEmailChanged("not-an-email")
                val typed = awaitItem()
                assertEquals("not-an-email", typed.email)

                viewModel.submitLogin()
                advanceUntilIdle()

                // loading -> error
                val loading = awaitItem()
                assertEquals(true, loading.isLoading)
                val error = awaitItem()
                assertEquals(false, error.isLoading)
                assertEquals("Please enter a valid work email address.", error.errorMessage)
            }
        }

    @Test
    fun `valid admin login emits NavigateToDashboard one-off event`() =
        runTest {
            val session =
                AuthSession(
                    accessToken = "jwt",
                    refreshToken = "ref",
                    expiresAtEpochMillis = Long.MAX_VALUE,
                    user = User("1", "Sita", "admin@serveeasy.app", UserRole.ADMIN),
                )
            coEvery { authRepository.login("admin@serveeasy.app", "admin123") } returns AppResult.Success(session)

            viewModel.events.test {
                viewModel.fillDemoCredentials("admin@serveeasy.app", "admin123")
                viewModel.submitLogin()
                advanceUntilIdle()
                assertEquals(LoginEvent.NavigateToDashboard, awaitItem())
                assertNull(viewModel.uiState.value.errorMessage)
            }
        }

    @Test
    fun `403 forbidden role surfaces error message in UiState`() =
        runTest {
            coEvery {
                authRepository.login("customer@serveeasy.app", "customer123")
            } returns AppResult.Error(AppError.ForbiddenRole("Only ADMIN or STAFF may sign in."))

            viewModel.fillDemoCredentials("customer@serveeasy.app", "customer123")
            viewModel.submitLogin()
            advanceUntilIdle()

            assertEquals("Only ADMIN or STAFF may sign in.", viewModel.uiState.value.errorMessage)
        }
}
