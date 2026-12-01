package com.android.serveeasyops.data.remote

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.serveeasyops.data.remote.dto.toDomain
import com.android.serveeasyops.di.BookingRepositoryEntryPoint
import com.android.serveeasyops.domain.model.BookingStatus
import com.android.serveeasyops.data.repository.SignInResult
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MockBookingSmokeTest {
    @Test
    fun requestsFixtureAndMissingBookingThroughApplicationGraph() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val dependencies = EntryPointAccessors.fromApplication(
            instrumentation.targetContext,
            BookingRepositoryEntryPoint::class.java,
        )
        val repository = dependencies.bookingRepository()
        val sessions = dependencies.sessionRepository()
        runBlocking {
            sessions.signOut()
            try {
                assertEquals(401, repository.getBooking("booking-001").code())
                assertEquals(SignInResult.SUCCESS, sessions.signIn("admin@example.test", "MockPass123!"))
                val response = repository.getBooking("booking-001")
                assertEquals(200, response.code())
                val booking = requireNotNull(response.body()).toDomain()
                assertEquals("booking-001", booking.id)
                assertEquals(BookingStatus.CONFIRMED, booking.status)
                assertEquals(2, booking.history.size)
                val repeated = repository.getBooking("booking-001")
                assertEquals(booking.id, repeated.body()?.id)
                val missing = repository.getBooking("unknown")
                assertEquals(404, missing.code())
                assertEquals("""{"error":"booking_not_found"}""", missing.errorBody()?.string())
            } finally {
                sessions.signOut()
            }
        }
    }
}
