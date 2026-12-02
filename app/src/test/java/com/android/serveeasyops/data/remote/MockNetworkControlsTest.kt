package com.android.serveeasyops.data.remote

import java.io.IOException
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test

class MockNetworkControlsTest {
    @Test
    fun actualDisconnectionAndSelectedServerFailureAreIndependent() {
        var connected = false
        val controls = MockNetworkControls { connected }
        val detail = Request.Builder().url("https://example.invalid/admin/bookings/1").build()
        val list = Request.Builder().url("https://example.invalid/admin/bookings").build()

        controls.failNext("GET", "/admin/bookings/1")
        assertTrue(runCatching { controls.shouldReturn500(detail) }.exceptionOrNull() is IOException)
        connected = true
        assertFalse(controls.shouldReturn500(list))
        assertTrue(controls.shouldReturn500(detail))
        assertFalse(controls.shouldReturn500(detail))

        controls.offline = true
        controls.failNext("GET", "/admin/bookings/1")
        assertTrue(runCatching { controls.shouldReturn500(detail) }.exceptionOrNull() is IOException)
        controls.reset()
        assertFalse(controls.shouldReturn500(detail))
    }
}
