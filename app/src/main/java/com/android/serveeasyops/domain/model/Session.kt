package com.android.serveeasyops.domain.model

enum class SessionRole { ADMIN, STAFF }

sealed interface SessionState {
    data object Restoring : SessionState
    data class SignedOut(val expired: Boolean = false) : SessionState
    data class SignedIn(val role: SessionRole) : SessionState
}
