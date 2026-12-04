package com.android.serveeasyops.data.repository

import androidx.paging.ExperimentalPagingApi
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.room.withTransaction
import com.android.serveeasyops.data.local.BookingPreferences
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.local.StoredSession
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
import com.android.serveeasyops.data.remote.dto.RemoteBookingSnapshot
import com.android.serveeasyops.data.remote.dto.decodeLiveBooking
import com.android.serveeasyops.data.remote.dto.liveSnapshot
import com.android.serveeasyops.data.remote.dto.toDomain
import com.android.serveeasyops.data.remote.dto.toSummary
import com.android.serveeasyops.data.sync.BookingSyncScheduler
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingFilters
import com.android.serveeasyops.domain.model.SessionRole
import com.android.serveeasyops.domain.model.BookingStatus
import com.android.serveeasyops.telemetry.AppTelemetry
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
    private val clock: Clock = Clock.systemUTC(),
    onStatusAcknowledged: (BookingStatus, BookingStatus) -> Unit = AppTelemetry::bookingStatusChanged,
    private val scheduleSync: (String) -> Unit = {},
) : TodayScheduleSource {
    @Inject
    constructor(
        api: ApiService,
        database: BookingDatabase,
        preferences: BookingPreferences,
        sessions: SessionManager,
        clock: Clock,
        scheduler: BookingSyncScheduler,
    ) : this(api, database, preferences, sessions, clock, scheduleSync = scheduler::schedule)

    private val dao = database.bookingDao()
    private val outbox = BookingStatusOutbox(api, database, sessions, clock, onStatusAcknowledged)
    private val activeSession = sessions?.activeSession
        ?: flowOf(null)
    private val pageSync = Mutex()
    private val statusChanges = MutableStateFlow(0L)

    override val lastSuccessfulRefresh = activeSession.flatMapLatest { owner ->
        if (sessions != null && owner == null) flowOf(null)
        else preferences.lastSuccessfulRefresh(owner?.accountScope)
    }

    private fun canRead(owner: StoredSession?, assignedStaffId: String?) =
        sessions == null || owner?.canReadBooking(assignedStaffId) == true

    private fun isCurrent(owner: StoredSession?) = sessions == null ||
        (owner != null && sessions.activeSession.value === owner)

    fun observeBooking(id: String): Flow<Booking?> =
        observeDetail(id).map { it?.booking }

    internal fun canKeepSharing(id: String): Flow<Boolean> = activeSession.flatMapLatest { owner ->
        val account = owner?.accountScope
        dao.observeSyncDetail(id).map { row ->
            val server = row?.booking?.status
            val pending = row?.pending?.filter { it.accountScope == account }?.maxByOrNull { it.sequence }
            owner?.userId != null && row?.booking?.assignedStaffId == owner.userId &&
                owner.role == SessionRole.STAFF &&
                server != BookingStatus.CANCELLED.toWireValue() &&
                server != BookingStatus.COMPLETED.toWireValue() &&
                (pending?.target ?: server) == BookingStatus.IN_PROGRESS.toWireValue()
        }
    }.distinctUntilChanged()
    internal fun observeDetail(id: String): Flow<BookingDetail?> = activeSession.flatMapLatest { owner ->
        val account = owner?.accountScope
        dao.observeSyncDetail(id).map { row ->
            row?.takeIf { canRead(owner, it.booking.assignedStaffId) }?.let { detail ->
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

    override fun observeDayCounts(date: LocalDate, zone: ZoneId): Flow<Map<BookingStatus, Int>> {
        val day = DayWindow(date, zone)
        return activeSession.flatMapLatest { owner ->
            dao.observeStatusCounts(
                day.start.toEpochMilli(), day.end.toEpochMilli(),
                owner?.bookingQueryKey(day.key) ?: day.key, owner?.accountScope,
                owner?.bookingAccess ?: if (sessions == null) "*" else "",
            )
                .map { counts -> counts.associate { BookingStatus.fromWireValue(it.status) to it.count } }
        }
    }

    override fun observeDaySchedule(date: LocalDate, zone: ZoneId): Flow<DaySchedule> {
        val day = DayWindow(date, zone)
        return activeSession.flatMapLatest { owner ->
            dao.observeDay(
                day.start.toEpochMilli(), day.end.toEpochMilli(),
                owner?.bookingQueryKey(day.key) ?: day.key, owner?.accountScope,
                owner?.bookingAccess ?: if (sessions == null) "*" else "",
            ).map { rows ->
                DaySchedule(
                    complete = rows.first().complete,
                    visits = rows.mapNotNull { it.booking?.toDomain() },
                )
            }
        }
    }

    override suspend fun refreshDay(date: LocalDate, zone: ZoneId) = refreshDay(date, zone, sessions?.activeSession?.value)

    internal suspend fun refreshDay(date: LocalDate, zone: ZoneId, owner: StoredSession?) = pageSync.withLock {
        val day = DayWindow(date, zone)
        if (!isCurrent(owner)) return@withLock
        val key = owner?.bookingQueryKey(day.key) ?: day.key
        val bookings = linkedMapOf<String, BookingEntity>()
        var page: Int? = 1
        while (page != null) {
            val response = api.getBookings(page = page, from = day.start.toString(), to = day.end.toString(), expectedSession = owner)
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
            if (!isCurrent(owner)) return@withTransaction
            dao.mergeSummaries(bookings.values.toList())
            dao.upsertPageKey(BookingPageKey(key, nextPage = null))
            dao.clearQueryEntries(key)
            dao.upsertQueryEntries(bookings.keys.map { BookingQueryEntry(key, it) })
        }
        if (isCurrent(owner)) preferences.recordSuccessfulRefresh(Instant.now(), owner?.accountScope)
    }

    suspend fun getBooking(id: String): Response<BookingResponse> = pageSync.withLock {
        val owner = sessions?.activeSession?.value
        val response = api.getBooking(id, expectedSession = owner)
        if (response.isSuccessful) {
            val body = requireNotNull(response.body())
            val booking = body.toDomain()
            require(booking.id == id)
            val entity = booking.toEntity(body.revision)
            database.withTransaction {
                if (isCurrent(owner) && canRead(owner, entity.assignedStaffId) &&
                    !dao.hasPending(id) && dao.acceptsSnapshot(entity)) {
                    dao.upsertBookingWithHistory(entity, booking.history.map { it.toEntity(id) })
                }
            }
        }
        response
    }

    internal suspend fun applyLiveEvent(payload: String, session: StoredSession? = sessions?.activeSession?.value): Boolean {
        val snapshot = decodeLiveBooking(payload) ?: return false
        return applyRemoteBooking(snapshot, session)
    }

    internal suspend fun applyRemoteBooking(
        snapshot: RemoteBookingSnapshot, session: StoredSession?, repairEqualRevision: Boolean = false,
    ): Boolean =
        pageSync.withLock {
            if (!isCurrent(session) || !canRead(session, snapshot.booking.assignedStaffId)) return@withLock false
            database.withTransaction {
                val keys = keysFor(session)
                if (!isCurrent(session)) return@withTransaction false
                mergeRemoteSnapshot(snapshot, keys, repairingCache = repairEqualRevision)
            }
        }

    internal suspend fun withCurrentRevision(id: String, revision: Long, action: () -> Unit) {
        pageSync.withLock {
            if (dao.booking(id)?.revision == revision) action()
        }
    }

    internal suspend fun reconcilePushCancellation(id: String, owner: StoredSession) {
        if (isCurrent(owner)) {
            outbox.reconcileCancellation(id, owner)
            statusChanges.value++
        }
    }

    internal suspend fun catchUpLiveBookings(session: StoredSession) {
        val manager = sessions ?: return
        if (manager.activeSession.value !== session) return
        val ids = linkedSetOf<String>()
        var page: Int? = 1
        while (page != null) {
            val result = api.getBookings(page, expectedSession = session).bodyOrThrow()
            requireNotNull(result.items).forEach { row -> ids.add(requireNotNull(row?.id)) }
            require(result.nextPage == null || result.nextPage > page)
            page = result.nextPage
        }
        // List rows omit history. Fetch detail before committing the catch-up snapshot.
        val snapshots = ids.map { id ->
            api.getBooking(id, expectedSession = session).bodyOrThrow().liveSnapshot(id)
        }
        val day = DayWindow(LocalDate.now(clock), clock.zone)
        val key = session.bookingQueryKey(day.key)
        pageSync.withLock {
            if (manager.activeSession.value !== session) return@withLock
            database.withTransaction {
                if (manager.activeSession.value !== session) return@withTransaction
                if (dao.pageKey(key) == null) dao.upsertPageKey(BookingPageKey(key, nextPage = null))
                val keys = keysFor(session)
                snapshots.filter { canRead(session, it.booking.assignedStaffId) }
                    .forEach { mergeRemoteSnapshot(it, keys, repairingCache = true) }
            }
            if (manager.activeSession.value === session) preferences.recordSuccessfulRefresh(Instant.now(), session.accountScope)
        }
    }

    private suspend fun keysFor(owner: StoredSession?) = dao.loadedFilterKeys().filter {
        owner == null || it.startsWith(owner.bookingQueryKey(""))
    }

    // Used for socket delivery and reconnect. Push can call the same merge via applyLiveEvent.
    private suspend fun mergeRemoteSnapshot(
        snapshot: RemoteBookingSnapshot, keys: List<String>, repairingCache: Boolean = false,
    ): Boolean {
        val incoming = snapshot.booking.toEntity(snapshot.revision)
        val saved = dao.booking(incoming.id)
        val update = RemoteSnapshotUpdate.decide(snapshot.revision, saved?.revision, repairingCache)
        if (update == RemoteSnapshotUpdate.IGNORE) return false
        val newer = update == RemoteSnapshotUpdate.REPLACE
        val repairEqual = update == RemoteSnapshotUpdate.REPAIR_EQUAL
        if (newer) dao.upsertBookings(listOf(incoming))
        else if (repairEqual && saved != null && saved.assignedStaffId != incoming.assignedStaffId) {
            dao.upsertBookings(listOf(saved.copy(assignedStaffId = incoming.assignedStaffId)))
        }

        if (newer || (repairEqual && saved?.status == incoming.status)) {
            val recorded = dao.serverHistoryIds(incoming.id).toHashSet()
            val history = snapshot.booking.history.filterNot { it.id in recorded }.map { it.toEntity(incoming.id) }
            if (history.isNotEmpty()) dao.insertHistory(history)
        }

        // Keep the outbox and its original revision. The projection still shows local intent
        // until the worker acknowledges it or reconciles a server conflict.
        val current = if (newer) incoming else requireNotNull(saved)
        val matching = keys.filter { BookingPageQuery.matches(it, current) }.toSet()
        val existing = dao.filterMemberships(current.id).filter { it in keys }.toSet()
        val removed = existing - matching
        val added = matching - existing
        if (removed.isNotEmpty()) dao.removeMemberships(current.id, removed.toList())
        if (added.isNotEmpty()) dao.upsertQueryEntries(added.map { BookingQueryEntry(it, current.id) })
        return newer
    }

    internal suspend fun queueStatusChange(id: String, target: BookingStatus) {
        val owner = requireNotNull(sessions?.activeSession?.value)
        val account = requireNotNull(owner.accountScope)
        require(dao.booking(id)?.let { canRead(owner, it.assignedStaffId) } == true && isCurrent(owner))
        withContext(NonCancellable) {
            outbox.enqueue(id, target, account)
            scheduleSync(account)
        }
    }

    internal suspend fun hasPendingStatusChanges(account: String) = outbox.hasPending(account)
    internal suspend fun syncPendingStatusChanges(account: String) =
        outbox.drain(account) { statusChanges.value++ }

    fun pagedBookings(filters: BookingFilters = BookingFilters()): Flow<PagingData<Booking>> =
        activeSession.flatMapLatest { owner ->
            if (sessions != null && owner == null) flowOf(PagingData.empty())
            else if (filters.status == null) pages(filters, owner)
            else statusChanges.flatMapLatest { pages(filters, owner) }
        }

    // Changing status can shift remote page boundaries for a status-filtered query.
    @OptIn(ExperimentalPagingApi::class)
    private fun pages(filters: BookingFilters, owner: StoredSession?): Flow<PagingData<Booking>> {
        val query = BookingPageQuery(filters, owner)
        val account = owner?.accountScope
        return Pager(
            config = PagingConfig(pageSize = 20, enablePlaceholders = false),
            remoteMediator = BookingRemoteMediator(query, api, database, preferences, pageSync, owner, sessions),
            pagingSourceFactory = {
                dao.pagingSource(
                    query.key, query.status, query.fromInclusive, query.toExclusive, query.customerQuery, account, owner?.bookingAccess ?: "*",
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

private fun <T> Response<T>.bodyOrThrow(): T {
    if (!isSuccessful) {
        errorBody()?.close()
        throw HttpException(this)
    }
    return requireNotNull(body())
}
