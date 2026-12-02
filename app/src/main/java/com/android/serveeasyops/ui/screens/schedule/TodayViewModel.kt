package com.android.serveeasyops.ui.screens.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.android.serveeasyops.data.repository.BookingRepository
import com.android.serveeasyops.data.repository.TodayScheduleSource
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

internal data class TodayCounts(val pending: Int = 0, val confirmed: Int = 0, val inProgress: Int = 0) {
    constructor(counts: Map<BookingStatus, Int>) : this(
        counts[BookingStatus.PENDING] ?: 0, counts[BookingStatus.CONFIRMED] ?: 0, counts[BookingStatus.IN_PROGRESS] ?: 0,
    )
}

internal data class TodayUiState(
    val date: LocalDate, val zone: ZoneId,
    val counts: TodayCounts = TodayCounts(), val visits: List<Booking> = emptyList(),
    val nextVisit: Booking? = null, val lastSync: Instant? = null,
    val complete: Boolean = false, val loading: Boolean = true, val failed: Boolean = false,
)

internal fun nextVisit(visits: List<Booking>, now: Instant): Booking? = visits.asSequence()
    .filter { it.slot >= now && (it.status == BookingStatus.PENDING || it.status == BookingStatus.CONFIRMED) }
    .minWithOrNull(compareBy({ it.slot }, { it.id }))

@HiltViewModel
class TodayViewModel internal constructor(
    private val repository: TodayScheduleSource, private val clock: Clock,
) : ViewModel() {
    @Inject constructor(repository: BookingRepository, clock: Clock) : this(repository as TodayScheduleSource, clock)
    private enum class Refresh { Loading, Idle, Failed }
    private val refresh = MutableStateFlow(Refresh.Loading)
    private var refreshJob: Job? = null
    private var refreshingDate: LocalDate? = null
    private val ticks = flow {
        while (true) {
            emit(clock.instant())
            delay(1000L)
        }
    }.shareIn(viewModelScope, SharingStarted.WhileSubscribed(), replay = 1)

    @OptIn(ExperimentalCoroutinesApi::class)
    internal val uiState = ticks.map { it.atZone(clock.zone).toLocalDate() }.distinctUntilChanged().flatMapLatest { day ->
        combine(repository.observeDaySchedule(day, clock.zone), repository.observeDayCounts(day, clock.zone),
            refresh, repository.lastSuccessfulRefresh, ticks) { schedule, counts, sync, lastSync, now ->
            if (schedule.visits.groupingBy { it.status }.eachCount() != counts) return@combine null
            TodayUiState(day, clock.zone, TodayCounts(counts), schedule.visits,
                nextVisit(schedule.visits, now).takeIf { schedule.complete }, lastSync,
                schedule.complete, sync == Refresh.Loading, sync == Refresh.Failed)
        }.filterNotNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TodayUiState(LocalDate.now(clock), clock.zone))

    internal fun refreshDay() {
        val day = LocalDate.now(clock)
        if (refreshJob?.isActive == true && refreshingDate == day) return
        refreshJob?.cancel()
        refreshingDate = day
        refreshJob = viewModelScope.launch {
            refresh.value = Refresh.Loading
            try {
                repository.refreshDay(day, clock.zone)
                refresh.value = Refresh.Idle
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                refresh.value = Refresh.Failed
            }
        }
    }
}
