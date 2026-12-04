package com.android.serveeasyops.data.pagination

import com.android.serveeasyops.data.local.booking.BookingEntity
import com.android.serveeasyops.domain.model.BookingFilters
import java.time.Instant
import com.android.serveeasyops.data.local.StoredSession

internal class BookingPageQuery(filters: BookingFilters, owner: StoredSession? = null) {
    val status = filters.status?.toWireValue()
    val fromInclusive = filters.fromInclusive?.toEpochMilli()
    val toExclusive = filters.toExclusive?.toEpochMilli()
    val customerQuery = filters.customerQuery.trim().lowercase()

    // The variable-length search text is last, so delimiters within it cannot collide.
    private val filterKey = "${status.orEmpty()}|${fromInclusive ?: ""}|${toExclusive ?: ""}|$customerQuery"
    val key = owner?.bookingQueryKey(filterKey) ?: filterKey

    companion object {
        // The cache already stores query parameters in its key, including keys created before live updates.
        fun matches(key: String, booking: BookingEntity): Boolean {
            val filterKey = if (key.startsWith("account|")) key.split('|', limit = 4).last() else key
            val parts = filterKey.split('|', limit = 4)
            if (parts.size == 3 && parts.first() == "dashboard") {
                return booking.slot >= Instant.parse(parts[1]).toEpochMilli() &&
                    booking.slot < Instant.parse(parts[2]).toEpochMilli()
            }
            if (parts.size != 4) return false
            val (status, from, to, customer) = parts
            return (status.isEmpty() || booking.status == status) &&
                (from.isEmpty() || booking.slot >= from.toLong()) &&
                (to.isEmpty() || booking.slot < to.toLong()) &&
                booking.customerSearch.contains(customer)
        }
    }
}
