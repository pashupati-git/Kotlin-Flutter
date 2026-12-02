package com.fourteenzones.serveeasy.core.data.sync

import com.fourteenzones.serveeasy.core.domain.model.ConflictAlert
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Broadcasts 409 Conflict rollbacks from WorkManager or Repository to active UI observers.
 */
@Singleton
class ConflictEventBus
    @Inject
    constructor() {
        private val _alerts = MutableSharedFlow<ConflictAlert>(extraBufferCapacity = 8)
        val alerts: Flow<ConflictAlert> = _alerts.asSharedFlow()

        fun emitConflict(alert: ConflictAlert) {
            _alerts.tryEmit(alert)
        }
    }

/**
 * Optional hook implemented by `:app` to refresh Jetpack Glance home-screen widgets
 * whenever booking counts change.
 */
interface WidgetRefresher {
    suspend fun refreshWidgets()
}
