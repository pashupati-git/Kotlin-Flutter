package com.fourteenzones.serveeasy.feature.bookings.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fourteenzones.serveeasy.core.data.config.EnvironmentConfig
import com.fourteenzones.serveeasy.core.data.local.PreferencesDataStore
import com.fourteenzones.serveeasy.core.data.mock.MockApiServer
import com.fourteenzones.serveeasy.core.data.telemetry.ConnectivityObserver
import com.fourteenzones.serveeasy.core.data.telemetry.CrashReporter
import com.fourteenzones.serveeasy.core.data.telemetry.FcmTokenProvider
import com.fourteenzones.serveeasy.core.domain.model.AppResult
import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.ConflictAlert
import com.fourteenzones.serveeasy.core.domain.model.DashboardCounts
import com.fourteenzones.serveeasy.core.domain.model.User
import com.fourteenzones.serveeasy.core.domain.model.WebSocketState
import com.fourteenzones.serveeasy.core.domain.repository.BookingRepository
import com.fourteenzones.serveeasy.core.domain.repository.DeviceRepository
import com.fourteenzones.serveeasy.core.domain.usecase.LogoutUseCase
import com.fourteenzones.serveeasy.core.domain.usecase.ObserveDashboardCountsUseCase
import com.fourteenzones.serveeasy.core.domain.usecase.ObserveSessionUseCase
import com.fourteenzones.serveeasy.core.domain.usecase.SyncBookingsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class DashboardUiState(
    val user: User? = null,
    val counts: DashboardCounts = DashboardCounts(),
    val isOnline: Boolean = true,
    val isSimulatedOffline: Boolean = false,
    val webSocketState: WebSocketState = WebSocketState.DISCONNECTED,
    val lastSyncedAtMillis: Long? = null,
    val pendingSyncCount: Int = 0,
    val isRefreshing: Boolean = false,
    val activeLocationBookingId: String? = null,
    val lastLocationPingSummary: String? = null,
    val activeConflictAlert: ConflictAlert? = null,
    val isDebugBuild: Boolean = false,
    val isMockBuild: Boolean = false,
)

sealed interface DashboardEvent {
    data class ShowMessage(val message: String) : DashboardEvent

    data class CopyFcmToken(val token: String) : DashboardEvent

    data object RequestNotificationPermission : DashboardEvent
}

@HiltViewModel
class DashboardViewModel
    @Inject
    constructor(
        observeSessionUseCase: ObserveSessionUseCase,
        observeDashboardCountsUseCase: ObserveDashboardCountsUseCase,
        private val bookingRepository: BookingRepository,
        private val syncBookingsUseCase: SyncBookingsUseCase,
        private val logoutUseCase: LogoutUseCase,
        private val connectivityObserver: ConnectivityObserver,
        private val preferencesDataStore: PreferencesDataStore,
        private val environmentConfig: EnvironmentConfig,
        private val mockApiServer: MockApiServer,
        private val crashReporter: CrashReporter,
        private val fcmTokenProvider: FcmTokenProvider,
        private val deviceRepository: DeviceRepository,
    ) : ViewModel() {
        private val todayDate = LocalDate.now().toString()
        private val isRefreshing = MutableStateFlow(false)
        private val activeConflict = MutableStateFlow<ConflictAlert?>(null)
        private val simulatedOffline = MutableStateFlow(connectivityObserver.isSimulatedOffline())

        private val _events = Channel<DashboardEvent>(Channel.BUFFERED)
        val events = _events.receiveAsFlow()

        private val locationStateFlow =
            combine(
                preferencesDataStore.activeLocationBookingId,
                preferencesDataStore.lastLocationPingSummary,
            ) { bookingId, pingSummary -> bookingId to pingSummary }

        val uiState: StateFlow<DashboardUiState> =
            combine(
                observeSessionUseCase(),
                observeDashboardCountsUseCase(todayDate),
                connectivityObserver.isOnline,
                bookingRepository.observeWebSocketState(),
                bookingRepository.observeLastSyncedAt(),
                bookingRepository.observePendingSyncCount(),
                isRefreshing,
                locationStateFlow,
                activeConflict,
                simulatedOffline,
            ) { values ->
                @Suppress("UNCHECKED_CAST")
                val session = values[0] as com.fourteenzones.serveeasy.core.domain.model.AuthSession?
                val counts = values[1] as DashboardCounts
                val online = values[2] as Boolean
                val wsState = values[3] as WebSocketState
                val lastSynced = values[4] as Long?
                val pendingCount = values[5] as Int
                val refreshing = values[6] as Boolean

                @Suppress("UNCHECKED_CAST")
                val locationState = values[7] as Pair<String?, String?>
                val conflict = values[8] as ConflictAlert?
                val simOffline = values[9] as Boolean

                DashboardUiState(
                    user = session?.user,
                    counts = counts,
                    isOnline = online,
                    isSimulatedOffline = simOffline,
                    webSocketState = wsState,
                    lastSyncedAtMillis = lastSynced,
                    pendingSyncCount = pendingCount,
                    isRefreshing = refreshing,
                    activeLocationBookingId = locationState.first,
                    lastLocationPingSummary = locationState.second,
                    activeConflictAlert = conflict,
                    isDebugBuild = environmentConfig.isDebugBuild,
                    isMockBuild = environmentConfig.isMockBuild,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue =
                    DashboardUiState(
                        isDebugBuild = environmentConfig.isDebugBuild,
                        isMockBuild = environmentConfig.isMockBuild,
                    ),
            )

        init {
            bookingRepository.startLiveUpdates()
            refresh()
            observeConflicts()
            promptNotificationPermissionIfNeeded()
        }

        fun refresh() {
            viewModelScope.launch {
                isRefreshing.value = true
                when (val result = syncBookingsUseCase()) {
                    is AppResult.Success -> Unit
                    is AppResult.Error -> _events.send(DashboardEvent.ShowMessage(result.error.message))
                }
                isRefreshing.value = false
            }
        }

        fun dismissConflictAlert() {
            activeConflict.value = null
        }

        fun logout() {
            viewModelScope.launch {
                logoutUseCase()
            }
        }

        // --- Debug & Mock Simulation Tools (visible only in debug/mock builds) ---

        fun toggleSimulatedOffline() {
            val next = !connectivityObserver.isSimulatedOffline()
            connectivityObserver.setSimulatedOffline(next)
            simulatedOffline.value = next
            viewModelScope.launch {
                _events.send(
                    DashboardEvent.ShowMessage(
                        if (next) "Simulated offline mode enabled" else "Network restored — flushing WorkManager queue",
                    ),
                )
            }
        }

        fun simulateIncomingWebSocketBooking() {
            val created = mockApiServer.simulateNewBookingEvent()
            viewModelScope.launch {
                _events.send(DashboardEvent.ShowMessage("WebSocket pushed new booking ${created.id}"))
            }
        }

        fun simulateServerConflict() {
            val updated = mockApiServer.simulateServerSideBookingMutation(newStatus = BookingStatus.CANCELLED)
            viewModelScope.launch {
                val msg =
                    if (updated != null) {
                        "Server updated ${updated.id} to CANCELLED (v${updated.version}). Try syncing a stale offline edit!"
                    } else {
                        "No pending/confirmed booking available to mutate."
                    }
                _events.send(DashboardEvent.ShowMessage(msg))
            }
        }

        fun simulateNext401() {
            mockApiServer.armNextUnauthorized401()
            refresh()
        }

        fun simulateSessionRevoked401() {
            mockApiServer.armSessionRevoked401()
            refresh()
        }

        fun simulateNext500() {
            mockApiServer.armNextServerError500()
            refresh()
        }

        fun triggerDebugTestCrash() {
            if (environmentConfig.isDebugBuild) {
                crashReporter.triggerTestCrash()
            }
        }

        fun fetchAndCopyFcmToken() {
            viewModelScope.launch {
                fcmTokenProvider.getFcmToken()
                    .onSuccess { token ->
                        deviceRepository.registerFcmToken(token)
                        _events.send(DashboardEvent.CopyFcmToken(token))
                    }
                    .onFailure { error ->
                        _events.send(DashboardEvent.ShowMessage("FCM unavailable: ${error.message}"))
                    }
            }
        }

        private fun observeConflicts() {
            viewModelScope.launch {
                bookingRepository.observeConflictAlerts().collect { alert ->
                    activeConflict.value = alert
                }
            }
        }

        private fun promptNotificationPermissionIfNeeded() {
            viewModelScope.launch {
                val alreadyAsked = preferencesDataStore.hasAskedNotificationPermission.first()
                if (!alreadyAsked) {
                    preferencesDataStore.markNotificationPermissionAsked()
                    _events.send(DashboardEvent.RequestNotificationPermission)
                }
            }
        }
    }
