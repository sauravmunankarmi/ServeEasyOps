package com.android.serveeasyops.domain.model

enum class BookingStatus {
    PENDING,
    CONFIRMED,
    IN_PROGRESS,
    COMPLETED,
    CANCELLED;

    val allowedSuccessors: Set<BookingStatus>
        get() = when (this) {
            PENDING -> setOf(CONFIRMED, CANCELLED)
            CONFIRMED -> setOf(IN_PROGRESS, CANCELLED)
            IN_PROGRESS -> setOf(COMPLETED)
            COMPLETED, CANCELLED -> emptySet()
        }

    fun canTransitionTo(next: BookingStatus): Boolean = next in allowedSuccessors

    fun toWireValue(): String = name

    companion object {
        fun fromWireValue(value: String): BookingStatus = valueOf(value)
    }
}
