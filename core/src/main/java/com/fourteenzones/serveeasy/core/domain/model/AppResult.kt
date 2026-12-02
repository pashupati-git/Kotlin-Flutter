package com.fourteenzones.serveeasy.core.domain.model

/**
 * Typed outcome used across Domain and Data boundaries to represent
 * synchronous successes, offline-queued mutations, and classified failures.
 */
sealed interface AppResult<out T> {
    data class Success<T>(val data: T) : AppResult<T>

    data class Error(val error: AppError) : AppResult<Nothing>
}

sealed interface AppError {
    val message: String

    data class Validation(override val message: String) : AppError

    data class Unauthorized(override val message: String) : AppError

    data class ForbiddenRole(override val message: String) : AppError

    data class NotFound(override val message: String) : AppError

    data class Conflict(
        override val message: String,
        val serverStatus: BookingStatus? = null,
    ) : AppError

    data class Network(override val message: String) : AppError

    data class Server(val code: Int, override val message: String) : AppError

    data class Unknown(override val message: String) : AppError
}

/**
 * Result of a booking status update: either synced immediately with the server,
 * or saved locally and queued via WorkManager because the device was offline/unreachable.
 */
sealed interface StatusUpdateOutcome {
    data class Synced(val booking: Booking) : StatusUpdateOutcome

    data class QueuedOffline(val booking: Booking) : StatusUpdateOutcome
}
