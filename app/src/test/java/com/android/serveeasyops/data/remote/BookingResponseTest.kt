package com.android.serveeasyops.data.remote

import com.android.serveeasyops.data.remote.dto.BookingResponse
import com.android.serveeasyops.data.remote.dto.toDomain

import com.android.serveeasyops.domain.model.BookingHistoryEntry
import com.android.serveeasyops.domain.model.BookingStatus
import com.google.gson.Gson
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookingResponseTest {
    @Test
    fun missingAndInvalidCoordinatesKeepTheBookingAvailableWithoutAMarker() {
        val fixture = readFixture()
        assertTrue(fixture.toDomain().hasMapCoordinates)
        val missing = fixture.copy(latitude = null).toDomain()
        assertEquals("booking-001", missing.id)
        assertFalse(missing.hasMapCoordinates)
        assertFalse(fixture.copy(longitude = 181.0).toDomain().hasMapCoordinates)
    }

    @Test
    fun decodesFixtureFields() {
        val response = readFixture()
        assertEquals("booking-001", response.id)
        assertEquals("2026-12-01T10:00:00Z", response.slot)
        assertEquals(27.7172, requireNotNull(response.latitude), 0.0)
        assertEquals(85.324, requireNotNull(response.longitude), 0.0)
    }

    @Test
    fun mapsFixtureStatusAndHistory() {
        val booking = readFixture().toDomain()
        assertEquals(BookingStatus.CONFIRMED, booking.status)
        assertEquals(Instant.parse("2026-12-01T10:00:00Z"), booking.slot)
        assertEquals(
            listOf(
                BookingHistoryEntry("event-001", BookingStatus.PENDING, Instant.parse("2026-11-30T08:00:00Z")),
                BookingHistoryEntry("event-002", BookingStatus.CONFIRMED, Instant.parse("2026-11-30T09:00:00Z")),
            ),
            booking.history,
        )
    }

    private fun readFixture(): BookingResponse =
        checkNotNull(javaClass.getResourceAsStream("/booking-001.json")).bufferedReader().use {
            Gson().fromJson(it, BookingResponse::class.java)
        }
}
