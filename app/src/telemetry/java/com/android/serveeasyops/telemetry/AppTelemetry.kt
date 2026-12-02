package com.android.serveeasyops.telemetry

import android.os.Bundle
import com.android.serveeasyops.domain.model.BookingStatus
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.CustomKeysAndValues
import com.google.firebase.crashlytics.FirebaseCrashlytics

internal object AppTelemetry {
    fun apiFailure(operation: String, statusClass: String, variant: String) = ifConfigured {
        val keys = CustomKeysAndValues.Builder()
            .putString("operation", operation)
            .putString("status_class", statusClass)
            .putString("variant", variant)
            .build()
        FirebaseCrashlytics.getInstance().recordException(ApiRequestFailure(), keys)
    }

    fun bookingStatusChanged(previous: BookingStatus, next: BookingStatus) {
        event("booking_status_changed", Bundle().apply {
            putString("previous_status", previous.toWireValue())
            putString("next_status", next.toWireValue())
        })
    }

    fun mapOpened() = event("map_opened", null)

    fun serviceSaved(operation: ServiceSaveOperation) = event("service_saved", Bundle().apply {
        putString("operation", operation.wireValue)
    })

    private fun event(name: String, parameters: Bundle?) = ifConfigured { app ->
        FirebaseAnalytics.getInstance(app.applicationContext).logEvent(name, parameters)
    }

    private inline fun ifConfigured(action: (FirebaseApp) -> Unit) {
        try {
            action(FirebaseApp.getInstance())
        } catch (_: IllegalStateException) {
            // An unavailable default Firebase app must not affect the booking flow.
        }
    }

    private class ApiRequestFailure : RuntimeException("API request failed")
}
