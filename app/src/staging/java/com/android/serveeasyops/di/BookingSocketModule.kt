package com.android.serveeasyops.di

import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.data.remote.BookingSocketEndpoint
import com.android.serveeasyops.data.remote.BookingSocketTarget
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.HttpUrl.Companion.toHttpUrl

@Module
@InstallIn(SingletonComponent::class)
object BookingSocketModule {
    @Provides
    fun provideEndpoint(): BookingSocketEndpoint = object : BookingSocketEndpoint {
        override fun open(session: StoredSession) = BookingSocketTarget(
            BuildConfig.BASE_URL.toHttpUrl().newBuilder().encodedPath("/ws/admin/bookings").build(),
        )
    }
}
