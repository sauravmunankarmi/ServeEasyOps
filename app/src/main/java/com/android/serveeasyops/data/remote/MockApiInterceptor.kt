package com.android.serveeasyops.data.remote

import android.content.Context
import com.android.serveeasyops.domain.validation.isValidWorkEmail
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

class MockApiInterceptor(context: Context) : Interceptor {
    private val fixture by lazy {
        context.assets.open("booking-001.json").bufferedReader().use { it.readText() }
    }
    private val accounts by lazy {
        context.assets.open("mock-accounts.json").bufferedReader().use { reader ->
            JsonParser.parseReader(reader).asJsonArray.map { entry ->
                val account = entry.asJsonObject
                MockAccount(
                    email = account.get("email").asString,
                    password = account.get("password").asString,
                    role = account.get("role").asString,
                    token = account.get("token")?.asString,
                )
            }
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val segments = request.url.pathSegments
        val bookingRoute = request.method == "GET" && segments.size == 3 &&
            segments[0] == "admin" && segments[1] == "bookings" && segments[2].isNotEmpty()
        return when {
            request.method == "POST" && segments == listOf("auth", "login") -> login(request)
            bookingRoute -> booking(request, segments[2])
            else -> errorResponse(request, 404, "route_not_found")
        }
    }

    private fun login(request: Request): Response {
        val buffer = Buffer()
        request.body?.writeTo(buffer)
        val json = try {
            JsonParser.parseString(buffer.readUtf8()).takeIf { it.isJsonObject }?.asJsonObject
        } catch (_: JsonParseException) {
            null
        }
        val email = json?.string("email")?.trim()
        val password = json?.string("password")
        if (email == null || !isValidWorkEmail(email) || password.isNullOrBlank()) {
            return errorResponse(request, 400, "invalid_input")
        }
        val account = accounts.firstOrNull {
            it.email.equals(email, ignoreCase = true) && it.password == password
        } ?: return errorResponse(request, 401, "bad_credentials")
        if (account.role !in setOf("ADMIN", "STAFF")) {
            return errorResponse(request, 403, "forbidden_role")
        }
        val body = JsonObject().apply {
            addProperty("access_token", checkNotNull(account.token))
            addProperty("expires_in", 3600)
            add("user", JsonObject().apply { addProperty("role", account.role) })
        }
        return response(request, 200, body.toString())
    }

    private fun booking(request: Request, id: String): Response {
        val authorization = request.header("Authorization")
        if (accounts.none { it.token != null && authorization == "Bearer ${it.token}" }) {
            return errorResponse(request, 401, "invalid_session")
        }
        return if (id == "booking-001") response(request, 200, fixture)
        else errorResponse(request, 404, "booking_not_found")
    }

    private fun errorResponse(request: Request, status: Int, error: String): Response =
        response(request, status, JsonObject().apply { addProperty("error", error) }.toString())

    private fun response(request: Request, status: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(status)
            .message(when (status) {
                200 -> "OK"
                400 -> "Bad Request"
                401 -> "Unauthorized"
                403 -> "Forbidden"
                else -> "Not Found"
            })
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    private fun JsonObject.string(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

    private class MockAccount(
        val email: String,
        val password: String,
        val role: String,
        val token: String?,
    )
}
