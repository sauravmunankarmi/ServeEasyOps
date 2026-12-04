package com.android.serveeasyops.navigation

import android.content.Intent
import android.net.Uri
import com.android.serveeasyops.data.push.BookingAlerts
import com.android.serveeasyops.data.push.BookingPush

internal data class BookingLink(val id: String?, val recipient: String?)

internal fun bookingUri(id: String): Uri =
    Uri.Builder().scheme("serveeasy-ops").authority("bookings").appendPath(id).build()

internal fun bookingLink(intent: Intent): BookingLink? {
    if (intent.action != Intent.ACTION_VIEW) return null
    val uri = intent.data
    val id = uri?.pathSegments?.singleOrNull()?.takeIf(BookingPush::validId)
    val valid = id?.takeIf { value -> uri == bookingUri(value) }
    return BookingLink(valid, intent.getStringExtra(BookingAlerts.RECIPIENT))
}
