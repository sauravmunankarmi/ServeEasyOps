package com.android.serveeasyops.data.local.booking

import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookingDaoTest {
    private lateinit var database: BookingDatabase
    private val dao get() = database.bookingDao()

    @Before
    fun openDatabase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, BookingDatabase::class.java).build()
    }

    @After
    fun closeDatabase() = database.close()

    @Test
    fun todayCountUpdatesForPendingAtMidnightAndIgnoresTomorrow() = runBlocking {
        val date = LocalDate.of(2026, 12, 2)
        val zone = ZoneId.of("Asia/Kathmandu")
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val counts = dao.observeStatusCounts(start, end)
        assertEquals(emptyList<BookingStatusCount>(), counts.first())
        dao.upsertBookings(listOf(fixture("today", "Mira Shrestha", start)))
        assertEquals(listOf(BookingStatusCount("PENDING", 1)), counts.first())
        dao.upsertBookings(listOf(fixture("tomorrow", "Bikash Rai", end)))
        assertEquals(listOf(BookingStatusCount("PENDING", 1)), counts.first())
    }

    @Test
    fun bookingAndOrderedHistoryAreObservedTogetherAndReplayIsIdempotent() = runBlocking {
        val slot = Instant.parse("2026-12-01T10:00:00Z")
        val booking = fixture("booking-1", "Asha Sharma", slot.toEpochMilli(), "CONFIRMED")
        val events = listOf(
            BookingHistoryEntity(booking.id, "second", "CONFIRMED", slot.minusSeconds(60).toEpochMilli()),
            BookingHistoryEntity(booking.id, "first", "PENDING", slot.minusSeconds(120).toEpochMilli()),
        )
        val observation = async(start = CoroutineStart.UNDISPATCHED) {
            dao.observeBooking(booking.id).filterNotNull().first().toDomain()
        }
        dao.upsertBookingWithHistory(booking, events)
        val loaded = observation.await()
        assertEquals(slot, loaded.slot)
        assertEquals(listOf("first", "second"), loaded.history.map { it.id })

        dao.upsertBookingWithHistory(booking, events)
        assertEquals(loaded, dao.observeBooking(booking.id).first()?.toDomain())
        assertEquals(listOf(booking.id), pageIds(""))
    }

    @Test
    fun countsIncludeLocalMidnightAndExcludeTomorrowAndSearchReadsRoom() = runBlocking {
        val date = LocalDate.of(2026, 12, 1)
        val zone = ZoneId.of("Asia/Kathmandu")
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        dao.upsertBookings(
            listOf(
                fixture("yesterday", "Asha Rai", start - 1),
                fixture("midnight", "Asha Sharma", start),
                fixture("last", "Bikash Thapa", end - 1, "CONFIRMED"),
                fixture("tomorrow", "Mina Gurung", end),
            ),
        )
        val counts = dao.observeStatusCounts(start, end).first().associate { it.status to it.count }
        assertEquals(mapOf("PENDING" to 1, "CONFIRMED" to 1), counts)
        assertEquals(listOf("yesterday", "midnight"), pageIds("asha"))
        assertEquals(listOf("last"), pageIds("thapa"))
        assertEquals(emptyList<String>(), pageIds("%"))
    }

    private suspend fun pageIds(query: String): List<String> {
        val source = dao.pagingSource(query, null, null, null, query)
        val result = source.load(PagingSource.LoadParams.Refresh(null, 20, false))
        return (result as PagingSource.LoadResult.Page).data.map { it.id }
    }

    private fun fixture(id: String, customer: String, slot: Long, status: String = "PENDING") =
        BookingEntity(id, customer, customer.lowercase(), "Cleaning", slot, "Address", 27.7, 85.3, "", status)
}
