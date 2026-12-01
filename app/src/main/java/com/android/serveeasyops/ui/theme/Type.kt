package com.android.serveeasyops.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Android's default sans-serif is Roboto.
private fun opsText(size: Int, line: Int, weight: FontWeight) = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontSize = size.sp,
    lineHeight = line.sp,
    fontWeight = weight,
)

internal val Typography = Typography(
    headlineMedium = opsText(30, 38, FontWeight.SemiBold),
    titleLarge = opsText(22, 28, FontWeight.SemiBold),
    titleMedium = opsText(16, 24, FontWeight.SemiBold),
    bodyLarge = opsText(16, 24, FontWeight.Normal),
    bodyMedium = opsText(14, 20, FontWeight.Normal),
    labelLarge = opsText(14, 20, FontWeight.Medium),
)
