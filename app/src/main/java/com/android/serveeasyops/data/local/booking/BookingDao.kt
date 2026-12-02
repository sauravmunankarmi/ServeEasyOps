package com.android.serveeasyops.data.local.booking

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

private const val DAY_BOOKING_MEMBERSHIP = """
    (NOT EXISTS (SELECT 1 FROM booking_page_keys WHERE filterKey = :filterKey)
        OR EXISTS (SELECT 1 FROM booking_query_entries AS entry
            WHERE entry.filterKey = :filterKey AND entry.bookingId = b.id))
"""

private const val PROJECT_STATUS = """
    WITH projected AS (
        SELECT b.id, b.customer, b.customerSearch, b.service, b.slot, b.address,
            b.latitude, b.longitude, b.notes, b.revision, b.assignedStaffId,
            COALESCE(
                (SELECT target FROM booking_outbox WHERE bookingId = b.id AND accountScope = :accountScope
                    ORDER BY sequence DESC LIMIT 1),
                b.status
            ) AS status
        FROM bookings AS b
        WHERE (:bookingAccess = '*' OR b.assignedStaffId = :bookingAccess)
    )
"""

@Dao
interface BookingDao {
    @Upsert
    suspend fun upsertBookings(bookings: List<BookingEntity>)

    @Upsert
    suspend fun upsertHistory(history: List<BookingHistoryEntity>)

    @Query("SELECT id FROM booking_history WHERE bookingId = :id AND accountScope IS NULL")
    suspend fun serverHistoryIds(id: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertHistory(history: List<BookingHistoryEntity>)

    @Transaction
    suspend fun upsertBookingWithHistory(booking: BookingEntity, history: List<BookingHistoryEntity>) {
        require(history.all { it.bookingId == booking.id })
        upsertBookings(listOf(booking))
        upsertHistory(history)
    }

    @Transaction
    @Query("SELECT * FROM bookings WHERE id = :id")
    fun observeBooking(id: String): Flow<BookingWithHistory?>

    @Transaction
    @Query("SELECT * FROM bookings WHERE id = :id")
    fun observeSyncDetail(id: String): Flow<BookingSyncDetailRow?>

    @Query("SELECT * FROM bookings WHERE id = :id")
    suspend fun booking(id: String): BookingEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM booking_outbox WHERE bookingId = :id)")
    suspend fun hasPending(id: String): Boolean

    @Query("DELETE FROM booking_history WHERE bookingId = :id AND accountScope IS NULL")
    suspend fun deleteServerHistory(id: String)

    @Query("DELETE FROM booking_history WHERE bookingId = :id AND id = :eventId")
    suspend fun deleteHistoryEvent(id: String, eventId: String)

    @Query(PROJECT_STATUS + """
        SELECT status, COUNT(*) AS count FROM projected AS b
        WHERE slot >= :startInclusive AND slot < :endExclusive
            AND """ + DAY_BOOKING_MEMBERSHIP + """
        GROUP BY status
    """)
    fun observeStatusCounts(
        startInclusive: Long, endExclusive: Long, filterKey: String? = null, accountScope: String? = null, bookingAccess: String = "*",
    ): Flow<List<BookingStatusCount>>

    // A left join returns the completion marker even when the day has no bookings.
    @Query(PROJECT_STATUS + """
        SELECT b.*, snapshot.complete
        FROM (SELECT EXISTS (SELECT 1 FROM booking_page_keys WHERE filterKey = :filterKey) AS complete) AS snapshot
        LEFT JOIN projected AS b ON b.slot >= :startInclusive AND b.slot < :endExclusive
            AND """ + DAY_BOOKING_MEMBERSHIP + """
        ORDER BY b.slot, b.id
    """)
    fun observeDay(
        startInclusive: Long, endExclusive: Long, filterKey: String, accountScope: String? = null, bookingAccess: String = "*",
    ): Flow<List<DayBookingRow>>

    @Query(PROJECT_STATUS + """
        SELECT * FROM projected AS b
        WHERE (:status IS NULL OR b.status = :status)
            AND (:fromInclusive IS NULL OR b.slot >= :fromInclusive)
            AND (:toExclusive IS NULL OR b.slot < :toExclusive)
            AND instr(b.customerSearch, :customerQuery) > 0
            AND (
                NOT EXISTS (SELECT 1 FROM booking_page_keys WHERE filterKey = :filterKey)
                OR (:status IS NOT NULL AND EXISTS (
                    SELECT 1 FROM booking_outbox WHERE bookingId = b.id AND accountScope = :accountScope
                ))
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
        accountScope: String? = null, bookingAccess: String = "*",
    ): PagingSource<Int, BookingEntity>

    @Query("SELECT * FROM booking_page_keys WHERE filterKey = :filterKey")
    suspend fun pageKey(filterKey: String): BookingPageKey?

    @Query("SELECT filterKey FROM booking_page_keys")
    suspend fun loadedFilterKeys(): List<String>

    @Query("SELECT filterKey FROM booking_query_entries WHERE bookingId = :id")
    suspend fun filterMemberships(id: String): List<String>

    @Query("DELETE FROM booking_query_entries WHERE filterKey IN (:filterKeys) AND bookingId = :id")
    suspend fun removeMemberships(id: String, filterKeys: List<String>)

    @Upsert
    suspend fun upsertPageKey(key: BookingPageKey)

    @Upsert
    suspend fun upsertQueryEntries(entries: List<BookingQueryEntry>)

    @Query("DELETE FROM booking_query_entries WHERE filterKey = :filterKey")
    suspend fun clearQueryEntries(filterKey: String)
}

// While there is a pending command, only sync can advance the acknowledged snapshot.
internal suspend fun BookingDao.mergeSummaries(bookings: List<BookingEntity>) {
    upsertBookings(bookings.mapNotNull { incoming ->
        val saved = booking(incoming.id)
        if (saved != null && hasPending(incoming.id)) saved.copy(assignedStaffId = incoming.assignedStaffId)
        else incoming.takeIf { acceptsSnapshot(it) }
    })
}

internal suspend fun BookingDao.acceptsSnapshot(incoming: BookingEntity): Boolean {
    val savedRevision = booking(incoming.id)?.revision ?: return true
    return incoming.revision != null && incoming.revision >= savedRevision
}
