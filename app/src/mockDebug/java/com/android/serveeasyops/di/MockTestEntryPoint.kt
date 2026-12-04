package com.android.serveeasyops.di

import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.MockBookingSocketEndpoint
import com.android.serveeasyops.data.repository.BookingRepository
import com.android.serveeasyops.data.repository.SessionRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient

@EntryPoint
@InstallIn(SingletonComponent::class)
interface MockTestEntryPoint {
    fun bookingRepository(): BookingRepository
    fun apiService(): ApiService
    fun sessionRepository(): SessionRepository
    fun sessionManager(): SessionManager
    fun okHttpClient(): OkHttpClient
    fun mockBookingSocket(): MockBookingSocketEndpoint
}
