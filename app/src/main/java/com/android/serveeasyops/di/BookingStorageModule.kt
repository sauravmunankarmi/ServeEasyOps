package com.android.serveeasyops.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.android.serveeasyops.data.local.booking.BookingDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object BookingStorageModule {
    @Provides
    @Singleton
    fun provideBookingDatabase(@ApplicationContext context: Context): BookingDatabase =
        Room.databaseBuilder(context, BookingDatabase::class.java, "bookings.db").build()

    @Provides
    @Singleton
    fun provideBookingPreferences(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("booking_preferences") }
}
