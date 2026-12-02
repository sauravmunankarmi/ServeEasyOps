package com.android.serveeasyops.data.repository

import androidx.paging.ExperimentalPagingApi
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.room.withTransaction
import com.android.serveeasyops.data.local.BookingPreferences
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.local.booking.BookingDatabase
import com.android.serveeasyops.data.local.booking.BookingEntity
import com.android.serveeasyops.data.local.booking.BookingPageKey
import com.android.serveeasyops.data.local.booking.BookingQueryEntry
import com.android.serveeasyops.data.local.booking.acceptsSnapshot
import com.android.serveeasyops.data.local.booking.mergeSummaries
import com.android.serveeasyops.data.local.booking.toDomain
import com.android.serveeasyops.data.local.booking.toEntity
import com.android.serveeasyops.data.pagination.BookingPageQuery
import com.android.serveeasyops.data.pagination.BookingRemoteMediator
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.dto.BookingResponse
import com.android.serveeasyops.data.remote.dto.toDomain
import com.android.serveeasyops.data.remote.dto.toSummary
import com.android.serveeasyops.data.sync.BookingSyncScheduler
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingFilters
import com.android.serveeasyops.domain.model.BookingStatus
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import retrofit2.Response

@Singleton
@OptIn(ExperimentalCoroutinesApi::class)
class BookingRepository internal constructor(
    private val api: ApiService,
    private val database: BookingDatabase,
    private val preferences: BookingPreferences,
    private val sessions: SessionManager? = null,
    clock: Clock = Clock.systemUTC(),
    private val scheduleSync: (String) -> Unit = {},
) {
    @Inject
    constructor(
        api: ApiService,
        database: BookingDatabase,
        preferences: BookingPreferences,
        sessions: SessionManager,
        clock: Clock,
        scheduler: BookingSyncScheduler,
    ) : this(api, database, preferences, sessions, clock, scheduler::schedule)

    private val dao = database.bookingDao()
    private val outbox = BookingStatusOutbox(api, database, sessions, clock)
    private val accountScope = sessions?.activeSession?.map { it?.accountScope }?.distinctUntilChanged()
        ?: flowOf(null)
    private val pageSync = Mutex()
    private val statusChanges = MutableStateFlow(0L)

    val lastSuccessfulRefresh = preferences.lastSuccessfulRefresh

    fun observeBooking(id: String): Flow<Booking?> =
        observeDetail(id).map { it?.booking }

    internal fun observeDetail(id: String): Flow<BookingDetail?> = accountScope.flatMapLatest { account ->
        dao.observeSyncDetail(id).map { row ->
            row?.let { detail ->
                val pending = detail.pending.filter { it.accountScope == account }.sortedBy { it.sequence }
                val latest = pending.lastOrNull()
                val booking = detail.booking.copy(status = latest?.target ?: detail.booking.status)
                val history = detail.history.filter { it.accountScope == null }.toDomain()
                val provisionalById = detail.history.filter { it.accountScope == account }.associateBy { it.id }
                val provisional = pending.mapNotNull { provisionalById[it.provisionalEventId] }.map { it.toDomain() }
                BookingDetail(
                    booking = booking.toDomain(history + provisional),
                    canQueue = account != null && booking.revision != null,
                    waitingToSync = latest != null,
                    issue = detail.issues.firstOrNull { it.accountScope == account }?.let {
                        SyncIssue.valueOf(it.reason)
                    },
                )
            }
        }
    }

    fun observeDayCounts(date: LocalDate, zone: ZoneId): Flow<Map<BookingStatus, Int>> {
        val day = DayWindow(date, zone)
        return accountScope.flatMapLatest { account ->
            dao.observeStatusCounts(day.start.toEpochMilli(), day.end.toEpochMilli(), day.key, account)
                .map { counts -> counts.associate { BookingStatus.fromWireValue(it.status) to it.count } }
        }
    }

    fun observeDaySchedule(date: LocalDate, zone: ZoneId): Flow<DaySchedule> {
        val day = DayWindow(date, zone)
        return accountScope.flatMapLatest { account ->
            dao.observeDay(day.start.toEpochMilli(), day.end.toEpochMilli(), day.key, account).map { rows ->
                DaySchedule(
                    complete = rows.first().complete,
                    visits = rows.mapNotNull { it.booking?.toDomain() },
                )
            }
        }
    }

    suspend fun refreshDay(date: LocalDate, zone: ZoneId) = pageSync.withLock {
        val day = DayWindow(date, zone)
        val bookings = linkedMapOf<String, BookingEntity>()
        var page: Int? = 1
        while (page != null) {
            val response = api.getBookings(page = page, from = day.start.toString(), to = day.end.toString())
            if (!response.isSuccessful) {
                response.errorBody()?.close()
                throw HttpException(response)
            }
            val body = requireNotNull(response.body())
            requireNotNull(body.items).forEach {
                val item = requireNotNull(it)
                val booking = item.toSummary()
                require(booking.slot >= day.start && booking.slot < day.end)
                bookings[booking.id] = booking.toEntity(item.revision)
            }
            require(body.nextPage == null || body.nextPage > page)
            page = body.nextPage
        }

        // Publish only after all pages succeed. Failed refreshes leave the prior day snapshot intact.
        database.withTransaction {
            dao.mergeSummaries(bookings.values.toList())
            dao.upsertPageKey(BookingPageKey(day.key, nextPage = null))
            dao.clearQueryEntries(day.key)
            dao.upsertQueryEntries(bookings.keys.map { BookingQueryEntry(day.key, it) })
        }
        preferences.recordSuccessfulRefresh(Instant.now())
    }

    suspend fun getBooking(id: String): Response<BookingResponse> = pageSync.withLock {
        val response = api.getBooking(id)
        if (response.isSuccessful) {
            val body = requireNotNull(response.body())
            val booking = body.toDomain()
            require(booking.id == id)
            val entity = booking.toEntity(body.revision)
            database.withTransaction {
                if (!dao.hasPending(id) && dao.acceptsSnapshot(entity)) {
                    dao.upsertBookingWithHistory(entity, booking.history.map { it.toEntity(id) })
                }
            }
        }
        response
    }

    internal suspend fun queueStatusChange(id: String, target: BookingStatus) {
        val account = requireNotNull(sessions?.activeSession?.value?.accountScope)
        withContext(NonCancellable) {
            outbox.enqueue(id, target, account)
            scheduleSync(account)
        }
    }

    internal suspend fun hasPendingStatusChanges(account: String) = outbox.hasPending(account)
    internal suspend fun syncPendingStatusChanges(account: String) =
        outbox.drain(account) { statusChanges.value++ }

    fun pagedBookings(filters: BookingFilters = BookingFilters()): Flow<PagingData<Booking>> =
        accountScope.flatMapLatest { account ->
            if (filters.status == null) pages(filters, account)
            else statusChanges.flatMapLatest { pages(filters, account) }
        }

    // Changing status can shift remote page boundaries for a status-filtered query.
    @OptIn(ExperimentalPagingApi::class)
    private fun pages(filters: BookingFilters, account: String?): Flow<PagingData<Booking>> {
        val query = BookingPageQuery(filters)
        return Pager(
            config = PagingConfig(pageSize = 20, enablePlaceholders = false),
            remoteMediator = BookingRemoteMediator(query, api, database, preferences, pageSync),
            pagingSourceFactory = {
                dao.pagingSource(
                    query.key, query.status, query.fromInclusive, query.toExclusive, query.customerQuery, account,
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
