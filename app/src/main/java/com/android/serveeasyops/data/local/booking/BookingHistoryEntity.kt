package com.android.serveeasyops.data.local.booking

import androidx.room.Entity
import androidx.room.ForeignKey
import com.android.serveeasyops.domain.model.BookingHistoryEntry

@Entity(
    tableName = "booking_history",
    primaryKeys = ["bookingId", "id"],
    foreignKeys = [ForeignKey(
        entity = BookingEntity::class,
        parentColumns = ["id"],
        childColumns = ["bookingId"],
        onDelete = ForeignKey.CASCADE,
    )],
)
data class BookingHistoryEntity(
    val bookingId: String,
    val id: String,
    val status: String,
    val timestamp: Long,
    val accountScope: String? = null,
)

fun BookingHistoryEntry.toEntity(bookingId: String) =
    BookingHistoryEntity(bookingId, id, status.toWireValue(), timestamp.toEpochMilli())
