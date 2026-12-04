package com.android.serveeasyops.data.push

import android.app.Service
import android.content.Intent

// The component is disabled in a build without Firebase.
class BookingMessagingService : Service() {
    override fun onBind(intent: Intent?) = null
}

internal object PushTokenSource {
    fun current(): String? = null
}
