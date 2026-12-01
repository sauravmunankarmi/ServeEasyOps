package com.android.serveeasyops.di

import com.android.serveeasyops.data.repository.BookingRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface BookingRepositoryEntryPoint {
    fun bookingRepository(): BookingRepository
}
