package com.android.serveeasyops.ui.screens.login

import androidx.lifecycle.SavedStateHandle
import com.android.serveeasyops.data.repository.SessionRepository
import com.android.serveeasyops.data.repository.SignInResult
import com.android.serveeasyops.domain.model.SessionState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {
    @Test
    fun validatesDraftAndSuppressesDuplicateSubmissionUntilSuccess() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakeSessionRepository()
            val saved = SavedStateHandle()
            val model = LoginViewModel(repository, saved)
            model.submit()
            assertEquals(EmailError.REQUIRED, model.uiState.value.emailError)
            assertTrue(model.uiState.value.passwordRequired)
            model.updateEmail("not-an-email")
            model.updatePassword("password")
            model.submit()
            assertEquals(EmailError.INVALID, model.uiState.value.emailError)
            assertEquals(0, repository.signInCalls)

            model.updateEmail("admin@example.test")
            model.submit()
            assertTrue(model.uiState.value.submitting)
            model.submit()
            runCurrent()
            assertEquals(1, repository.signInCalls)
            repository.result.complete(SignInResult.SUCCESS)
            runCurrent()
            assertFalse(model.uiState.value.submitting)
            assertEquals(SignInResult.SUCCESS, model.uiState.value.result)
            assertEquals("", model.uiState.value.password)
            assertEquals(setOf("work_email"), saved.keys())
            assertEquals("admin@example.test", LoginViewModel(repository, saved).uiState.value.email)
            runCurrent()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun failedCredentialsPreserveEmailAndAllowRetry() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repository = FakeSessionRepository()
            val model = LoginViewModel(repository, SavedStateHandle())
            model.updateEmail("staff1@example.test")
            repository.result.complete(SignInResult.BAD_CREDENTIALS)
            model.updatePassword("wrong")
            model.submit()
            runCurrent()
            assertEquals(SignInResult.BAD_CREDENTIALS, model.uiState.value.result)
            assertEquals("staff1@example.test", model.uiState.value.email)
            assertEquals("wrong", model.uiState.value.password)
            assertFalse(model.uiState.value.submitting)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class FakeSessionRepository : SessionRepository {
        override val state = MutableStateFlow<SessionState>(SessionState.SignedOut())
        val result = CompletableDeferred<SignInResult>()
        var signInCalls = 0
            private set

        override suspend fun restore() = Unit

        override suspend fun signIn(email: String, password: String): SignInResult {
            signInCalls++
            return result.await()
        }

        override suspend fun signOut() = Unit
    }
}
