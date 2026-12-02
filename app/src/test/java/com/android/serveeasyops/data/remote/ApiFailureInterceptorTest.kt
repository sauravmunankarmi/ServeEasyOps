package com.android.serveeasyops.data.remote

import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class ApiFailureInterceptorTest {
    @Test
    fun reportsOneRedactedFailureForCatalogueAndPreservesTheResponse() = runBlocking {
        val reports = mutableListOf<List<String>>()
        val client = OkHttpClient.Builder()
            .addInterceptor(ApiFailureInterceptor("mockDebug") { operation, statusClass, variant ->
                reports += listOf(operation, statusClass, variant)
            })
            .addInterceptor { chain ->
                val request = chain.request()
                val failed = request.url.queryParameter("q") != ""
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (failed) 500 else 200)
                    .message(if (failed) "Internal server error" else "OK")
                    .body((if (failed) "private response body" else "{}").toResponseBody())
                    .build()
            }
            .build()
        val api = api(client)

        val failed = api.getServices(1, "private customer query")
        assertEquals(500, failed.code())
        assertEquals("private response body", failed.errorBody()?.use { it.string() })
        assertEquals(200, api.getServices(1, "").code())
        assertEquals(listOf(listOf("getServices", "5xx", "mockDebug")), reports)
    }

    @Test
    fun reportsTransportFailureWithoutForwardingTheExceptionToTelemetry() = runBlocking {
        val reports = mutableListOf<String>()
        val failure = IOException("private request detail")
        val client = OkHttpClient.Builder()
            .addInterceptor(ApiFailureInterceptor("mockDebug") { _, statusClass, _ -> reports += statusClass })
            .addInterceptor { throw failure }
            .build()

        assertSame(failure, runCatching { api(client).getServices(1, "") }.exceptionOrNull())
        assertEquals(listOf("transport"), reports)
    }

    private fun api(client: OkHttpClient): ApiService = Retrofit.Builder()
        .client(client)
        .baseUrl("https://mock.example.invalid/")
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(ApiService::class.java)
}
