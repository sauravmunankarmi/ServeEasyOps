package com.android.serveeasyops.domain.model

import java.time.Instant

data class BookingFilters(
    val status: BookingStatus? = null,
    val fromInclusive: Instant? = null,
    val toExclusive: Instant? = null,
    val customerQuery: String = "",
) {
    init {
        require(fromInclusive == null || toExclusive == null || fromInclusive <= toExclusive)
    }
}
