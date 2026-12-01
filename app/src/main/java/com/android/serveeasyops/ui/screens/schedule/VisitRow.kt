package com.android.serveeasyops.ui.screens.schedule

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import com.android.serveeasyops.R
import com.android.serveeasyops.di.pitchClock
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingStatus
import com.android.serveeasyops.ui.theme.OpsLayout
import com.android.serveeasyops.ui.theme.ServeEasyOpsTheme
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

@StringRes
internal fun BookingStatus.labelId(): Int = when (this) {
    BookingStatus.PENDING -> R.string.status_pending
    BookingStatus.CONFIRMED -> R.string.status_confirmed
    BookingStatus.IN_PROGRESS -> R.string.status_in_progress
    BookingStatus.COMPLETED -> R.string.status_completed
    BookingStatus.CANCELLED -> R.string.status_cancelled
}

@Composable
internal fun VisitRow(
    booking: Booking,
    formatLocalSlot: (Instant) -> String,
    onOpen: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val largeType = LocalDensity.current.fontScale >= 1.35f
    val colors = MaterialTheme.colorScheme
    val status = stringResource(booking.status.labelId())
    val time = formatLocalSlot(booking.slot)
    val action = if (onOpen == null) Modifier else Modifier.clickable(role = Role.Button) { onOpen(booking.id) }

    Column(modifier) {
        ListItem(
            modifier = action.heightIn(min = OpsLayout.touchTarget).flushListItem(),
            headlineContent = { Text(booking.customer, style = MaterialTheme.typography.titleMedium) },
            leadingContent = if (largeType) null else {{ Text(time) }},
            supportingContent = {
                Column {
                    Text(booking.service)
                    if (largeType) Text("$time · $status")
                }
            },
            trailingContent = if (largeType) null else {{ Text(status, style = MaterialTheme.typography.labelLarge) }},
            colors = ListItemDefaults.colors(
                containerColor = colors.background,
                headlineColor = colors.onSurface,
                supportingColor = colors.onSurfaceVariant,
                leadingIconColor = colors.onSurfaceVariant,
                trailingIconColor = colors.onSurface,
            ),
        )
        HorizontalDivider(color = colors.outline)
    }
}

// The Material 3 ListItem in this build has a fixed 16 dp inset on both sides.
private fun Modifier.flushListItem() = layout { measurable, constraints ->
    if (!constraints.hasBoundedWidth) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }
    val inset = 16.dp.roundToPx()
    val placeable = measurable.measure(constraints.copy(
        minWidth = constraints.minWidth + inset * 2,
        maxWidth = constraints.maxWidth + inset * 2,
    ))
    layout(placeable.width - inset * 2, placeable.height) { placeable.placeRelative(-inset, 0) }
}

@PreviewLightDark
@Preview(name = "Large text", fontScale = 1.8f, widthDp = 360)
@Composable
private fun PendingVisitPreview() {
    ServeEasyOpsTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            val formatter = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()).withZone(pitchClock.zone)
            VisitRow(
                booking = Booking(
                    "pitch-mira", "Mira Shrestha", "Kitchen deep clean", Instant.parse("2026-12-02T04:45:00Z"),
                    "18 Lazimpat Road", 27.7217, 85.3207, "", BookingStatus.PENDING, emptyList(),
                ),
                formatLocalSlot = formatter::format,
                onOpen = {},
            )
        }
    }
}
