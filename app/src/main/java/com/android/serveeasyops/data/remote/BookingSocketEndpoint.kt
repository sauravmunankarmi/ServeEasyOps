package com.android.serveeasyops.data.remote

import com.android.serveeasyops.data.local.StoredSession
import okhttp3.HttpUrl

interface BookingSocketEndpoint {
    fun open(session: StoredSession): BookingSocketTarget
}

class BookingSocketTarget(val url: HttpUrl, val close: () -> Unit = {})
