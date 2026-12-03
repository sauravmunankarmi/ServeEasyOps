package com.android.serveeasyops.ui.screens.schedule

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.android.serveeasyops.R
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingStatus
import com.android.serveeasyops.ui.components.NoticeAction
import com.android.serveeasyops.ui.components.StatusNotice
import com.android.serveeasyops.ui.theme.OpsLayout
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AllBookingsScreen(
    bookings: LazyPagingItems<Booking>, query: ScheduleQuery, onQuery: (ScheduleQuery) -> Unit,
    zone: ZoneId, today: LocalDate, lastSync: Instant?, list: LazyListState,
    onOpen: (String) -> Unit, opener: @Composable (String) -> Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    val time = remember(zone, locale) { DateTimeFormatter.ofPattern("HH:mm", locale).withZone(zone) }
    val date = remember(locale) { DateTimeFormatter.ofPattern("EEE, d MMMM", locale) }
    val refresh = bookings.loadState.refresh
    val count = bookings.itemCount
    PullToRefreshBox(isRefreshing = refresh is LoadState.Loading && count > 0, onRefresh = bookings::refresh) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(OpsLayout.screenPadding)) {
            item(key = "filters") { BookingFiltersBar(query, onQuery, today) }
            if (count == 0) {
                item {
                    val minimumHeight = if (refresh is LoadState.Error) Modifier.padding(top = 12.dp).heightIn(min = 120.dp)
                    else Modifier.fillParentMaxHeight(0.45f)
                    Box(Modifier.fillMaxWidth().then(minimumHeight), contentAlignment = Alignment.Center) {
                        when (refresh) {
                            is LoadState.Loading -> CircularProgressIndicator()
                            is LoadState.Error -> StatusNotice(R.string.schedule_load_error) {
                                NoticeAction(R.string.retry, bookings::retry)
                            }
                            else -> if (query != ScheduleQuery()) {
                                Recovery(R.string.no_matches, R.string.clear_filters) { onQuery(ScheduleQuery()) }
                            } else Text(stringResource(R.string.no_matches))
                        }
                    }
                }
            }
            val rows = bookings.itemSnapshotList.items
            items(count = rows.size, key = { rows[it].id }) { index ->
                // Send the viewport hint to Paging. Bind keys, headers and rows to one presentation snapshot.
                if (index < bookings.itemCount) bookings[index]
                val booking = rows[index]
                val day = booking.slot.atZone(zone).toLocalDate()
                if (index == 0 || rows[index - 1].slot.atZone(zone).toLocalDate() != day) {
                    Text(date.format(day), Modifier.padding(top = 20.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
                    if (index == 0 && lastSync != null) Text(
                        stringResource(R.string.last_synced, time.format(lastSync)), Modifier.padding(bottom = 8.dp),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider()
                }
                VisitRow(booking, time::format, onOpen, opener(booking.id))
            }
            if (count > 0) item {
                Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                    when (bookings.loadState.append) {
                        is LoadState.Error -> StatusNotice(R.string.schedule_append_error) {
                            NoticeAction(R.string.retry, bookings::retry)
                        }
                        is LoadState.Loading -> CircularProgressIndicator()
                        else -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun BookingFiltersBar(query: ScheduleQuery, onQuery: (ScheduleQuery) -> Unit, today: LocalDate) {
    var statusMenu by remember { mutableStateOf(false) }
    var datesOpen by rememberSaveable { mutableStateOf(false) }
    val pattern = DateTimeFormatter.ofPattern("d MMM", LocalConfiguration.current.locales[0])
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query.customer, onValueChange = { onQuery(query.copy(customer = it)) },
            modifier = Modifier.fillMaxWidth(), singleLine = true, shape = OpsLayout.inputShape,
            label = { Text(stringResource(R.string.search_customer)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
            trailingIcon = if (query.customer.isEmpty()) null else {{
                IconButton(onClick = { onQuery(query.copy(customer = "")) }) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear_search))
                }
            }},
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedContainerColor = MaterialTheme.colorScheme.surface),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box {
                ScheduleFilterChip(stringResource(query.status?.labelId() ?: R.string.status_filter), query.status != null) { statusMenu = true }
                DropdownMenu(expanded = statusMenu, onDismissRequest = { statusMenu = false }) {
                    (listOf(null) + BookingStatus.entries).forEach { status ->
                        DropdownMenuItem(text = { Text(stringResource(status?.labelId() ?: R.string.any_status)) }, onClick = {
                            onQuery(query.copy(status = status))
                            statusMenu = false
                        })
                    }
                }
            }
            val label = when {
                query.start == null -> stringResource(R.string.date_range)
                query.start == query.end -> pattern.format(query.start)
                else -> pattern.format(query.start) + " – " + pattern.format(query.end)
            }
            ScheduleFilterChip(label, query.start != null) { datesOpen = true }
        }
    }
    if (datesOpen) RangeDialog(query, today, onDismiss = { datesOpen = false }) { start, end ->
        onQuery(query.copy(start = start, end = end))
        datesOpen = false
    }
}

@Composable
private fun ScheduleFilterChip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(text) },
        leadingIcon = if (selected) {{ Icon(painterResource(R.drawable.ic_check), null, Modifier.size(16.dp)) }} else null,
        trailingIcon = { Icon(painterResource(R.drawable.ic_expand), null, Modifier.size(16.dp)) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangeDialog(query: ScheduleQuery, today: LocalDate, onDismiss: () -> Unit, onApply: (LocalDate, LocalDate) -> Unit) {
    // Material picker values encode calendar days at UTC midnight, regardless of the booking time zone.
    fun LocalDate.utcMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun Long.asDay() = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
    val picker = rememberDateRangePickerState(initialSelectedStartDateMillis = query.start?.utcMillis(),
        initialSelectedEndDateMillis = query.end?.utcMillis(), initialDisplayedMonthMillis = (query.start ?: today).utcMillis())
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                DateRangePicker(state = picker, modifier = Modifier.weight(1f))
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    val start = picker.selectedStartDateMillis
                    val end = picker.selectedEndDateMillis
                    Button(onClick = { if (start != null && end != null) onApply(start.asDay(), end.asDay()) },
                        enabled = start != null && end != null && start <= end) { Text(stringResource(R.string.apply)) }
                }
            }
        }
    }
}
