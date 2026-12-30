package io.github.lumenridge.shiftcue.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

internal val ShiftCueTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
    headlineMedium = textStyle(28, 36, FontWeight.SemiBold),
    headlineSmall = textStyle(24, 32, FontWeight.SemiBold),
    titleLarge = textStyle(22, 28, FontWeight.SemiBold),
    titleMedium = textStyle(16, 24, FontWeight.SemiBold, 0.15f),
    titleSmall = textStyle(14, 20, FontWeight.SemiBold, 0.1f),
    bodyLarge = textStyle(16, 24, FontWeight.Normal, 0.5f),
    bodyMedium = textStyle(14, 20, FontWeight.Normal, 0.25f),
    bodySmall = textStyle(12, 16, FontWeight.Normal, 0.4f),
    labelLarge = textStyle(14, 20, FontWeight.Medium, 0.1f),
    labelMedium = textStyle(12, 16, FontWeight.Medium, 0.5f),
    labelSmall = textStyle(11, 16, FontWeight.Medium, 0.5f),
)

private fun textStyle(
    size: Int,
    lineHeight: Int,
    weight: FontWeight,
    tracking: Float = 0f,
) = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = tracking.sp,
)
