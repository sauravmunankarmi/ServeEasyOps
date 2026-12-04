package com.android.serveeasyops.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.data.local.BookingPreferences
import com.android.serveeasyops.data.local.booking.BookingDatabase
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.RequiresSession
import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.data.remote.dto.BookingPageResponse
import com.android.serveeasyops.di.MockTestEntryPoint
import com.android.serveeasyops.di.pitchClock
import com.android.serveeasyops.domain.model.BookingStatus
import dagger.hilt.android.EntryPointAccessors
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.Response

@RunWith(AndroidJUnit4::class)
class PitchDaySyncTest {
    @Test
    fun emptyCachePublishesOnlyAfterBothPagesAndReopensWithTheCompleteDay() = runBlocking<Unit> {
        assumeTrue(BuildConfig.USE_PITCH_BOOKINGS)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val graph = EntryPointAccessors.fromApplication(context, MockTestEntryPoint::class.java)
        val sessions = graph.sessionRepository()
        val name = "pitch-test-${UUID.randomUUID()}.db"
        val preferencesFile = context.cacheDir.resolve("$name.preferences_pb")
        val preferencesJob = SupervisorJob()
        val preferences = BookingPreferences(
            PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + preferencesJob)) {
                preferencesFile
            },
        )
        val date = LocalDate.now(pitchClock)
        val zone = pitchClock.zone
        val pages = mutableListOf<Int>()
        val remote = graph.apiService()
        lateinit var repository: BookingRepository
        val api = object : ApiService by remote {
            override suspend fun getBookings(
                page: Int, status: String?, from: String?, to: String?, customerQuery: String?,
                requiresSession: RequiresSession,
                expectedSession: StoredSession?,
            ): Response<BookingPageResponse> {
                pages += page
                if (page == 2) {
                    val partial = repository.observeDaySchedule(date, zone).first()
                    assertFalse(partial.complete)
                    assertTrue(partial.visits.isEmpty())
                }
                return remote.getBookings(page, status, from, to, customerQuery, requiresSession, expectedSession)
            }
        }
        val expected = listOf("pitch-nisha", "pitch-mira", "pitch-asha", "pitch-rohan")
        val counts = mapOf(BookingStatus.PENDING to 2, BookingStatus.CONFIRMED to 1, BookingStatus.IN_PROGRESS to 1)
        try {
            assertEquals(SignInResult.SUCCESS, sessions.signIn("admin@example.test", "MockPass123!"))
            withDatabase(name) { database ->
                repository = BookingRepository(api, database, preferences)
                assertFalse(repository.observeDaySchedule(date, zone).first().complete)
                repository.refreshDay(date, zone)
                assertEquals(listOf(1, 2), pages)
                val complete = repository.observeDaySchedule(date, zone).first()
                assertTrue(complete.complete)
                assertEquals(expected, complete.visits.map { it.id })
                assertEquals(counts, repository.observeDayCounts(date, zone).first())
            }
            withDatabase(name) { database ->
                val offlineApi = object : ApiService by remote {
                    override suspend fun getBookings(
                        page: Int, status: String?, from: String?, to: String?, customerQuery: String?,
                        requiresSession: RequiresSession,
                        expectedSession: StoredSession?,
                    ): Response<BookingPageResponse> = throw IOException("Offline")
                }
                val reopened = BookingRepository(offlineApi, database, preferences)
                val cached = reopened.observeDaySchedule(date, zone).first()
                assertTrue(cached.complete)
                assertEquals(expected, cached.visits.map { it.id })
                assertEquals(counts, reopened.observeDayCounts(date, zone).first())
                assertTrue(runCatching { reopened.refreshDay(date, zone) }.exceptionOrNull() is IOException)
                assertEquals(cached, reopened.observeDaySchedule(date, zone).first())
            }
        } finally {
            preferencesJob.cancelAndJoin()
            preferencesFile.delete()
            context.deleteDatabase(name)
            sessions.signOut()
        }
    }

    private suspend fun withDatabase(name: String, block: suspend (BookingDatabase) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.databaseBuilder(context, BookingDatabase::class.java, name).build()
        try {
            block(database)
        } finally {
            database.close()
        }
    }
}
