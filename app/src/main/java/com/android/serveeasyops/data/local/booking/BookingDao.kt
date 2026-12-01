package com.android.serveeasyops.data.local.booking

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface BookingDao {
    @Upsert
    suspend fun upsertBookings(bookings: List<BookingEntity>)

    @Upsert
    suspend fun upsertHistory(history: List<BookingHistoryEntity>)

    @Transaction
    suspend fun upsertBookingWithHistory(booking: BookingEntity, history: List<BookingHistoryEntity>) {
        require(history.all { it.bookingId == booking.id })
        upsertBookings(listOf(booking))
        upsertHistory(history)
    }

    @Transaction
    @Query("SELECT * FROM bookings WHERE id = :id")
    fun observeBooking(id: String): Flow<BookingWithHistory?>

    @Query("""
        SELECT status, COUNT(*) AS count FROM bookings
        WHERE slot >= :startInclusive AND slot < :endExclusive
        GROUP BY status
    """)
    fun observeStatusCounts(startInclusive: Long, endExclusive: Long): Flow<List<BookingStatusCount>>

    @Query("""
        SELECT * FROM bookings AS b
        WHERE (:status IS NULL OR b.status = :status)
            AND (:fromInclusive IS NULL OR b.slot >= :fromInclusive)
            AND (:toExclusive IS NULL OR b.slot < :toExclusive)
            AND instr(b.customerSearch, :customerQuery) > 0
            AND (
                NOT EXISTS (SELECT 1 FROM booking_page_keys WHERE filterKey = :filterKey)
                OR EXISTS (
                    SELECT 1 FROM booking_query_entries AS entry
                    WHERE entry.filterKey = :filterKey AND entry.bookingId = b.id
                )
            )
        ORDER BY b.slot, b.id
    """)
    fun pagingSource(
        filterKey: String,
        status: String?,
        fromInclusive: Long?,
        toExclusive: Long?,
        customerQuery: String,
    ): PagingSource<Int, BookingEntity>

    @Query("SELECT * FROM booking_page_keys WHERE filterKey = :filterKey")
    suspend fun pageKey(filterKey: String): BookingPageKey?

    @Upsert
    suspend fun upsertPageKey(key: BookingPageKey)

    @Upsert
    suspend fun upsertQueryEntries(entries: List<BookingQueryEntry>)

    @Query("DELETE FROM booking_query_entries WHERE filterKey = :filterKey")
    suspend fun clearQueryEntries(filterKey: String)
}
