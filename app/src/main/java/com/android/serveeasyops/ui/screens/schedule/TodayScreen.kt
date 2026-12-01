package com.android.serveeasyops.ui.screens.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.serveeasyops.R
import com.android.serveeasyops.di.pitchClock
import com.android.serveeasyops.domain.model.BookingStatus
import com.android.serveeasyops.ui.theme.OpsLayout
import com.android.serveeasyops.ui.theme.ServeEasyOpsTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

@Composable
internal fun TodayRoute(viewModel: TodayViewModel, onSignOut: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LaunchedEffect(viewModel) { viewModel.refreshDay() }
    TodayScreen(state, onSignOut, onRetry = { scope.launch { viewModel.refreshDay() } })
}

@Composable
private fun TodayScreen(state: TodayUiState, onSignOut: () -> Unit, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = OpsLayout.contentMaxWidth).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = OpsLayout.screenPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.schedule_title),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                )
                TextButton(onClick = onSignOut, modifier = Modifier.heightIn(min = OpsLayout.touchTarget)) {
                    Text(stringResource(R.string.session_sign_out))
                }
            }
            TodayBody(state = state, onRetry = onRetry, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
internal fun TodayBody(
    state: TodayUiState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onStatusSelected: ((BookingStatus) -> Unit)? = null,
    onOpen: ((String) -> Unit)? = null,
) {
    val locale = LocalConfiguration.current.locales[0]
    val slotFormatter = remember(locale, state.zone) {
        DateTimeFormatter.ofPattern("HH:mm", locale).withZone(state.zone)
    }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(OpsLayout.screenPadding)) {
        item {
            TodayHeading(state.date, state.counts.takeIf { state.complete }, onStatusSelected)
        }
        item {
            Text(
                stringResource(R.string.today_visits),
                Modifier.padding(top = OpsLayout.sectionGap),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        if (state.failed) {
            item {
                Column(Modifier.padding(top = OpsLayout.elementGap)) {
                    Text(stringResource(R.string.schedule_load_error), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
            }
        }
        when {
            state.visits.isNotEmpty() -> items(state.visits, key = { it.id }) { booking ->
                VisitRow(booking, slotFormatter::format, onOpen)
            }
            state.loading && !state.complete -> item {
                Box(
                    Modifier.fillMaxWidth().fillParentMaxHeight(0.32f),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }
            }
            state.complete -> item {
                Text(
                    stringResource(R.string.today_empty),
                    Modifier.padding(top = OpsLayout.elementGap),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TodayHeading(
    date: LocalDate,
    counts: TodayCounts?,
    onStatusSelected: ((BookingStatus) -> Unit)?,
) {
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { DateTimeFormatter.ofPattern("EEEE, d MMMM", locale) }
    Text(stringResource(R.string.today_title), style = MaterialTheme.typography.titleMedium)
    Text(
        formatter.format(date),
        modifier = Modifier.padding(top = OpsLayout.labelGap, bottom = OpsLayout.elementGap),
        style = MaterialTheme.typography.headlineMedium,
    )
    TodaySummary(counts, onStatusSelected)
}

@Composable
internal fun TodaySummary(counts: TodayCounts?, onStatusSelected: ((BookingStatus) -> Unit)?) {
    val metrics = listOf(
        BookingStatus.PENDING to counts?.pending,
        BookingStatus.CONFIRMED to counts?.confirmed,
        BookingStatus.IN_PROGRESS to counts?.inProgress,
    )
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = OpsLayout.cardShape,
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(OpsLayout.cardPadding)) {
            if (LocalDensity.current.fontScale >= 1.35f || maxWidth < 250.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(OpsLayout.labelGap)) {
                    metrics.forEach { (status, count) ->
                        val action = metricAction(status, onStatusSelected)
                        Row(
                            Modifier.fillMaxWidth().then(action).heightIn(min = OpsLayout.touchTarget),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MetricLabel(status, Modifier.weight(1f))
                            MetricValue(count)
                        }
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(OpsLayout.elementGap)) {
                    metrics.forEach { (status, count) ->
                        val action = metricAction(status, onStatusSelected)
                        Column(Modifier.weight(1f).then(action).heightIn(min = OpsLayout.touchTarget)) {
                            MetricValue(count)
                            MetricLabel(status)
                        }
                    }
                }
            }
        }
    }
}

private fun metricAction(status: BookingStatus, onSelect: ((BookingStatus) -> Unit)?): Modifier =
    if (onSelect == null) Modifier else Modifier.clickable(role = Role.Button) { onSelect(status) }

@Composable
private fun MetricLabel(status: BookingStatus, modifier: Modifier = Modifier) {
    Text(
        stringResource(status.labelId()),
        modifier,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun MetricValue(count: Int?) {
    Text(
        count?.toString() ?: stringResource(R.string.schedule_count_waiting),
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.headlineMedium,
    )
}

@Preview(name = "Pitch counts", widthDp = 360)
@Preview(name = "Pitch counts · Large text", widthDp = 360, fontScale = 1.8f)
@Composable
private fun TodayPitchPreview() = TodayPreview(TodayCounts(2, 1, 1))

@Preview(name = "Empty day", widthDp = 360)
@Composable
private fun TodayEmptyPreview() = TodayPreview(TodayCounts())

@Composable
private fun TodayPreview(counts: TodayCounts) {
    ServeEasyOpsTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.padding(OpsLayout.screenPadding)) {
                TodayHeading(LocalDate.now(pitchClock), counts, onStatusSelected = {})
            }
        }
    }
}
