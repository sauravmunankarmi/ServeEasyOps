package com.android.serveeasyops.data.remote

import com.android.serveeasyops.data.remote.dto.BookingResponse
import com.android.serveeasyops.data.remote.dto.LoginRequest
import com.android.serveeasyops.data.remote.dto.LoginResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Tag

interface ApiService {
    @POST("auth/login")
    suspend fun login(@Body request: LoginRequest): Response<LoginResponse>

    @GET("admin/bookings/{id}")
    suspend fun getBooking(
        @Path("id") id: String,
        @Tag requiresSession: RequiresSession = RequiresSession,
    ): Response<BookingResponse>
}
