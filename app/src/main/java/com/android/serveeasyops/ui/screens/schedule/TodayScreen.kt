package com.android.serveeasyops.ui.screens.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.serveeasyops.R
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingStatus
import com.android.serveeasyops.ui.components.NoticeAction
import com.android.serveeasyops.ui.components.StatusNotice
import com.android.serveeasyops.ui.theme.LocalDaybook
import com.android.serveeasyops.ui.theme.OpsLayout
import com.android.serveeasyops.ui.theme.ServeEasyOpsTheme
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TodayBody(
    state: TodayUiState,
    list: LazyListState,
    onRefresh: () -> Unit,
    onStatusSelected: (BookingStatus) -> Unit,
    onOpen: (String, String) -> Unit,
    opener: @Composable (String) -> Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    fun format(pattern: String) = DateTimeFormatter.ofPattern(pattern, locale).withZone(state.zone)
    val time = remember(locale, state.zone) { format("HH:mm") }
    PullToRefreshBox(isRefreshing = state.loading && state.complete, onRefresh = onRefresh) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(OpsLayout.screenPadding)) {
            item {
                Text(format("EEEE").format(state.date), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(format("d MMMM").format(state.date), style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(12.dp))
                TodaySummary(state.counts.takeIf { state.complete }, onStatusSelected)
            }
            state.nextVisit?.let { next ->
                item(key = "next-visit") {
                    Spacer(Modifier.height(12.dp))
                    NextVisit(next, time.format(next.slot), opener("slip")) { onOpen(next.id, "slip") }
                }
            }
            item {
                FlowRow(
                    Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.Center,
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.today_visits), style = MaterialTheme.typography.titleLarge)
                    state.lastSync?.let {
                        Text(stringResource(R.string.last_synced, time.format(it)), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (state.visits.isNotEmpty()) {
                items(state.visits, key = { it.id }) { booking ->
                    VisitRow(booking, time::format, { onOpen(it, it) }, opener(booking.id))
                }
            } else {
                item {
                    val minimumHeight = if (state.failed) Modifier.heightIn(min = 120.dp)
                    else Modifier.fillParentMaxHeight(0.33f)
                    Box(Modifier.fillMaxWidth().then(minimumHeight), contentAlignment = Alignment.Center) {
                        when {
                            state.loading && !state.complete -> CircularProgressIndicator()
                            state.failed && !state.complete -> StatusNotice(R.string.schedule_load_error) {
                                NoticeAction(R.string.retry, onRefresh)
                            }
                            state.complete -> Text(stringResource(R.string.today_empty))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Recovery(message: Int, action: Int, onAction: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(message), style = MaterialTheme.typography.bodyLarge)
        TextButton(onClick = onAction) { Text(stringResource(action)) }
    }
}

@Composable
private fun NextVisit(booking: Booking, time: String, modifier: Modifier, onOpen: () -> Unit) {
    val colors = LocalDaybook.current
    BoxWithConstraints(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.ticket)
            .clickable(role = Role.Button, onClick = onOpen),
    ) {
        val stub = maxWidth > 265.dp && LocalDensity.current.fontScale < 1.6f
        Column(Modifier.padding(start = 16.dp, top = 14.dp, end = if (stub) 64.dp else 16.dp, bottom = 14.dp)) {
            Text(stringResource(R.string.next_visit), color = colors.accent, style = MaterialTheme.typography.labelMedium)
            Text(time, color = colors.onTicket, style = MaterialTheme.typography.displayLarge)
            Spacer(Modifier.height(6.dp))
            Text(booking.customer, color = colors.onTicket, style = MaterialTheme.typography.titleLarge)
            Text(booking.service, color = colors.muted, style = MaterialTheme.typography.bodyMedium)
        }
        if (stub) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                Row(Modifier.fillMaxHeight().width(52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.ticket_seam), null, Modifier.width(8.dp).fillMaxHeight(),
                        contentScale = ContentScale.FillBounds, colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.background))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_arrow), null, tint = colors.accent)
                    }
                }
            }
        }
    }
}

@Composable
internal fun TodaySummary(counts: TodayCounts?, onStatusSelected: ((BookingStatus) -> Unit)?) {
    val metrics = listOf(BookingStatus.PENDING to counts?.pending, BookingStatus.CONFIRMED to counts?.confirmed,
        BookingStatus.IN_PROGRESS to counts?.inProgress)
    val rule = MaterialTheme.colorScheme.outlineVariant
    Surface(shape = OpsLayout.cardShape, border = BorderStroke(1.dp, rule), color = MaterialTheme.colorScheme.surface) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stack = LocalDensity.current.fontScale >= 1.35f || maxWidth < 280.dp
            if (stack) {
                Column {
                    metrics.forEachIndexed { index, (status, count) ->
                        if (index > 0) HorizontalDivider(color = rule)
                        CountCell(status, count, true, onStatusSelected, Modifier.fillMaxWidth())
                    }
                }
            } else {
                Row(Modifier.height(IntrinsicSize.Min)) {
                    metrics.forEachIndexed { index, (status, count) ->
                        if (index > 0) VerticalDivider(Modifier.padding(vertical = 12.dp), color = rule)
                        CountCell(status, count, false, onStatusSelected, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun CountCell(
    status: BookingStatus, count: Int?, stacked: Boolean,
    onSelect: ((BookingStatus) -> Unit)?, modifier: Modifier,
) {
    val action = if (onSelect == null) Modifier else Modifier.clickable(role = Role.Button) { onSelect(status) }
    val cell = modifier.then(action).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp)
    val label: @Composable () -> Unit = {
        Text(stringResource(status.labelId()), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
    }
    val number: @Composable () -> Unit = {
        Text(count?.toString() ?: stringResource(R.string.schedule_count_waiting), style = MaterialTheme.typography.headlineSmall)
    }
    if (stacked) {
        Row(cell, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            label()
            number()
        }
    } else {
        Column(cell) {
            number()
            label()
        }
    }
}

@Preview(widthDp = 360)
@Preview(widthDp = 360, fontScale = 2f)
@Composable
private fun PitchSummaryPreview() = ServeEasyOpsTheme { TodaySummary(TodayCounts(2, 1, 1)) {} }


@Preview(widthDp = 360, name = "Empty day")
@Composable
private fun EmptyCountsPreview() = ServeEasyOpsTheme { TodaySummary(TodayCounts()) {} }
