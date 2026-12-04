package com.android.serveeasyops.data.remote.dto

import com.google.gson.annotations.SerializedName

class LoginRequest(
    @SerializedName("email") val email: String,
    @SerializedName("password") val password: String,
)

class LoginResponse(
    @SerializedName("access_token") val accessToken: String?,
    @SerializedName("expires_in") val expiresInSeconds: Long?,
    @SerializedName("user") val user: LoginUserResponse?,
)

data class LoginUserResponse(
    @SerializedName("role") val role: String?,
    @SerializedName("id") val id: String?,
)
