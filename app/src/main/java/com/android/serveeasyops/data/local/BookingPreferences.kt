package com.android.serveeasyops.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.map

class BookingPreferences @Inject constructor(private val store: DataStore<Preferences>) {
    val lastSuccessfulRefresh = store.data.map { it[LAST_REFRESH]?.let(Instant::ofEpochMilli) }
    val compactBookingRows = store.data.map { it[COMPACT_ROWS] ?: false }

    suspend fun recordSuccessfulRefresh(at: Instant) {
        store.edit { it[LAST_REFRESH] = at.toEpochMilli() }
    }

    suspend fun setCompactBookingRows(enabled: Boolean) {
        store.edit { it[COMPACT_ROWS] = enabled }
    }

    private companion object {
        val LAST_REFRESH = longPreferencesKey("booking_last_refresh")
        val COMPACT_ROWS = booleanPreferencesKey("compact_booking_rows")
    }
}
