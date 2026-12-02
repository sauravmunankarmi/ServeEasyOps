package com.android.serveeasyops

import android.os.Bundle
import android.content.Intent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.serveeasyops.navigation.BookingLink
import com.android.serveeasyops.navigation.bookingLink
import com.android.serveeasyops.ui.screens.schedule.BookingAlertsSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.serveeasyops.navigation.AppNavigation
import com.android.serveeasyops.ui.screens.login.LoginRoute
import com.android.serveeasyops.ui.screens.login.LoginViewModel
import com.android.serveeasyops.ui.screens.schedule.ScheduleRoute
import com.android.serveeasyops.ui.screens.schedule.AllBookingsViewModel
import com.android.serveeasyops.ui.screens.schedule.ScheduleQuery
import com.android.serveeasyops.ui.screens.detail.BookingDetailViewModel
import com.android.serveeasyops.domain.model.SessionState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.consumeWindowInsets
import com.android.serveeasyops.ui.screens.schedule.TodayViewModel
import com.android.serveeasyops.ui.session.SessionViewModel
import com.android.serveeasyops.ui.theme.ServeEasyOpsTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val loginViewModel: LoginViewModel by viewModels()
    private val sessionViewModel: SessionViewModel by viewModels()
    private val todayViewModel: TodayViewModel by viewModels()

    private val allBookingsViewModel: AllBookingsViewModel by viewModels()
    private val bookingDetailViewModel: BookingDetailViewModel by viewModels()

    private var pendingLink by mutableStateOf<BookingLink?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        bookingLink(intent)?.let { pendingLink = it }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        pendingLink?.let {
            outState.putBoolean("pending_booking_link", true)
            outState.putString("pending_booking_id", it.id)
            outState.putString("pending_booking_recipient", it.recipient)
        }
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingLink = if (savedInstanceState == null) bookingLink(intent)
        else if (savedInstanceState.getBoolean("pending_booking_link")) BookingLink(
            savedInstanceState.getString("pending_booking_id"),
            savedInstanceState.getString("pending_booking_recipient"),
        ) else null
        enableEdgeToEdge()
        setContent {
            ServeEasyOpsTheme {
                val session by sessionViewModel.sessionState.collectAsStateWithLifecycle()
                LaunchedEffect(session is SessionState.SignedOut) {
                    if (session is SessionState.SignedOut) allBookingsViewModel.setQuery(ScheduleQuery())
                }
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = MaterialTheme.colorScheme.background,
                ) { innerPadding ->
                    AppNavigation(
                        session = session,
                        todayContent = {
                            val app = application as ServeEasyOpsApplication
                            val catalogue = app.catalogueHost
                            val link = pendingLink
                            val request = if (link?.recipient != null &&
                                link.recipient != app.sessions.activeSession.value?.userId
                            ) BookingLink(null, link.recipient) else link
                            val alerts = BookingAlertsSettings()
                            ScheduleRoute(
                                todayViewModel, allBookingsViewModel, bookingDetailViewModel,
                                onSignOut = sessionViewModel::signOut,
                                bookingLink = request,
                                onLinkHandled = { if (pendingLink === link) pendingLink = null },
                                onBookingAlerts = alerts,
                                onOpenCatalogue = if (catalogue.enabled) ({ catalogue.open(this@MainActivity) }) else null,
                            )
                        },
                        modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding),
                    ) { expired ->
                        LoginRoute(viewModel = loginViewModel, expired = expired)
                    }
                }
            }
        }
    }
}
