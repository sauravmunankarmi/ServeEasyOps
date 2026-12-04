package com.android.serveeasyops.data.remote

import com.android.serveeasyops.data.remote.dto.decodeLiveBooking
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveBookingEventTest {
    @Test
    fun malformedWrongStatusAndMismatchedIdsAreRejectedBeforeValidEvent() {
        val booking = checkNotNull(javaClass.classLoader?.getResourceAsStream("booking-live-sana.json"))
            .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
        val event = JsonObject().apply {
            addProperty("type", "booking_created")
            addProperty("booking_id", "pitch-sana")
            addProperty("event_id", "pitch-sana-created")
            addProperty("status", "PENDING")
            addProperty("revision", 1)
            add("booking", booking)
        }.toString()

        assertNull(decodeLiveBooking("{broken"))
        assertNull(decodeLiveBooking(event.replace("PENDING", "UNSUPPORTED_STATUS")))
        assertNull(decodeLiveBooking(event.replaceFirst("pitch-sana-created", "mismatched-id")))
        assertNull(decodeLiveBooking(event.replace("\"revision\":1", "\"revision\":\"1\"")))
        val decoded = checkNotNull(decodeLiveBooking(event))
        assertEquals("pitch-sana", decoded.booking.id)
        assertEquals(1L, decoded.revision)
        assertEquals(listOf("pitch-sana-created"), decoded.booking.history.map { it.id })
    }
}
