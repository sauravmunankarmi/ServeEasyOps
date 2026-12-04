package com.android.serveeasyops.data.repository

import com.android.serveeasyops.domain.model.BookingStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow

interface TodayScheduleSource {
    val lastSuccessfulRefresh: Flow<Instant?>
    fun observeDayCounts(date: LocalDate, zone: ZoneId): Flow<Map<BookingStatus, Int>>
    fun observeDaySchedule(date: LocalDate, zone: ZoneId): Flow<DaySchedule>
    suspend fun refreshDay(date: LocalDate, zone: ZoneId)
}
