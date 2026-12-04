package com.android.serveeasyops.data.remote

import android.util.Log
import com.android.serveeasyops.BuildConfig
import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.data.repository.BookingRepository
import java.net.Proxy
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

class BookingLiveConnection @Inject constructor(
    client: OkHttpClient,
    private val endpoint: BookingSocketEndpoint,
    private val sessions: SessionManager,
    private val bookings: BookingRepository,
) {
    private val socketClient = client.newBuilder().apply {
        interceptors().removeAll { it is MockApiInterceptor }
        if (BuildConfig.USE_MOCK_API) proxy(Proxy.NO_PROXY)
        followRedirects(false)
        pingInterval(15, TimeUnit.SECONDS)
    }.build()

    suspend fun followSession() = sessions.activeSession.collectLatest { session ->
        if (session != null) maintainConnection(session)
    }

    private suspend fun maintainConnection(session: StoredSession) {
        var target: BookingSocketTarget? = null
        var retryMs = FIRST_RETRY_MS
        try {
            while (currentCoroutineContext().isActive) {
                try {
                    val activeTarget = target ?: endpoint.open(session).also { target = it }
                    connect(activeTarget.url, session) {
                        retryMs = FIRST_RETRY_MS
                        trace("open")
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    trace("connection or catch-up failed (${failure.javaClass.simpleName})")
                }
                if (sessions.activeSession.value !== session) break
                trace("retry in ${retryMs}ms")
                delay(retryMs)
                retryMs = (retryMs * 2).coerceAtMost(MAX_RETRY_MS)
            }
        } finally {
            try {
                target?.close?.invoke()
            } catch (failure: Exception) {
                trace("endpoint close failed (${failure.javaClass.simpleName})")
            }
            trace("session closed")
        }
    }

    private suspend fun connect(url: HttpUrl, session: StoredSession, onOpen: () -> Unit) {
        val events = Channel<SocketEvent>(capacity = 64)
        val request = Request.Builder().url(url)
            .tag(RequiresSession::class.java, RequiresSession)
            .tag(StoredSession::class.java, session)
            .build()
        val socket = socketClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                trace("upgrade HTTP ${response.code}")
                events.trySend(SocketEvent.Open)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (events.trySend(SocketEvent.Text(text)).isFailure) {
                    // Let catch-up recover the gap if producers outrun the local database.
                    events.close()
                    webSocket.cancel()
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                events.close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                events.close()
                response?.body?.close()
            }
        })
        try {
            for (event in events) {
                if (sessions.activeSession.value !== session) break
                when (event) {
                    SocketEvent.Open -> {
                        onOpen()
                        bookings.catchUpLiveBookings(session)
                    }
                    is SocketEvent.Text -> bookings.applyLiveEvent(event.payload, session)
                }
            }
        } finally {
            events.cancel()
            socket.cancel()
            trace("socket closed")
        }
    }

    private fun trace(message: String) {
        if (BuildConfig.DEBUG) Log.d("BookingLive", message)
    }

    private sealed interface SocketEvent {
        data object Open : SocketEvent
        data class Text(val payload: String) : SocketEvent
    }

    private companion object {
        const val FIRST_RETRY_MS = 1_000L
        const val MAX_RETRY_MS = 30_000L
    }
}
