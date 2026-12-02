package com.android.serveeasyops.data.repository

import androidx.paging.ExperimentalPagingApi
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.room.withTransaction
import com.android.serveeasyops.data.local.BookingPreferences
import com.android.serveeasyops.data.local.booking.BookingDatabase
import com.android.serveeasyops.data.local.booking.BookingPageKey
import com.android.serveeasyops.data.local.booking.BookingQueryEntry
import com.android.serveeasyops.data.local.booking.toEntity
import com.android.serveeasyops.data.pagination.BookingPageQuery
import com.android.serveeasyops.data.pagination.BookingRemoteMediator
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.dto.BookingResponse
import com.android.serveeasyops.data.remote.dto.toDomain
import com.android.serveeasyops.data.remote.dto.toSummary
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingFilters
import com.android.serveeasyops.domain.model.BookingStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.android.serveeasyops.data.remote.dto.StatusChangeRequest
import kotlinx.coroutines.flow.first
import retrofit2.HttpException
import retrofit2.Response

@Singleton
class BookingRepository @Inject constructor(
    private val api: ApiService,
    private val database: BookingDatabase,
    private val preferences: BookingPreferences,
) {
    private val dao = database.bookingDao()
    private val pageSync = Mutex()
    private val statusChanges = MutableStateFlow(0L)

    val lastSuccessfulRefresh = preferences.lastSuccessfulRefresh

    fun observeBooking(id: String): Flow<Booking?> =
        dao.observeBooking(id).map { it?.toDomain() }

    fun observeDayCounts(date: LocalDate, zone: ZoneId): Flow<Map<BookingStatus, Int>> {
        val day = DayWindow(date, zone)
        return dao.observeStatusCounts(day.start.toEpochMilli(), day.end.toEpochMilli(), day.key)
            .map { counts -> counts.associate { BookingStatus.fromWireValue(it.status) to it.count } }
    }

    fun observeDaySchedule(date: LocalDate, zone: ZoneId): Flow<DaySchedule> {
        val day = DayWindow(date, zone)
        return dao.observeDay(day.start.toEpochMilli(), day.end.toEpochMilli(), day.key).map { rows ->
            DaySchedule(
                complete = rows.first().complete,
                visits = rows.mapNotNull { it.booking?.toDomain() },
            )
        }
    }

    suspend fun refreshDay(date: LocalDate, zone: ZoneId) = pageSync.withLock {
        val day = DayWindow(date, zone)
        val bookings = linkedMapOf<String, Booking>()
        var page: Int? = 1
        while (page != null) {
            val response = api.getBookings(page = page, from = day.start.toString(), to = day.end.toString())
            if (!response.isSuccessful) {
                response.errorBody()?.close()
                throw HttpException(response)
            }
            val body = requireNotNull(response.body())
            requireNotNull(body.items).forEach {
                val booking = requireNotNull(it).toSummary()
                require(booking.slot >= day.start && booking.slot < day.end)
                bookings[booking.id] = booking
            }
            require(body.nextPage == null || body.nextPage > page)
            page = body.nextPage
        }

        // Publish only after all pages succeed. Failed refreshes leave the prior day snapshot intact.
        database.withTransaction {
            dao.upsertBookings(bookings.values.map { it.toEntity() })
            dao.upsertPageKey(BookingPageKey(day.key, nextPage = null))
            dao.clearQueryEntries(day.key)
            dao.upsertQueryEntries(bookings.keys.map { BookingQueryEntry(day.key, it) })
        }
        preferences.recordSuccessfulRefresh(Instant.now())
    }

    suspend fun getBooking(id: String): Response<BookingResponse> = pageSync.withLock {
        val response = api.getBooking(id)
        saveDetail(id, response)
        response
    }

    suspend fun changeStatus(id: String, target: BookingStatus, revision: Long): Response<BookingResponse> =
        pageSync.withLock {
            val current = requireNotNull(observeBooking(id).first())
            require(current.status.canTransitionTo(target))
            val response = api.changeStatus(id, StatusChangeRequest(target.toWireValue(), revision))
            saveDetail(id, response)
            if (response.isSuccessful) statusChanges.value++
            response
        }

    private suspend fun saveDetail(id: String, response: Response<BookingResponse>) {
        if (response.isSuccessful) {
            val booking = requireNotNull(response.body()).toDomain()
            require(booking.id == id)
            dao.upsertBookingWithHistory(booking.toEntity(), booking.history.map { it.toEntity(id) })
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun pagedBookings(filters: BookingFilters = BookingFilters()): Flow<PagingData<Booking>> =
        if (filters.status == null) pages(filters) else statusChanges.flatMapLatest { pages(filters) }

    // Changing status can shift remote page boundaries for a status-filtered query.
    @OptIn(ExperimentalPagingApi::class)
    private fun pages(filters: BookingFilters): Flow<PagingData<Booking>> {
        val query = BookingPageQuery(filters)
        return Pager(
            config = PagingConfig(pageSize = 20, enablePlaceholders = false),
            remoteMediator = BookingRemoteMediator(query, api, database, preferences, pageSync),
            pagingSourceFactory = {
                dao.pagingSource(
                    query.key, query.status, query.fromInclusive, query.toExclusive, query.customerQuery,
                )
            },
        ).flow.map { page -> page.map { it.toDomain() } }
    }
}

data class DaySchedule(val complete: Boolean, val visits: List<Booking>)

private class DayWindow(date: LocalDate, zone: ZoneId) {
    val start: Instant = date.atStartOfDay(zone).toInstant()
    val end: Instant = date.plusDays(1).atStartOfDay(zone).toInstant()
    val key = "dashboard|$start|$end"
}
