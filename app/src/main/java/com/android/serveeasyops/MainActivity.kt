package com.android.serveeasyops

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.serveeasyops.navigation.AppNavigation
import com.android.serveeasyops.ui.screens.login.LoginRoute
import com.android.serveeasyops.ui.screens.login.LoginViewModel
import com.android.serveeasyops.ui.session.SessionViewModel
import com.android.serveeasyops.ui.theme.ServeEasyOpsTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val loginViewModel: LoginViewModel by viewModels()
    private val sessionViewModel: SessionViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ServeEasyOpsTheme {
                val session by sessionViewModel.sessionState.collectAsStateWithLifecycle()
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    AppNavigation(
                        session = session,
                        onSignOut = sessionViewModel::signOut,
                        modifier = Modifier.padding(innerPadding),
                    ) { expired ->
                        LoginRoute(viewModel = loginViewModel, expired = expired)
                    }
                }
            }
        }
    }
}
