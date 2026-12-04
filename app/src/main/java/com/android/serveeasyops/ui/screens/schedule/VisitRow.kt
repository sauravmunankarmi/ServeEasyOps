package com.android.serveeasyops.ui.screens.schedule

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import com.android.serveeasyops.ui.theme.ServeEasyOpsTheme
import com.android.serveeasyops.R
import com.android.serveeasyops.domain.model.Booking
import com.android.serveeasyops.domain.model.BookingStatus
import com.android.serveeasyops.ui.theme.LocalDaybook
import java.time.Instant

@StringRes
internal fun BookingStatus.labelId(): Int = when (this) {
    BookingStatus.PENDING -> R.string.status_pending
    BookingStatus.CONFIRMED -> R.string.status_confirmed
    BookingStatus.IN_PROGRESS -> R.string.status_in_progress
    BookingStatus.COMPLETED -> R.string.status_completed
    BookingStatus.CANCELLED -> R.string.status_cancelled
}

internal fun BookingStatus.glyphId(): Int = when (this) {
    BookingStatus.PENDING -> R.drawable.ic_clock
    BookingStatus.CONFIRMED -> R.drawable.ic_calendar_check
    BookingStatus.IN_PROGRESS -> R.drawable.ic_play
    BookingStatus.COMPLETED -> R.drawable.ic_check
    BookingStatus.CANCELLED -> R.drawable.ic_close
}

@Composable
internal fun StatusBadge(status: BookingStatus, modifier: Modifier = Modifier) {
    val colors = LocalDaybook.current.badges.getValue(status)
    Row(
        modifier.background(colors.fill, CircleShape).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(painterResource(status.glyphId()), null, Modifier.size(13.dp), tint = colors.ink)
        Text(stringResource(status.labelId()), color = colors.ink, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun VisitRow(
    booking: Booking,
    formatLocalSlot: (Instant) -> String,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scale = LocalDensity.current.fontScale
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(booking.id) }
            .heightIn(min = 64.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            formatLocalSlot(booking.slot), Modifier.width((54 * scale.coerceAtLeast(1f)).dp),
            style = MaterialTheme.typography.titleMedium,
        )
        Column(Modifier.weight(1f).padding(end = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(booking.customer, style = MaterialTheme.typography.titleMedium)
            Text(booking.service, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            if (scale >= 1.35f) StatusBadge(booking.status)
        }
        if (scale < 1.35f) StatusBadge(booking.status)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Preview(widthDp = 360)
@Preview(widthDp = 360, fontScale = 2f)
@Composable
private fun MiraVisitPreview() = ServeEasyOpsTheme {
    val mira = Booking("pitch-mira", "Mira Shrestha", "Kitchen deep clean", Instant.parse("2026-12-02T04:45:00Z"),
        "18 Lazimpat Road, Kathmandu", 27.7217, 85.3207, "", BookingStatus.PENDING, emptyList())
    VisitRow(mira, { "10:30" }, {})
}
