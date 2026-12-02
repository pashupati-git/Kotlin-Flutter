package com.fourteenzones.serveeasy.core.data.remote.interceptor

import com.fourteenzones.serveeasy.core.data.config.EnvironmentConfig
import com.fourteenzones.serveeasy.core.data.remote.dto.LoginResponseDto
import com.fourteenzones.serveeasy.core.data.remote.dto.RefreshTokenRequestDto
import com.fourteenzones.serveeasy.core.data.security.TokenManager
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Rewrites the request host/port to [EnvironmentConfig.baseUrl] dynamically (so the mock build
 * variant picks up the local MockWebServer port seamlessly) and injects the Bearer JWT header
 * from Keystore-backed [TokenManager].
 */
@Singleton
class AuthInterceptor
    @Inject
    constructor(
        private val tokenManager: TokenManager,
        private val environmentConfig: EnvironmentConfig,
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            environmentConfig.awaitRuntimeReady()
            val original = chain.request()
            val targetBase = environmentConfig.baseUrl.toHttpUrlOrNull()

            val rewrittenUrl =
                if (targetBase != null && original.url.host == PLACEHOLDER_HOST) {
                    original.url.newBuilder()
                        .scheme(targetBase.scheme)
                        .host(targetBase.host)
                        .port(targetBase.port)
                        .build()
                } else {
                    original.url
                }

            val isPublicAuthRoute =
                rewrittenUrl.encodedPath.endsWith("/auth/login") ||
                    rewrittenUrl.encodedPath.endsWith("/auth/refresh")

            val builder = original.newBuilder().url(rewrittenUrl)
            if (!isPublicAuthRoute) {
                val token = tokenManager.getAccessToken()
                if (!token.isNullOrBlank()) {
                    builder.header("Authorization", "Bearer $token")
                }
            }

            val response = chain.proceed(builder.build())

            // If an authenticated request still returns 401 after Authenticator retry (or without Authenticator),
            // ensure the user is signed out cleanly.
            if (response.code == 401 && !isPublicAuthRoute && response.priorResponse != null) {
                tokenManager.forceSignOutFromNetwork("Your session has expired. Please sign in again.")
            }

            return response
        }

        companion object {
            const val PLACEHOLDER_HOST = "serveeasy.local"
        }
    }

/**
 * Bonus Requirement: OkHttp [Authenticator] for transparent JWT refresh on HTTP 401.
 *
 * Uses a lock so concurrent 401 responses only trigger one `/auth/refresh` call;
 * if another thread already refreshed the token while waiting, we simply retry with the new token.
 * If refresh fails (or no refresh token exists), clears the encrypted session and forces sign-out.
 */
@Singleton
class TokenAuthenticator
    @Inject
    constructor(
        private val tokenManager: TokenManager,
        private val environmentConfig: EnvironmentConfig,
        private val json: Json,
    ) : Authenticator {
        private val refreshLock = Any()

        // Dedicated lightweight client without Authenticator to avoid infinite 401 recursion.
        private val refreshClient by lazy { OkHttpClient() }

        override fun authenticate(
            route: Route?,
            response: Response,
        ): Request? {
            val path = response.request.url.encodedPath
            if (path.endsWith("/auth/login") || path.endsWith("/auth/refresh")) {
                return null
            }

            // Prevent retry loops if the refreshed token is also rejected.
            if (responseCount(response) >= 2) {
                tokenManager.forceSignOutFromNetwork("Session expired (401). Please sign in again.")
                return null
            }

            val failedToken = response.request.header("Authorization")?.removePrefix("Bearer ")?.trim()

            synchronized(refreshLock) {
                val currentSession = tokenManager.getSessionBlockingForNetwork()
                if (currentSession == null) {
                    return null
                }

                // Another concurrent request already refreshed the token; reuse it immediately.
                if (!failedToken.isNullOrBlank() && currentSession.accessToken != failedToken) {
                    return response.request.newBuilder()
                        .header("Authorization", "Bearer ${currentSession.accessToken}")
                        .build()
                }

                val refreshToken = currentSession.refreshToken
                if (refreshToken.isBlank()) {
                    tokenManager.forceSignOutFromNetwork("Session expired (401). Please sign in again.")
                    return null
                }

                val refreshed = executeRefreshCall(refreshToken)
                return if (refreshed != null) {
                    // Persist synchronously on this OkHttp worker thread.
                    kotlinx.coroutines.runBlocking {
                        tokenManager.saveSession(refreshed.toDomain())
                    }
                    response.request.newBuilder()
                        .header("Authorization", "Bearer ${refreshed.accessToken}")
                        .build()
                } else {
                    tokenManager.forceSignOutFromNetwork("Session expired (401). Please sign in again.")
                    null
                }
            }
        }

        private fun executeRefreshCall(refreshToken: String): LoginResponseDto? {
            return try {
                val payload =
                    json.encodeToString(
                        RefreshTokenRequestDto.serializer(),
                        RefreshTokenRequestDto(refreshToken),
                    )
                val refreshUrl = "${environmentConfig.baseUrl}auth/refresh"
                val request =
                    Request.Builder()
                        .url(refreshUrl)
                        .post(payload.toRequestBody("application/json".toMediaType()))
                        .build()

                refreshClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return null
                    val body = resp.body?.string() ?: return null
                    json.decodeFromString(LoginResponseDto.serializer(), body)
                }
            } catch (_: Exception) {
                null
            }
        }

        private fun responseCount(response: Response): Int {
            var count = 1
            var prior = response.priorResponse
            while (prior != null) {
                count++
                prior = prior.priorResponse
            }
            return count
        }
    }
