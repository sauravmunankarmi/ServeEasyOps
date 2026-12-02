package com.android.serveeasyops.data.remote

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.serveeasyops.data.remote.dto.BookingResponse
import com.android.serveeasyops.data.repository.SignInResult
import com.android.serveeasyops.di.MockTestEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MockBookingListTest {
    @Test
    fun listPaginatesAndCombinesStatusDateAndCustomerFilters() = runBlocking {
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
            assertNull(second.nextPage)
            assertEquals(first.items, api.getBookings(1).body()?.items)
            assertEquals(emptyList<String>(), api.getBookings(3).body()?.items.ids())
            assertEquals(200, api.getBooking("booking-006").code())

            val confirmed = api.getBookings(1, status = "CONFIRMED").body()?.items
            assertEquals(listOf("booking-001", "booking-003"), confirmed.ids())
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
        try {
            for ((number, ids) in mapOf(
                1 to setOf("booking-001", "booking-003", "booking-005"),
                2 to setOf("booking-002", "booking-004", "booking-006"),
                3 to emptySet<String>(),
            )) {
                assertEquals(SignInResult.SUCCESS, sessions.signIn("staff$number@example.test", "MockPass123!"))
                val page = requireNotNull(api.getBookings(1).body())
                assertEquals(ids, page.items.ids().toSet())
                assertNull(page.nextPage)
                assertEquals(if (number == 1) 200 else 404, api.getBooking("booking-001").code())
                if (number != 1) {
                    val body = com.android.serveeasyops.data.remote.dto.StatusChangeRequest("IN_PROGRESS", 1)
                    assertEquals(404, api.changeStatus("booking-001", body).code())
                }
            }
        } finally {
            sessions.signOut()
        }
    }

    private fun List<BookingResponse?>?.ids(): List<String> =
        requireNotNull(this).map { requireNotNull(it?.id) }
}
