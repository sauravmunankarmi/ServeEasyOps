package com.android.serveeasyops.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.android.serveeasyops.R
import com.android.serveeasyops.domain.model.BookingStatus
import com.android.serveeasyops.ui.theme.LocalDaybook
import com.android.serveeasyops.ui.theme.OpsLayout

internal enum class NoticeKind { Error, Offline, Pending }

@Composable
internal fun StatusNotice(
    message: Int,
    modifier: Modifier = Modifier,
    kind: NoticeKind = NoticeKind.Error,
    detail: Int? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val amber = LocalDaybook.current.badges.getValue(BookingStatus.PENDING)
    val fill = if (kind == NoticeKind.Error) colors.errorContainer else amber.fill
    val ink = if (kind == NoticeKind.Error) colors.error else amber.ink
    val icon = when (kind) {
        NoticeKind.Error -> R.drawable.ic_notice
        NoticeKind.Offline -> R.drawable.ic_wifi_off
        NoticeKind.Pending -> R.drawable.ic_clock
    }
    Surface(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
        },
        shape = OpsLayout.inputShape,
        color = fill,
        contentColor = ink,
        border = BorderStroke(1.dp, ink.copy(alpha = 0.6f)),
    ) {
        Row(
            Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Surface(shape = CircleShape, color = ink) {
                Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                    Icon(painterResource(icon), null, Modifier.size(18.dp), tint = fill)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(message), style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                )
                detail?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
                actions?.invoke()
            }
        }
    }
}

@Composable
internal fun NoticeAction(label: Int, onClick: () -> Unit, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.heightIn(min = OpsLayout.touchTarget),
        colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
    ) {
        Text(stringResource(label))
    }
}

@Composable
internal fun FieldError(message: Int) {
    val ink = MaterialTheme.colorScheme.error
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
        Icon(painterResource(R.drawable.ic_notice), null, Modifier.size(16.dp), tint = ink)
        Text(
            stringResource(message), color = ink, style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
