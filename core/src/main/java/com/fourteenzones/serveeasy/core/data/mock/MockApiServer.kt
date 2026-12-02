package com.fourteenzones.serveeasy.core.data.mock

import com.fourteenzones.serveeasy.core.data.config.EnvironmentConfig
import com.fourteenzones.serveeasy.core.data.remote.dto.ApiErrorResponseDto
import com.fourteenzones.serveeasy.core.data.remote.dto.BookingDto
import com.fourteenzones.serveeasy.core.data.remote.dto.BookingHistoryDto
import com.fourteenzones.serveeasy.core.data.remote.dto.LoginRequestDto
import com.fourteenzones.serveeasy.core.data.remote.dto.LoginResponseDto
import com.fourteenzones.serveeasy.core.data.remote.dto.PaginatedBookingsResponseDto
import com.fourteenzones.serveeasy.core.data.remote.dto.PaginatedServicesResponseDto
import com.fourteenzones.serveeasy.core.data.remote.dto.RefreshTokenRequestDto
import com.fourteenzones.serveeasy.core.data.remote.dto.ServiceItemDto
import com.fourteenzones.serveeasy.core.data.remote.dto.StaffLocationRequestDto
import com.fourteenzones.serveeasy.core.data.remote.dto.ToggleServiceActiveRequestDto
import com.fourteenzones.serveeasy.core.data.remote.dto.UpdateBookingStatusRequestDto
import com.fourteenzones.serveeasy.core.data.remote.dto.UpsertServiceRequestDto
import com.fourteenzones.serveeasy.core.data.remote.dto.UserDto
import com.fourteenzones.serveeasy.core.data.remote.dto.WebSocketBookingEnvelopeDto
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.rules.BookingStatusRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.time.Instant
import java.time.LocalDate
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stateful in-process HTTP + WebSocket mock server powered by OkHttp [MockWebServer].
 *
 * Why MockWebServer instead of an OkHttp Interceptor alone?
 * Both native Kotlin (Retrofit + OkHttp WebSocket) AND the embedded Flutter module (`http` package)
 * communicate over real localhost HTTP using [EnvironmentConfig.baseUrl]. That means service CRUD
 * in Flutter, JWT Auth, Paging, Conflict 409 rollbacks, Location pings, and WebSocket pushes all
 * share one consistent backend state without needing an external server process.
 */
@Singleton
class MockApiServer
    @Inject
    constructor(
        private val environmentConfig: EnvironmentConfig,
        private val json: Json,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var server: MockWebServer? = null
        private val started = AtomicBoolean(false)

        private val bookings = ConcurrentHashMap<String, BookingDto>()
        private val services = ConcurrentHashMap<String, ServiceItemDto>()
        private val activeTokens = ConcurrentHashMap<String, UserDto>()
        private val refreshTokens = ConcurrentHashMap<String, UserDto>()
        private val openSockets = Collections.synchronizedSet(mutableSetOf<WebSocket>())

        private val nextBookingSeq = AtomicInteger(100)
        private val nextServiceSeq = AtomicInteger(20)
        private val forceNext401 = AtomicBoolean(false)
        private val forceNext500 = AtomicBoolean(false)
        private val sessionRevoked = AtomicBoolean(false)

        private val _lastLocationPing = MutableStateFlow<StaffLocationRequestDto?>(null)
        val lastLocationPing: StateFlow<StaffLocationRequestDto?> = _lastLocationPing.asStateFlow()

        init {
            seedInitialData()
        }

        fun startIfMock() {
            if (!environmentConfig.isMockBuild || !started.compareAndSet(false, true)) return
            scope.launch {
                runCatching {
                    val mockServer = MockWebServer()
                    mockServer.dispatcher = createDispatcher()
                    mockServer.start(0) // Ephemeral free localhost port avoids port conflicts
                    server = mockServer
                    val httpBase = mockServer.url("/").toString()
                    val wsUrl = httpBase.replaceFirst("http://", "ws://") + "ws/admin/bookings"
                    environmentConfig.setRuntimeBaseUrls(httpBase, wsUrl)
                }.onFailure {
                    started.set(false)
                }
            }
        }

        /** Starts synchronously for JVM unit tests and returns the HTTP base URL. */
        fun startSyncForTests(): String {
            if (server == null) {
                val mockServer = MockWebServer()
                mockServer.dispatcher = createDispatcher()
                mockServer.start(0)
                server = mockServer
                started.set(true)
                val httpBase = mockServer.url("/").toString()
                val wsUrl = httpBase.replaceFirst("http://", "ws://") + "ws/admin/bookings"
                environmentConfig.setRuntimeBaseUrls(httpBase, wsUrl)
            }
            return environmentConfig.baseUrl
        }

        fun shutdown() {
            runCatching { server?.shutdown() }
            server = null
            started.set(false)
        }

        /**
         * Simulates a brand-new incoming booking from a customer and broadcasts it via WebSocket.
         */
        fun simulateNewBookingEvent(): BookingDto {
            val seq = nextBookingSeq.incrementAndGet()
            val today = LocalDate.now().toString()
            val now = System.currentTimeMillis()
            val booking =
                BookingDto(
                    id = "BK-$seq",
                    customerName = "Aarav Shrestha #$seq",
                    customerPhone = "+977-980100$seq",
                    serviceId = "SRV-01",
                    serviceName = "Deep Home Cleaning",
                    scheduledDate = today,
                    slotLabel = "04:00 PM - 05:30 PM",
                    address = "Jhamsikhel Rd $seq, Lalitpur",
                    lat = 27.6805 + (seq % 5) * 0.002,
                    lng = 85.3088 + (seq % 5) * 0.002,
                    notes = "Live WebSocket booking — customer requested eco-friendly detergent.",
                    status = BookingStatus.PENDING.name,
                    version = 1,
                    updatedAtEpochMillis = now,
                    history =
                        listOf(
                            BookingHistoryDto(
                                id = "H-$seq-1",
                                fromStatus = null,
                                toStatus = BookingStatus.PENDING.name,
                                changedBy = "Customer Portal",
                                changedAt = Instant.ofEpochMilli(now).toString(),
                                note = "Booking created online",
                            ),
                        ),
                )
            bookings[booking.id] = booking
            broadcastWebSocket(WebSocketBookingEnvelopeDto(type = "new_booking", booking = booking))
            return booking
        }

        /**
         * Advances or mutates an existing booking on the server side to test WebSocket updates
         * or trigger an authentic 409 Conflict when an offline device syncs a stale transition.
         */
        fun simulateServerSideBookingMutation(
            bookingId: String? = null,
            newStatus: BookingStatus = BookingStatus.CANCELLED,
        ): BookingDto? {
            val target =
                if (bookingId != null) {
                    bookings[bookingId]
                } else {
                    bookings.values.firstOrNull {
                        it.status == BookingStatus.PENDING.name || it.status == BookingStatus.CONFIRMED.name
                    }
                } ?: return null

            val now = System.currentTimeMillis()
            val updated =
                target.copy(
                    status = newStatus.name,
                    version = target.version + 1,
                    updatedAtEpochMillis = now,
                    history =
                        target.history +
                            BookingHistoryDto(
                                id = "H-${target.id}-${target.version + 1}",
                                fromStatus = target.status,
                                toStatus = newStatus.name,
                                changedBy = "Dispatcher Web Console",
                                changedAt = Instant.ofEpochMilli(now).toString(),
                                note = "Modified remotely on server (triggers 409 if offline client holds stale version)",
                            ),
                )
            bookings[updated.id] = updated
            broadcastWebSocket(WebSocketBookingEnvelopeDto(type = "status_changed", booking = updated))
            return updated
        }

        fun armNextUnauthorized401() {
            forceNext401.set(true)
        }

        fun armSessionRevoked401() {
            activeTokens.clear()
            refreshTokens.clear()
            sessionRevoked.set(true)
            forceNext401.set(true)
        }

        fun armNextServerError500() {
            forceNext500.set(true)
        }

        private fun broadcastWebSocket(envelope: WebSocketBookingEnvelopeDto) {
            val payload = json.encodeToString(WebSocketBookingEnvelopeDto.serializer(), envelope)
            synchronized(openSockets) {
                openSockets.forEach { ws -> ws.send(payload) }
            }
        }

        private fun createDispatcher(): Dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl?.encodedPath ?: "/"
                    val method = request.method ?: "GET"

                    if (path == "/ws/admin/bookings") {
                        return handleWebSocketUpgrade()
                    }

                    if (method == "POST" && path == "/auth/login") {
                        return handleLogin(request.body.readUtf8())
                    }
                    if (method == "POST" && path == "/auth/refresh") {
                        return handleRefresh(request.body.readUtf8())
                    }

                    // Simulated fault injection hooks for testing 401 & 500 handling
                    if (forceNext401.compareAndSet(true, false)) {
                        return jsonError(401, "UNAUTHORIZED", "Simulated 401: Access token expired.")
                    }
                    if (forceNext500.compareAndSet(true, false)) {
                        return jsonError(500, "INTERNAL_ERROR", "Simulated 500: Upstream service temporarily unavailable.")
                    }

                    // Require Bearer JWT on all protected routes
                    val authUser =
                        authenticate(request)
                            ?: return jsonError(401, "UNAUTHORIZED", "Missing or invalid Bearer token.")

                    return when {
                        method == "GET" && path == "/admin/bookings" -> handleGetBookings(request)
                        method == "GET" && path.startsWith("/admin/bookings/") -> {
                            val id = path.removePrefix("/admin/bookings/")
                            handleGetBookingDetail(id)
                        }
                        method == "PATCH" && path.startsWith("/admin/bookings/") && path.endsWith("/status") -> {
                            val id = path.removePrefix("/admin/bookings/").removeSuffix("/status")
                            handlePatchBookingStatus(id, request.body.readUtf8(), authUser)
                        }
                        method == "POST" && path == "/staff/location" -> handlePostStaffLocation(request.body.readUtf8())
                        method == "POST" && path == "/devices" -> MockResponse().setResponseCode(200).setBody("""{"ok":true}""")
                        method == "GET" && path == "/services" -> handleGetServices(request)
                        method == "POST" && path == "/services" -> handleCreateService(request.body.readUtf8())
                        method == "PUT" && path.startsWith("/services/") -> {
                            val id = path.removePrefix("/services/")
                            handleUpdateService(id, request.body.readUtf8())
                        }
                        method == "PATCH" && path.startsWith("/services/") && path.endsWith("/active") -> {
                            val id = path.removePrefix("/services/").removeSuffix("/active")
                            handleToggleService(id, request.body.readUtf8())
                        }
                        else -> jsonError(404, "NOT_FOUND", "Endpoint $method $path not found.")
                    }
                }
            }

        private fun handleWebSocketUpgrade(): MockResponse {
            return MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        openSockets.add(webSocket)
                    }

                    override fun onClosed(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        openSockets.remove(webSocket)
                    }

                    override fun onFailure(
                        webSocket: WebSocket,
                        t: Throwable,
                        response: Response?,
                    ) {
                        openSockets.remove(webSocket)
                    }
                },
            )
        }

        private fun handleLogin(rawBody: String): MockResponse {
            val req =
                runCatching { json.decodeFromString(LoginRequestDto.serializer(), rawBody) }.getOrNull()
                    ?: return jsonError(400, "BAD_REQUEST", "Malformed login payload.")

            val user =
                when {
                    req.email.equals("admin@serveeasy.app", ignoreCase = true) && req.password == "admin123" -> {
                        UserDto(id = "usr_admin_1", name = "Sita Adhikari", email = "admin@serveeasy.app", role = "ADMIN")
                    }
                    req.email.equals("staff@serveeasy.app", ignoreCase = true) && req.password == "staff123" -> {
                        UserDto(id = "usr_staff_1", name = "Rohan Gurung", email = "staff@serveeasy.app", role = "STAFF")
                    }
                    req.email.equals("customer@serveeasy.app", ignoreCase = true) && req.password == "customer123" -> {
                        return jsonError(403, "FORBIDDEN_ROLE", "Access denied: CUSTOMER accounts cannot sign into ServeEasy Ops.")
                    }
                    else -> return jsonError(401, "INVALID_CREDENTIALS", "Invalid email or password.")
                }

            sessionRevoked.set(false)
            val access = "mock_jwt_${user.role.lowercase()}_${UUID.randomUUID()}"
            val refresh = "mock_refresh_${user.role.lowercase()}_${UUID.randomUUID()}"
            activeTokens[access] = user
            refreshTokens[refresh] = user

            val payload =
                json.encodeToString(
                    LoginResponseDto.serializer(),
                    LoginResponseDto(
                        accessToken = access,
                        refreshToken = refresh,
                        expiresInSeconds = 3600L,
                        user = user,
                    ),
                )
            return jsonSuccess(200, payload)
        }

        private fun handleRefresh(rawBody: String): MockResponse {
            if (sessionRevoked.get()) {
                return jsonError(401, "INVALID_REFRESH", "Refresh token expired or revoked.")
            }
            val req =
                runCatching { json.decodeFromString(RefreshTokenRequestDto.serializer(), rawBody) }.getOrNull()
                    ?: return jsonError(400, "BAD_REQUEST", "Malformed refresh payload.")
            val user =
                refreshTokens[req.refreshToken]
                    ?: resolveStatelessRefreshUser(req.refreshToken)
                    ?: return jsonError(401, "INVALID_REFRESH", "Refresh token expired or revoked.")

            val newAccess = "mock_jwt_${user.role.lowercase()}_${UUID.randomUUID()}"
            activeTokens[newAccess] = user
            refreshTokens[req.refreshToken] = user
            val payload =
                json.encodeToString(
                    LoginResponseDto.serializer(),
                    LoginResponseDto(
                        accessToken = newAccess,
                        refreshToken = req.refreshToken,
                        expiresInSeconds = 3600L,
                        user = user,
                    ),
                )
            return jsonSuccess(200, payload)
        }

        private fun handleGetBookings(request: RecordedRequest): MockResponse {
            val url = request.requestUrl!!
            val statusFilter = url.queryParameter("status")?.takeIf { it.isNotBlank() }
            val fromFilter = url.queryParameter("from")?.takeIf { it.isNotBlank() }
            val toFilter = url.queryParameter("to")?.takeIf { it.isNotBlank() }
            val queryFilter = url.queryParameter("q")?.trim().orEmpty()
            val page = url.queryParameter("page")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
            val pageSize = 8

            val filtered =
                bookings.values
                    .filter { b ->
                        (statusFilter == null || b.status.equals(statusFilter, ignoreCase = true)) &&
                            (fromFilter == null || b.scheduledDate >= fromFilter) &&
                            (toFilter == null || b.scheduledDate <= toFilter) &&
                            (
                                queryFilter.isEmpty() ||
                                    b.customerName.contains(queryFilter, ignoreCase = true) ||
                                    b.serviceName.contains(queryFilter, ignoreCase = true)
                            )
                    }
                    .sortedWith(compareBy<BookingDto> { it.scheduledDate }.thenBy { it.slotLabel }.thenBy { it.id })

            val fromIndex = ((page - 1) * pageSize).coerceAtMost(filtered.size)
            val toIndex = (fromIndex + pageSize).coerceAtMost(filtered.size)
            val slice = filtered.subList(fromIndex, toIndex)

            val responseDto =
                PaginatedBookingsResponseDto(
                    items = slice,
                    page = page,
                    pageSize = pageSize,
                    totalCount = filtered.size,
                    hasMore = toIndex < filtered.size,
                )
            return jsonSuccess(200, json.encodeToString(PaginatedBookingsResponseDto.serializer(), responseDto))
        }

        private fun handleGetBookingDetail(id: String): MockResponse {
            val booking =
                bookings[id]
                    ?: return jsonError(404, "BOOKING_NOT_FOUND", "Booking $id does not exist.")
            return jsonSuccess(200, json.encodeToString(BookingDto.serializer(), booking))
        }

        private fun handlePatchBookingStatus(
            id: String,
            rawBody: String,
            actor: UserDto,
        ): MockResponse {
            val booking =
                bookings[id]
                    ?: return jsonError(404, "BOOKING_NOT_FOUND", "Booking $id does not exist.")
            val req =
                runCatching {
                    json.decodeFromString(UpdateBookingStatusRequestDto.serializer(), rawBody)
                }.getOrNull() ?: return jsonError(400, "BAD_REQUEST", "Invalid status update payload.")

            val currentStatus = BookingStatus.fromRaw(booking.status)
            val targetStatus =
                BookingStatus.entries.firstOrNull { it.name.equals(req.status, ignoreCase = true) }
                    ?: return jsonError(400, "INVALID_STATUS", "Unknown status: ${req.status}")

            // Optimistic version check simulates server-side stale offline mutation conflict (409)
            if (req.expectedVersion != null && req.expectedVersion != booking.version) {
                return jsonConflict(
                    message = "Conflict: Booking was already updated to ${currentStatus.displayName} by another operator.",
                    currentStatus = currentStatus.name,
                    currentVersion = booking.version,
                )
            }

            if (!BookingStatusRules.canTransition(currentStatus, targetStatus)) {
                return jsonConflict(
                    message = "Invalid transition from ${currentStatus.displayName} to ${targetStatus.displayName}.",
                    currentStatus = currentStatus.name,
                    currentVersion = booking.version,
                )
            }

            val now = System.currentTimeMillis()
            val updated =
                booking.copy(
                    status = targetStatus.name,
                    version = booking.version + 1,
                    updatedAtEpochMillis = now,
                    history =
                        booking.history +
                            BookingHistoryDto(
                                id = "H-${booking.id}-${booking.version + 1}",
                                fromStatus = currentStatus.name,
                                toStatus = targetStatus.name,
                                changedBy = actor.name,
                                changedAt = Instant.ofEpochMilli(now).toString(),
                                note = req.note,
                            ),
                )
            bookings[id] = updated
            broadcastWebSocket(WebSocketBookingEnvelopeDto(type = "status_changed", booking = updated))
            return jsonSuccess(200, json.encodeToString(BookingDto.serializer(), updated))
        }

        private fun handlePostStaffLocation(rawBody: String): MockResponse {
            val req =
                runCatching {
                    json.decodeFromString(StaffLocationRequestDto.serializer(), rawBody)
                }.getOrNull() ?: return jsonError(400, "BAD_REQUEST", "Invalid location payload.")
            _lastLocationPing.value = req
            return jsonSuccess(200, """{"accepted":true}""")
        }

        private fun handleGetServices(request: RecordedRequest): MockResponse {
            val url = request.requestUrl!!
            val query = url.queryParameter("q")?.trim().orEmpty()
            val page = url.queryParameter("page")?.toIntOrNull()?.coerceAtLeast(1) ?: 1
            val pageSize = 20

            val filtered =
                services.values
                    .filter {
                        query.isEmpty() ||
                            it.name.contains(query, ignoreCase = true) ||
                            it.category.contains(query, ignoreCase = true)
                    }
                    .sortedBy { it.name }

            val fromIndex = ((page - 1) * pageSize).coerceAtMost(filtered.size)
            val toIndex = (fromIndex + pageSize).coerceAtMost(filtered.size)
            val dto =
                PaginatedServicesResponseDto(
                    items = filtered.subList(fromIndex, toIndex),
                    page = page,
                    totalCount = filtered.size,
                    hasMore = toIndex < filtered.size,
                )
            return jsonSuccess(200, json.encodeToString(PaginatedServicesResponseDto.serializer(), dto))
        }

        private fun handleCreateService(rawBody: String): MockResponse {
            val req =
                runCatching {
                    json.decodeFromString(UpsertServiceRequestDto.serializer(), rawBody)
                }.getOrNull() ?: return jsonError(400, "BAD_REQUEST", "Malformed service payload.")

            if (req.name.isBlank() || req.priceCents <= 0 || req.durationMinutes <= 0) {
                return jsonError(400, "VALIDATION_ERROR", "Service name, positive price, and positive duration are required.")
            }

            val id = "SRV-${nextServiceSeq.incrementAndGet()}"
            val created =
                ServiceItemDto(
                    id = id,
                    name = req.name.trim(),
                    category = req.category.trim().ifEmpty { "General" },
                    description = req.description.trim(),
                    priceCents = req.priceCents,
                    durationMinutes = req.durationMinutes,
                    isActive = req.isActive,
                    updatedAtIso = Instant.now().toString(),
                )
            services[id] = created
            return jsonSuccess(201, json.encodeToString(ServiceItemDto.serializer(), created))
        }

        private fun handleUpdateService(
            id: String,
            rawBody: String,
        ): MockResponse {
            val existing =
                services[id]
                    ?: return jsonError(404, "SERVICE_NOT_FOUND", "Service $id not found.")
            val req =
                runCatching {
                    json.decodeFromString(UpsertServiceRequestDto.serializer(), rawBody)
                }.getOrNull() ?: return jsonError(400, "BAD_REQUEST", "Malformed service payload.")

            if (req.name.isBlank() || req.priceCents <= 0 || req.durationMinutes <= 0) {
                return jsonError(400, "VALIDATION_ERROR", "Service name, positive price, and positive duration are required.")
            }

            val updated =
                existing.copy(
                    name = req.name.trim(),
                    category = req.category.trim().ifEmpty { existing.category },
                    description = req.description.trim(),
                    priceCents = req.priceCents,
                    durationMinutes = req.durationMinutes,
                    isActive = req.isActive,
                    updatedAtIso = Instant.now().toString(),
                )
            services[id] = updated
            return jsonSuccess(200, json.encodeToString(ServiceItemDto.serializer(), updated))
        }

        private fun handleToggleService(
            id: String,
            rawBody: String,
        ): MockResponse {
            val existing =
                services[id]
                    ?: return jsonError(404, "SERVICE_NOT_FOUND", "Service $id not found.")
            val req =
                runCatching {
                    json.decodeFromString(ToggleServiceActiveRequestDto.serializer(), rawBody)
                }.getOrNull() ?: return jsonError(400, "BAD_REQUEST", "Invalid active toggle payload.")

            val updated =
                existing.copy(
                    isActive = req.isActive,
                    updatedAtIso = Instant.now().toString(),
                )
            services[id] = updated
            return jsonSuccess(200, json.encodeToString(ServiceItemDto.serializer(), updated))
        }

        private fun authenticate(request: RecordedRequest): UserDto? {
            if (sessionRevoked.get()) return null
            val header = request.getHeader("Authorization") ?: return null
            val token = header.removePrefix("Bearer ").trim()
            if (token.isBlank()) return null
            return activeTokens[token] ?: resolveStatelessAccessUser(token)
        }

        private fun resolveStatelessAccessUser(token: String): UserDto? =
            when {
                token.startsWith("mock_jwt_admin_") -> {
                    UserDto(id = "usr_admin_1", name = "Sita Adhikari", email = "admin@serveeasy.app", role = "ADMIN")
                }
                token.startsWith("mock_jwt_staff_") -> {
                    UserDto(id = "usr_staff_1", name = "Rohan Gurung", email = "staff@serveeasy.app", role = "STAFF")
                }
                else -> null
            }

        private fun resolveStatelessRefreshUser(refreshToken: String): UserDto? =
            when {
                refreshToken.startsWith("mock_refresh_admin_") -> {
                    UserDto(id = "usr_admin_1", name = "Sita Adhikari", email = "admin@serveeasy.app", role = "ADMIN")
                }
                refreshToken.startsWith("mock_refresh_staff_") -> {
                    UserDto(id = "usr_staff_1", name = "Rohan Gurung", email = "staff@serveeasy.app", role = "STAFF")
                }
                else -> null
            }

        private fun jsonSuccess(
            code: Int,
            jsonBody: String,
        ): MockResponse =
            MockResponse()
                .setResponseCode(code)
                .addHeader("Content-Type", "application/json")
                .setBody(jsonBody)

        private fun jsonError(
            code: Int,
            error: String,
            message: String,
        ): MockResponse =
            MockResponse()
                .setResponseCode(code)
                .addHeader("Content-Type", "application/json")
                .setBody(
                    json.encodeToString(
                        ApiErrorResponseDto.serializer(),
                        ApiErrorResponseDto(error = error, message = message),
                    ),
                )

        private fun jsonConflict(
            message: String,
            currentStatus: String,
            currentVersion: Int,
        ): MockResponse =
            MockResponse()
                .setResponseCode(409)
                .addHeader("Content-Type", "application/json")
                .setBody(
                    json.encodeToString(
                        ApiErrorResponseDto.serializer(),
                        ApiErrorResponseDto(
                            error = "CONFLICT",
                            message = message,
                            currentStatus = currentStatus,
                            currentVersion = currentVersion,
                        ),
                    ),
                )

        private fun seedInitialData() {
            val today = LocalDate.now()
            val tomorrow = today.plusDays(1).toString()
            val dayAfter = today.plusDays(2).toString()
            val todayStr = today.toString()
            val now = System.currentTimeMillis()

            val seededServices =
                listOf(
                    ServiceItemDto(
                        "SRV-01",
                        "Deep Home Cleaning",
                        "Cleaning",
                        "Full 3BHK sanitization, kitchen degreasing, and bathroom descaling.",
                        4500,
                        120,
                        true,
                        Instant.now().toString(),
                    ),
                    ServiceItemDto(
                        "SRV-02",
                        "AC Split Servicing",
                        "Appliance Repair",
                        "Filter wash, coil cleaning, drain flush, and refrigerant pressure check.",
                        2900,
                        60,
                        true,
                        Instant.now().toString(),
                    ),
                    ServiceItemDto(
                        "SRV-03",
                        "Emergency Plumbing Fix",
                        "Plumbing",
                        "Leak diagnostics, pipe joint sealing, and valve replacement.",
                        3500,
                        75,
                        true,
                        Instant.now().toString(),
                    ),
                    ServiceItemDto(
                        "SRV-04",
                        "Electrical Panel Audit",
                        "Electrical",
                        "MCB load balancing, earthing check, and thermal hotspot inspection.",
                        3200,
                        60,
                        true,
                        Instant.now().toString(),
                    ),
                    ServiceItemDto(
                        "SRV-05",
                        "Sofa Steam Shampoo",
                        "Cleaning",
                        "Hot-water extraction and upholstery odor neutralization (up to 5 seats).",
                        3800,
                        90,
                        false,
                        Instant.now().toString(),
                    ),
                    ServiceItemDto(
                        "SRV-06",
                        "Water Purifier RO Tune-up",
                        "Appliance Repair",
                        "Membrane flush, sediment filter swap, and TDS calibration.",
                        2200,
                        45,
                        true,
                        Instant.now().toString(),
                    ),
                )
            seededServices.forEach { services[it.id] = it }

            val seededBookings =
                listOf(
                    BookingDto(
                        id = "BK-101",
                        customerName = "Ananya Koirala",
                        customerPhone = "+977-9841223344",
                        serviceId = "SRV-01",
                        serviceName = "Deep Home Cleaning",
                        scheduledDate = todayStr,
                        slotLabel = "09:00 AM - 11:00 AM",
                        address = "Lazimpat Ward 2, Kathmandu",
                        lat = 27.7215,
                        lng = 85.3204,
                        notes = "Gate code #4421. Customer has two golden retrievers.",
                        status = BookingStatus.PENDING.name,
                        version = 1,
                        updatedAtEpochMillis = now - 3_600_000L,
                        history =
                            listOf(
                                BookingHistoryDto(
                                    "H-101-1",
                                    null,
                                    "PENDING",
                                    "Customer Portal",
                                    Instant.ofEpochMilli(now - 7_200_000L).toString(),
                                    "Requested morning slot",
                                ),
                            ),
                    ),
                    BookingDto(
                        id = "BK-102",
                        customerName = "Bikash Thapa",
                        customerPhone = "+977-9851109988",
                        serviceId = "SRV-02",
                        serviceName = "AC Split Servicing",
                        scheduledDate = todayStr,
                        slotLabel = "11:00 AM - 12:00 PM",
                        address = "Jhamsikhel Chowk, Lalitpur",
                        lat = 27.6809,
                        lng = 85.3081,
                        notes = "Master bedroom unit dripping water onto balcony.",
                        status = BookingStatus.CONFIRMED.name,
                        version = 2,
                        updatedAtEpochMillis = now - 2_400_000L,
                        history =
                            listOf(
                                BookingHistoryDto(
                                    "H-102-1",
                                    null,
                                    "PENDING",
                                    "Customer Portal",
                                    Instant.ofEpochMilli(now - 9_000_000L).toString(),
                                    null,
                                ),
                                BookingHistoryDto(
                                    "H-102-2",
                                    "PENDING",
                                    "CONFIRMED",
                                    "Sita Adhikari",
                                    Instant.ofEpochMilli(now - 2_400_000L).toString(),
                                    "Assigned to Rohan",
                                ),
                            ),
                    ),
                    BookingDto(
                        id = "BK-103",
                        customerName = "Prakash Malla",
                        customerPhone = "+977-9801122334",
                        serviceId = "SRV-03",
                        serviceName = "Emergency Plumbing Fix",
                        scheduledDate = todayStr,
                        slotLabel = "01:30 PM - 02:45 PM",
                        address = "Patan Durbar Square North, Lalitpur",
                        lat = 27.6727,
                        lng = 85.3253,
                        notes = "Kitchen sink trap replacement; bring 1.5 inch PVC elbow.",
                        status = BookingStatus.PENDING.name,
                        version = 1,
                        updatedAtEpochMillis = now - 1_800_000L,
                        history =
                            listOf(
                                BookingHistoryDto(
                                    "H-103-1",
                                    null,
                                    "PENDING",
                                    "Customer Portal",
                                    Instant.ofEpochMilli(now - 1_800_000L).toString(),
                                    "Urgent leak",
                                ),
                            ),
                    ),
                    BookingDto(
                        id = "BK-104",
                        customerName = "Meera Joshi",
                        customerPhone = "+977-9849001122",
                        serviceId = "SRV-04",
                        serviceName = "Electrical Panel Audit",
                        scheduledDate = todayStr,
                        slotLabel = "03:00 PM - 04:00 PM",
                        address = "Baneshwor Height, Kathmandu",
                        lat = 27.6915,
                        lng = 85.3420,
                        notes = "Sub-meter trips whenever microwave and geyser run together.",
                        status = BookingStatus.CONFIRMED.name,
                        version = 2,
                        updatedAtEpochMillis = now - 1_200_000L,
                        history =
                            listOf(
                                BookingHistoryDto(
                                    "H-104-1",
                                    null,
                                    "PENDING",
                                    "Customer Portal",
                                    Instant.ofEpochMilli(now - 5_000_000L).toString(),
                                    null,
                                ),
                                BookingHistoryDto(
                                    "H-104-2",
                                    "PENDING",
                                    "CONFIRMED",
                                    "Sita Adhikari",
                                    Instant.ofEpochMilli(now - 1_200_000L).toString(),
                                    "Confirmed by phone",
                                ),
                            ),
                    ),
                    BookingDto(
                        id = "BK-105",
                        customerName = "Nabin Maharjan",
                        customerPhone = "+977-9813445566",
                        serviceId = "SRV-06",
                        serviceName = "Water Purifier RO Tune-up",
                        scheduledDate = todayStr,
                        slotLabel = "04:30 PM - 05:15 PM",
                        address = "Sanepa Ring Road, Lalitpur",
                        lat = 27.6844,
                        lng = 85.3025,
                        notes = "Annual filter kit already purchased by customer.",
                        status = BookingStatus.COMPLETED.name,
                        version = 4,
                        updatedAtEpochMillis = now - 600_000L,
                        history =
                            listOf(
                                BookingHistoryDto(
                                    "H-105-1",
                                    null,
                                    "PENDING",
                                    "Customer Portal",
                                    Instant.ofEpochMilli(now - 18_000_000L).toString(),
                                    null,
                                ),
                                BookingHistoryDto(
                                    "H-105-2",
                                    "PENDING",
                                    "CONFIRMED",
                                    "Sita Adhikari",
                                    Instant.ofEpochMilli(now - 14_000_000L).toString(),
                                    null,
                                ),
                                BookingHistoryDto(
                                    "H-105-3",
                                    "CONFIRMED",
                                    "IN_PROGRESS",
                                    "Rohan Gurung",
                                    Instant.ofEpochMilli(now - 6_000_000L).toString(),
                                    "Arrived on site",
                                ),
                                BookingHistoryDto(
                                    "H-105-4",
                                    "IN_PROGRESS",
                                    "COMPLETED",
                                    "Rohan Gurung",
                                    Instant.ofEpochMilli(now - 600_000L).toString(),
                                    "TDS measured at 38 ppm",
                                ),
                            ),
                    ),
                    BookingDto(
                        id = "BK-106",
                        customerName = "Sunita Rai",
                        customerPhone = "+977-9841778899",
                        serviceId = "SRV-02",
                        serviceName = "AC Split Servicing",
                        scheduledDate = tomorrow,
                        slotLabel = "10:00 AM - 11:00 AM",
                        address = "Baluwatar Lane 4, Kathmandu",
                        lat = 27.7267,
                        lng = 85.3315,
                        notes = "2 indoor units + 1 outdoor condenser.",
                        status = BookingStatus.PENDING.name,
                        version = 1,
                        updatedAtEpochMillis = now - 300_000L,
                        history =
                            listOf(
                                BookingHistoryDto(
                                    "H-106-1",
                                    null,
                                    "PENDING",
                                    "Customer Portal",
                                    Instant.ofEpochMilli(now - 300_000L).toString(),
                                    null,
                                ),
                            ),
                    ),
                    BookingDto(
                        id = "BK-107",
                        customerName = "Kiran Basnet",
                        customerPhone = "+977-9808112233",
                        serviceId = "SRV-01",
                        serviceName = "Deep Home Cleaning",
                        scheduledDate = tomorrow,
                        slotLabel = "01:00 PM - 03:00 PM",
                        address = "Budhanilkantha Golf Club Rd, Kathmandu",
                        lat = 27.7654,
                        lng = 85.3578,
                        notes = "Post-renovation dust removal.",
                        status = BookingStatus.CONFIRMED.name,
                        version = 2,
                        updatedAtEpochMillis = now - 250_000L,
                        history =
                            listOf(
                                BookingHistoryDto(
                                    "H-107-1",
                                    null,
                                    "PENDING",
                                    "Customer Portal",
                                    Instant.ofEpochMilli(now - 8_000_000L).toString(),
                                    null,
                                ),
                                BookingHistoryDto(
                                    "H-107-2",
                                    "PENDING",
                                    "CONFIRMED",
                                    "Sita Adhikari",
                                    Instant.ofEpochMilli(now - 250_000L).toString(),
                                    null,
                                ),
                            ),
                    ),
                    BookingDto(
                        id = "BK-108",
                        customerName = "Deepak Lama",
                        customerPhone = "+977-9860223344",
                        serviceId = "SRV-03",
                        serviceName = "Emergency Plumbing Fix",
                        scheduledDate = tomorrow,
                        slotLabel = "03:30 PM - 04:45 PM",
                        address = "Boudha Stupa West Gate, Kathmandu",
                        lat = 27.7215,
                        lng = 85.3620,
                        notes = "Overhead tank float valve stuck.",
                        status = BookingStatus.CANCELLED.name,
                        version = 2,
                        updatedAtEpochMillis = now - 200_000L,
                        history =
                            listOf(
                                BookingHistoryDto(
                                    "H-108-1",
                                    null,
                                    "PENDING",
                                    "Customer Portal",
                                    Instant.ofEpochMilli(now - 4_000_000L).toString(),
                                    null,
                                ),
                                BookingHistoryDto(
                                    "H-108-2",
                                    "PENDING",
                                    "CANCELLED",
                                    "Customer",
                                    Instant.ofEpochMilli(now - 200_000L).toString(),
                                    "Rescheduled for next week",
                                ),
                            ),
                    ),
                    BookingDto(
                        id = "BK-109",
                        customerName = "Pooja Regmi",
                        customerPhone = "+977-9843556677",
                        serviceId = "SRV-04",
                        serviceName = "Electrical Panel Audit",
                        scheduledDate = dayAfter,
                        slotLabel = "09:30 AM - 10:30 AM",
                        address = "Bhaisepati Housing, Lalitpur",
                        lat = 27.6492,
                        lng = 85.3046,
                        notes = "Inverter changeover switch inspection.",
                        status = BookingStatus.PENDING.name,
                        version = 1,
                        updatedAtEpochMillis = now - 100_000L,
                        history =
                            listOf(
                                BookingHistoryDto(
                                    "H-109-1",
                                    null,
                                    "PENDING",
                                    "Customer Portal",
                                    Instant.ofEpochMilli(now - 100_000L).toString(),
                                    null,
                                ),
                            ),
                    ),
                    BookingDto(
                        id = "BK-110",
                        customerName = "Suman Khadka",
                        customerPhone = "+977-9818990011",
                        serviceId = "SRV-06",
                        serviceName = "Water Purifier RO Tune-up",
                        scheduledDate = dayAfter,
                        slotLabel = "02:00 PM - 02:45 PM",
                        address = "Koteshwor Chowk, Kathmandu",
                        lat = 27.6782,
                        lng = 85.3497,
                        notes = "Low output flow reported.",
                        status = BookingStatus.CONFIRMED.name,
                        version = 2,
                        updatedAtEpochMillis = now - 50_000L,
                        history =
                            listOf(
                                BookingHistoryDto(
                                    "H-110-1",
                                    null,
                                    "PENDING",
                                    "Customer Portal",
                                    Instant.ofEpochMilli(now - 3_000_000L).toString(),
                                    null,
                                ),
                                BookingHistoryDto(
                                    "H-110-2",
                                    "PENDING",
                                    "CONFIRMED",
                                    "Sita Adhikari",
                                    Instant.ofEpochMilli(now - 50_000L).toString(),
                                    null,
                                ),
                            ),
                    ),
                )
            seededBookings.forEach { bookings[it.id] = it }
        }
    }
