package com.android.serveeasyops.ui.screens.login

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.android.serveeasyops.data.repository.SessionRepository
import com.android.serveeasyops.data.repository.SignInResult
import com.android.serveeasyops.domain.validation.isValidWorkEmail
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val emailError: EmailError? = null,
    val passwordRequired: Boolean = false,
    val submitting: Boolean = false,
    val result: SignInResult? = null,
) {
    override fun toString(): String = "LoginUiState(submitting=$submitting, result=$result)"
}

enum class EmailError { REQUIRED, INVALID }

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val repository: SessionRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(LoginUiState(email = savedState[EMAIL_KEY] ?: ""))
    val uiState = mutableUiState.asStateFlow()

    fun updateEmail(email: String) {
        val state = mutableUiState.value
        if (state.submitting) return
        savedState[EMAIL_KEY] = email
        mutableUiState.value = state.copy(email = email, emailError = null, result = null)
    }

    fun updatePassword(password: String) {
        val state = mutableUiState.value
        if (!state.submitting) {
            mutableUiState.value = state.copy(
                password = password, passwordRequired = false, result = null,
            )
        }
    }

    fun submit() {
        val state = mutableUiState.value
        if (state.submitting) return
        val email = state.email.trim()
        val emailError = when {
            email.isEmpty() -> EmailError.REQUIRED
            !isValidWorkEmail(email) -> EmailError.INVALID
            else -> null
        }
        val passwordRequired = state.password.isBlank()
        if (emailError != null || passwordRequired) {
            mutableUiState.value = state.copy(
                emailError = emailError, passwordRequired = passwordRequired, result = null,
            )
            return
        }
        mutableUiState.value = state.copy(
            emailError = null, passwordRequired = false, submitting = true, result = null,
        )
        viewModelScope.launch {
            val result = repository.signIn(email, state.password)
            mutableUiState.value = mutableUiState.value.copy(
                password = if (result == SignInResult.SUCCESS) "" else state.password,
                submitting = false,
                result = result,
            )
        }
    }

    private companion object {
        const val EMAIL_KEY = "work_email"
    }
}
