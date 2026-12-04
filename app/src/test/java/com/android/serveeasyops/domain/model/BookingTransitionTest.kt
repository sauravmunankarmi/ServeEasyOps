package com.android.serveeasyops.domain.model

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookingTransitionTest {
    @Test
    fun acceptedTransitionAddsHistoryAndRejectedTransitionLeavesOriginalIntact() {
        val time = Instant.parse("2026-12-01T10:00:00Z")
        val originalEntry = BookingHistoryEntry("event-1", BookingStatus.PENDING, time)
        val booking = Booking(
            "booking-1", "Customer", "Service", time, "Address", 27.7, 85.3,
            "Notes", BookingStatus.PENDING, listOf(originalEntry),
        )
        val acceptedEntry = BookingHistoryEntry("event-2", BookingStatus.CONFIRMED, time.plusSeconds(60))
        val updated = requireNotNull(booking.transition(acceptedEntry))
        assertEquals(BookingStatus.CONFIRMED, updated.status)
        assertEquals(listOf(originalEntry, acceptedEntry), updated.history)

        val rejectedEntry = BookingHistoryEntry("event-3", BookingStatus.COMPLETED, time.plusSeconds(120))
        assertNull(booking.transition(rejectedEntry))
        assertEquals(BookingStatus.PENDING, booking.status)
        assertEquals(listOf(originalEntry), booking.history)
    }
}
