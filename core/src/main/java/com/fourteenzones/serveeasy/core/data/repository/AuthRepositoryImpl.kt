package com.fourteenzones.serveeasy.core.data.repository

import com.fourteenzones.serveeasy.core.data.local.PreferencesDataStore
import com.fourteenzones.serveeasy.core.data.local.ServeEasyDatabase
import com.fourteenzones.serveeasy.core.data.remote.ServeEasyApi
import com.fourteenzones.serveeasy.core.data.remote.dto.ApiErrorResponseDto
import com.fourteenzones.serveeasy.core.data.remote.dto.LoginRequestDto
import com.fourteenzones.serveeasy.core.data.remote.websocket.BookingsWebSocketClient
import com.fourteenzones.serveeasy.core.data.security.TokenManager
import com.fourteenzones.serveeasy.core.data.sync.SyncScheduler
import com.fourteenzones.serveeasy.core.data.telemetry.AnalyticsTracker
import com.fourteenzones.serveeasy.core.data.telemetry.CrashReporter
import com.fourteenzones.serveeasy.core.domain.model.AppError
import com.fourteenzones.serveeasy.core.domain.model.AppResult
import com.fourteenzones.serveeasy.core.domain.model.AuthSession
import com.fourteenzones.serveeasy.core.domain.repository.AuthRepository
import com.fourteenzones.serveeasy.core.domain.rules.UserRolePolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepositoryImpl
    @Inject
    constructor(
        private val api: ServeEasyApi,
        private val tokenManager: TokenManager,
        private val database: ServeEasyDatabase,
        private val preferencesDataStore: PreferencesDataStore,
        private val webSocketClient: BookingsWebSocketClient,
        private val syncScheduler: SyncScheduler,
        private val analyticsTracker: AnalyticsTracker,
        private val crashReporter: CrashReporter,
        private val json: Json,
    ) : AuthRepository {
        override fun observeSession(): Flow<AuthSession?> = tokenManager.session

        override fun observeUnauthorizedSignOuts(): Flow<String> = tokenManager.unauthorizedEvents

        override fun currentSession(): AuthSession? = tokenManager.getCurrentSession()

        override suspend fun login(
            email: String,
            password: String,
        ): AppResult<AuthSession> {
            return try {
                val response = api.login(LoginRequestDto(email = email, password = password))
                when {
                    response.isSuccessful && response.body() != null -> {
                        val session = response.body()!!.toDomain()
                        // Enforce ADMIN/STAFF role policy on client too (defense in depth alongside server 403)
                        if (!UserRolePolicy.isOperatorAllowed(session.user.role)) {
                            return AppResult.Error(
                                AppError.ForbiddenRole(
                                    "Access denied: Only ADMIN or STAFF accounts can access ServeEasy Ops.",
                                ),
                            )
                        }
                        tokenManager.saveSession(session)
                        analyticsTracker.logEvent(
                            "login_success",
                            mapOf("role" to session.user.role.name),
                        )
                        AppResult.Success(session)
                    }

                    response.code() == 401 -> {
                        AppResult.Error(AppError.Unauthorized(parseMessage(response.errorBody()?.string(), "Invalid email or password.")))
                    }

                    response.code() == 403 -> {
                        AppResult.Error(
                            AppError.ForbiddenRole(
                                parseMessage(
                                    response.errorBody()?.string(),
                                    "Access denied: Only ADMIN or STAFF roles may sign in.",
                                ),
                            ),
                        )
                    }

                    else -> {
                        val msg = parseMessage(response.errorBody()?.string(), "Login failed (HTTP ${response.code()}).")
                        crashReporter.recordNonFatal(IllegalStateException(msg), "AuthRepository.login")
                        AppResult.Error(AppError.Server(response.code(), msg))
                    }
                }
            } catch (io: IOException) {
                crashReporter.recordNonFatal(io, "AuthRepository.login network error")
                AppResult.Error(AppError.Network("Unable to reach server. Please check your connection."))
            } catch (t: Throwable) {
                crashReporter.recordNonFatal(t, "AuthRepository.login unexpected error")
                AppResult.Error(AppError.Unknown(t.message ?: "Unexpected authentication error."))
            }
        }

        override suspend fun logout(reason: String?) {
            webSocketClient.disconnect()
            syncScheduler.cancelPendingSync()
            tokenManager.clearSession(reason)
            database.pendingSyncOpDao().clearAll()
            database.bookingDao().clearAll()
            preferencesDataStore.clearOperationalState()
        }

        private fun parseMessage(
            raw: String?,
            fallback: String,
        ): String {
            if (raw.isNullOrBlank()) return fallback
            return runCatching {
                json.decodeFromString(ApiErrorResponseDto.serializer(), raw).message.ifBlank { fallback }
            }.getOrDefault(fallback)
        }
    }
