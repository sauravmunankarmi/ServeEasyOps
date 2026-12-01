package com.android.serveeasyops.di

import com.android.serveeasyops.data.repository.BookingRepository
import com.android.serveeasyops.data.repository.SessionRepository
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.remote.ApiService
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface BookingRepositoryEntryPoint {
    fun bookingRepository(): BookingRepository
    fun apiService(): ApiService
    fun sessionRepository(): SessionRepository
    fun sessionManager(): SessionManager
}
