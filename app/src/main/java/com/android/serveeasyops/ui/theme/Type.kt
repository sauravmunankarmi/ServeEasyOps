package com.android.serveeasyops.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.unit.sp

private val condensed = FontFamily(Font(DeviceFontFamilyName("sans-serif-condensed"), weight = FontWeight.Bold))

private fun opsText(size: Int, line: Int, weight: FontWeight, family: FontFamily = FontFamily.SansSerif) = TextStyle(
    fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight,
    fontFeatureSettings = "tnum",
)

internal val Typography = Typography(
    displayLarge = opsText(44, 48, FontWeight.Bold, condensed),
    headlineMedium = opsText(36, 40, FontWeight.Bold, condensed),
    headlineSmall = opsText(28, 32, FontWeight.Bold, condensed),
    titleLarge = opsText(20, 26, FontWeight.Medium),
    titleMedium = opsText(16, 22, FontWeight.Medium),
    bodyLarge = opsText(16, 24, FontWeight.Normal),
    bodyMedium = opsText(14, 20, FontWeight.Normal),
    labelLarge = opsText(16, 22, FontWeight.Medium),
    labelMedium = opsText(12, 16, FontWeight.Medium),
)
