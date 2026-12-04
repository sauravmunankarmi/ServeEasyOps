package com.android.serveeasyops.data.local.booking

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.JsonParser
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookingMigrationTest {
    @Test
    fun versionTwoClearsUnscopedKeysAndPreservesPendingCommand() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val name = "booking-migration-${UUID.randomUUID()}"
        val schema = instrumentation.context.assets
            .open("${BookingDatabase::class.java.name}/2.json").bufferedReader().use {
                JsonParser.parseReader(it).asJsonObject.getAsJsonObject("database")
            }
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
                schema.getAsJsonArray("entities").forEach { value ->
                    val entity = value.asJsonObject
                    val table = entity["tableName"].asString
                    old.execSQL(entity["createSql"].asString.replace("\${TABLE_NAME}", table))
                    entity.getAsJsonArray("indices")?.forEach { index ->
                        old.execSQL(index.asJsonObject["createSql"].asString.replace("\${TABLE_NAME}", table))
                    }
                }
                schema.getAsJsonArray("setupQueries").forEach { old.execSQL(it.asString) }
                old.execSQL("""
                    INSERT INTO bookings VALUES
                    ('legacy', 'Mira', 'mira', 'Cleaning', 1, 'Address', 0, 0, '', 'PENDING', 1)
                """.trimIndent())
                old.execSQL("INSERT INTO booking_history VALUES ('legacy', 'created', 'PENDING', 1, NULL)")
                old.execSQL("INSERT INTO booking_page_keys VALUES ('legacy-filter', 2)")
                old.execSQL("INSERT INTO booking_query_entries VALUES ('legacy-filter', 'legacy')")
                old.execSQL("""
                    INSERT INTO booking_outbox
                    (bookingId, accountScope, target, baseRevision, mutationId)
                    VALUES ('legacy', 'staff', 'CONFIRMED', 1, 'stable-mutation')
                """.trimIndent())
                old.version = 2
            }
            fun open() = Room.databaseBuilder(context, BookingDatabase::class.java, name)
                .addMigrations(BOOKING_MIGRATION_1_2, BOOKING_MIGRATION_2_3).build()

            val command = PendingBookingChange(
                bookingId = "legacy", accountScope = "staff", target = "CONFIRMED",
                baseRevision = 1, mutationId = "stable-mutation",
            )
            val migrated = open()
            val saved = try {
                val booking = migrated.bookingDao().observeBooking("legacy").first()!!
                assertEquals("Mira", booking.booking.customer)
                assertEquals(1L, booking.booking.revision)
                assertNull(booking.booking.assignedStaffId)
                assertEquals(listOf("created"), booking.history.map { it.id })
                assertNull(migrated.bookingDao().pageKey("legacy-filter"))
                requireNotNull(migrated.outboxDao().byMutationId(command.mutationId))
            } finally {
                migrated.close()
            }
            val reopened = open()
            try {
                assertEquals(saved, reopened.outboxDao().forBooking("legacy", "staff").single())
                assertEquals(saved, reopened.outboxDao().byMutationId(command.mutationId))
                assertEquals(command.copy(sequence = saved.sequence), saved)
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
