package com.android.serveeasyops.data.local.booking

import androidx.room.Embedded
import androidx.room.Relation
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingHistoryEntry
import com.android.serveeasyops.domain.model.BookingStatus
import java.time.Instant

data class BookingWithHistory(
    @Embedded val booking: BookingEntity,
    @Relation(parentColumn = "id", entityColumn = "bookingId")
    val history: List<BookingHistoryEntity>,
) {
    fun toDomain(): Booking = booking.toDomain(
        history.sortedWith(compareBy({ it.timestamp }, { it.id })).map {
            BookingHistoryEntry(it.id, BookingStatus.fromWireValue(it.status), Instant.ofEpochMilli(it.timestamp))
        },
    )
}

data class BookingStatusCount(val status: String, val count: Int)

data class DayBookingRow(val complete: Boolean, @Embedded val booking: BookingEntity?)
