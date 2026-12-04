package com.android.serveeasyops.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    background = Color(0xFFF6F6F0),
    onBackground = Color(0xFF172B25),
    surface = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFEBEEE6),
    surfaceContainerHighest = Color(0xFFEBEEE6),
    onSurface = Color(0xFF172B25),
    onSurfaceVariant = Color(0xFF50645A),
    surfaceVariant = Color(0xFFEBEEE6),
    primary = Color(0xFF174F40),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD9E9DB),
    onPrimaryContainer = Color(0xFF194233),
    secondaryContainer = Color(0xFFD9E9DB),
    onSecondaryContainer = Color(0xFF194233),
    outline = Color(0xFF728176),
    outlineVariant = Color(0xFFCCD5CA),
    error = Color(0xFF973A3F),
    errorContainer = Color(0xFFF9E4E1),
)

private val DarkColorScheme = darkColorScheme(
    background = Color(0xFF101E1A),
    onBackground = Color(0xFFF2F5EB),
    surface = Color(0xFF172A24),
    surfaceContainer = Color(0xFF172A24),
    surfaceContainerHigh = Color(0xFF20372E),
    surfaceContainerHighest = Color(0xFF20372E),
    onSurface = Color(0xFFF2F5EB),
    onSurfaceVariant = Color(0xFFAEC1B4),
    surfaceVariant = Color(0xFF20372E),
    primary = Color(0xFFBDDEBF),
    onPrimary = Color(0xFF153326),
    primaryContainer = Color(0xFF284C3C),
    onPrimaryContainer = Color(0xFFD4E9D8),
    secondaryContainer = Color(0xFF284C3C),
    onSecondaryContainer = Color(0xFFD4E9D8),
    outline = Color(0xFF83998B),
    outlineVariant = Color(0xFF3C5247),
    error = Color(0xFFFFB8B1),
    errorContainer = Color(0xFF482B2C),
)

internal object OpsLayout {
    val screenPadding = 20.dp
    val sectionGap = 24.dp
    val cardPadding = 16.dp
    val elementGap = 12.dp
    val labelGap = 4.dp
    val contentMaxWidth = 600.dp
    val formMaxWidth = 400.dp
    val touchTarget = 48.dp
    val fieldHeight = 56.dp
    val cardShape = RoundedCornerShape(16.dp)
    val buttonShape = RoundedCornerShape(12.dp)
    val inputShape = RoundedCornerShape(12.dp)
}

@Composable
fun ServeEasyOpsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography,
        shapes = Shapes(small = OpsLayout.inputShape, medium = OpsLayout.buttonShape, large = OpsLayout.cardShape),
        content = { CompositionLocalProvider(LocalDaybook provides (if (darkTheme) DarkDaybook else LightDaybook), content = content) },
    )
}
