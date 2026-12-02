package com.android.serveeasyops.data.local.booking

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookingEntity::class, BookingHistoryEntity::class, BookingPageKey::class, BookingQueryEntry::class,
        PendingBookingChange::class, BookingSyncIssue::class,
    ],
    version = 3,
)
abstract class BookingDatabase : RoomDatabase() {
    abstract fun bookingDao(): BookingDao
    abstract fun outboxDao(): BookingOutboxDao
}

val BOOKING_MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE bookings ADD COLUMN revision INTEGER")
        db.execSQL("ALTER TABLE booking_history ADD COLUMN accountScope TEXT")
        db.execSQL("""
            CREATE TABLE booking_outbox (
                sequence INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                bookingId TEXT NOT NULL, accountScope TEXT NOT NULL, target TEXT NOT NULL,
                baseRevision INTEGER NOT NULL, mutationId TEXT NOT NULL,
                awaitingConflictDetail INTEGER NOT NULL DEFAULT 0,
                FOREIGN KEY(bookingId) REFERENCES bookings(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
        """.trimIndent())
        db.execSQL("CREATE INDEX index_booking_outbox_bookingId_accountScope ON booking_outbox (bookingId, accountScope)")
        db.execSQL("CREATE UNIQUE INDEX index_booking_outbox_mutationId ON booking_outbox (mutationId)")
        db.execSQL("""
            CREATE TABLE booking_sync_issues (
                bookingId TEXT NOT NULL, accountScope TEXT NOT NULL, reason TEXT NOT NULL,
                PRIMARY KEY(bookingId, accountScope),
                FOREIGN KEY(bookingId) REFERENCES bookings(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
        """.trimIndent())
    }
}

val BOOKING_MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE bookings ADD COLUMN assignedStaffId TEXT")
        db.execSQL("DELETE FROM booking_page_keys")
        // Keep parents of queued writes so the foreign key preserves their original author.
        db.execSQL("DELETE FROM bookings WHERE id NOT IN (SELECT bookingId FROM booking_outbox)")
    }
}
