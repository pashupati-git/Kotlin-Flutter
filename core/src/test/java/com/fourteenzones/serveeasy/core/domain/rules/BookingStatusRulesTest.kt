package com.fourteenzones.serveeasy.core.domain.rules

import com.fourteenzones.serveeasy.core.domain.model.BookingStatus
import com.fourteenzones.serveeasy.core.domain.model.UserRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookingStatusRulesTest {
    @Test
    fun `exhaustive 5x5 status transition matrix enforces Section 3-3 rules`() {
        val expectedAllowed: Map<BookingStatus, Set<BookingStatus>> =
            mapOf(
                BookingStatus.PENDING to setOf(BookingStatus.CONFIRMED, BookingStatus.CANCELLED),
                BookingStatus.CONFIRMED to setOf(BookingStatus.IN_PROGRESS, BookingStatus.CANCELLED),
                BookingStatus.IN_PROGRESS to setOf(BookingStatus.COMPLETED),
                BookingStatus.COMPLETED to emptySet(),
                BookingStatus.CANCELLED to emptySet(),
            )

        for (from in BookingStatus.entries) {
            assertEquals(expectedAllowed[from], BookingStatusRules.allowedNextStatuses(from))
            for (to in BookingStatus.entries) {
                val shouldBeAllowed = to in expectedAllowed.getValue(from)
                assertEquals(
                    "Transition $from -> $to mismatch",
                    shouldBeAllowed,
                    BookingStatusRules.canTransition(from, to),
                )
                val result = BookingStatusRules.validateTransition(from, to)
                if (shouldBeAllowed) {
                    assertTrue(result is TransitionResult.Allowed)
                } else {
                    assertTrue(result is TransitionResult.Disallowed)
                }
            }
        }
    }

    @Test
    fun `location sharing is enabled only while status is IN_PROGRESS`() {
        assertFalse(BookingStatusRules.shouldShareLocation(BookingStatus.PENDING))
        assertFalse(BookingStatusRules.shouldShareLocation(BookingStatus.CONFIRMED))
        assertTrue(BookingStatusRules.shouldShareLocation(BookingStatus.IN_PROGRESS))
        assertFalse(BookingStatusRules.shouldShareLocation(BookingStatus.COMPLETED))
        assertFalse(BookingStatusRules.shouldShareLocation(BookingStatus.CANCELLED))
    }

    @Test
    fun `only ADMIN and STAFF roles are permitted operators`() {
        assertTrue(UserRolePolicy.isOperatorAllowed(UserRole.ADMIN))
        assertTrue(UserRolePolicy.isOperatorAllowed(UserRole.STAFF))
        assertFalse(UserRolePolicy.isOperatorAllowed(UserRole.CUSTOMER))
        assertFalse(UserRolePolicy.isOperatorAllowed(UserRole.UNKNOWN))
    }
}
