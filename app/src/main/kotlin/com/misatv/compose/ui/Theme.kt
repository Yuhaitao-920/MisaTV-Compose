package com.misatv.compose.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Mirrors upstream AppTheme: seeded palette, dark green-grey surfaces,
 * heavy display titles and slightly denser body text. */
@Composable
fun MisaTheme(
    seedColor: Int,
    themeMode: Int,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        1 -> true
        2 -> false
        else -> true // 跟随系统时默认深色，避免深窗底下出现浅色黑字
    }
    val seed = Color(seedColor)
    val scheme = if (dark) {
        darkColorScheme(
            primary = seed,
            secondary = seed,
            tertiary = seed.copy(alpha = 0.82f),
            background = Color(0xFF0F130D),
            surface = Color(0xFF171C14),
            surfaceVariant = Color(0xFF1A2118),
            onPrimary = Color(0xFF10160E),
            outlineVariant = Color(0xFF2B3327),
        )
    } else {
        lightColorScheme(
            primary = seed,
            secondary = seed,
            tertiary = seed.copy(alpha = 0.8f),
            background = Color(0xFFF3F7F0),
            surface = Color(0xFFF8FAF6),
            surfaceVariant = Color(0xFFE7EDE1),
            onPrimary = Color(0xFF10160E),
            outlineVariant = Color(0xFFE2E9DD),
        )
    }
    val typography = Typography(
        displaySmall = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 36.sp, letterSpacing = (-0.6).sp),
        headlineMedium = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 28.sp, letterSpacing = (-0.6).sp),
        headlineSmall = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, letterSpacing = (-0.4).sp),
        titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp, letterSpacing = (-0.2).sp),
        titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
        titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
        bodyLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 23.sp),
        bodyMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 20.sp),
        bodySmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 18.sp),
        labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
        labelMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 12.sp),
        labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp),
    )
    val shapes = Shapes(
        small = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        medium = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        large = androidx.compose.foundation.shape.RoundedCornerShape(26.dp),
    )
    MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes, content = content)
}
