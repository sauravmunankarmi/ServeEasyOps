package com.android.serveeasyops.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import com.android.serveeasyops.data.push.BookingPush
import com.android.serveeasyops.data.push.MockDeviceRegistry
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.domain.validation.isValidWorkEmail
import java.time.Clock
import java.time.Instant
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
    private val devices = MockDeviceRegistry(context)
    private val services = MockServices(context.getSharedPreferences("mock_services", Context.MODE_PRIVATE))
    private val locationReports = ArrayDeque<AcceptedLocation>()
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
                    id = account.get("id").asString,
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
            segments.firstOrNull() == "devices" -> authorized(request) { device(request, segments, it) }
            request.method == "POST" && segments == listOf("staff", "location") ->
                authorized(request) { reportLocation(request, it) }
            segments.firstOrNull() == "services" -> authorized(request) { catalogue(request, segments, it) }
            request.method == "POST" && segments == listOf("auth", "login") -> login(request)
            bookingRoute && segments.size == 2 -> authorized(request) {
                val page = bookings.page(request.url, it::canRead)
                if (page == null) errorResponse(request, 400, "invalid_booking_filters")
                else response(request, 200, page.toString())
            }
            bookingRoute && segments.size == 3 && segments[2].isNotEmpty() -> authorized(request) {
                val detail = bookings.detail(segments[2])?.takeIf(it::canRead)
                if (detail == null) errorResponse(request, 404, "booking_not_found")
                else response(request, 200, detail.toString())
            }
            request.method == "PATCH" && segments.size == 4 &&
                segments.take(2) == listOf("admin", "bookings") && segments.last() == "status" ->
                authorized(request) { account -> changeStatus(request, segments[2], account) }
            else -> errorResponse(request, 404, "route_not_found")
        }
    }

    private fun device(request: Request, segments: List<String>, account: MockAccount): Response {
        val accepted = when {
            request.method == "POST" && segments.size == 1 -> {
                val body = readJson(request)
                val id = body?.string("installation_id")?.takeIf(BookingPush::validId)
                val token = body?.string("token")?.takeIf { it.length in 1..4096 && it.none(Char::isWhitespace) }
                if (id == null || token == null) return errorResponse(request, 400, "invalid_device")
                devices.register(id, account.id, token)
            }
            request.method == "DELETE" && segments.size == 2 && BookingPush.validId(segments[1]) ->
                devices.remove(segments[1], account.id)
            else -> return errorResponse(request, 404, "route_not_found")
        }
        return if (accepted) response(request, 200, "{}") else errorResponse(request, 500, "device_storage_error")
    }

    private fun reportLocation(request: Request, account: MockAccount): Response {
        val json = readJson(request) ?: return errorResponse(request, 400, "invalid_location")
        fun coordinate(key: String): Double? = json[key]
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
        val lat = coordinate("lat")?.takeIf { it in -90.0..90.0 }
        val lng = coordinate("lng")?.takeIf { it in -180.0..180.0 }
        val id = json.string("booking_id")?.takeIf(String::isNotBlank)
        val recorded = json.string("recorded_at")?.let { runCatching { Instant.parse(it) }.getOrNull() }
        if (lat == null || lng == null || id == null || recorded == null) {
            return errorResponse(request, 400, "invalid_location")
        }
        val received = synchronized(bookings) {
            val booking = bookings.detail(id)?.takeIf {
                account.role == "STAFF" && it["assigned_staff_id"]?.asString == account.id
            } ?: return errorResponse(request, 404, "booking_not_found")
            if (booking["status"].asString != BookingStatus.IN_PROGRESS.toWireValue()) {
                return errorResponse(request, 409, "booking_not_in_progress")
            }
            Instant.now().also { received ->
                synchronized(locationReports) {
                    if (locationReports.size == 24) locationReports.removeFirst()
                    locationReports.addLast(AcceptedLocation(StaffLocationReport(lat, lng, id, recorded.toString()), received))
                }
            }
        }
        if (BuildConfig.DEBUG) Log.d("VisitLocation", "accepted booking=$id recorded_at=$recorded received_at=$received")
        return response(request, 200, """{"accepted":true}""")
    }

    internal fun acceptedLocations(): List<AcceptedLocation> =
        synchronized(locationReports) { locationReports.toList() }

    internal data class AcceptedLocation(val report: StaffLocationReport, val receivedAt: Instant)

    private fun catalogue(request: Request, path: List<String>, account: MockAccount): Response {
        val method = request.method
        if (method != "GET" && account.role != "ADMIN") {
            return errorResponse(request, 403, "forbidden_role")
        }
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

    private fun changeStatus(request: Request, id: String, account: MockAccount): Response {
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
        val (code, updated) = synchronized(bookings) {
            if (bookings.detail(id)?.let(account::canRead) != true) 404 to null
            else bookings.changeStatus(id, target, revision, account.id, mutationId)
        }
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
            add("user", JsonObject().apply {
                addProperty("role", account.role)
                addProperty("id", account.id)
            })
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
        val id: String,
        val email: String,
        val password: String,
        val role: String,
        val token: String?,
    ) {
        fun canRead(booking: JsonObject): Boolean =
            role == "ADMIN" || booking["assigned_staff_id"]?.asString == id
    }

    private companion object {
        val MUTATION_ID = Regex("[A-Za-z0-9_-]{1,128}")
    }
}
