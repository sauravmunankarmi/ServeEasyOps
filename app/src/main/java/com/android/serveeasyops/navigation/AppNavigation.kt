package com.android.serveeasyops.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import com.android.serveeasyops.R
import com.android.serveeasyops.domain.model.SessionState

private enum class Destination { Login, Today }

@Composable
fun AppNavigation(
    session: SessionState,
    onSignOut: () -> Unit,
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
                        Destination.Today -> TodayScreen(onSignOut = onSignOut)
                    }
                }
            },
        )
    }
}

@Composable
private fun TodayScreen(onSignOut: () -> Unit) {
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.today_title), style = MaterialTheme.typography.headlineMedium)
        Button(onClick = onSignOut) { Text(stringResource(R.string.session_sign_out)) }
    }
}
