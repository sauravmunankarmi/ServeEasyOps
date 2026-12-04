package com.android.serveeasyops.data.repository

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.serveeasyops.data.local.BookingPreferences
import com.android.serveeasyops.data.local.MemorySessionStorage
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.local.booking.BookingDatabase
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.MockApiInterceptor
import com.android.serveeasyops.data.remote.MockBookings
import com.android.serveeasyops.data.remote.MockNetworkControls
import com.android.serveeasyops.data.remote.SessionAuthInterceptor
import com.android.serveeasyops.data.remote.dto.StatusChangeRequest
import com.android.serveeasyops.di.NetworkModule
import com.android.serveeasyops.di.pitchClock
import com.android.serveeasyops.domain.model.BookingStatus
import com.android.serveeasyops.domain.model.BookingStatus.CANCELLED
import com.android.serveeasyops.domain.model.BookingStatus.CONFIRMED
import com.android.serveeasyops.domain.model.BookingStatus.IN_PROGRESS
import com.android.serveeasyops.domain.model.BookingStatus.PENDING
import com.google.gson.Gson
import java.io.IOException
import java.time.LocalDate
import java.util.Collections
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookingOutboxTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "outbox-${UUID.randomUUID()}"
    private val prefsFile get() = context.cacheDir.resolve("$name.preferences_pb")
    private val storeJob = SupervisorJob()
    private val sessions = SessionManager(MemorySessionStorage())
    private val controls = MockNetworkControls()
    private val attempts = Collections.synchronizedList(mutableListOf<StatusChangeRequest>())
    private val statusEvents = Collections.synchronizedList(mutableListOf<Pair<BookingStatus, BookingStatus>>())
    private lateinit var database: BookingDatabase
    private lateinit var preferences: BookingPreferences
    private lateinit var server: MockBookings
    private lateinit var api: ApiService
    private lateinit var repository: BookingRepository
    private lateinit var account: String

    @Before
    fun setUp() = runBlocking {
        database = Room.databaseBuilder(context, BookingDatabase::class.java, name).build()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + storeJob)) { prefsFile }
        preferences = BookingPreferences(store)
        openServer()
        signIn()
        account = checkNotNull(sessions.activeSession.value?.accountScope)
        repository = recordingRepository()
        repository.refreshDay(LocalDate.now(pitchClock), pitchClock.zone)
        assertEquals(200, repository.getBooking(MIRA).code())
    }

    @After
    fun tearDown() = runBlocking<Unit> {
        sessions.signOut()
        storeJob.cancelAndJoin()
        database.close()
        context.deleteDatabase(name)
        context.deleteSharedPreferences(name)
        prefsFile.delete()
    }

    @Test
    fun transportFailureAndOneShotHttp500Recover() = runBlocking {
        assertEquals(200, api.getBooking(MIRA).code())
        controls.offline = true
        assertTrue(runCatching { api.getBooking(MIRA) }.exceptionOrNull() is IOException)
        controls.reset()
        controls.failNext("GET", "/admin/bookings/$MIRA")
        val failed = api.getBooking(MIRA)
        assertEquals(500, failed.code())
        failed.errorBody()?.close()
        assertEquals(200, api.getBooking(MIRA).code())
    }

    @Test
    fun intermediateWriteFailureLeavesNoOptimisticState() = runBlocking {
        val before = detail()
        val sqlite = database.openHelper.writableDatabase
        sqlite.execSQL("""
            CREATE TRIGGER fail_outbox_insert BEFORE INSERT ON booking_outbox BEGIN
                SELECT RAISE(ABORT, 'simulated outbox write failure');
            END
        """.trimIndent())
        try {
            assertTrue(runCatching { repository.queueStatusChange(MIRA, CONFIRMED) }.isFailure)
            assertEquals(before, detail())
            assertEquals(1L, database.bookingDao().booking(MIRA)?.revision)
            assertTrue(database.outboxDao().forBooking(MIRA, account).isEmpty())
            val history = database.bookingDao().observeBooking(MIRA).first()?.history
            assertEquals(listOf("pitch-mira-created"), history?.map { it.id })
        } finally {
            sqlite.execSQL("DROP TRIGGER fail_outbox_insert")
        }
        repository.queueStatusChange(MIRA, CONFIRMED)
        assertEquals(CONFIRMED, detail().booking.status)
        assertEquals(1, detail().booking.history.count { it.status == CONFIRMED })
    }

    @Test
    fun staleConfirmationRestoresCancellationAndDropsDependentStartExactlyOnce() = runBlocking {
        controls.offline = true
        repository.queueStatusChange(MIRA, CONFIRMED)
        assertEquals(mapOf(PENDING to 1, CONFIRMED to 2, IN_PROGRESS to 1), counts())
        repository.queueStatusChange(MIRA, IN_PROGRESS)
        assertEquals(IN_PROGRESS, detail().booking.status)
        assertTrue(detail().waitingToSync)
        assertFalse(repository.observeDetail("pitch-asha").first()!!.waitingToSync)
        assertTrue(server.cancelAsCustomer(MIRA))
        controls.reset()
        controls.failNext("GET", "/admin/bookings/$MIRA")
        assertEquals(SyncResult.RETRY, repository.syncPendingStatusChanges(account))
        val pending = database.outboxDao().forBooking(MIRA, account)
        assertEquals(2, pending.size)
        assertTrue(pending.first().awaitingConflictDetail)
        assertEquals(IN_PROGRESS, detail().booking.status)
        assertEquals(SyncResult.DRAINED, repository.syncPendingStatusChanges(account))
        val settled = detail()
        assertEquals(CANCELLED, settled.booking.status)
        assertEquals(listOf("pitch-mira-created", "status-2"), settled.booking.history.map { it.id })
        assertFalse(settled.waitingToSync)
        assertEquals(SyncIssue.CUSTOMER_CANCELLED_CONFIRMATION, settled.issue)
        assertTrue(database.outboxDao().forBooking(MIRA, account).isEmpty())
        assertEquals(mapOf(PENDING to 1, CONFIRMED to 1, IN_PROGRESS to 1, CANCELLED to 1), counts())
        assertEquals(SyncResult.DRAINED, repository.syncPendingStatusChanges(account))
        assertEquals(settled, detail())
        assertEquals(listOf("CONFIRMED"), attempts.map { it.status })
        assertEquals(pending.first().mutationId, attempts.single().mutationId)
        assertTrue(statusEvents.isEmpty())
    }

    @Test
    fun retryAfterLostReplyAndServerRestartKeepsIdAndDrainsInOrder() = runBlocking {
        repository.queueStatusChange(MIRA, CONFIRMED)
        repository.queueStatusChange(MIRA, IN_PROGRESS)
        val saved = database.outboxDao().forBooking(MIRA, account)
        controls.loseNextReply(MIRA)
        assertEquals(SyncResult.RETRY, repository.syncPendingStatusChanges(account))
        assertTrue(statusEvents.isEmpty())
        val serverAfterFirstAttempt = requireNotNull(api.getBooking(MIRA).body())
        assertEquals(2L, serverAfterFirstAttempt.revision)
        assertEquals(saved, database.outboxDao().forBooking(MIRA, account))
        assertEquals(IN_PROGRESS, detail().booking.status)

        database.close()
        database = Room.databaseBuilder(context, BookingDatabase::class.java, name).build()
        openServer()
        repository = recordingRepository()
        assertEquals(saved, database.outboxDao().forBooking(MIRA, account))
        val firstDrain = async { repository.syncPendingStatusChanges(account) }
        val secondDrain = async { repository.syncPendingStatusChanges(account) }
        assertEquals(SyncResult.DRAINED, firstDrain.await())
        assertEquals(SyncResult.DRAINED, secondDrain.await())
        assertEquals(listOf("CONFIRMED", "CONFIRMED", "IN_PROGRESS"), attempts.map { it.status })
        assertEquals(listOf(1L, 1L, 2L), attempts.map { it.expectedRevision })
        assertEquals(listOf(saved[0].mutationId, saved[0].mutationId, saved[1].mutationId), attempts.map { it.mutationId })
        val synced = detail()
        assertEquals(IN_PROGRESS, synced.booking.status)
        assertEquals(listOf("pitch-mira-created", serverAfterFirstAttempt.history!!.last()!!.id, "status-3"),
            synced.booking.history.map { it.id })
        assertEquals(3L, database.bookingDao().booking(MIRA)?.revision)
        assertFalse(synced.waitingToSync)
        assertFalse(repository.hasPendingStatusChanges(account))
        assertEquals(listOf(PENDING to CONFIRMED, CONFIRMED to IN_PROGRESS), statusEvents)
        assertTrue(runCatching { repository.queueStatusChange(MIRA, PENDING) }.isFailure)
        assertEquals(SyncResult.DRAINED, repository.syncPendingStatusChanges(account))
        assertEquals(listOf(PENDING to CONFIRMED, CONFIRMED to IN_PROGRESS), statusEvents)
    }

    @Test
    fun temporary500AndAccountSwitchKeepOriginalCommandUntilAcknowledged() = runBlocking {
        repository.queueStatusChange(MIRA, CONFIRMED)
        val queued = database.outboxDao().forBooking(MIRA, account).single()
        controls.failNext("PATCH", "/admin/bookings/$MIRA/status")
        assertEquals(SyncResult.RETRY, repository.syncPendingStatusChanges(account))
        assertEquals(queued, database.outboxDao().byMutationId(queued.mutationId))
        assertEquals(1L, api.getBooking(MIRA).body()?.revision)

        sessions.signOut()
        signIn("staff2@example.test")
        assertEquals(SyncResult.SESSION_ENDED, repository.syncPendingStatusChanges(account))
        assertNull(repository.observeBooking(MIRA).first())
        assertEquals(404, api.getBooking(MIRA).code())
        assertEquals(1, attempts.size)

        signIn("staff3@example.test")
        val date = java.time.LocalDate.now(pitchClock)
        assertTrue(repository.observeDaySchedule(date, pitchClock.zone).first().visits.isEmpty())
        assertTrue(repository.observeDayCounts(date, pitchClock.zone).first().isEmpty())
        assertNull(repository.lastSuccessfulRefresh.first())

        signIn("admin@example.test")
        assertEquals(SyncResult.SESSION_ENDED, repository.syncPendingStatusChanges(account))
        assertEquals(PENDING, detail().booking.status)
        assertFalse(detail().waitingToSync)
        assertEquals(1, attempts.size)

        signIn()
        assertEquals(SyncResult.DRAINED, repository.syncPendingStatusChanges(account))
        assertEquals(listOf(queued.mutationId, queued.mutationId), attempts.map { it.mutationId })
        assertEquals(CONFIRMED, detail().booking.status)
        assertEquals(1, detail().booking.history.count { it.status == CONFIRMED })
        assertFalse(repository.hasPendingStatusChanges(account))
    }

    private fun recordingRepository() = BookingRepository(
        api, database, preferences, sessions,
        onStatusAcknowledged = { before, after -> statusEvents += before to after },
    )

    private fun openServer() {
        val saved = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        server = MockBookings(context.assets, true, saved, pitchClock)
        val client = OkHttpClient.Builder().addInterceptor(SessionAuthInterceptor(sessions))
            .addInterceptor { chain ->
                val request = chain.request()
                if (request.method == "PATCH") {
                    val buffer = Buffer()
                    request.body!!.writeTo(buffer)
                    attempts.add(Gson().fromJson(buffer.readUtf8(), StatusChangeRequest::class.java))
                }
                chain.proceed(request)
            }
            .addInterceptor(MockApiInterceptor(context, server, controls))
            .build()
        api = NetworkModule.provideApiService(NetworkModule.provideRetrofit(client))
    }

    private suspend fun signIn(email: String = "staff1@example.test") {
        assertEquals(SignInResult.SUCCESS, DefaultSessionRepository(api, sessions).signIn(email, "MockPass123!"))
    }

    private suspend fun detail() = requireNotNull(repository.observeDetail(MIRA).first())

    private suspend fun counts(): Map<BookingStatus, Int> =
        repository.observeDayCounts(LocalDate.now(pitchClock), pitchClock.zone).first()

    private companion object {
        const val MIRA = "pitch-mira"
    }
}
