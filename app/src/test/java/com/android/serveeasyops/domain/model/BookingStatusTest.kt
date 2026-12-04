package com.android.serveeasyops.domain.model

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class BookingStatusTest {
    @Test
    fun wireValuesRoundTrip() {
        val names = listOf("PENDING", "CONFIRMED", "IN_PROGRESS", "COMPLETED", "CANCELLED")
        assertEquals(names, BookingStatus.entries.map { it.toWireValue() })
        names.forEach { assertEquals(it, BookingStatus.fromWireValue(it).toWireValue()) }
    }

    @Test
    fun allTransitionsMatchContract() {
        val allowed = mapOf(
            BookingStatus.PENDING to setOf(BookingStatus.CONFIRMED, BookingStatus.CANCELLED),
            BookingStatus.CONFIRMED to setOf(BookingStatus.IN_PROGRESS, BookingStatus.CANCELLED),
            BookingStatus.IN_PROGRESS to setOf(BookingStatus.COMPLETED),
            BookingStatus.COMPLETED to emptySet(),
            BookingStatus.CANCELLED to emptySet(),
        )
        BookingStatus.entries.forEach { from ->
            assertEquals(allowed.getValue(from), from.allowedSuccessors)
            BookingStatus.entries.forEach { to ->
                assertEquals("$from -> $to", to in allowed.getValue(from), from.canTransitionTo(to))
            }
        }
    }

    @Test
    fun bookingHoldsItsDetailsAndHistory() {
        val time = Instant.parse("2026-12-01T10:00:00Z")
        val entry = BookingHistoryEntry("event-1", BookingStatus.PENDING, time)
        val booking = Booking("booking-1", "Customer", "Service", time, "Address", 27.7, 85.3, "Notes", BookingStatus.PENDING, listOf(entry))
        assertEquals("booking-1", booking.id)
        assertEquals(time, booking.slot)
        assertEquals(27.7, booking.latitude, 0.0)
        assertEquals(85.3, booking.longitude, 0.0)
        assertEquals(listOf(entry), booking.history)
    }
}
