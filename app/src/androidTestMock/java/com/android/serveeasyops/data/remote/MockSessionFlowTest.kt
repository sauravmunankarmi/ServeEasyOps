package com.android.serveeasyops.data.remote

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.serveeasyops.MainActivity
import com.android.serveeasyops.data.local.KeystoreSessionStorage
import com.android.serveeasyops.data.local.StoredSession
import com.android.serveeasyops.data.remote.dto.LoginRequest
import com.android.serveeasyops.di.MockTestEntryPoint
import com.android.serveeasyops.domain.model.SessionRole
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MockSessionFlowTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val graph get() =
        EntryPointAccessors.fromApplication(context, MockTestEntryPoint::class.java)

    @Test
    fun mockLoginReturnsContractResponses() = runBlocking<Unit> {
        val api = graph.apiService()
        val admin = api.login(LoginRequest("admin@example.test", PASSWORD))
        assertEquals(200, admin.code())
        assertNotNull(admin.body()?.accessToken)
        assertEquals(3600L, admin.body()?.expiresInSeconds)
        assertEquals("ADMIN", admin.body()?.user?.role)
        for (number in 1..3) {
            val user = api.login(LoginRequest("staff$number@example.test", PASSWORD)).body()?.user
            assertEquals("STAFF", user?.role)
            assertEquals("staff$number", user?.id)
        }
        assertEquals(400, api.login(LoginRequest("invalid", "")).code())
        assertEquals(401, api.login(LoginRequest("admin@example.test", "wrong")).code())
        assertEquals(403, api.login(LoginRequest("guest@example.test", PASSWORD)).code())
    }

    @Test
    fun restoresEmailAndRoutesBothRolesAndRejectedSession() {
        val repository = graph.sessionRepository()
        runBlocking { repository.signOut() }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                waitForText("Sign in")
                compose.onNode(hasText("Sign in") and hasClickAction()).performClick()
                waitForText("Enter a valid work email")
                waitForText("Enter your password")

                field("Work email", "guest@example.test")
                field("Password", PASSWORD)
                scenario.recreate()
                waitForText("guest@example.test")
                compose.onNode(hasText("Sign in") and hasClickAction()).performClick()
                waitForText("This app is for staff and admins")
                compose.onNodeWithText("guest@example.test").assertIsDisplayed()

                field("Work email", "admin@example.test")
                field("Password", "wrong")
                compose.onNode(hasText("Sign in") and hasClickAction()).performClick()
                waitForText("Check your email and password")
                compose.onNodeWithText("admin@example.test").assertIsDisplayed()
                field("Password", PASSWORD)
                compose.onNode(hasText("Sign in") and hasClickAction()).performClick()
                waitForText("Today")

                runBlocking(Dispatchers.IO) {
                    val persisted = checkNotNull(KeystoreSessionStorage(context).read())
                    assertEquals(SessionRole.ADMIN, persisted.role)
                    val bytes = File(context.noBackupFilesDir, "session.bin").readBytes()
                    assertFalse(bytes.toString(Charsets.ISO_8859_1).contains(persisted.token))
                }
                scenario.recreate()
                waitForText("Today")
                Espresso.pressBackUnconditionally()
                compose.onNodeWithText("Sign in").assertDoesNotExist()
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                waitForText("Today")
                compose.onNodeWithContentDescription("More options").performClick()
                compose.onNodeWithText("Sign out").performClick()
                waitForText("Sign in")
                compose.onNode(hasText("Sign in") and hasClickAction()).performClick()
                waitForText("Enter your password")
                field("Work email", "staff1@example.test")
                field("Password", PASSWORD)
                compose.onNode(hasText("Sign in") and hasClickAction()).performClick()
                waitForText("Today")

                runBlocking(Dispatchers.IO) {
                    graph.sessionManager().save(StoredSession("rejected", Long.MAX_VALUE, SessionRole.STAFF, "rejected", "staff1"))
                    val response = graph.bookingRepository().getBooking("booking-001")
                    assertEquals(401, response.code())
                    response.errorBody()?.close()
                }
                waitForText("Your session expired. Sign in again.")
                compose.onNodeWithText("Today").assertDoesNotExist()
                Espresso.pressBackUnconditionally()
                compose.onNodeWithText("Today").assertDoesNotExist()
            }
        } finally {
            runBlocking { repository.signOut() }
        }
    }

    private fun field(label: String, value: String) {
        compose.onNode(hasSetTextAction() and hasText(label)).performTextReplacement(value)
    }

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
        val matcher = if (text == "Sign in") hasText(text) and hasClickAction() else hasText(text)
        compose.onNode(matcher).assertIsDisplayed()
    }

    private companion object {
        const val PASSWORD = "MockPass123!"
    }
}
