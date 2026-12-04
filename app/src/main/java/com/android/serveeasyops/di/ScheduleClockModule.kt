package com.android.serveeasyops.di

import com.android.serveeasyops.BuildConfig
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

internal val pitchClock: Clock = Clock.fixed(Instant.parse("2026-12-02T04:00:00Z"), ZoneId.of("Asia/Kathmandu"))

@Module
@InstallIn(SingletonComponent::class)
object ScheduleClockModule {
    @Provides
    fun provideClock(): Clock = if (BuildConfig.USE_PITCH_BOOKINGS) pitchClock else Clock.systemDefaultZone()
}
