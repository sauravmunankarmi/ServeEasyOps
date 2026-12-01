package com.android.serveeasyops.data.remote

import com.android.serveeasyops.data.remote.dto.BookingResponse
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path

interface BookingApi {
    @GET("admin/bookings/{id}")
    suspend fun getBooking(@Path("id") id: String): Response<BookingResponse>
}
