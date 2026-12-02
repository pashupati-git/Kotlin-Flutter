package com.fourteenzones.serveeasy.core.data.remote.websocket

import com.fourteenzones.serveeasy.core.data.config.EnvironmentConfig
import com.fourteenzones.serveeasy.core.data.remote.dto.WebSocketBookingEnvelopeDto
import com.fourteenzones.serveeasy.core.data.security.TokenManager
import com.fourteenzones.serveeasy.core.domain.model.WebSocketState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.random.Random

/**
 * Manages the `/ws/admin/bookings` OkHttp WebSocket connection with automatic exponential
 * backoff + jitter on network drops (Requirement 3.2).
 */
@Singleton
class BookingsWebSocketClient
    @Inject
    constructor(
        private val okHttpClient: OkHttpClient,
        private val environmentConfig: EnvironmentConfig,
        private val tokenManager: TokenManager,
        private val json: Json,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private val _connectionState = MutableStateFlow(WebSocketState.DISCONNECTED)
        val connectionState: StateFlow<WebSocketState> = _connectionState.asStateFlow()

        private val _events = MutableSharedFlow<WebSocketBookingEnvelopeDto>(extraBufferCapacity = 32)
        val events: Flow<WebSocketBookingEnvelopeDto> = _events.asSharedFlow()

        @Volatile
        private var activeSocket: WebSocket? = null
        private var reconnectJob: Job? = null
        private var attemptCount = 0

        @Volatile
        private var shouldBeConnected = false

        fun connect() {
            shouldBeConnected = true
            if (activeSocket != null || _connectionState.value == WebSocketState.CONNECTING) return
            scope.launch {
                openSocket()
            }
        }

        fun disconnect() {
            shouldBeConnected = false
            reconnectJob?.cancel()
            reconnectJob = null
            attemptCount = 0
            activeSocket?.close(1000, "User disconnected")
            activeSocket = null
            _connectionState.value = WebSocketState.DISCONNECTED
        }

        private fun openSocket() {
            environmentConfig.awaitRuntimeReady()
            val token = tokenManager.getAccessToken()
            if (token.isNullOrBlank()) {
                _connectionState.value = WebSocketState.DISCONNECTED
                return
            }

            _connectionState.value =
                if (attemptCount == 0) {
                    WebSocketState.CONNECTING
                } else {
                    WebSocketState.RECONNECTING
                }

            val request =
                Request.Builder()
                    .url(environmentConfig.webSocketUrl)
                    .header("Authorization", "Bearer $token")
                    .build()

            activeSocket =
                okHttpClient.newWebSocket(
                    request,
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response,
                        ) {
                            attemptCount = 0
                            _connectionState.value = WebSocketState.CONNECTED
                        }

                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            runCatching {
                                json.decodeFromString(WebSocketBookingEnvelopeDto.serializer(), text)
                            }.onSuccess { envelope ->
                                _events.tryEmit(envelope)
                            }
                        }

                        override fun onClosing(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) {
                            webSocket.close(1000, null)
                        }

                        override fun onClosed(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) {
                            activeSocket = null
                            if (shouldBeConnected) {
                                scheduleReconnect()
                            } else {
                                _connectionState.value = WebSocketState.DISCONNECTED
                            }
                        }

                        override fun onFailure(
                            webSocket: WebSocket,
                            t: Throwable,
                            response: Response?,
                        ) {
                            activeSocket = null
                            if (response?.code == 401) {
                                tokenManager.forceSignOutFromNetwork("WebSocket authentication expired (401).")
                                shouldBeConnected = false
                                _connectionState.value = WebSocketState.DISCONNECTED
                                return
                            }
                            if (shouldBeConnected) {
                                scheduleReconnect()
                            } else {
                                _connectionState.value = WebSocketState.DISCONNECTED
                            }
                        }
                    },
                )
        }

        private fun scheduleReconnect() {
            if (!shouldBeConnected) return
            reconnectJob?.cancel()
            reconnectJob =
                scope.launch {
                    _connectionState.value = WebSocketState.RECONNECTING
                    // Exponential backoff: 1s, 2s, 4s, 8s, 16s, capped at 30s + random jitter
                    val exponentialMs = min(MAX_BACKOFF_MS, BASE_BACKOFF_MS * (1L shl min(attemptCount, 5)))
                    val jitterMs = Random.nextLong(0L, 500L)
                    attemptCount++
                    delay(exponentialMs + jitterMs)
                    if (isActive && shouldBeConnected) {
                        openSocket()
                    }
                }
        }

        private companion object {
            const val BASE_BACKOFF_MS = 1_000L
            const val MAX_BACKOFF_MS = 30_000L
        }
    }
