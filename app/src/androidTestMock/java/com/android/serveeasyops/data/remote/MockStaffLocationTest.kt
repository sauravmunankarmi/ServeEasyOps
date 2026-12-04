package com.android.serveeasyops.data.remote

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.JsonParser
import java.time.Clock
import java.util.UUID
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Test

class MockStaffLocationTest {
    @Test
    fun acceptsAuthenticatedActiveVisitAndRejectsInvalidOrTerminalReports() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test_location_${UUID.randomUUID()}"
        val prefs = app.getSharedPreferences(name, Context.MODE_PRIVATE)
        val bookings = MockBookings(app.assets, true, prefs, Clock.systemUTC())
        val mock = MockApiInterceptor(app, bookings)
        val tokens = app.assets.open("mock-accounts.json").reader().use { reader ->
            JsonParser.parseReader(reader).asJsonArray.map { it.asJsonObject }
                .associate { it["id"].asString to it["token"]?.asString }
        }
        val client = OkHttpClient.Builder().addInterceptor(mock).build()
        val stamp = "2026-12-02T04:00:00Z"
        fun report(lat: Double, id: String = "pitch-nisha", account: String? = "staff1"): Int {
            val body = """{"lat":$lat,"lng":85.324,"booking_id":"$id","recorded_at":"$stamp"}"""
            val request = Request.Builder().url("https://mock.example.invalid/staff/location")
                .post(body.toRequestBody()).apply { if (account != null) header("Authorization", "Bearer ${tokens.getValue(account)}") }
                .build()
            return client.newCall(request).execute().use { it.code }
        }
        try {
            assertEquals(401, report(27.7172, account = null))
            assertEquals(400, report(91.0))
            assertEquals(404, report(27.7172, id = "missing"))
            assertEquals(404, report(27.7172, account = "staff2"))
            assertEquals(404, report(27.7172, account = "admin"))
            assertEquals(200, report(27.7172))
            assertEquals(
                StaffLocationReport(27.7172, 85.324, "pitch-nisha", stamp),
                mock.acceptedLocations().single().report,
            )
            bookings.cancelAsCustomer("pitch-nisha")
            assertEquals(409, report(27.7172))
            assertEquals(1, mock.acceptedLocations().size)
        } finally {
            app.deleteSharedPreferences(name)
        }
    }
}
