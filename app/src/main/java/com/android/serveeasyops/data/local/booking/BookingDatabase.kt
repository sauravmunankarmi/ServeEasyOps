package com.android.serveeasyops.data.local.booking

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [BookingEntity::class, BookingHistoryEntity::class, BookingPageKey::class, BookingQueryEntry::class],
    version = 1,
)
abstract class BookingDatabase : RoomDatabase() {
    abstract fun bookingDao(): BookingDao
}
