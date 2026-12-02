package com.android.serveeasyops.domain.model

import java.time.Instant

data class BookingHistoryEntry(
    val id: String,
    val status: BookingStatus,
    val timestamp: Instant,
)

data class Booking(
    val id: String,
    val customer: String,
    val service: String,
    val slot: Instant,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val notes: String,
    val status: BookingStatus,
    val history: List<BookingHistoryEntry>,
    val assignedStaffId: String? = null,
) {
    val hasMapCoordinates: Boolean
        get() = latitude in -90.0..90.0 && longitude in -180.0..180.0

    fun transition(entry: BookingHistoryEntry): Booking? {
        if (!status.canTransitionTo(entry.status)) return null
        return copy(status = entry.status, history = history + entry)
    }
}
