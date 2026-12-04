package com.android.serveeasyops.data.remote.dto

import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingHistoryEntry
import com.android.serveeasyops.domain.model.BookingStatus
import com.google.gson.annotations.SerializedName
import java.time.Instant

data class BookingResponse(
    @SerializedName("id") val id: String?,
    @SerializedName("customer") val customer: String?,
    @SerializedName("service") val service: String?,
    @SerializedName("slot") val slot: String?,
    @SerializedName("address") val address: String?,
    @SerializedName("latitude") val latitude: Double?,
    @SerializedName("longitude") val longitude: Double?,
    @SerializedName("notes") val notes: String?,
    @SerializedName("status") val status: String?,
    @SerializedName("history") val history: List<BookingHistoryResponse?>?,
    @SerializedName("revision") val revision: Long? = null,
    @SerializedName("assigned_staff_id") val assignedStaffId: String? = null,
)

data class StatusChangeRequest(
    @SerializedName("status") val status: String,
    @SerializedName("expected_revision") val expectedRevision: Long,
    @SerializedName("mutation_id") val mutationId: String? = null,
)

data class BookingHistoryResponse(
    @SerializedName("id") val id: String?,
    @SerializedName("status") val status: String?,
    @SerializedName("timestamp") val timestamp: String?,
)

fun BookingResponse.toDomain(): Booking = toBooking(requireNotNull(history))

internal fun BookingResponse.toSummary(): Booking = toBooking(emptyList())

private fun BookingResponse.toBooking(events: List<BookingHistoryResponse?>): Booking = Booking(
    id = requireNotNull(id),
    customer = requireNotNull(customer),
    service = requireNotNull(service),
    slot = Instant.parse(requireNotNull(slot)),
    address = requireNotNull(address),
    // Keep an unmapped booking in the required REAL columns using out-of-range values.
    latitude = latitude?.takeIf { it in -90.0..90.0 } ?: 91.0,
    longitude = longitude?.takeIf { it in -180.0..180.0 } ?: 181.0,
    notes = requireNotNull(notes),
    status = BookingStatus.fromWireValue(requireNotNull(status)),
    assignedStaffId = assignedStaffId,
    history = events.map {
        val entry = requireNotNull(it)
        BookingHistoryEntry(
            id = requireNotNull(entry.id),
            status = BookingStatus.fromWireValue(requireNotNull(entry.status)),
            timestamp = Instant.parse(requireNotNull(entry.timestamp)),
        )
    },
)
