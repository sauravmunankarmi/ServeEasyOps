package com.android.serveeasyops.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import com.android.serveeasyops.domain.model.SessionState

private enum class Destination { Login, Today }

@Composable
fun AppNavigation(
    session: SessionState,
    todayContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    loginContent: @Composable (expired: Boolean) -> Unit,
) {
    val destination = when (session) {
        SessionState.Restoring -> {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return
        }
        is SessionState.SignedOut -> Destination.Login
        is SessionState.SignedIn -> Destination.Today
    }

    // Session changes replace the root and discard its composition and Back history.
    key(destination) {
        NavDisplay(
            backStack = listOf(destination),
            onBack = {},
            modifier = modifier.fillMaxSize(),
            entryProvider = { route ->
                NavEntry(route, contentKey = route.name) {
                    when (route) {
                        Destination.Login -> loginContent(
                            (session as? SessionState.SignedOut)?.expired == true,
                        )
                        Destination.Today -> todayContent()
                    }
                }
            },
        )
    }
}
