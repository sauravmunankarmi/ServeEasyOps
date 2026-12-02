package com.android.serveeasyops.data.remote

import java.io.IOException
import okhttp3.Request

internal class MockNetworkControls(private val isConnected: () -> Boolean = { true }) {
    @Volatile var offline = false
    private val serverErrors = mutableSetOf<Pair<String, String>>()
    private val lostReplies = mutableSetOf<String>()

    @Synchronized
    fun failNext(method: String, path: String) {
        serverErrors.add(method to path)
    }

    @Synchronized
    fun shouldReturn500(request: Request): Boolean {
        if (offline || !isConnected()) throw IOException("Mock transport is offline")
        return serverErrors.remove(request.method to request.url.encodedPath)
    }

    @Synchronized
    fun loseNextReply(bookingId: String) {
        lostReplies.add(bookingId)
    }

    @Synchronized
    fun shouldLoseReply(bookingId: String) = lostReplies.remove(bookingId)

    @Synchronized
    fun reset() {
        offline = false
        serverErrors.clear()
        lostReplies.clear()
    }
}
