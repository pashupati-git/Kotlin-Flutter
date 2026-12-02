package com.fourteenzones.serveeasy.core.domain.rules

import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.UserRole

/**
 * Result of validating a booking status transition in the domain layer.
 */
sealed interface TransitionResult {
    data object Allowed : TransitionResult

    data class Disallowed(
        val from: BookingStatus,
        val to: BookingStatus,
        val reason: String,
    ) : TransitionResult
}

/**
 * Pure Kotlin domain rules enforcing the Booking Status Transition Matrix (Assessment Section 3.3):
 *
 * - PENDING     -> CONFIRMED, CANCELLED
 * - CONFIRMED   -> IN_PROGRESS, CANCELLED
 * - IN_PROGRESS -> COMPLETED
 * - COMPLETED   -> none (final)
 * - CANCELLED   -> none (final)
 *
 * Enforcing this in the domain layer ensures business invariants hold regardless of UI state,
 * deep links, queued offline actions, or API payloads.
 */
object BookingStatusRules {
    private val transitionTable: Map<BookingStatus, Set<BookingStatus>> =
        mapOf(
            BookingStatus.PENDING to setOf(BookingStatus.CONFIRMED, BookingStatus.CANCELLED),
            BookingStatus.CONFIRMED to setOf(BookingStatus.IN_PROGRESS, BookingStatus.CANCELLED),
            BookingStatus.IN_PROGRESS to setOf(BookingStatus.COMPLETED),
            BookingStatus.COMPLETED to emptySet(),
            BookingStatus.CANCELLED to emptySet(),
        )

    /**
     * Returns the ordered set of statuses reachable from [current].
     * Used by the UI to render only valid action buttons, while [validateTransition] enforces
     * the exact same rules at execution time.
     */
    fun allowedNextStatuses(current: BookingStatus): Set<BookingStatus> = transitionTable[current].orEmpty()

    /**
     * Returns true if moving from [from] to [to] is permitted by the business state machine.
     */
    fun canTransition(
        from: BookingStatus,
        to: BookingStatus,
    ): Boolean = to in allowedNextStatuses(from)

    /**
     * Validates a transition and returns a descriptive [TransitionResult.Disallowed] when invalid.
     */
    fun validateTransition(
        from: BookingStatus,
        to: BookingStatus,
    ): TransitionResult {
        if (from == to) {
            return TransitionResult.Disallowed(
                from = from,
                to = to,
                reason = "Booking is already in ${from.displayName} status.",
            )
        }
        val allowed = allowedNextStatuses(from)
        return if (to in allowed) {
            TransitionResult.Allowed
        } else {
            val allowedLabel =
                if (allowed.isEmpty()) {
                    "none (final state)"
                } else {
                    allowed.joinToString { it.displayName }
                }
            TransitionResult.Disallowed(
                from = from,
                to = to,
                reason = "Cannot move booking from ${from.displayName} to ${to.displayName}. Allowed: $allowedLabel.",
            )
        }
    }

    /**
     * Convenience rule: foreground location sharing is required exclusively while a booking is IN_PROGRESS.
     */
    fun shouldShareLocation(status: BookingStatus): Boolean = status == BookingStatus.IN_PROGRESS
}

/**
 * Pure domain policy governing which user roles may operate ServeEasy Ops (Requirement 3.1).
 */
object UserRolePolicy {
    private val allowedOperatorRoles = setOf(UserRole.ADMIN, UserRole.STAFF)

    fun isOperatorAllowed(role: UserRole): Boolean = role in allowedOperatorRoles
}
