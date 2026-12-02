package com.android.serveeasyops.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.domain.validation.isValidWorkEmail
import java.time.Clock
import com.android.serveeasyops.domain.model.BookingStatus
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import java.io.IOException
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

class MockApiInterceptor internal constructor(
    context: Context,
    internal val bookings: MockBookings,
    internal val controls: MockNetworkControls = MockNetworkControls(),
) : Interceptor {
    private val services = MockServices(context.getSharedPreferences("mock_services", Context.MODE_PRIVATE))
    constructor(context: Context, clock: Clock) : this(
        context,
        MockBookings(
            context.assets, BuildConfig.USE_PITCH_BOOKINGS,
            context.getSharedPreferences(if (BuildConfig.USE_PITCH_BOOKINGS) "pitch_server" else "contract_server", Context.MODE_PRIVATE),
            clock,
        ),
        MockNetworkControls { context.getSystemService(ConnectivityManager::class.java).activeNetwork != null },
    )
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
        if (controls.shouldReturn500(request)) return errorResponse(request, 500, "mock_server_error")
        val segments = request.url.pathSegments
        val bookingRoute = request.method == "GET" && segments.take(2) == listOf("admin", "bookings")
        return when {
            segments.firstOrNull() == "services" -> authorized(request) { catalogue(request, segments) }
            request.method == "POST" && segments == listOf("auth", "login") -> login(request)
            bookingRoute && segments.size == 2 -> authorized(request) {
                val page = bookings.page(request.url)
                if (page == null) errorResponse(request, 400, "invalid_booking_filters")
                else response(request, 200, page.toString())
            }
            bookingRoute && segments.size == 3 && segments[2].isNotEmpty() -> authorized(request) {
                val detail = bookings.detail(segments[2])
                if (detail == null) errorResponse(request, 404, "booking_not_found")
                else response(request, 200, detail.toString())
            }
            request.method == "PATCH" && segments.size == 4 &&
                segments.take(2) == listOf("admin", "bookings") && segments.last() == "status" ->
                authorized(request) { account -> changeStatus(request, segments[2], account.email) }
            else -> errorResponse(request, 404, "route_not_found")
        }
    }

    private fun catalogue(request: Request, path: List<String>): Response {
        val method = request.method
        val page = request.url.queryParameter("page")
        val query = request.url.queryParameter("q").orEmpty()
        if (method == "GET" && query == "so" && controls.takeCatalogueFault("slow-search")) Thread.sleep(2_500)
        val fault = when {
            controls.takeCatalogueFault("expire-catalogue") -> 401
            method == "GET" && page == "1" && controls.takeCatalogueFault("catalogue-load500") -> 500
            method == "GET" && page == "2" && controls.takeCatalogueFault("catalogue-append500") -> 500
            method in setOf("POST", "PUT") && controls.takeCatalogueFault("catalogue-save500") -> 500
            method == "PATCH" && controls.takeCatalogueFault("catalogue-toggle500") -> 500
            else -> null
        }
        if (fault != null) {
            if (BuildConfig.DEBUG) Log.d("CatalogueApi", "$method services page=$page injected HTTP $fault")
            return errorResponse(request, fault, "mock_catalogue_error")
        }
        if (method == "GET" && path.size == 1) {
            val number = (page ?: "1").toIntOrNull()?.takeIf { it > 0 }
                ?: return errorResponse(request, 400, "invalid_page")
            val body = services.page(number, query)
            if (BuildConfig.DEBUG) {
                val items = body.getAsJsonArray("items")
                val first = items.firstOrNull()?.asJsonObject
                Log.d("CatalogueApi", "GET services page=$number rows=${items.size()} firstId=${first?.get("id")} pricePaisa=${first?.get("price_paisa")}")
            }
            return response(request, 200, body.toString())
        }
        val body = readJson(request) ?: return errorResponse(request, 400, "invalid_service")
        val (code, saved) = when {
            method == "POST" && path.size == 1 -> services.save(null, body)
            method == "PUT" && path.size == 2 -> services.save(path[1], body)
            method == "PATCH" && path.size == 3 && path[2] == "active" -> services.availability(path[1], body)
            else -> return errorResponse(request, 404, "route_not_found")
        }
        if (saved == null) return errorResponse(request, code, "catalogue_request_failed")
        if (BuildConfig.DEBUG) Log.d("CatalogueApi", "$method services HTTP $code id=${saved["id"]}")
        return response(request, code, saved.toString())
    }

    private fun readJson(request: Request): JsonObject? {
        val buffer = Buffer()
        request.body?.writeTo(buffer)
        return try {
            JsonParser.parseString(buffer.readUtf8()).takeIf { it.isJsonObject }?.asJsonObject
        } catch (_: JsonParseException) {
            null
        }
    }

    internal fun cancelAsCustomer(id: String): Boolean = bookings.cancelAsCustomer(id)

    private fun changeStatus(request: Request, id: String, account: String): Response {
        val json = readJson(request) ?: return errorResponse(request, 400, "invalid_status_change")
        val target = BookingStatus.entries.find { it.toWireValue() == json.string("status") }
        val revision = json.get("expected_revision")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.asString?.toLongOrNull()
        val mutationId = json.string("mutation_id")
        if (target == null || revision == null ||
            (json.has("mutation_id") && (mutationId == null || !MUTATION_ID.matches(mutationId)))
        ) return errorResponse(request, 400, "invalid_status_change")
        if (BuildConfig.DEBUG) {
            Log.d("MockBookingSync", "PATCH booking=$id target=${target.toWireValue()} revision=$revision mutation=$mutationId")
        }
        val (code, updated) = bookings.changeStatus(id, target, revision, account, mutationId)
        if (code == 200 && controls.shouldLoseReply(id)) throw IOException("Mock reply lost after commit")
        return when (code) {
            200 -> response(request, 200, updated.toString())
            404 -> errorResponse(request, 404, "booking_not_found")
            409 -> errorResponse(request, 409, "status_conflict")
            else -> errorResponse(request, 500, "storage_error")
        }
    }

    private fun login(request: Request): Response {
        val json = readJson(request)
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

    private inline fun authorized(request: Request, action: (MockAccount) -> Response): Response {
        val authorization = request.header("Authorization")
        val account = accounts.firstOrNull { it.token != null && authorization == "Bearer ${it.token}" }
            ?: return errorResponse(request, 401, "invalid_session")
        return action(account)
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
                201 -> "Created"
                400 -> "Bad Request"
                401 -> "Unauthorized"
                403 -> "Forbidden"
                409 -> "Conflict"
                500 -> "Internal Server Error"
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

    private companion object {
        val MUTATION_ID = Regex("[A-Za-z0-9_-]{1,128}")
    }
}
