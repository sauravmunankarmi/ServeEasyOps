package com.android.serveeasyops.data.local.booking

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert

@Entity(
    tableName = "booking_outbox",
    foreignKeys = [ForeignKey(
        entity = BookingEntity::class, parentColumns = ["id"], childColumns = ["bookingId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("bookingId", "accountScope"), Index("mutationId", unique = true)],
)
data class PendingBookingChange(
    @PrimaryKey(autoGenerate = true) val sequence: Long = 0,
    val bookingId: String,
    val accountScope: String,
    val target: String,
    val baseRevision: Long,
    val mutationId: String,
    @ColumnInfo(defaultValue = "0") val awaitingConflictDetail: Boolean = false,
) {
    val provisionalEventId get() = "local-$mutationId"
}

@Entity(
    tableName = "booking_sync_issues",
    primaryKeys = ["bookingId", "accountScope"],
    foreignKeys = [ForeignKey(
        entity = BookingEntity::class, parentColumns = ["id"], childColumns = ["bookingId"],
        onDelete = ForeignKey.CASCADE,
    )],
)
data class BookingSyncIssue(val bookingId: String, val accountScope: String, val reason: String)

@Dao
interface BookingOutboxDao {
    @Insert
    suspend fun insert(change: PendingBookingChange)

    @Query("SELECT * FROM booking_outbox WHERE mutationId = :id")
    suspend fun byMutationId(id: String): PendingBookingChange?

    @Query("SELECT * FROM booking_outbox WHERE accountScope = :accountScope ORDER BY sequence LIMIT 1")
    suspend fun next(accountScope: String): PendingBookingChange?

    @Query("SELECT * FROM booking_outbox WHERE bookingId = :id AND accountScope = :accountScope ORDER BY sequence")
    suspend fun forBooking(id: String, accountScope: String): List<PendingBookingChange>

    @Query("UPDATE booking_outbox SET baseRevision = :revision WHERE mutationId = :mutationId")
    suspend fun rebase(mutationId: String, revision: Long)

    @Query("UPDATE booking_outbox SET awaitingConflictDetail = 1 WHERE mutationId = :mutationId")
    suspend fun awaitConflictDetail(mutationId: String)

    @Query("DELETE FROM booking_outbox WHERE mutationId = :id")
    suspend fun delete(id: String)

    @Upsert
    suspend fun saveIssue(issue: BookingSyncIssue)

    @Query("DELETE FROM booking_sync_issues WHERE bookingId = :id AND accountScope = :accountScope")
    suspend fun clearIssue(id: String, accountScope: String)
}
