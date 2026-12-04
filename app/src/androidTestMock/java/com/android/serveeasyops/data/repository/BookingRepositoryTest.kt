package com.android.serveeasyops.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.paging.ExperimentalPagingApi
import androidx.paging.LoadState
import androidx.paging.LoadType
import androidx.paging.PagingConfig
import androidx.paging.PagingDataEvent
import androidx.paging.PagingDataPresenter
import androidx.paging.PagingState
import androidx.paging.RemoteMediator.MediatorResult
import androidx.paging.testing.asSnapshot
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.serveeasyops.data.local.BookingPreferences
import com.android.serveeasyops.data.local.booking.BookingDatabase
import com.android.serveeasyops.data.local.booking.BookingEntity
import com.android.serveeasyops.data.pagination.BookingPageQuery
import com.android.serveeasyops.data.pagination.BookingRemoteMediator
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.RequiresSession
import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.data.remote.dto.BookingPageResponse
import com.android.serveeasyops.di.MockTestEntryPoint
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingFilters
import com.android.serveeasyops.domain.model.BookingStatus
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.Response

@OptIn(ExperimentalPagingApi::class)
@RunWith(AndroidJUnit4::class)
class BookingRepositoryTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val graph get() =
        EntryPointAccessors.fromApplication(context, MockTestEntryPoint::class.java)
    private lateinit var database: BookingDatabase
    private lateinit var preferencesFile: File
    private lateinit var storeScope: CoroutineScope
    private lateinit var preferences: BookingPreferences

    @Before
    fun setUp() = runBlocking {
        database = Room.inMemoryDatabaseBuilder(context, BookingDatabase::class.java).build()
        preferencesFile = File(context.cacheDir, "${UUID.randomUUID()}.preferences_pb")
        preferences = openPreferences()
        assertEquals(
            SignInResult.SUCCESS,
            graph.sessionRepository().signIn("admin@example.test", "MockPass123!"),
        )
    }

    @After
    fun tearDown() = runBlocking {
        storeScope.coroutineContext[Job]?.cancelAndJoin()
        preferencesFile.delete()
        database.close()
        graph.sessionRepository().signOut()
    }

    @Test
    fun repositoryKeepsCachedPagesAndTimestampWhenNetworkRefreshFails() = runBlocking {
        var offline = false
        val remote = graph.apiService()
        val api = object : ApiService by remote {
            override suspend fun getBookings(
                page: Int,
                status: String?,
                from: String?,
                to: String?,
                customerQuery: String?,
                requiresSession: RequiresSession,
                expectedSession: StoredSession?,
            ): Response<BookingPageResponse> {
                if (offline) throw IOException("Test network unavailable")
                return remote.getBookings(page, status, from, to, customerQuery, requiresSession, expectedSession)
            }
        }
        val repository = BookingRepository(api, database, preferences)
        assertNull(repository.lastSuccessfulRefresh.first())
        assertEquals(200, repository.getBooking("booking-001").code())
        val live = repository.pagedBookings().asSnapshot { appendScrollWhile { true } }
        assertEquals(12, live.size)
        val cachedDetail = requireNotNull(repository.observeBooking("booking-001").first())
        assertEquals(2, cachedDetail.history.size)
        val syncedAt = requireNotNull(repository.lastSuccessfulRefresh.first())
        val firstFilter = repository.pagedBookings(BookingFilters(customerQuery = "ASHA")).asSnapshot()
        assertEquals(listOf("booking-001", "booking-004"), firstFilter.map { it.id })
        val latestRefresh = requireNotNull(repository.lastSuccessfulRefresh.first())
        assertFalse(latestRefresh.isBefore(syncedAt))

        offline = true
        val presenter = object : PagingDataPresenter<Booking>() {
            override suspend fun presentPagingDataEvent(event: PagingDataEvent<Booking>) = Unit
        }
        val collection = launch { repository.pagedBookings().collectLatest(presenter::collectFrom) }
        try {
            val failed = withTimeout(10_000) {
                presenter.loadStateFlow.first { states ->
                    states?.mediator?.refresh is LoadState.Error && states.source.refresh is LoadState.NotLoading
                }
            }
            val error = (failed?.mediator?.refresh as? LoadState.Error)?.error
            assertTrue(error is IOException)
            val cachedIds = withContext(Dispatchers.Main) { presenter.snapshot().items.map { it.id } }
            assertEquals(live.map { it.id }, cachedIds)
        } finally {
            collection.cancelAndJoin()
        }
        assertEquals(cachedDetail, repository.observeBooking("booking-001").first())
        assertEquals(latestRefresh, repository.lastSuccessfulRefresh.first())
    }

    @Test
    fun refreshingFilteredQueryKeepsUnfilteredNextPageAndAppendUsesIt() = runBlocking {
        val all = BookingPageQuery(BookingFilters())
        val confirmed = BookingPageQuery(BookingFilters(status = BookingStatus.CONFIRMED))
        val lock = Mutex()
        val api = graph.apiService()
        val allPages = BookingRemoteMediator(all, api, database, preferences, lock)
        val confirmedPages = BookingRemoteMediator(confirmed, api, database, preferences, lock)
        val state = PagingState<Int, BookingEntity>(emptyList(), null, PagingConfig(20), 0)
        val dao = database.bookingDao()

        assertFalse((allPages.load(LoadType.REFRESH, state) as MediatorResult.Success).endOfPaginationReached)
        assertEquals(2, dao.pageKey(all.key)?.nextPage)
        assertTrue((confirmedPages.load(LoadType.REFRESH, state) as MediatorResult.Success).endOfPaginationReached)
        assertNotNull(dao.pageKey(confirmed.key))
        assertNull(dao.pageKey(confirmed.key)?.nextPage)
        assertEquals(2, dao.pageKey(all.key)?.nextPage)
        val lastRefresh = preferences.lastSuccessfulRefresh.first()

        assertFalse((allPages.load(LoadType.APPEND, state) as MediatorResult.Success).endOfPaginationReached)
        assertNotNull(dao.observeBooking("booking-006").first())
        assertEquals(3, dao.pageKey(all.key)?.nextPage)
        assertFalse((allPages.load(LoadType.APPEND, state) as MediatorResult.Success).endOfPaginationReached)
        assertEquals(4, dao.pageKey(all.key)?.nextPage)
        assertTrue((allPages.load(LoadType.APPEND, state) as MediatorResult.Success).endOfPaginationReached)
        assertNotNull(dao.observeBooking("booking-012").first())
        assertNull(dao.pageKey(all.key)?.nextPage)
        assertEquals(lastRefresh, preferences.lastSuccessfulRefresh.first())
    }

    @Test
    fun preferenceAndTimestampSurviveReopeningDataStore() = runBlocking {
        val refresh = Instant.parse("2026-12-01T10:00:00Z")
        assertFalse(preferences.compactBookingRows.first())
        preferences.setCompactBookingRows(true)
        preferences.recordSuccessfulRefresh(refresh)
        storeScope.coroutineContext[Job]?.cancelAndJoin()
        preferences = openPreferences()
        assertTrue(preferences.compactBookingRows.first())
        assertEquals(refresh, preferences.lastSuccessfulRefresh.first())
    }

    private fun openPreferences(): BookingPreferences {
        storeScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        return BookingPreferences(PreferenceDataStoreFactory.create(scope = storeScope) { preferencesFile })
    }
}
