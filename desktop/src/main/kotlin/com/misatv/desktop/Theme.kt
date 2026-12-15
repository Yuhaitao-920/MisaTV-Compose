package com.misatv.desktop

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 对齐 Android 版：深色玻璃 + 对角渐变背景 + 暖金主色。 */
object AppColors {
    val BgStart = Color(0xFF0B0E14)
    val BgEnd = Color(0xFF121A24)
    val Glass = Color(0x1F243040)
    val GlassBorder = Color(0x33FFFFFF)
    val Primary = Color(0xFFE8B84B)
    val OnPrimary = Color(0xFF1A1406)
    val Text = Color(0xFFF2F4F8)
    val TextMuted = Color(0xFF9AA4B2)
    val Card = Color(0xFF1A2230)
    val Live = Color(0xFFE5484D)

    val appBackground: Brush
        get() = Brush.linearGradient(listOf(BgStart, BgEnd))
}

private val DarkColors: ColorScheme = darkColorScheme(
    primary = AppColors.Primary,
    onPrimary = AppColors.OnPrimary,
    primaryContainer = Color(0xFF6B531C),
    onPrimaryContainer = Color(0xFFFFE7B0),
    secondary = Color(0xFF8FB8FF),
    tertiary = Color(0xFFB39DDB),
    background = AppColors.BgStart,
    onBackground = AppColors.Text,
    surface = AppColors.Card,
    onSurface = AppColors.Text,
    surfaceVariant = Color(0xFF232C3B),
    onSurfaceVariant = AppColors.TextMuted,
    outline = AppColors.GlassBorder,
    error = AppColors.Live,
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(22.dp),
)

private val AppTypography = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Default, color = AppColors.Text),
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Default, color = AppColors.Text),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Default),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.Default),
    bodyLarge = TextStyle(fontSize = 15.sp, fontFamily = FontFamily.Default),
    bodyMedium = TextStyle(fontSize = 13.sp, fontFamily = FontFamily.Default),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.Default),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, typography = AppTypography, shapes = AppShapes, content = content)
}
