package com.android.serveeasyops.ui.screens.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.android.serveeasyops.data.repository.BookingRepository
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn

internal data class TodayCounts(val pending: Int = 0, val confirmed: Int = 0, val inProgress: Int = 0) {
    constructor(counts: Map<BookingStatus, Int>) : this(
        pending = counts[BookingStatus.PENDING] ?: 0,
        confirmed = counts[BookingStatus.CONFIRMED] ?: 0,
        inProgress = counts[BookingStatus.IN_PROGRESS] ?: 0,
    )
}

internal data class TodayUiState(
    val date: LocalDate,
    val zone: ZoneId,
    val counts: TodayCounts = TodayCounts(),
    val visits: List<Booking> = emptyList(),
    val complete: Boolean = false,
    val loading: Boolean = true,
    val failed: Boolean = false,
)

@HiltViewModel
class TodayViewModel @Inject constructor(
    private val repository: BookingRepository,
    clock: Clock,
) : ViewModel() {
    private val date = LocalDate.now(clock)
    private val zone = clock.zone
    private val refresh = MutableStateFlow(Refresh.Loading)

    internal val uiState = combine(
        repository.observeDaySchedule(date, zone),
        repository.observeDayCounts(date, zone),
        refresh,
    ) { schedule, counts, refresh ->
        // Room invalidates both observations. Publish only once they describe the same counts.
        if (schedule.visits.groupingBy { it.status }.eachCount() != counts) return@combine null
        TodayUiState(
            date = date, zone = zone, counts = TodayCounts(counts), visits = schedule.visits,
            complete = schedule.complete,
            loading = refresh == Refresh.Loading,
            failed = refresh == Refresh.Failed,
        )
    }.filterNotNull().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayUiState(date, zone))

    internal suspend fun refreshDay() {
        refresh.value = Refresh.Loading
        try {
            repository.refreshDay(date, zone)
            refresh.value = Refresh.Idle
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            refresh.value = Refresh.Failed
        }
    }

    private enum class Refresh { Loading, Idle, Failed }
}
