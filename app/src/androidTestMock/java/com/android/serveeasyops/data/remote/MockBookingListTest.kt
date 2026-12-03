package com.android.serveeasyops.data.remote

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.data.remote.dto.BookingResponse
import com.android.serveeasyops.data.repository.SignInResult
import com.android.serveeasyops.di.MockTestEntryPoint
import dagger.hilt.android.EntryPointAccessors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MockBookingListTest {
    @Test
    fun listPaginatesAndCombinesStatusDateAndCustomerFilters() = runBlocking {
        assumeFalse(BuildConfig.USE_PITCH_BOOKINGS)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val graph = EntryPointAccessors.fromApplication(context, MockTestEntryPoint::class.java)
        val sessions = graph.sessionRepository()
        val api = graph.apiService()
        sessions.signOut()
        try {
            assertEquals(401, api.getBookings(1).code())
            assertEquals(SignInResult.SUCCESS, sessions.signIn("admin@example.test", "MockPass123!"))
            val first = requireNotNull(api.getBookings(1).body())
            val second = requireNotNull(api.getBookings(2).body())
            assertEquals(listOf("booking-002", "booking-001", "booking-003"), first.items.ids())
            assertEquals(listOf("booking-004", "booking-005", "booking-006"), second.items.ids())
            assertEquals(2, first.nextPage)
            assertEquals(3, second.nextPage)
            val fourth = requireNotNull(api.getBookings(4).body())
            assertEquals(listOf("booking-010", "booking-011", "booking-012"), fourth.items.ids())
            assertNull(fourth.nextPage)
            assertEquals(first.items, api.getBookings(1).body()?.items)
            assertEquals(emptyList<String>(), api.getBookings(5).body()?.items.ids())
            assertEquals(200, api.getBooking("booking-006").code())

            val confirmed = api.getBookings(1, status = "CONFIRMED").body()?.items
            assertEquals(listOf("booking-001", "booking-003", "booking-007"), confirmed.ids())
            val start = "2026-11-30T18:15:00Z"
            val end = "2026-12-01T18:15:00Z"
            assertEquals("booking-002", api.getBookings(1, from = start, to = end).body()?.items.ids().first())
            assertEquals(listOf("booking-004"), api.getBookings(2, from = start, to = end).body()?.items.ids())
            assertEquals(emptyList<String>(), api.getBookings(1, from = end, to = end).body()?.items.ids())
            assertEquals(400, api.getBookings(1, from = end, to = start).code())
            assertEquals(400, api.getBookings(0).code())
            assertEquals(listOf("booking-001", "booking-004"), api.getBookings(1, customerQuery = " ASHA ").body()?.items.ids())
            val combined = api.getBookings(1, "CONFIRMED", start, end, "asha").body()?.items
            assertEquals(listOf("booking-001"), combined.ids())
        } finally {
            sessions.signOut()
        }
    }

    @Test
    fun staffOnlyReadAndUpdateTheirAssignedVisits() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val graph = EntryPointAccessors.fromApplication(context, MockTestEntryPoint::class.java)
        val sessions = graph.sessionRepository()
        val api = graph.apiService()
        val firstStaffBooking = if (BuildConfig.USE_PITCH_BOOKINGS) "pitch-mira" else "booking-001"
        val zone = ZoneId.of("Asia/Kathmandu")
        val fixtureDates = (2..5).map { LocalDate.of(2026, 12, it) }
        try {
            for (number in 1..3) {
                assertEquals(SignInResult.SUCCESS, sessions.signIn("staff$number@example.test", "MockPass123!"))
                val dates = mutableSetOf<LocalDate>()
                var nextPage: Int? = 1
                while (nextPage != null) {
                    val page = requireNotNull(api.getBookings(nextPage).body())
                    requireNotNull(page.items).forEach { item ->
                        val booking = requireNotNull(item)
                        assertEquals("staff$number", booking.assignedStaffId)
                        dates += Instant.parse(requireNotNull(booking.slot)).atZone(zone).toLocalDate()
                    }
                    nextPage = page.nextPage
                }
                if (number == 3) {
                    assertTrue(dates.isEmpty())
                } else {
                    assertTrue("Missing booking dates for staff$number: ${fixtureDates - dates}", dates.containsAll(fixtureDates))
                }
                assertEquals(if (number == 1) 200 else 404, api.getBooking(firstStaffBooking).code())
                if (number != 1) {
                    val body = com.android.serveeasyops.data.remote.dto.StatusChangeRequest("IN_PROGRESS", 1)
                    assertEquals(404, api.changeStatus(firstStaffBooking, body).code())
                }
            }
        } finally {
            sessions.signOut()
        }
    }

    private fun List<BookingResponse?>?.ids(): List<String> =
        requireNotNull(this).map { requireNotNull(it?.id) }
}
