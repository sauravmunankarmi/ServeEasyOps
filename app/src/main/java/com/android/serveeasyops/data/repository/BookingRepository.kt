package com.android.serveeasyops.data.repository

import androidx.paging.ExperimentalPagingApi
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import com.android.serveeasyops.data.local.BookingPreferences
import com.android.serveeasyops.data.local.booking.BookingDatabase
import com.android.serveeasyops.data.local.booking.toEntity
import com.android.serveeasyops.data.pagination.BookingPageQuery
import com.android.serveeasyops.data.pagination.BookingRemoteMediator
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.dto.BookingResponse
import com.android.serveeasyops.data.remote.dto.toDomain
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingFilters
import com.android.serveeasyops.domain.model.BookingStatus
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import retrofit2.Response

@Singleton
class BookingRepository @Inject constructor(
    private val api: ApiService,
    private val database: BookingDatabase,
    private val preferences: BookingPreferences,
) {
    private val dao = database.bookingDao()
    private val pageSync = Mutex()

    val lastSuccessfulRefresh = preferences.lastSuccessfulRefresh

    fun observeBooking(id: String): Flow<Booking?> =
        dao.observeBooking(id).map { it?.toDomain() }

    fun observeDayCounts(date: LocalDate, zone: ZoneId): Flow<Map<BookingStatus, Int>> =
        dao.observeStatusCounts(
            startInclusive = date.atStartOfDay(zone).toInstant().toEpochMilli(),
            endExclusive = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
        ).map { counts -> counts.associate { BookingStatus.fromWireValue(it.status) to it.count } }

    suspend fun getBooking(id: String): Response<BookingResponse> {
        val response = api.getBooking(id)
        if (response.isSuccessful) {
            val booking = requireNotNull(response.body()).toDomain()
            require(booking.id == id)
            dao.upsertBookingWithHistory(booking.toEntity(), booking.history.map { it.toEntity(id) })
        }
        return response
    }

    @OptIn(ExperimentalPagingApi::class)
    fun pagedBookings(filters: BookingFilters = BookingFilters()): Flow<PagingData<Booking>> {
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
