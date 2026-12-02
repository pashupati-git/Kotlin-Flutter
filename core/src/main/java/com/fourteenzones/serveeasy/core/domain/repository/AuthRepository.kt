package com.fourteenzones.serveeasy.core.domain.repository

import com.fourteenzones.serveeasy.core.domain.model.AppResult
import com.fourteenzones.serveeasy.core.domain.model.AuthSession
import kotlinx.coroutines.flow.Flow

interface AuthRepository {
    /** Emits the current session or null when signed out (survives process death). */
    fun observeSession(): Flow<AuthSession?>

    /** Emits a signal whenever a 401 forces global sign-out. */
    fun observeUnauthorizedSignOuts(): Flow<String>

    fun currentSession(): AuthSession?

    suspend fun login(
        email: String,
        password: String,
    ): AppResult<AuthSession>

    suspend fun logout(reason: String? = null)
}
