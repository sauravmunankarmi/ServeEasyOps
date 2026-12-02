package com.android.serveeasyops.catalogue

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.data.repository.BookingRepository
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.SessionChangedException
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.android.serveeasyops.domain.model.BookingStatus
import com.android.serveeasyops.domain.model.SessionRole
import com.android.serveeasyops.telemetry.AppTelemetry
import com.android.serveeasyops.telemetry.ServiceSaveOperation
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.MethodCall
import java.net.URI
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
internal class CatalogueChannels(
    context: Context,
    private val sessions: SessionManager,
    private val owner: StoredSession,
    private val bookings: BookingRepository,
    private val clock: Clock,
    private val api: ApiService,
    engine: FlutterEngine,
) : EventChannel.StreamHandler {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val messenger = engine.dartExecutor.binaryMessenger
    private val methods = MethodChannel(messenger, "serveeasy/catalogue/methods")
    private val events = EventChannel(messenger, "serveeasy/catalogue/header")
    private var visible = false
    private var sink: EventChannel.EventSink? = null
    private var collector: Job? = null

    init {
        methods.setMethodCallHandler { call, result ->
            when (call.method) {
                "baseUrl" -> {
                    val host = URI(BuildConfig.BASE_URL).host
                    if (host.isNullOrBlank()) result.error("missing_host", "No catalogue host URL.", null)
                    else {
                        Log.d(TAG, "base URL ${BuildConfig.FLAVOR}: $host")
                        result.success(BuildConfig.BASE_URL)
                    }
                }
                "sessionToken" -> scope.launch {
                    val token = withContext(Dispatchers.IO) {
                        sessions.currentSession()?.takeIf { it === owner }?.token
                    }?.takeIf { sessions.activeSession.value === owner }
                    Log.d(TAG, "session available: ${token != null}")
                    if (token == null) result.error("missing_session", "Sign in to open the catalogue.", null)
                    else result.success(token)
                }
                "listServices", "createService", "updateService", "setServiceActive" -> scope.launch {
                    serviceRequest(call, result)
                }
                "canEditServices" -> result.success(
                    sessions.activeSession.value === owner && owner.role == SessionRole.ADMIN,
                )
                "serviceSaved" -> {
                    val id = call.argument<String>("id")
                    if (owner.role != SessionRole.ADMIN || id.isNullOrBlank() || sessions.activeSession.value !== owner) {
                        result.error("invalid_save_event", "The saved service is unavailable.", null)
                    } else {
                        val operation = call.arguments<Map<*, *>>()?.get("operation")
                        ServiceSaveOperation.entries.firstOrNull { it.wireValue == operation }
                            ?.let(AppTelemetry::serviceSaved)
                        result.success(null)
                        scope.launch {
                            val date = LocalDate.now(clock)
                            try {
                                bookings.refreshDay(date, clock.zone, owner)
                                Log.d(TAG, "Schedule refreshed after catalogue save")
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                Log.d(TAG, "Schedule refresh after catalogue save failed")
                            }
                        }
                    }
                }
                else -> result.notImplemented()
            }
        }
        events.setStreamHandler(this)
    }

    private suspend fun serviceRequest(call: MethodCall, result: MethodChannel.Result) {
        try {
            if (sessions.activeSession.value !== owner) {
                result.error("missing_session", "Sign in to open the catalogue.", null)
                return
            }
            if (call.method != "listServices" && owner.role != SessionRole.ADMIN) {
                result.error("forbidden", "Only admins can edit services.", 403)
                return
            }
            val response = when (call.method) {
                "listServices" -> api.getServices(
                    requireNotNull(call.argument<Int>("page")), call.argument<String>("q").orEmpty(), owner,
                )
                "createService" -> api.createService(call.body(), owner)
                "updateService" -> api.updateService(requireNotNull(call.argument<String>("id")), call.body(), owner)
                else -> api.setServiceActive(requireNotNull(call.argument<String>("id")), call.body(), owner)
            }
            response.errorBody()?.close()
            when {
                response.code() == 401 || sessions.activeSession.value !== owner ->
                    result.error("missing_session", "Sign in to open the catalogue.", null)
                response.code() == 403 -> result.error("forbidden", "Only admins can edit services.", 403)
                !response.isSuccessful || response.body() == null ->
                    result.error("catalogue_request_failed", "Catalogue request failed.", response.code())
                else -> result.success(response.body().toString())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SessionChangedException) {
            result.error("missing_session", "Sign in to open the catalogue.", null)
        } catch (_: Exception) {
            result.error("catalogue_request_failed", "Catalogue request failed.", null)
        }
    }

    private fun MethodCall.body(): JsonObject =
        JsonParser.parseString(requireNotNull(argument<String>("body"))).asJsonObject

    override fun onListen(arguments: Any?, events: EventChannel.EventSink) {
        sink = events
        updateCollection()
    }

    override fun onCancel(arguments: Any?) {
        sink = null
        updateCollection()
    }

    fun setVisible(value: Boolean) {
        if (visible == value) return
        visible = value
        updateCollection()
    }

    private fun updateCollection() {
        collector?.cancel()
        collector = null
        val listener = sink?.takeIf { visible && sessions.activeSession.value === owner } ?: return
        collector = scope.launch {
            Log.d(TAG, "header collector started")
            try {
                combine(observeConnectivity(), observePending()) { online, pending ->
                    mapOf("online" to online, "pending" to pending)
                }.distinctUntilChanged().collect { data ->
                    if (sessions.activeSession.value === owner) listener.success(data)
                }
            } finally {
                Log.d(TAG, "header collector stopped")
            }
        }
    }

    private fun observeConnectivity() = callbackFlow {
        fun publish() { trySend(connectivity.activeNetwork != null) }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = publish()
            override fun onLost(network: Network) = publish()
        }
        connectivity.registerDefaultNetworkCallback(callback)
        publish()
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    private fun observePending() = flow {
        while (true) {
            val date = LocalDate.now(clock)
            emit(date)
            // Recheck periodically for clock changes and rollover in the same zone as Today.
            delay(Duration.between(clock.instant(), date.plusDays(1).atStartOfDay(clock.zone).toInstant())
                .toMillis().coerceIn(1_000L, 60_000L))
        }
    }.distinctUntilChanged().flatMapLatest { date ->
        bookings.observeDayCounts(date, clock.zone)
    }.map { counts -> counts[BookingStatus.PENDING] ?: 0 }

    fun dispose() {
        onCancel(null)
        events.setStreamHandler(null)
        methods.setMethodCallHandler(null)
        scope.cancel()
    }

    private companion object {
        const val TAG = "CatalogueHost"
    }
}
