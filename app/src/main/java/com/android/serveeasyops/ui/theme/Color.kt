package com.android.serveeasyops.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.android.serveeasyops.domain.model.BookingStatus

internal data class BadgeColors(val fill: Color, val ink: Color)
internal data class DaybookColors(
    val ticket: Color, val onTicket: Color, val accent: Color, val muted: Color,
    val badges: Map<BookingStatus, BadgeColors>,
)

internal val LightDaybook = DaybookColors(
    Color(0xFF123D33), Color(0xFFFFFFFF), Color(0xFFD5F584), Color(0xFFBFD5C8),
    badges = mapOf(
        BookingStatus.PENDING to BadgeColors(Color(0xFFF8EACB), Color(0xFF73500F)),
        BookingStatus.CONFIRMED to BadgeColors(Color(0xFFDDEFE6), Color(0xFF225B46)),
        BookingStatus.IN_PROGRESS to BadgeColors(Color(0xFFE9E4F7), Color(0xFF4E3D75)),
        BookingStatus.COMPLETED to BadgeColors(Color(0xFFE3EAE4), Color(0xFF354D40)),
        BookingStatus.CANCELLED to BadgeColors(Color(0xFFF4E0DF), Color(0xFF813E42)),
    ),
)

internal val DarkDaybook = DaybookColors(
    Color(0xFFD6E9B8), Color(0xFF142F22), Color(0xFF244A32), Color(0xFF39523F),
    badges = mapOf(
        BookingStatus.PENDING to BadgeColors(Color(0xFF45391F), Color(0xFFF4D58E)),
        BookingStatus.CONFIRMED to BadgeColors(Color(0xFF233F33), Color(0xFFB1E2C4)),
        BookingStatus.IN_PROGRESS to BadgeColors(Color(0xFF373147), Color(0xFFD9C8FA)),
        BookingStatus.COMPLETED to BadgeColors(Color(0xFF2D3A32), Color(0xFFCCDDCF)),
        BookingStatus.CANCELLED to BadgeColors(Color(0xFF462F32), Color(0xFFF5C3C4)),
    ),
)

internal val LocalDaybook = staticCompositionLocalOf { LightDaybook }
