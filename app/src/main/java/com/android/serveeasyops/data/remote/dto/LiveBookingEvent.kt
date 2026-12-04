package com.android.serveeasyops.data.remote.dto

import com.android.serveeasyops.domain.model.Booking
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.Strictness

internal data class RemoteBookingSnapshot(val booking: Booking, val revision: Long)

private val gson = GsonBuilder().setStrictness(Strictness.STRICT).create()

internal fun decodeLiveBooking(payload: String): RemoteBookingSnapshot? = try {
    val event = gson.fromJson(payload, JsonObject::class.java)
    require(event.text("type") in setOf("booking_created", "booking_status_changed"))
    val eventId = event.text("event_id")
    val id = event.text("booking_id")
    val revision = event.revision()
    val status = event.text("status")
    val data = event.getAsJsonObject("booking")
    require(data.text("id") == id && data.revision() == revision && data.text("status") == status)
    for (field in listOf("customer", "service", "slot", "address")) data.text(field)
    data.text("notes", allowEmpty = true)
    for (field in listOf("latitude", "longitude")) {
        val value = data[field]
        require(value == null || value.isJsonNull || (value.isJsonPrimitive && value.asJsonPrimitive.isNumber))
    }
    for (entry in data.getAsJsonArray("history")) {
        val row = entry.asJsonObject
        for (field in listOf("id", "status", "timestamp")) row.text(field)
    }
    val snapshot = gson.fromJson(data, BookingResponse::class.java).liveSnapshot(id)
    require(snapshot.booking.history.any { it.id == eventId && it.status.toWireValue() == status })
    snapshot
} catch (_: RuntimeException) {
    null
}

internal fun BookingResponse.liveSnapshot(expectedId: String): RemoteBookingSnapshot {
    val booking = toDomain()
    require(booking.id == expectedId && booking.id.isNotBlank())
    require(listOf(booking.customer, booking.service, booking.address).none(String::isBlank))
    booking.slot.toEpochMilli()
    booking.history.forEach { it.timestamp.toEpochMilli() }
    val eventIds = booking.history.map { it.id }
    require(eventIds.none(String::isBlank) && eventIds.toSet().size == eventIds.size)
    return RemoteBookingSnapshot(booking, requireNotNull(revision).also { require(it > 0) })
}

private fun JsonObject.text(field: String, allowEmpty: Boolean = false): String =
    getAsJsonPrimitive(field).let { value ->
        require(value.isString)
        value.asString.also { require(allowEmpty || it.isNotBlank()) }
    }

private fun JsonObject.revision(): Long = getAsJsonPrimitive("revision").let { value ->
    require(value.isNumber)
    value.asString.toLong().also { require(it > 0) }
}
