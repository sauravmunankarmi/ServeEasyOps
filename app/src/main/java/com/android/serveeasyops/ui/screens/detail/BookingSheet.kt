package com.android.serveeasyops.ui.screens.detail

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.serveeasyops.R
import com.android.serveeasyops.data.repository.BookingDetail
import com.android.serveeasyops.data.repository.SyncIssue
import com.android.serveeasyops.domain.model.BookingStatus
import com.android.serveeasyops.ui.screens.schedule.Recovery
import com.android.serveeasyops.ui.screens.schedule.StatusBadge
import com.android.serveeasyops.ui.theme.OpsLayout
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun BookingDetailRoute(id: String, zone: ZoneId, viewModel: BookingDetailViewModel, onClose: () -> Unit) = key(id) {
    val detail by remember(id) { viewModel.observe(id) }.collectAsStateWithLifecycle(initialValue = null)
    val request by viewModel.request.collectAsStateWithLifecycle()
    val sharing = viewModel.sharing?.let { rememberVisitSharing(it, detail?.booking) }
    DisposableEffect(id, viewModel) {
        viewModel.load(id)
        onDispose { viewModel.close(id) }
    }
    BookingSheet(detail, request.takeIf { it.id == id } ?: DetailRequest(id), zone, onClose,
        onRetry = { viewModel.load(id) },
        sharingContent = { sharing?.let { VisitSharingControls(id, it) } },
        onChange = { target ->
            viewModel.change(id, target) {
                if (target == BookingStatus.IN_PROGRESS) sharing?.start?.invoke(false)
            }
        })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookingSheet(
    detail: BookingDetail?, request: DetailRequest, zone: ZoneId, onClose: () -> Unit,
    onRetry: () -> Unit, sharingContent: @Composable () -> Unit = {}, onChange: (BookingStatus) -> Unit,
) {
    val booking = detail?.booking
    ModalBottomSheet(
        onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface, scrimColor = Color.Black.copy(alpha = 0.32f),
        sheetMaxWidth = OpsLayout.contentMaxWidth,
        dragHandle = { BottomSheetDefaults.DragHandle(width = 36.dp, height = 4.dp) },
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.84f).verticalScroll(rememberScrollState()).imePadding()
            .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            var pendingFocus by rememberSaveable { mutableStateOf<BookingStatus?>(null) }
            val focus = remember { FocusRequester() }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (booking != null && !request.missing) {
                    StatusBadge(booking.status, Modifier.focusRequester(focus).focusable()
                        .semantics { liveRegion = LiveRegionMode.Polite })
                } else Spacer(Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close)) }
            }
            when {
                request.missing -> Recovery(R.string.booking_unavailable, R.string.back_schedule, onClose)
                detail != null && booking != null -> {
                    LaunchedEffect(booking.status) {
                        if (booking.status == pendingFocus) {
                            focus.requestFocus()
                            pendingFocus = null
                        }
                    }
                    val issue = when (detail.issue) {
                        SyncIssue.CUSTOMER_CANCELLED_CONFIRMATION -> R.string.confirmation_cancelled_remotely
                        SyncIssue.CONFLICT -> R.string.stale_booking
                        SyncIssue.REJECTED -> R.string.update_error
                        null -> null
                    }
                    if (issue != null) {
                        Text(
                            stringResource(issue), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    BookingContent(detail, request, zone, onRetry, sharingContent) {
                        pendingFocus = it
                        onChange(it)
                    }
                }
                request.error != null -> Recovery(request.error, R.string.retry, onRetry)
                else -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
private fun BookingContent(detail: BookingDetail, request: DetailRequest, zone: ZoneId, onRetry: () -> Unit,
    sharingContent: @Composable () -> Unit, onChange: (BookingStatus) -> Unit) {
    val booking = detail.booking
    val locale = LocalConfiguration.current.locales[0]
    val visitFormat = remember(locale, zone) { DateTimeFormatter.ofPattern("EEE, d MMM · HH:mm", locale).withZone(zone) }
    val historyFormat = remember(locale, zone) { DateTimeFormatter.ofPattern("d MMM, HH:mm", locale).withZone(zone) }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text(booking.customer, style = MaterialTheme.typography.headlineMedium)
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = OpsLayout.inputShape) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                Fact(R.string.service, booking.service)
                HorizontalDivider()
                Fact(R.string.visit, visitFormat.format(booking.slot))
                HorizontalDivider()
                Fact(R.string.address, booking.address)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.arrival_notes), style = MaterialTheme.typography.titleMedium)
            Text(booking.notes.ifBlank { stringResource(R.string.no_notes) }, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (request.error != null) {
            Column {
                Text(stringResource(request.error), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onRetry, enabled = !request.busy) { Text(stringResource(R.string.retry)) }
            }
        }
        if (detail.waitingToSync) {
            Text(
                stringResource(R.string.waiting_to_sync),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        BookingActions(booking.status, !request.busy && detail.canQueue, onChange)
        if (booking.status == BookingStatus.IN_PROGRESS) sharingContent()
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.history), style = MaterialTheme.typography.titleLarge)
            // The newest server or queued event appears first.
            booking.history.asReversed().forEach { event ->
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                    StatusBadge(event.status)
                    Text(historyFormat.format(event.timestamp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Fact(label: Int, value: String) {
    val field: @Composable () -> Unit = {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (LocalDensity.current.fontScale >= 1.35f) Column(Modifier.padding(vertical = 10.dp)) { field(); Text(value) }
    else Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(68.dp)) { field() }
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun BookingActions(status: BookingStatus, enabled: Boolean, onChange: (BookingStatus) -> Unit) {
    var confirming by rememberSaveable(status) { mutableStateOf(false) }
    val labels = mapOf(BookingStatus.CONFIRMED to R.string.confirm_booking, BookingStatus.IN_PROGRESS to R.string.start_visit,
        BookingStatus.COMPLETED to R.string.complete_visit)
    if (status.allowedSuccessors.isNotEmpty()) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        labels.forEach { (target, label) ->
            if (status.canTransitionTo(target)) Button(onClick = { onChange(target) }, enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = OpsLayout.buttonShape) { Text(stringResource(label)) }
        }
        if (status.canTransitionTo(BookingStatus.CANCELLED)) TextButton(onClick = { confirming = true }, enabled = enabled) {
            Text(stringResource(R.string.cancel_booking), color = MaterialTheme.colorScheme.error)
        }
    }
    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false }, title = { Text(stringResource(R.string.confirm_cancel)) },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.keep_booking)) } },
        confirmButton = { TextButton(onClick = { confirming = false; onChange(BookingStatus.CANCELLED) }, enabled = enabled) {
            Text(stringResource(R.string.cancel_booking), color = MaterialTheme.colorScheme.error)
        } },
    )
}
