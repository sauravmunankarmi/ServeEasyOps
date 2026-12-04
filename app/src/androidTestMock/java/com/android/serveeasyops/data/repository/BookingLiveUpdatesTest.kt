package com.android.serveeasyops.data.repository

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.paging.testing.asSnapshot
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.serveeasyops.data.local.BookingPreferences
import com.android.serveeasyops.data.local.MemorySessionStorage
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.local.booking.BookingDatabase
import com.android.serveeasyops.data.pagination.BookingPageQuery
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.BookingLiveConnection
import com.android.serveeasyops.data.remote.MockApiInterceptor
import com.android.serveeasyops.data.remote.MockBookingSocketEndpoint
import com.android.serveeasyops.data.remote.MockBookings
import com.android.serveeasyops.data.remote.SessionAuthInterceptor
import com.android.serveeasyops.data.remote.dto.decodeLiveBooking
import com.android.serveeasyops.di.NetworkModule
import com.android.serveeasyops.di.pitchClock
import com.android.serveeasyops.domain.model.BookingFilters
import com.android.serveeasyops.domain.model.BookingStatus.CANCELLED
import com.android.serveeasyops.domain.model.BookingStatus.CONFIRMED
import com.android.serveeasyops.domain.model.BookingStatus.PENDING
import java.net.Proxy
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookingLiveUpdatesTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "live-${UUID.randomUUID()}"
    private val storeJob = SupervisorJob()
    private val sessions = SessionManager(MemorySessionStorage())
    private val date = LocalDate.now(pitchClock)
    private lateinit var database: BookingDatabase
    private lateinit var server: MockBookings
    private lateinit var endpoint: MockBookingSocketEndpoint
    private lateinit var repository: BookingRepository
    private lateinit var client: OkHttpClient
    private lateinit var api: ApiService

    @Before
    fun setUp() = runBlocking {
        server = MockBookings(context.assets, true, context.getSharedPreferences(name, Context.MODE_PRIVATE), pitchClock)
        client = OkHttpClient.Builder()
            .addInterceptor(SessionAuthInterceptor(sessions))
            .addInterceptor(MockApiInterceptor(context, server))
            .build()
        api = NetworkModule.provideApiService(NetworkModule.provideRetrofit(client))
        database = Room.inMemoryDatabaseBuilder(context, BookingDatabase::class.java).build()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + storeJob)) {
            context.cacheDir.resolve("$name.preferences_pb")
        }
        repository = BookingRepository(api, database, BookingPreferences(store), sessions, pitchClock)
        assertEquals(SignInResult.SUCCESS,
            DefaultSessionRepository(api, sessions).signIn("staff1@example.test", "MockPass123!"))
        endpoint = MockBookingSocketEndpoint(client, context)
        repository.refreshDay(date, pitchClock.zone)
    }

    @After
    fun tearDown() = runBlocking<Unit> {
        sessions.signOut()
        storeJob.cancelAndJoin()
        database.close()
        context.deleteSharedPreferences(name)
        context.cacheDir.resolve("$name.preferences_pb").delete()
    }

    @Test
    fun socketDeliversBothEventsAndRepositoryIgnoresMalformedDuplicateAndOlderData() = runBlocking {
        val session = checkNotNull(sessions.activeSession.value)
        val search = BookingFilters(customerQuery = "sana")
        val pending = BookingFilters(status = PENDING)
        val cancelled = BookingFilters(status = CANCELLED)
        val all = BookingFilters()
        listOf(search, pending, cancelled, all).forEach { repository.pagedBookings(it).asSnapshot() }
        repository.queueStatusChange(MIRA, CONFIRMED)
        val target = endpoint.open(session)
        val opened = CompletableDeferred<Int>()
        val messages = Channel<String>(2)
        val socket = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build().newWebSocket(
            Request.Builder().url(target.url).header("Authorization", "Bearer ${session.token}").build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    opened.complete(response.code)
                }
                override fun onMessage(webSocket: WebSocket, text: String) {
                    messages.trySend(text)
                }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    opened.completeExceptionally(t)
                    messages.close(t)
                }
            },
        )
        try {
            withTimeout(10_000) {
                assertEquals(101, opened.await())
                while (endpoint.connectedClients() != 1) delay(20)
                assertTrue(endpoint.emitNewBooking())
                val created = messages.receive()
                assertEquals(SANA, checkNotNull(decodeLiveBooking(created)).booking.id)
                assertEquals(1L, api.getBooking(SANA).body()?.revision)
                assertFalse(repository.applyLiveEvent("{broken"))
                assertFalse(repository.applyLiveEvent(created.replace("PENDING", "UNSUPPORTED_STATUS")))
                assertNull(repository.observeBooking(SANA).first())
                assertTrue(repository.applyLiveEvent(created))
                assertFalse(repository.applyLiveEvent(created))
                assertEquals(setOf(search, pending, all).map { BookingPageQuery(it, sessions.activeSession.value).key }.toSet(),
                    database.bookingDao().filterMemberships(SANA).filterNot { "|dashboard|" in it }.toSet())
                assertEquals(1, repository.observeDayCounts(date, pitchClock.zone).first()[PENDING])

                assertTrue(endpoint.emitStatus(MIRA, CANCELLED))
                val changed = messages.receive()
                val remote = checkNotNull(decodeLiveBooking(changed))
                assertEquals(MIRA, remote.booking.id)
                assertEquals(remote.revision, api.getBooking(MIRA).body()?.revision)
                assertEquals("status-2", remote.booking.history.last().id)
                assertTrue(repository.applyLiveEvent(changed))
                assertFalse(repository.applyLiveEvent(changed))
                val older = changed.replace("\"revision\":2", "\"revision\":1")
                assertFalse(repository.applyLiveEvent(older))
                assertEquals(2L, database.bookingDao().booking(MIRA)?.revision)
                assertEquals(listOf("pitch-mira-created", "status-2"),
                    database.bookingDao().observeBooking(MIRA).first()!!.toDomain().history.map { it.id })
                assertTrue(BookingPageQuery(cancelled, sessions.activeSession.value).key in database.bookingDao().filterMemberships(MIRA))
                val local = repository.observeDetail(MIRA).first()!!
                assertEquals(CONFIRMED, local.booking.status)
                assertTrue(local.waitingToSync)
                assertEquals(1L, database.outboxDao().forBooking(MIRA, session.accountScope!!).single().baseRevision)

                assertEquals(SyncResult.DRAINED, repository.syncPendingStatusChanges(session.accountScope))
                val reconciled = repository.observeDetail(MIRA).first()!!
                assertEquals(CANCELLED, reconciled.booking.status)
                assertFalse(reconciled.waitingToSync)
                assertEquals(SyncIssue.CUSTOMER_CANCELLED_CONFIRMATION, reconciled.issue)
            }
        } finally {
            socket.cancel()
            messages.cancel()
            target.close()
        }
    }

    @Test
    fun socketDeliversOnlyEventsForTheConnectedStaffMember() = runBlocking {
        assertEquals(SignInResult.SUCCESS,
            DefaultSessionRepository(api, sessions).signIn("staff2@example.test", "MockPass123!"))
        val owner = checkNotNull(sessions.activeSession.value)
        val target = endpoint.open(owner)
        val messages = Channel<String>(2)
        val socket = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).build().newWebSocket(
            Request.Builder().url(target.url).header("Authorization", "Bearer ${owner.token}").build(),
            object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    messages.trySend(text)
                }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    messages.close(t)
                }
            },
        )
        try {
            withTimeout(10_000) {
                while (endpoint.connectedClients() != 1) delay(20)
                assertTrue(endpoint.emitNewBooking())
                assertTrue(endpoint.emitStatus("pitch-rohan", CONFIRMED))
                val event = checkNotNull(decodeLiveBooking(messages.receive()))
                assertEquals("pitch-rohan", event.booking.id)
                val sana = requireNotNull(server.detail(SANA))
                assertFalse(repository.applyLiveEvent(
                    """{"type":"booking_created","booking_id":"$SANA","revision":1,"event_id":"pitch-sana-created","status":"PENDING","booking":$sana}""",
                ))
                assertNull(repository.observeBooking(SANA).first())
            }
        } finally {
            socket.cancel()
            messages.cancel()
            target.close()
        }
    }

    @Test
    fun reconnectCatchesABookingBeyondPageOneAndLogoutClosesTheSocket() = runBlocking {
        val live = BookingLiveConnection(client, endpoint, sessions, repository)
        val search = BookingFilters(customerQuery = "sana")
        assertTrue(repository.pagedBookings(search).asSnapshot().isEmpty())
        val beforeConnection = repository.lastSuccessfulRefresh.first()
        val connection = launch(Dispatchers.IO) { live.followSession() }
        try {
            withTimeout(20_000) {
                while (endpoint.connectedClients() != 1) delay(20)
                repository.lastSuccessfulRefresh.first { it != beforeConnection }
                assertTrue(endpoint.setDisconnected(true))
                assertTrue(endpoint.emitNewBooking())
                val firstPage = requireNotNull(api.getBookings(1).body()?.items)
                assertFalse(firstPage.any { it?.id == SANA })
                assertNull(repository.observeBooking(SANA).first())

                assertTrue(endpoint.setDisconnected(false))
                val schedule = repository.observeDaySchedule(date, pitchClock.zone)
                    .first { day -> day.visits.any { it.id == SANA } }
                assertEquals(1, schedule.visits.count { it.id == SANA })
                assertEquals(1, endpoint.connectedClients())
                assertTrue(BookingPageQuery(search, sessions.activeSession.value).key in database.bookingDao().filterMemberships(SANA))
                assertTrue(endpoint.emitNewBooking())
                assertEquals(listOf("pitch-sana-created"),
                    repository.observeBooking(SANA).first()!!.history.map { it.id })

                assertTrue(endpoint.setDisconnected(true))
                sessions.signOut()
                while (endpoint.setDisconnected(false)) delay(20)
                assertEquals(0, endpoint.connectedClients())
            }
        } finally {
            connection.cancelAndJoin()
        }
    }

    private companion object {
        const val MIRA = "pitch-mira"
        const val SANA = "pitch-sana"
    }
}
