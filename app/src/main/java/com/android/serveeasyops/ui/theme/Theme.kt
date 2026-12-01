package com.android.serveeasyops.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = DeepGreen,
    onPrimary = Color.White,
    background = CanvasLight,
    onBackground = TextLight,
    surface = SurfaceLight,
    surfaceVariant = CardLight,
    onSurface = TextLight,
    onSurfaceVariant = SecondaryTextLight,
    outline = OutlineLight,
    outlineVariant = OutlineLight,
    error = ErrorLight,
)

private val DarkColorScheme = darkColorScheme(
    primary = Mint,
    onPrimary = OnMint,
    background = CanvasDark,
    onBackground = TextDark,
    surface = SurfaceDark,
    surfaceVariant = CardDark,
    onSurface = TextDark,
    onSurfaceVariant = SecondaryTextDark,
    outline = OutlineDark,
    outlineVariant = OutlineDark,
    error = ErrorDark,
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
        content = content,
    )
}
