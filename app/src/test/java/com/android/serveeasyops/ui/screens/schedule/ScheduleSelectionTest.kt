package com.android.serveeasyops.ui.screens.schedule

import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class ScheduleSelectionTest {
    @Test fun exactStartUsesLowestIdAndIgnoresPastOrTerminalVisits() {
        val now = Instant.parse("2026-12-02T04:00:00Z")
        val row = Booking("b", "Customer", "Service", now, "", 0.0, 0.0, "", BookingStatus.PENDING, emptyList())
        val excluded = listOf(row.copy(slot = now.minusSeconds(1)), row.copy(status = BookingStatus.COMPLETED))
        assertNull(nextVisit(excluded, now))
        assertEquals("a", nextVisit(excluded + row + row.copy(id = "a", status = BookingStatus.CONFIRMED), now)?.id)
    }

    @Test fun rangeUsesKathmanduMidnightsThroughTheLastDay() {
        val start = LocalDate.parse("2026-12-02")
        val query = ScheduleQuery("mira", BookingStatus.PENDING, start, start.plusDays(1))
        val range = query.filters(ZoneId.of("Asia/Kathmandu"))
        assertEquals(Instant.parse("2026-12-01T18:15:00Z"), range.fromInclusive)
        assertEquals(Instant.parse("2026-12-03T18:15:00Z"), range.toExclusive)
        assertEquals("mira", range.customerQuery)
    }
}
