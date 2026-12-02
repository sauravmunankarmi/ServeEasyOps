package com.android.serveeasyops.telemetry

import com.android.serveeasyops.domain.model.BookingStatus

@Suppress("UNUSED_PARAMETER")
internal object AppTelemetry {
    fun apiFailure(operation: String, statusClass: String, variant: String) = Unit
    fun bookingStatusChanged(previous: BookingStatus, next: BookingStatus) = Unit
    fun mapOpened() = Unit
    fun serviceSaved(operation: ServiceSaveOperation) = Unit
}
