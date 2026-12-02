package com.android.serveeasyops.data.remote

import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.local.SessionStorage
import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.domain.model.SessionRole
import com.android.serveeasyops.domain.model.SessionState
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionAuthInterceptorTest {
    @Test
    fun unauthorizedProtectedRequestsClearSessionOnceWithoutRetry() {
        val storage = MemoryStorage()
        val sessions = SessionManager(storage)
        sessions.save(session("original"))
        val seen = mutableListOf<String?>()
        val client = OkHttpClient.Builder()
            .addInterceptor(SessionAuthInterceptor(sessions))
            .addInterceptor { chain ->
                seen += chain.request().header("Authorization")
                unauthorized(chain.request())
            }.build()

        repeat(2) {
            client.newCall(protectedRequest()).execute().use { assertEquals(401, it.code) }
        }
        assertEquals(listOf("Bearer original", null), seen)
        assertEquals(1, storage.clearCalls)
        assertEquals(SessionState.SignedOut(expired = true), sessions.state.value)
    }

    @Test
    fun oldUnauthorizedResponseCannotClearNewSession() {
        val sessions = SessionManager(MemoryStorage())
        sessions.save(session("old"))
        val replacement = session("replacement")
        val client = OkHttpClient.Builder()
            .addInterceptor(SessionAuthInterceptor(sessions))
            .addInterceptor { chain ->
                sessions.save(replacement)
                unauthorized(chain.request())
            }.build()

        client.newCall(protectedRequest()).execute().close()
        assertEquals(replacement, sessions.currentSession())
        sessions.signOut()
    }

    @Test
    fun expiredStoredSessionIsDiscardedOnRestore() {
        val storage = MemoryStorage().apply { stored = StoredSession("expired", 0, SessionRole.STAFF) }
        val sessions = SessionManager(storage)
        sessions.restore()
        assertEquals(SessionState.SignedOut(expired = true), sessions.state.value)
        assertNull(storage.stored)
    }

    @Test
    fun queuedRequestCannotUseCredentialsFromAReplacementSession() {
        val sessions = SessionManager(MemoryStorage())
        val original = session("original")
        sessions.save(original)
        val queuedRequest = protectedRequest().newBuilder()
            .tag(StoredSession::class.java, original)
            .build()
        val client = OkHttpClient.Builder()
            .addInterceptor(SessionAuthInterceptor(sessions))
            .addInterceptor { error("Queued request reached the network with a replacement session") }
            .build()

        val replacement = session("replacement")
        sessions.save(replacement)
        try {
            val failure = runCatching { client.newCall(queuedRequest).execute().close() }.exceptionOrNull()
            assertTrue(failure is SessionChangedException)
            assertEquals(replacement, sessions.currentSession())
        } finally {
            sessions.signOut()
        }
    }

    private fun session(token: String) =
        StoredSession(token, System.currentTimeMillis() + 60_000, SessionRole.ADMIN)

    private fun protectedRequest() = Request.Builder().url("https://example.invalid/admin/bookings/1")
        .tag(RequiresSession::class.java, RequiresSession)
        .build()

    private fun unauthorized(request: Request): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(401)
        .message("Unauthorized")
        .body("".toResponseBody())
        .build()

    private class MemoryStorage : SessionStorage {
        var stored: StoredSession? = null
        var clearCalls = 0
            private set

        override fun read() = stored
        override fun write(session: StoredSession) { stored = session }
        override fun clear() {
            stored = null
            clearCalls++
        }
    }
}
