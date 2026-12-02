package com.android.serveeasyops.data.pagination

import androidx.paging.ExperimentalPagingApi
import androidx.paging.LoadType
import androidx.paging.PagingState
import androidx.paging.RemoteMediator
import androidx.room.withTransaction
import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.local.BookingPreferences
import com.android.serveeasyops.data.local.booking.BookingDatabase
import com.android.serveeasyops.data.local.booking.BookingEntity
import com.android.serveeasyops.data.local.booking.BookingPageKey
import com.android.serveeasyops.data.local.booking.BookingQueryEntry
import com.android.serveeasyops.data.local.booking.mergeSummaries
import com.android.serveeasyops.data.local.booking.toEntity
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.dto.toSummary
import java.net.ProtocolException
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException

@OptIn(ExperimentalPagingApi::class)
internal class BookingRemoteMediator(
    private val query: BookingPageQuery,
    private val api: ApiService,
    private val database: BookingDatabase,
    private val preferences: BookingPreferences,
    private val sync: Mutex,
    private val owner: StoredSession? = null,
    private val sessions: SessionManager? = null,
) : RemoteMediator<Int, BookingEntity>() {
    private val dao = database.bookingDao()

    override suspend fun load(
        loadType: LoadType,
        state: PagingState<Int, BookingEntity>,
    ): MediatorResult = sync.withLock {
        try {
            val page = when (loadType) {
                LoadType.REFRESH -> 1
                LoadType.PREPEND -> return@withLock MediatorResult.Success(endOfPaginationReached = true)
                LoadType.APPEND -> dao.pageKey(query.key)?.nextPage
                    ?: return@withLock MediatorResult.Success(endOfPaginationReached = true)
            }
            val response = api.getBookings(
                page = page,
                status = query.status,
                from = query.fromInclusive?.let { Instant.ofEpochMilli(it).toString() },
                to = query.toExclusive?.let { Instant.ofEpochMilli(it).toString() },
                customerQuery = query.customerQuery.ifEmpty { null },
                expectedSession = owner,
            )
            if (!response.isSuccessful) {
                response.errorBody()?.close()
                throw HttpException(response)
            }

            val body = response.body() ?: throw ProtocolException("Booking page body is missing")
            val nextPage = body.nextPage
            if (nextPage != null && nextPage <= page) {
                throw ProtocolException("Next booking page must advance")
            }
            val bookings = requireNotNull(body.items).map {
                val item = requireNotNull(it)
                item.toSummary().toEntity(item.revision)
            }
            database.withTransaction {
                if (sessions != null && sessions.activeSession.value !== owner) return@withTransaction
                if (loadType == LoadType.REFRESH) dao.clearQueryEntries(query.key)
                dao.mergeSummaries(bookings)
                dao.upsertPageKey(BookingPageKey(query.key, nextPage))
                dao.upsertQueryEntries(bookings.map { BookingQueryEntry(query.key, it.id) })
            }
            if (loadType == LoadType.REFRESH && (sessions == null || sessions.activeSession.value === owner)) {
                preferences.recordSuccessfulRefresh(Instant.now(), owner?.accountScope)
            }
            MediatorResult.Success(endOfPaginationReached = nextPage == null)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            MediatorResult.Error(failure)
        }
    }
}
