package com.fourteenzones.serveeasy.feature.bookings.ui.login

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fourteenzones.serveeasy.core.data.config.EnvironmentConfig
import com.fourteenzones.serveeasy.core.domain.model.AppResult
import com.fourteenzones.serveeasy.core.domain.usecase.LoginUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val isPasswordVisible: Boolean = false,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val showMockQuickFill: Boolean = false,
)

sealed interface LoginEvent {
    data object NavigateToDashboard : LoginEvent
}

@HiltViewModel
class LoginViewModel
    @Inject
    constructor(
        private val savedStateHandle: SavedStateHandle,
        private val loginUseCase: LoginUseCase,
        environmentConfig: EnvironmentConfig,
    ) : ViewModel() {
        private val _uiState =
            MutableStateFlow(
                LoginUiState(
                    email = savedStateHandle[KEY_EMAIL] ?: "",
                    showMockQuickFill = environmentConfig.isMockBuild,
                ),
            )
        val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

        private val _events = Channel<LoginEvent>(Channel.BUFFERED)
        val events = _events.receiveAsFlow()

        fun onEmailChanged(email: String) {
            savedStateHandle[KEY_EMAIL] = email
            _uiState.update { it.copy(email = email, errorMessage = null) }
        }

        fun onPasswordChanged(password: String) {
            _uiState.update { it.copy(password = password, errorMessage = null) }
        }

        fun onTogglePasswordVisibility() {
            _uiState.update { it.copy(isPasswordVisible = !it.isPasswordVisible) }
        }

        fun fillDemoCredentials(
            email: String,
            password: String,
        ) {
            savedStateHandle[KEY_EMAIL] = email
            _uiState.update {
                it.copy(
                    email = email,
                    password = password,
                    errorMessage = null,
                )
            }
        }

        fun submitLogin() {
            val current = _uiState.value
            if (current.isLoading) return

            viewModelScope.launch {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
                when (val result = loginUseCase(current.email, current.password)) {
                    is AppResult.Success -> {
                        _uiState.update { it.copy(isLoading = false, password = "") }
                        _events.send(LoginEvent.NavigateToDashboard)
                    }

                    is AppResult.Error -> {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = result.error.message,
                            )
                        }
                    }
                }
            }
        }

        private companion object {
            const val KEY_EMAIL = "login_email"
        }
    }
