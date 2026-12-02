package com.android.serveeasyops.ui.screens.schedule

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import com.android.serveeasyops.data.repository.BookingRepository
import com.android.serveeasyops.domain.model.BookingFilters
import com.android.serveeasyops.domain.model.BookingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.Serializable
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest

internal data class ScheduleQuery(
    val customer: String = "", val status: BookingStatus? = null,
    val start: LocalDate? = null, val end: LocalDate? = null,
) : Serializable {
    init { require((start == null && end == null) || (start != null && end != null && start <= end)) }

    fun filters(zone: ZoneId) = BookingFilters(
        status, start?.atStartOfDay(zone)?.toInstant(), end?.plusDays(1)?.atStartOfDay(zone)?.toInstant(), customer,
    )
}

@HiltViewModel
class AllBookingsViewModel @Inject constructor(
    private val savedState: SavedStateHandle, repository: BookingRepository, clock: Clock,
) : ViewModel() {
    internal val query = savedState.getStateFlow("schedule_query", ScheduleQuery())
    @OptIn(ExperimentalCoroutinesApi::class)
    internal val bookings = query.flatMapLatest { repository.pagedBookings(it.filters(clock.zone)) }.cachedIn(viewModelScope)

    internal fun setQuery(query: ScheduleQuery) { savedState["schedule_query"] = query }
}
