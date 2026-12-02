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
    val lastSuccessfulRefresh = lastSuccessfulRefresh(null)
    fun lastSuccessfulRefresh(account: String?) = store.data.map { it[refreshKey(account)]?.let(Instant::ofEpochMilli) }
    val compactBookingRows = store.data.map { it[COMPACT_ROWS] ?: false }

    suspend fun recordSuccessfulRefresh(at: Instant, account: String? = null) {
        store.edit { it[refreshKey(account)] = at.toEpochMilli() }
    }

    suspend fun setCompactBookingRows(enabled: Boolean) {
        store.edit { it[COMPACT_ROWS] = enabled }
    }

    private fun refreshKey(account: String?) =
        account?.let { longPreferencesKey("booking_last_refresh_$it") } ?: LAST_REFRESH

    private companion object {
        val LAST_REFRESH = longPreferencesKey("booking_last_refresh")
        val COMPACT_ROWS = booleanPreferencesKey("compact_booking_rows")
    }
}
