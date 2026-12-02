package com.android.serveeasyops.data.remote

import com.google.gson.annotations.SerializedName

data class StaffLocationReport(
    @SerializedName("lat") val latitude: Double,
    @SerializedName("lng") val longitude: Double,
    @SerializedName("booking_id") val bookingId: String,
    @SerializedName("recorded_at") val recordedAt: String,
)
