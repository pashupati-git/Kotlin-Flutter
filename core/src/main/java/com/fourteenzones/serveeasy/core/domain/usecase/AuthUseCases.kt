package com.fourteenzones.serveeasy.core.domain.usecase

import com.fourteenzones.serveeasy.core.domain.model.AppError
import com.fourteenzones.serveeasy.core.domain.model.AppResult
import com.fourteenzones.serveeasy.core.domain.model.AuthSession
import com.fourteenzones.serveeasy.core.domain.repository.AuthRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class LoginUseCase
    @Inject
    constructor(
        private val authRepository: AuthRepository,
    ) {
        suspend operator fun invoke(
            email: String,
            password: String,
        ): AppResult<AuthSession> {
            val trimmedEmail = email.trim()
            if (trimmedEmail.isEmpty() || !EMAIL_REGEX.matches(trimmedEmail)) {
                return AppResult.Error(AppError.Validation("Please enter a valid work email address."))
            }
            if (password.length < 6) {
                return AppResult.Error(AppError.Validation("Password must be at least 6 characters."))
            }
            return authRepository.login(trimmedEmail, password)
        }

        private companion object {
            val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
        }
    }

class LogoutUseCase
    @Inject
    constructor(
        private val authRepository: AuthRepository,
    ) {
        suspend operator fun invoke(reason: String? = null) {
            authRepository.logout(reason)
        }
    }

class ObserveSessionUseCase
    @Inject
    constructor(
        private val authRepository: AuthRepository,
    ) {
        operator fun invoke(): Flow<AuthSession?> = authRepository.observeSession()

        fun observeUnauthorizedSignOuts(): Flow<String> = authRepository.observeUnauthorizedSignOuts()
    }
