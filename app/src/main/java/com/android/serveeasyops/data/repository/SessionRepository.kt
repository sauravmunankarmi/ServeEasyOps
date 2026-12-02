package com.android.serveeasyops.data.repository

import com.android.serveeasyops.data.local.SessionManager
import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.data.push.DeviceRegistration
import com.android.serveeasyops.data.remote.ApiService
import com.android.serveeasyops.data.remote.dto.LoginRequest
import com.android.serveeasyops.domain.model.SessionRole
import com.android.serveeasyops.domain.model.SessionState
import com.google.gson.JsonParseException
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

enum class SignInResult {
    SUCCESS, INVALID_INPUT, BAD_CREDENTIALS, FORBIDDEN_ROLE, CONNECTION_ERROR, SERVER_ERROR,
    STORAGE_ERROR,
}

interface SessionRepository {
    val state: StateFlow<SessionState>
    suspend fun restore()
    suspend fun signIn(email: String, password: String): SignInResult
    suspend fun signOut()
}

class DefaultSessionRepository internal constructor(
    private val api: ApiService,
    private val sessions: SessionManager,
    private val devices: DeviceRegistration? = null,
) : SessionRepository {
    @Inject constructor(
        devices: DeviceRegistration, api: ApiService, sessions: SessionManager,
    ) : this(api, sessions, devices)

    override val state = sessions.state

    override suspend fun restore() = withContext(Dispatchers.IO) { sessions.restore() }

    override suspend fun signIn(email: String, password: String): SignInResult {
        val response = try {
            api.login(LoginRequest(email, password))
        } catch (_: JsonParseException) {
            return SignInResult.SERVER_ERROR
        } catch (_: IOException) {
            return SignInResult.CONNECTION_ERROR
        }
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            return when (response.code()) {
                400 -> SignInResult.INVALID_INPUT
                401 -> SignInResult.BAD_CREDENTIALS
                403 -> SignInResult.FORBIDDEN_ROLE
                else -> SignInResult.SERVER_ERROR
            }
        }
        val body = response.body() ?: return SignInResult.SERVER_ERROR
        val role = SessionRole.entries.firstOrNull { it.name == body.user?.role }
            ?: return SignInResult.FORBIDDEN_ROLE
        val userId = body.user?.id?.takeIf(String::isNotBlank) ?: return SignInResult.SERVER_ERROR
        val token = body.accessToken?.takeIf { it.isNotBlank() && it.none(Char::isWhitespace) }
            ?: return SignInResult.SERVER_ERROR
        val seconds = body.expiresInSeconds ?: return SignInResult.SERVER_ERROR
        val now = System.currentTimeMillis()
        if (seconds <= 0 || seconds > (Long.MAX_VALUE - now) / 1000) return SignInResult.SERVER_ERROR
        return withContext(Dispatchers.IO) {
            try {
                val scope = MessageDigest.getInstance("SHA-256")
                    .digest(email.trim().lowercase().encodeToByteArray())
                    .joinToString("") { "%02x".format(it) }
                sessions.save(StoredSession(token, now + seconds * 1000, role, scope, userId))
                SignInResult.SUCCESS
            } catch (_: Exception) {
                SignInResult.STORAGE_ERROR
            }
        }
    }

    override suspend fun signOut() = withContext(Dispatchers.IO) {
        val owner = sessions.currentSession()
        devices?.revoke(owner)
        synchronized(sessions) {
            if (sessions.activeSession.value === owner) sessions.signOut()
        }
    }
}
