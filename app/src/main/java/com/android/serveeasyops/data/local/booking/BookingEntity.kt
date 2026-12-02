package com.android.serveeasyops.data.local.booking

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingHistoryEntry
import com.android.serveeasyops.domain.model.BookingStatus
import java.time.Instant

@Entity(tableName = "bookings", indices = [Index(value = ["slot", "id"])])
data class BookingEntity(
    @PrimaryKey val id: String,
    val customer: String,
    val customerSearch: String,
    val service: String,
    val slot: Long,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val notes: String,
    val status: String,
    val revision: Long? = null,
    val assignedStaffId: String? = null,
) {
    fun toDomain(history: List<BookingHistoryEntry> = emptyList()): Booking = Booking(
        id, customer, service, Instant.ofEpochMilli(slot), address, latitude, longitude, notes,
        BookingStatus.fromWireValue(status), history, assignedStaffId,
    )
}

fun Booking.toEntity(revision: Long? = null) = BookingEntity(
    id, customer, customer.lowercase(), service, slot.toEpochMilli(), address, latitude, longitude,
    notes, status.toWireValue(), revision, assignedStaffId,
)
