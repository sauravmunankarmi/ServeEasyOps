package com.android.serveeasyops.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.domain.model.BookingStatus
import com.google.gson.JsonObject
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.net.InetAddress
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

@Singleton
class MockBookingSocketEndpoint @Inject constructor(
    client: OkHttpClient,
    @ApplicationContext context: Context,
) : BookingSocketEndpoint {
    private val bookings = client.interceptors.filterIsInstance<MockApiInterceptor>().single().bookings
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var listener: DemoListener? = null

    override fun open(session: StoredSession): BookingSocketTarget {
        val demo = DemoListener(session, connectivity.activeNetwork != null)
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = demo.setNetworkAvailable(true)
            override fun onLost(network: Network) = demo.setNetworkAvailable(false)
        }
        val server = MockWebServer()
        server.dispatcher = demo
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        try {
            connectivity.registerDefaultNetworkCallback(networkCallback)
        } catch (failure: Exception) {
            server.shutdown()
            throw failure
        }
        synchronized(this) { listener = demo }
        val url = HttpUrl.Builder().scheme("http").host("127.0.0.1").port(server.port).encodedPath(PATH).build()
        return BookingSocketTarget(url) {
            synchronized(this) { if (listener === demo) listener = null }
            demo.disconnect()
            try {
                connectivity.unregisterNetworkCallback(networkCallback)
            } finally {
                server.shutdown()
            }
        }
    }

    @Synchronized
    internal fun emitNewBooking(): Boolean = publish("booking_created", bookings.createSana())

    @Synchronized
    internal fun emitStatus(id: String, status: BookingStatus): Boolean =
        publish("booking_status_changed", bookings.changeFromServer(id, status))

    private fun publish(type: String, booking: JsonObject?): Boolean {
        if (booking == null) return false
        val event = JsonObject().apply {
            addProperty("type", type)
            add("booking_id", booking["id"])
            add("revision", booking["revision"])
            addProperty("event_id", booking.getAsJsonArray("history").last().asJsonObject["id"].asString)
            add("status", booking["status"])
            add("booking", booking)
        }
        if (BuildConfig.DEBUG) {
            Log.d("BookingLive", "$type booking=${event["booking_id"]} event=${event["event_id"]} revision=${event["revision"]}")
        }
        listener?.broadcast(event.toString(), booking["assigned_staff_id"]?.asString)
        return true
    }

    @Synchronized
    internal fun setDisconnected(disconnected: Boolean): Boolean {
        val demo = listener ?: return false
        if (disconnected) demo.disconnect() else demo.resume()
        return true
    }

    @Synchronized
    internal fun connectedClients(): Int = listener?.clientCount() ?: 0

    private class DemoListener(private val session: StoredSession, private var networkAvailable: Boolean) : Dispatcher() {
        private val sockets = mutableSetOf<WebSocket>()
        private var disconnected = false

        @Synchronized
        override fun dispatch(request: RecordedRequest): MockResponse = when {
            request.method != "GET" || request.path != PATH -> MockResponse().setResponseCode(404)
            request.getHeader("Authorization") != "Bearer ${session.token}" -> MockResponse().setResponseCode(401)
            disconnected || !networkAvailable -> MockResponse().setResponseCode(503)
            else -> MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    synchronized(this@DemoListener) {
                        if (disconnected || !networkAvailable) webSocket.close(1012, null) else sockets.add(webSocket)
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    synchronized(this@DemoListener) { sockets.remove(webSocket) }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    synchronized(this@DemoListener) { sockets.remove(webSocket) }
                }
            })
        }

        @Synchronized
        fun broadcast(message: String, assignedStaffId: String?) {
            if (!session.canReadBooking(assignedStaffId)) return
            sockets.removeAll { !it.send(message) }
        }

        @Synchronized
        fun disconnect() {
            disconnected = true
            closeSockets()
        }

        @Synchronized
        fun resume() {
            disconnected = false
        }

        @Synchronized
        fun setNetworkAvailable(available: Boolean) {
            networkAvailable = available
            if (!available) closeSockets()
        }

        private fun closeSockets() {
            sockets.forEach { it.close(1012, null) }
            sockets.clear()
        }

        @Synchronized
        fun clientCount() = sockets.size
    }

    private companion object {
        const val PATH = "/ws/admin/bookings"
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BookingSocketModule {
    @Binds abstract fun bindEndpoint(mock: MockBookingSocketEndpoint): BookingSocketEndpoint
}
