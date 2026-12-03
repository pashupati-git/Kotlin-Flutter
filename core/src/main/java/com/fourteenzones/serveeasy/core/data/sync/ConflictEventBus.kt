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
 * User-visible foreground notice emitted by background/async components (FCM push in foreground,
 * WorkManager offline queue completion, foreground location ping) so active screens give immediate
 * visual feedback.
 */
data class AppForegroundNotice(
    val title: String,
    val message: String,
    val bookingId: String? = null,
    val isUrgent: Boolean = false,
    val timestampMillis: Long = System.currentTimeMillis(),
)

@Singleton
class ForegroundEventBus
    @Inject
    constructor() {
        private val _notices = MutableSharedFlow<AppForegroundNotice>(extraBufferCapacity = 12)
        val notices: Flow<AppForegroundNotice> = _notices.asSharedFlow()

        fun emitNotice(notice: AppForegroundNotice) {
            _notices.tryEmit(notice)
        }
    }

/**
 * Optional hook implemented by `:app` to refresh Jetpack Glance home-screen widgets
 * whenever booking counts change.
 */
interface WidgetRefresher {
    suspend fun refreshWidgets()
}
