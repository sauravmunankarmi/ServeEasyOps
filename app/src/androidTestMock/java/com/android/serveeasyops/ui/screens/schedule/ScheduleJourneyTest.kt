package com.android.serveeasyops.ui.screens.schedule

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.android.serveeasyops.data.local.BookingPreferences
import com.android.serveeasyops.data.local.MemorySessionStorage
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.local.booking.BookingDatabase
import com.android.serveeasyops.data.remote.MockApiInterceptor
import com.android.serveeasyops.data.remote.MockBookings
import com.android.serveeasyops.data.remote.MockNetworkControls
import com.android.serveeasyops.data.remote.SessionAuthInterceptor
import com.android.serveeasyops.data.remote.dto.StatusChangeRequest
import com.android.serveeasyops.data.repository.BookingRepository
import com.android.serveeasyops.data.repository.DefaultSessionRepository
import com.android.serveeasyops.data.repository.SignInResult
import com.android.serveeasyops.di.NetworkModule
import com.android.serveeasyops.di.pitchClock
import com.android.serveeasyops.domain.model.BookingStatus
import com.android.serveeasyops.ui.screens.detail.BookingDetailViewModel
import com.android.serveeasyops.ui.theme.ServeEasyOpsTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import org.junit.*
import java.util.UUID

class ScheduleJourneyTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "journey-" + UUID.randomUUID()
    private val storage by lazy { context.getSharedPreferences(name, Context.MODE_PRIVATE) }
    private val prefsFile by lazy { context.cacheDir.resolve("$name.preferences_pb") }
    private val prefsJob = SupervisorJob()
    private val db by lazy { Room.inMemoryDatabaseBuilder(context, BookingDatabase::class.java).build() }
    private val sessions = SessionManager(MemorySessionStorage())
    private val controls = MockNetworkControls()
    private val server by lazy { MockBookings(context.assets, true, storage, pitchClock) }
    @Volatile private var autoSync = true
    @Volatile private var failPage: Int? = null
    @Volatile private var failDetail = false
    private val api by lazy {
        val client = OkHttpClient.Builder().addInterceptor(SessionAuthInterceptor(sessions)).addInterceptor { chain ->
            val url = chain.request().url
            if (failDetail && url.pathSegments.size == 3 && url.pathSegments.take(2) == listOf("admin", "bookings")) {
                throw java.io.IOException("Simulated detail failure")
            }
            if (failPage != null && url.queryParameter("page")?.toIntOrNull() == failPage) {
                throw java.io.IOException("Simulated page failure")
            }
            chain.proceed(chain.request())
        }.addInterceptor(MockApiInterceptor(context, server, controls)).build()
        NetworkModule.provideApiService(NetworkModule.provideRetrofit(client))
    }
    private val repository: BookingRepository by lazy {
        val prefs = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + prefsJob)) { prefsFile }
        BookingRepository(api, db, BookingPreferences(prefs), sessions) { account ->
            if (autoSync) CoroutineScope(Dispatchers.IO + prefsJob).launch {
                repository.syncPendingStatusChanges(account)
            }
        }
    }
    private val today by lazy { TodayViewModel(repository, pitchClock) }
    private val all by lazy { AllBookingsViewModel(SavedStateHandle(), repository, pitchClock) }
    private val detail by lazy { BookingDetailViewModel(repository) }

    @After fun close() {
        today.viewModelScope.cancel()
        all.viewModelScope.cancel()
        detail.viewModelScope.cancel()
        runBlocking { prefsJob.cancelAndJoin() }
        sessions.signOut()
        db.close()
        prefsFile.delete()
        context.deleteSharedPreferences(name)
    }

    private fun signIn() = runBlocking {
        Assert.assertEquals(
            SignInResult.SUCCESS,
            DefaultSessionRepository(api, sessions).signIn("staff@example.test", "MockPass123!"),
        )
    }

    private fun schedule(waitForVisits: Boolean = true) {
        signIn()
        compose.setContent {
            ServeEasyOpsTheme {
                Surface(color = MaterialTheme.colorScheme.background) { ScheduleRoute(today, all, detail) {} }
            }
        }
        if (waitForVisits) await(hasText("NEXT VISIT"))
    }

    private fun await(matcher: SemanticsMatcher) {
        compose.waitUntil(15000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun todayRowConfirmUpdatesSheetHistoryAndCountsAndBackReturnsToToday() {
        schedule()
        val mira = hasText("Mira Shrestha") and hasClickAction() and hasText("Pending")
        compose.onNode(mira).performScrollTo().performClick()
        await(hasText("Confirm booking") and isEnabled())
        compose.onNodeWithText("18 Lazimpat Road, Kathmandu").assertIsDisplayed()
        Assert.assertEquals("pitch-mira", detail.request.value.id)
        compose.onNodeWithText("Cancel booking").performScrollTo().performClick()
        compose.onNodeWithText("Keep booking").performClick()
        compose.onNodeWithText("Confirm booking").performScrollTo().performClick()
        await(hasText("Start visit") and isEnabled())
        compose.onAllNodesWithText("Confirmed").onFirst().assertIsDisplayed()
        compose.waitUntil(10000) {
            runBlocking { repository.observeDetail("pitch-mira").first()?.waitingToSync == false }
        }
        val cached = runBlocking { repository.observeBooking("pitch-mira").first() }!!
        Assert.assertEquals(BookingStatus.CONFIRMED, cached.status)
        Assert.assertEquals(1, cached.history.count { it.status == BookingStatus.CONFIRMED })
        androidx.test.espresso.Espresso.pressBack()
        await(hasText("NEXT VISIT"))
        compose.onNode(hasText("1") and hasText("Pending")).assertIsDisplayed()
        compose.onNode(hasText("2") and hasText("Confirmed")).assertIsDisplayed()
        compose.onNode(hasText("Mira Shrestha") and hasText("Confirmed")).performScrollTo().assertIsDisplayed()
    }

    @Test fun startAndCompleteRemoveActionsAndCancellationRequiresConfirmation() {
        schedule()
        compose.onNodeWithText("Asha Sharma").performScrollTo().performClick()
        await(hasText("Start visit") and isEnabled())
        compose.onNodeWithText("Start visit").performScrollTo().performClick()
        await(hasText("Complete visit") and isEnabled())
        compose.onNodeWithText("Cancel booking").assertDoesNotExist()
        compose.onNodeWithText("Complete visit").performScrollTo().performClick()
        await(hasText("Completed"))
        compose.onNodeWithText("Complete visit").assertDoesNotExist()
        compose.onNodeWithContentDescription("Close").performClick()

        compose.onNodeWithText("Rohan Thapa").performScrollTo().performClick()
        await(hasText("Confirm booking") and isEnabled())
        compose.onNodeWithText("Cancel booking").performScrollTo().performClick()
        val confirmation = isDialog() and hasAnyDescendant(hasText("Keep booking"))
        compose.onNode(hasText("Cancel booking") and hasAnyAncestor(confirmation)).performClick()
        await(hasText("Cancelled"))
        compose.onNodeWithText("Confirm booking").assertDoesNotExist()
        compose.onNodeWithText("Cancel booking").assertDoesNotExist()
    }

    @Test fun pendingCountOpensOneDayAndSearchClearsBackToBothRows() {
        schedule()
        compose.onNode(hasText("2") and hasText("Pending")).performClick()
        await(hasText("Rohan Thapa"))
        compose.onNodeWithText("Mira Shrestha").assertExists()
        compose.onNodeWithText("Bikash Rai").assertDoesNotExist()
        compose.onNodeWithText("2 Dec").assertIsDisplayed()
        compose.onNodeWithText("Search by customer").performTextInput("mIr")
        compose.waitUntil(10000) { compose.onAllNodesWithText("Rohan Thapa").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Mira Shrestha").assertExists()
        compose.onNodeWithContentDescription("Clear search").performClick()
        await(hasText("Rohan Thapa"))
        compose.onNodeWithText("2 Dec").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("2 Dec").assertIsDisplayed()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        await(hasText("NEXT VISIT"))
    }

    @Test fun initialAndCachedDayFailuresRecoverWithoutLosingTheLastSync() {
        failPage = 1
        schedule(waitForVisits = false)
        await(hasText("Couldn’t load bookings"))
        failPage = null
        compose.onNodeWithText("Retry").performClick()
        await(hasText("NEXT VISIT"))
        val sync = today.uiState.value.lastSync
        val ids = today.uiState.value.visits.map { it.id }
        Assert.assertNotNull(sync)
        failPage = 1
        compose.onNode(hasScrollToIndexAction()).performTouchInput { swipeDown() }
        await(hasText("Couldn’t refresh"))
        Assert.assertEquals(sync, today.uiState.value.lastSync)
        Assert.assertEquals(ids, today.uiState.value.visits.map { it.id })
        failPage = null
        compose.onNodeWithText("Retry").performClick()
        compose.waitUntil(10000) { today.uiState.value.lastSync != sync }
    }

    @Test fun allBookingsRetriesAppendAndClearsAnEmptySearch() {
        schedule()
        failPage = 2
        compose.onNodeWithText("All bookings").performClick()
        await(hasText("Retry"))
        compose.onNodeWithText("Nisha Karki").assertIsDisplayed()
        failPage = null
        compose.onNodeWithText("Retry").performScrollTo().performClick()
        await(hasText("Bikash Rai"))
        compose.onNodeWithText("Bikash Rai").performScrollTo().performClick()
        await(hasText("No arrival notes"))
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        compose.onNodeWithText("Search by customer").performTextInput("no such customer")
        await(hasText("No matching bookings"))
        compose.onNodeWithText("Clear search and filters").performClick()
        await(hasText("Nisha Karki"))
    }

    @Test fun cachedDetailRemainsReadableAndActionsWorkOffline() {
        schedule()
        failDetail = true
        compose.onNodeWithText("NEXT VISIT").performClick()
        await(hasText("Couldn’t load booking details"))
        compose.onNodeWithText("18 Lazimpat Road, Kathmandu").assertIsDisplayed()
        compose.onNodeWithText("Confirm booking").assertIsEnabled()
        failDetail = false
        compose.onNodeWithText("Retry").performClick()
        await(hasText("Confirm booking") and isEnabled())
    }

    @Test fun pendingLabelSurvivesReopeningAndBelongsToOneBooking() {
        schedule()
        autoSync = false
        controls.offline = true
        compose.onNodeWithText("NEXT VISIT").performClick()
        await(hasText("Confirm booking") and isEnabled())
        compose.onNodeWithText("Confirm booking").performScrollTo().performClick()
        await(hasText("Waiting to sync"))
        compose.onNodeWithContentDescription("Close").performClick()
        await(hasText("NEXT VISIT"))
        compose.onNode(hasText("1") and hasText("Pending")).assertIsDisplayed()
        compose.onNode(hasText("2") and hasText("Confirmed")).assertIsDisplayed()
        compose.onNode(hasText("1") and hasText("In progress")).assertIsDisplayed()
        compose.onNode(hasText("Mira Shrestha") and hasText("Confirmed")).performScrollTo().performClick()
        await(hasText("Waiting to sync"))
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithText("Asha Sharma").performScrollTo().performClick()
        await(hasText("Start visit") and isEnabled())
        compose.onNodeWithText("Waiting to sync").assertDoesNotExist()
    }

    @Test fun customerCancellationReplacesTheOptimisticStatusAndExplainsWhy() {
        schedule()
        autoSync = false
        controls.offline = true
        compose.onNodeWithText("NEXT VISIT").performClick()
        await(hasText("Confirm booking") and isEnabled())
        compose.onNodeWithText("Confirm booking").performScrollTo().performClick()
        await(hasText("Waiting to sync"))
        Assert.assertTrue(server.cancelAsCustomer("pitch-mira"))
        controls.reset()
        runBlocking { repository.syncPendingStatusChanges(checkNotNull(sessions.activeSession.value?.accountScope)) }

        val reason = "Your confirmation couldn't sync. The customer cancelled this visit."
        await(hasText(reason))
        compose.onNodeWithText("Waiting to sync").assertDoesNotExist()
        compose.onNodeWithContentDescription("Close").performClick()
        await(hasText("NEXT VISIT"))
        compose.onNode(hasText("1") and hasText("Pending")).assertIsDisplayed()
        compose.onNode(hasText("1") and hasText("Confirmed")).assertIsDisplayed()
        compose.onNode(hasText("1") and hasText("In progress")).assertIsDisplayed()
        compose.onNode(hasText("Mira Shrestha") and hasText("Cancelled")).performScrollTo().performClick()
        await(hasText(reason))
        compose.onNodeWithText(reason).assertIsDisplayed()
    }

    @Test fun missingDetailReturnsToSchedule() {
        var closed = false
        signIn()
        compose.setContent {
            ServeEasyOpsTheme {
                com.android.serveeasyops.ui.screens.detail.BookingDetailRoute("missing", pitchClock.zone, detail) { closed = true }
            }
        }
        await(hasText("Booking unavailable"))
        compose.onNodeWithText("Back to schedule").performClick()
        compose.runOnIdle { Assert.assertTrue(closed) }
    }

    @Test fun statusPatchIsAuthenticatedRevisionCheckedAndVisibleInListAndDetail() = runBlocking<Unit> {
        val id = "pitch-mira"
        val change = StatusChangeRequest("CONFIRMED", 1)
        Assert.assertEquals(401, api.changeStatus(id, change).code())
        signIn()
        Assert.assertEquals(404, api.changeStatus("missing", change).code())
        Assert.assertEquals(409, api.changeStatus(id, StatusChangeRequest("COMPLETED", 1)).code())
        val updated = requireNotNull(api.changeStatus(id, change).body())
        Assert.assertEquals(409, api.changeStatus(id, change).code())
        Assert.assertEquals(2L, updated.revision)
        Assert.assertEquals(updated, api.getBooking(id).body())
        Assert.assertEquals(2, updated.history?.size)
        val listed = api.getBookings(1, status = "CONFIRMED", customerQuery = "mira").body()!!.items!!.single()!!
        Assert.assertEquals(updated.status, listed.status)
        Assert.assertEquals(updated.revision, listed.revision)
    }
}
