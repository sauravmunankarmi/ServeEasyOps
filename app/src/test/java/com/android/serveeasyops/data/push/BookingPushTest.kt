package com.android.serveeasyops.data.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookingPushTest {
    private val created = mapOf(
        "type" to "booking_created", "booking_id" to "pitch-sana",
        "event_id" to "pitch-sana-created", "revision" to "1", "recipient_user_id" to "staff1",
    )

    @Test
    fun recognizesBothEventsAndKeepsTheirRoutingFields() {
        assertEquals(
            BookingPush(BookingPushType.NEW, "pitch-sana", "pitch-sana-created", 1, "staff1"),
            BookingPush.decode(created),
        )
        val cancelled = created + mapOf(
            "type" to "booking_cancelled_by_customer", "booking_id" to "pitch-mira",
            "event_id" to "status-2", "revision" to "2", "recipient_user_id" to "admin",
        )
        assertEquals(cancelled, BookingPush.decode(cancelled)?.fields())
    }

    @Test
    fun ignoresMissingFieldsAndMalformedRoutesOrRevisions() {
        created.keys.forEach { assertNull(BookingPush.decode(created - it)) }
        for ((key, invalid) in listOf(
            "booking_id" to "a/b", "event_id" to "", "revision" to "0", "revision" to "1.5",
            "recipient_user_id" to "admin staff", "type" to "booking_status_changed",
        )) assertNull(BookingPush.decode(created + (key to invalid)))
    }
}
