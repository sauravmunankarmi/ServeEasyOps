package com.android.serveeasyops.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.data.local.booking.BOOKING_MIGRATION_1_2
import com.android.serveeasyops.data.local.booking.BOOKING_MIGRATION_2_3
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
        Room.databaseBuilder(
            context,
            BookingDatabase::class.java,
            if (BuildConfig.USE_PITCH_BOOKINGS) "bookings-pitch.db" else "bookings.db",
        ).addMigrations(BOOKING_MIGRATION_1_2, BOOKING_MIGRATION_2_3).build()

    @Provides
    @Singleton
    fun provideBookingPreferences(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create {
            val name = if (BuildConfig.USE_PITCH_BOOKINGS) "booking_preferences_pitch" else "booking_preferences"
            context.preferencesDataStoreFile(name)
        }
}
