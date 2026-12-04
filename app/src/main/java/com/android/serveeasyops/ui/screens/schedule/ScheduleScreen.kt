package com.android.serveeasyops.ui.screens.schedule

import android.net.ConnectivityManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import com.android.serveeasyops.R
import com.android.serveeasyops.data.remote.observeConnectivity
import com.android.serveeasyops.navigation.BookingLink
import com.android.serveeasyops.telemetry.AppTelemetry
import com.android.serveeasyops.ui.components.NoticeAction
import com.android.serveeasyops.ui.components.NoticeKind
import com.android.serveeasyops.ui.components.StatusNotice
import com.android.serveeasyops.ui.screens.detail.BookingDetailRoute
import com.android.serveeasyops.ui.screens.detail.BookingDetailViewModel
import com.android.serveeasyops.ui.screens.map.VisitMapRoute
import com.android.serveeasyops.ui.theme.OpsLayout

@Composable
internal fun ScheduleRoute(
    today: TodayViewModel, all: AllBookingsViewModel, detail: BookingDetailViewModel,
    onOpenCatalogue: (() -> Unit)? = null,
    bookingLink: BookingLink? = null, onLinkHandled: () -> Unit = {},
    onBookingAlerts: (() -> Unit)? = null, onSignOut: () -> Unit,
) {
    val state by today.uiState.collectAsStateWithLifecycle()
    val query by all.query.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val connectivity = remember(context) { context.getSystemService(ConnectivityManager::class.java) }
    val connection = remember(connectivity) { connectivity.observeConnectivity() }
    val online by connection.collectAsStateWithLifecycle(initialValue = connectivity.activeNetwork != null)
    LaunchedEffect(state.date) { today.refreshDay() }
    var allTab by rememberSaveable { mutableStateOf(false) }
    var mapOpen by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val testCrash = rememberTestCrashAction()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    val todayList = rememberLazyListState()
    val allList = rememberLazyListState()
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    val tabFocus = remember { FocusRequester() }
    var unavailableLink by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(bookingLink) {
        if (bookingLink != null) {
            allTab = false
            mapOpen = false
            menu = false
            source = null
            selectedId = bookingLink.id
            unavailableLink = bookingLink.id == null
            onLinkHandled()
        }
    }
    if (mapOpen) {
        VisitMapRoute(state, detail, online = online, onRetryDay = today::refreshDay) { mapOpen = false }
        return
    }
    fun open(id: String, key: String) {
        source = key
        selectedId = id
    }
    val opener: @Composable (String) -> Modifier = { key ->
        val requester = remember(key) { FocusRequester() }
        DisposableEffect(key) {
            requesters[key] = requester
            onDispose { requesters.remove(key, requester) }
        }
        Modifier.focusRequester(requester)
    }

    LaunchedEffect(selectedId) {
        if (selectedId == null && source != null) {
            val restored = requesters[source]?.requestFocus() == true
            if (!restored) tabFocus.requestFocus()
            source = null
        }
    }
    BackHandler(enabled = allTab && selectedId == null) { allTab = false }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = OpsLayout.contentMaxWidth).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.schedule_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = {
                    if (!mapOpen) {
                        mapOpen = true
                        AppTelemetry.mapOpened()
                    }
                }) { Text(stringResource(R.string.visit_map)) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(painterResource(R.drawable.ic_more), stringResource(R.string.more_options)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (onOpenCatalogue != null) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.service_catalogue)) }, onClick = {
                                menu = false
                                onOpenCatalogue()
                            })
                        }
                        if (allTab && query.start != null) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.clear_dates)) }, onClick = {
                                all.setQuery(query.copy(start = null, end = null))
                                menu = false
                            })
                        }
                        if (allTab && query != ScheduleQuery()) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.clear_filters)) }, onClick = {
                                all.setQuery(ScheduleQuery())
                                menu = false
                            })
                        }
                        if (onBookingAlerts != null) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.booking_alerts)) }, onClick = {
                                menu = false
                                onBookingAlerts()
                            })
                        }
                        TestCrashMenuItem(testCrash) { menu = false }
                        DropdownMenuItem(text = { Text(stringResource(R.string.session_sign_out)) },
                            onClick = { menu = false; onSignOut() })
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).clip(OpsLayout.cardShape)
                .background(MaterialTheme.colorScheme.surfaceVariant).selectableGroup().padding(3.dp)) {
                listOf(R.string.today_title, R.string.all_bookings).forEachIndexed { index, label ->
                    val isAll = index == 1
                    val active = allTab == isAll
                    val inset by animateColorAsState(if (active) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant,
                        animationSpec = tween(120), label = "Tab selection")
                    val selected = if (active) Modifier.focusRequester(tabFocus) else Modifier
                    Box(Modifier.weight(1f).clip(OpsLayout.inputShape).background(inset).then(selected)
                        .selectable(active, role = Role.Tab) { allTab = isAll }.heightIn(min = 48.dp).padding(4.dp),
                        contentAlignment = Alignment.Center) {
                        Text(stringResource(label), style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            if (!online) {
                StatusNotice(
                    R.string.network_offline,
                    Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
                    kind = NoticeKind.Offline,
                )
            }
            if (allTab) {
                val pages = all.bookings.collectAsLazyPagingItems()
                if (pages.loadState.refresh is LoadState.Error && pages.itemCount > 0) {
                    RefreshErrorNotice(pages::retry)
                }
                AllBookingsScreen(pages, query, all::setQuery, state.zone, state.date, state.lastSync,
                    allList, { open(it, it) }, opener)
            } else {
                if (state.failed && (state.complete || state.visits.isNotEmpty())) {
                    RefreshErrorNotice(today::refreshDay)
                }
                TodayBody(state, todayList, today::refreshDay, { status ->
                    all.setQuery(ScheduleQuery(status = status, start = state.date, end = state.date))
                    allList.requestScrollToItem(0)
                    allTab = true
                }, ::open, opener)
            }
        }
    }
    if (unavailableLink) {
        AlertDialog(
            onDismissRequest = { unavailableLink = false },
            title = { Text(stringResource(R.string.booking_unavailable)) },
            text = { StatusNotice(R.string.booking_unavailable_for_account) },
            confirmButton = {
                TextButton(onClick = { unavailableLink = false }) { Text(stringResource(R.string.back_schedule)) }
            },
        )
    }
    selectedId?.let { id -> BookingDetailRoute(id, state.zone, detail) { selectedId = null } }
}

@Composable
private fun RefreshErrorNotice(retry: () -> Unit) {
    StatusNotice(
        R.string.refresh_error,
        Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
        detail = R.string.refresh_stale_schedule,
    ) {
        NoticeAction(R.string.retry, retry)
    }
}
