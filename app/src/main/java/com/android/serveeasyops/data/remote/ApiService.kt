package com.android.serveeasyops.data.remote

import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.data.remote.dto.BookingResponse
import com.android.serveeasyops.data.remote.dto.BookingPageResponse
import com.android.serveeasyops.data.remote.dto.LoginRequest
import com.android.serveeasyops.data.remote.dto.LoginResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import com.android.serveeasyops.data.push.DeviceRegistrationBody
import retrofit2.http.GET
import com.android.serveeasyops.data.remote.dto.StatusChangeRequest
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Path
import retrofit2.http.Tag
import retrofit2.http.PUT
import com.google.gson.JsonObject

interface ApiService {
    @POST("devices")
    suspend fun registerDevice(
        @Body body: DeviceRegistrationBody,
        @Tag expectedSession: StoredSession,
        @Tag auth: RequiresSession = RequiresSession,
    ): Response<Void>

    @DELETE("devices/{installation}")
    suspend fun removeDevice(
        @Path("installation") installation: String,
        @Tag expectedSession: StoredSession,
        @Tag auth: RequiresSession = RequiresSession,
    ): Response<Void>


    @POST("staff/location")
    suspend fun reportLocation(
        @Body report: StaffLocationReport,
        @Tag expectedSession: StoredSession,
        @Tag auth: RequiresSession = RequiresSession,
    ): Response<Void>
    @GET("services")
    suspend fun getServices(@Query("page") page: Int, @Query("q") query: String,
        @Tag expectedSession: StoredSession? = null, @Tag auth: RequiresSession = RequiresSession): Response<JsonObject>

    @POST("services")
    suspend fun createService(@Body body: JsonObject, @Tag expectedSession: StoredSession,
        @Tag auth: RequiresSession = RequiresSession): Response<JsonObject>

    @PUT("services/{id}")
    suspend fun updateService(@Path("id") id: String, @Body body: JsonObject, @Tag expectedSession: StoredSession,
        @Tag auth: RequiresSession = RequiresSession): Response<JsonObject>

    @PATCH("services/{id}/active")
    suspend fun setServiceActive(@Path("id") id: String, @Body body: JsonObject, @Tag expectedSession: StoredSession,
        @Tag auth: RequiresSession = RequiresSession): Response<JsonObject>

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
