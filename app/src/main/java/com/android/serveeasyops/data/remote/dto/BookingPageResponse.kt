package com.android.serveeasyops.data.remote.dto

import com.google.gson.annotations.SerializedName

data class BookingPageResponse(
    @SerializedName("items") val items: List<BookingResponse?>?,
    @SerializedName("next_page") val nextPage: Int?,
)
