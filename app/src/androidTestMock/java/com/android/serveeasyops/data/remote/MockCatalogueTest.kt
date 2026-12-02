package com.android.serveeasyops.data.remote

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.JsonParser
import java.time.Clock
import java.util.UUID
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Test

class MockCatalogueTest {
    @Test
    fun protectedRoutesRejectMissingAuthAndStoreWritesAcrossInterceptorInstances() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test_services_${UUID.randomUUID()}"
        val context = object : ContextWrapper(app) {
            override fun getSharedPreferences(key: String, mode: Int) =
                super.getSharedPreferences(if (key == "mock_services") name else key, mode)
        }
        val accounts = app.assets.open("mock-accounts.json").reader().use { reader ->
            JsonParser.parseReader(reader).asJsonArray.map { it.asJsonObject }
                .associate { it["role"].asString to it["token"]?.asString }
        }
        fun client() = OkHttpClient.Builder().addInterceptor(MockApiInterceptor(
            context,
            MockBookings(app.assets, false, context.getSharedPreferences(name, Context.MODE_PRIVATE), Clock.systemUTC()),
        )).build()
        fun request(path: String, role: String? = "ADMIN") =
            Request.Builder().url("https://mock.example.invalid/$path").apply {
                if (role != null) header("Authorization", "Bearer ${accounts.getValue(role)}")
            }
        try {
            val client = client()
            client.newCall(request("services", null).build()).execute().use {
                assertEquals(401, it.code)
            }
            val body = """{"name":"Balcony wash","description":"Wash the floor","minutes":45,"price_paisa":120000}"""
            val staffRequests = listOf(
                request("services", "STAFF").post(body.toRequestBody()),
                request("services/kitchen", "STAFF").put(body.toRequestBody()),
                request("services/kitchen/active", "STAFF").patch("""{"active":false}""".toRequestBody()),
            )
            staffRequests.forEach { builder ->
                client.newCall(builder.build()).execute().use { assertEquals(403, it.code) }
            }
            client.newCall(request("services?page=1&q=balcony", "STAFF").build()).execute().use {
                assertEquals(200, it.code)
                assertEquals(0, JsonParser.parseString(it.body!!.string()).asJsonObject["items"].asJsonArray.size())
            }
            val created = client.newCall(request("services").post(body.toRequestBody()).build()).execute().use {
                assertEquals(201, it.code)
                JsonParser.parseString(it.body!!.string()).asJsonObject
            }
            client().newCall(request("services?page=1&q=balcony").build()).execute().use {
                assertEquals(200, it.code)
                assertEquals(created, JsonParser.parseString(it.body!!.string()).asJsonObject
                    .getAsJsonArray("items").single().asJsonObject)
            }
        } finally {
            app.deleteSharedPreferences(name)
        }
    }
}
