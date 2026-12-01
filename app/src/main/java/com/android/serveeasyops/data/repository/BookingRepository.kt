package com.android.serveeasyops.data.repository

import com.android.serveeasyops.data.remote.BookingApi
import com.android.serveeasyops.data.remote.dto.BookingResponse
import javax.inject.Inject
import retrofit2.Response

class BookingRepository @Inject constructor(private val api: BookingApi) {
    suspend fun getBooking(id: String): Response<BookingResponse> = api.getBooking(id)
}
