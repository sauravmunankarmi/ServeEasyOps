package com.android.serveeasyops.data.remote

import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.data.remote.dto.BookingResponse
import com.android.serveeasyops.data.remote.dto.BookingPageResponse
import com.android.serveeasyops.data.remote.dto.LoginRequest
import com.android.serveeasyops.data.remote.dto.LoginResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import com.android.serveeasyops.data.remote.dto.StatusChangeRequest
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Path
import retrofit2.http.Tag

interface ApiService {
    @POST("auth/login")
    suspend fun login(@Body request: LoginRequest): Response<LoginResponse>

    @GET("admin/bookings")
    suspend fun getBookings(
        @Query("page") page: Int,
        @Query("status") status: String? = null,
        @Query("from") from: String? = null,
        @Query("to") to: String? = null,
        @Query("q") customerQuery: String? = null,
        @Tag requiresSession: RequiresSession = RequiresSession,
        @Tag expectedSession: StoredSession? = null,
    ): Response<BookingPageResponse>

    @PATCH("admin/bookings/{id}/status")
    suspend fun changeStatus(
        @Path("id") id: String,
        @Body request: StatusChangeRequest,
        @Tag requiresSession: RequiresSession = RequiresSession,
        @Tag expectedSession: StoredSession? = null,
    ): Response<BookingResponse>

    @GET("admin/bookings/{id}")
    suspend fun getBooking(
        @Path("id") id: String,
        @Tag requiresSession: RequiresSession = RequiresSession,
        @Tag expectedSession: StoredSession? = null,
    ): Response<BookingResponse>
}
