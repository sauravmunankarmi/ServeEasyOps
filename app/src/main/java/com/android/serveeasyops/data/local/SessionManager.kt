package com.android.serveeasyops.data.local

import com.android.serveeasyops.domain.model.SessionState
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@Singleton
class SessionManager @Inject constructor(private val storage: SessionStorage) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableState = MutableStateFlow<SessionState>(SessionState.Restoring)
    val state = mutableState.asStateFlow()
    private val mutableSession = MutableStateFlow<StoredSession?>(null)
    internal val activeSession = mutableSession.asStateFlow()
    private var expiryJob: Job? = null

    @Synchronized
    fun restore() {
        if (state.value != SessionState.Restoring) return
        val saved = try {
            storage.read()
        } catch (_: Exception) {
            storage.clear()
            null
        }
        when {
            saved == null -> mutableState.value = SessionState.SignedOut()
            saved.expiresAtMillis <= System.currentTimeMillis() -> clear(expired = true)
            else -> activate(saved)
        }
    }

    @Synchronized
    fun save(session: StoredSession) {
        storage.write(session)
        activate(session)
    }

    @Synchronized
    fun currentSession(): StoredSession? {
        restore()
        val session = activeSession.value ?: return null
        if (session.expiresAtMillis > System.currentTimeMillis()) return session
        expire(session)
        return null
    }

    @Synchronized
    fun expire(session: StoredSession) {
        if (activeSession.value === session) clear(expired = true)
    }

    @Synchronized
    fun signOut() = clear(expired = false)

    private fun activate(session: StoredSession) {
        expiryJob?.cancel()
        mutableSession.value = session
        mutableState.value = SessionState.SignedIn(session.role)
        expiryJob = scope.launch {
            while (true) {
                val remaining = session.expiresAtMillis - System.currentTimeMillis()
                if (remaining <= 0) break
                delay(remaining)
            }
            expire(session)
        }
    }

    private fun clear(expired: Boolean) {
        expiryJob?.cancel()
        mutableSession.value = null
        storage.clear()
        mutableState.value = SessionState.SignedOut(expired)
    }
}
