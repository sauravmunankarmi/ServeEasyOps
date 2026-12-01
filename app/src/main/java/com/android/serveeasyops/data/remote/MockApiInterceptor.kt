package com.android.serveeasyops.data.remote

import android.content.Context
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

class MockApiInterceptor(context: Context) : Interceptor {
    private val fixture by lazy {
        context.assets.open("booking-001.json").bufferedReader().use { it.readText() }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val segments = request.url.pathSegments
        val bookingRoute = request.method == "GET" && segments.size == 3 &&
            segments[0] == "admin" && segments[1] == "bookings" && segments[2].isNotEmpty()
        val found = bookingRoute && segments[2] == "booking-001"
        val body = when {
            found -> fixture
            bookingRoute -> """{"error":"booking_not_found"}"""
            else -> """{"error":"route_not_found"}"""
        }

        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(if (found) 200 else 404)
            .message(if (found) "OK" else "Not Found")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }
}
