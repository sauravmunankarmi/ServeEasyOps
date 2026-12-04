package com.android.serveeasyops.data.remote

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.android.serveeasyops.data.push.BookingAlerts
import com.android.serveeasyops.data.push.MockDeviceRegistry
import com.android.serveeasyops.navigation.bookingLink
import com.android.serveeasyops.navigation.bookingUri
import com.google.gson.JsonParser
import java.time.Clock
import java.util.UUID
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MockDeviceRegistrationTest {
    @Test
    fun repeatedRegistrationRotatesAndMovesOwnershipWithoutStoringRawTokens() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test_push_${UUID.randomUUID()}"
        val context = object : ContextWrapper(app) {
            override fun getSharedPreferences(key: String, mode: Int) =
                super.getSharedPreferences(if (key == "mock_booking_devices") name else key, mode)
        }
        val prefs = app.getSharedPreferences(name, Context.MODE_PRIVATE)
        val registry = MockDeviceRegistry(context)
        val client = OkHttpClient.Builder()
            .addInterceptor(MockApiInterceptor(context, MockBookings(app.assets, true, prefs, Clock.systemUTC())))
            .build()
        val auth = app.assets.open("mock-accounts.json").reader().use { reader ->
            JsonParser.parseReader(reader).asJsonArray.map { it.asJsonObject }
                .associate { it["id"].asString to it["token"]?.asString }
        }
        fun request(owner: String?, token: String? = null): Int {
            val builder = Request.Builder().apply {
                if (owner != null) header("Authorization", "Bearer ${auth.getValue(owner)}")
                if (token == null) url("https://mock.example.invalid/devices/test-id").delete()
                else url("https://mock.example.invalid/devices")
                    .post("""{"installation_id":"test-id","token":"$token"}""".toRequestBody())
            }
            return client.newCall(builder.build()).execute().use { it.code }
        }
        try {
            assertEquals(401, request(null, "dummy-token-A"))
            assertEquals(200, request("staff1", "dummy-token-A"))
            val first = registry.summary("test-id")
            assertEquals(200, request("staff1", "dummy-token-A"))
            assertEquals(first, registry.summary("test-id"))
            assertEquals(200, request("staff1", "dummy-token-B"))
            assertNotEquals(first, registry.summary("test-id"))
            assertFalse(prefs.all.values.toString().contains("dummy-token"))
            assertEquals(200, request("staff2", "dummy-token-B"))
            assertEquals(200, request("staff1"))
            assertEquals("registered=1 owner=staff2", registry.summary("test-id").substringBefore(" fingerprint"))
            registry.retainOwner("test-id", null)
            assertEquals("registered=0", registry.summary("test-id"))
        } finally {
            app.deleteSharedPreferences(name)
        }
    }

    @Test
    fun acceptsOneBookingSegmentAndKeepsNotificationRecipient() {
        val route = Intent(Intent.ACTION_VIEW, bookingUri("pitch-sana"))
            .putExtra(BookingAlerts.RECIPIENT, "staff1")
        assertEquals("pitch-sana", bookingLink(route)?.id)
        assertEquals("staff1", bookingLink(route)?.recipient)
        for (invalid in listOf(
            "serveeasy-ops://bookings", "serveeasy-ops://bookings/a/b",
            "serveeasy-ops://bookings/a%2Fb", "https://bookings/pitch-sana",
            "serveeasy-ops://bookings/pitch-sana?owner=admin",
        )) assertNull(bookingLink(Intent(Intent.ACTION_VIEW, Uri.parse(invalid)))?.id)
        assertNull(bookingLink(Intent(Intent.ACTION_MAIN)))
    }
}
