package com.android.serveeasyops.data.push

import com.android.serveeasyops.domain.model.BookingStatus

internal enum class BookingPushType(val wire: String, val status: BookingStatus) {
    NEW("booking_created", BookingStatus.PENDING),
    CANCELLED("booking_cancelled_by_customer", BookingStatus.CANCELLED),
}

internal data class BookingPush(
    val type: BookingPushType,
    val id: String,
    val eventId: String,
    val revision: Long,
    val recipient: String,
) {
    fun fields() = mapOf(
        "type" to type.wire, "booking_id" to id, "event_id" to eventId,
        "revision" to revision.toString(), "recipient_user_id" to recipient,
    )

    companion object {
        private val identifier = Regex("[A-Za-z0-9_-]{1,128}")
        fun validId(value: String) = identifier.matches(value)

        fun decode(data: Map<String, String>): BookingPush? {
            val type = BookingPushType.entries.firstOrNull { it.wire == data["type"] } ?: return null
            val id = data["booking_id"]?.takeIf(::validId) ?: return null
            val event = data["event_id"]?.takeIf(::validId) ?: return null
            val revision = data["revision"]?.toLongOrNull()?.takeIf { it > 0 } ?: return null
            val recipient = data["recipient_user_id"]?.takeIf(::validId) ?: return null
            return BookingPush(type, id, event, revision, recipient)
        }
    }
}
