package com.android.serveeasyops.data.pagination

import com.android.serveeasyops.domain.model.BookingFilters

internal class BookingPageQuery(filters: BookingFilters) {
    val status = filters.status?.toWireValue()
    val fromInclusive = filters.fromInclusive?.toEpochMilli()
    val toExclusive = filters.toExclusive?.toEpochMilli()
    val customerQuery = filters.customerQuery.trim().lowercase()

    // The variable-length search text is last, so delimiters within it cannot collide.
    val key = "${status.orEmpty()}|${fromInclusive ?: ""}|${toExclusive ?: ""}|$customerQuery"
}
