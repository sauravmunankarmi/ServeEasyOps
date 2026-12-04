package com.android.serveeasyops.ui.screens.schedule

import androidx.lifecycle.viewModelScope
import com.android.serveeasyops.data.remote.dto.BookingResponse
import com.android.serveeasyops.data.remote.dto.toDomain
import com.android.serveeasyops.data.repository.DaySchedule
import com.android.serveeasyops.data.repository.TodayScheduleSource
import com.android.serveeasyops.domain.model.BookingStatus.PENDING
import com.google.gson.Gson
import com.google.gson.JsonParser
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TodayLiveUpdatesTest {
    @Test
    fun collectorSeesInitialThenLiveVisitAndStopsAfterCancellation() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val gson = Gson()
        val rows = JsonParser.parseString(fixture("bookings-pitch.json")).asJsonArray
        val mira = gson.fromJson(rows.first { it.asJsonObject["id"].asString == "pitch-mira" },
            BookingResponse::class.java).toDomain()
        val sana = gson.fromJson(fixture("booking-live-sana.json"), BookingResponse::class.java).toDomain()
        val visits = MutableStateFlow(DaySchedule(true, listOf(mira)))
        val counts = MutableStateFlow(mapOf(PENDING to 1))
        var collectionStopped = false
        val source = object : TodayScheduleSource {
            override val lastSuccessfulRefresh = MutableStateFlow<Instant?>(null)
            override fun observeDayCounts(date: LocalDate, zone: ZoneId) = counts
            override fun observeDaySchedule(date: LocalDate, zone: ZoneId) =
                visits.onCompletion { collectionStopped = true }
            override suspend fun refreshDay(date: LocalDate, zone: ZoneId) = Unit
        }
        val clock = Clock.fixed(Instant.parse("2026-12-02T04:00:00Z"), ZoneId.of("Asia/Kathmandu"))
        val viewModel = TodayViewModel(source, clock)
        try {
            val observed = mutableListOf<TodayUiState>()
            val collector = backgroundScope.launch { viewModel.uiState.collect { observed += it } }
            runCurrent()
            visits.value = DaySchedule(true, listOf(mira, sana))
            counts.value = mapOf(PENDING to 2)
            runCurrent()

            assertEquals(listOf(emptyList(), listOf(mira.id), listOf(mira.id, sana.id)),
                observed.map { state -> state.visits.map { it.id } }.distinct())
            assertEquals(2, observed.last().counts.pending)

            collector.cancelAndJoin()
            advanceTimeBy(5_001)
            assertTrue(collectionStopped)
        } finally {
            viewModel.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    private fun fixture(name: String) = checkNotNull(javaClass.classLoader?.getResourceAsStream(name))
        .bufferedReader().use { it.readText() }
}
