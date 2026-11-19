package com.dlawregiets.baassh.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object BaasshColors {
    val Void = Color(0xFF05070B)
    val Background = Color(0xFF070A10)
    val Surface = Color(0xFF0C1119)
    val SurfaceRaised = Color(0xFF111827)
    val SurfaceHigh = Color(0xFF172131)
    val Line = Color(0x262A3648)
    val LineStrong = Color(0x472A3648)
    val Text = Color(0xFFE8F1FF)
    val TextSoft = Color(0xFFC3D0E2)
    val Muted = Color(0xFF8B9BB4)
    val Dim = Color(0xFF7890A8)
    val Cyan = Color(0xFF25E6FF)
    val CyanDeep = Color(0xFF12B8D6)
    val Magenta = Color(0xFFFF3DDB)
    val Lime = Color(0xFFA6FF3D)
    val Amber = Color(0xFFFFB020)
    val Red = Color(0xFFFF5470)
    val TerminalBackground = Color(0xFF04060A)
    val TerminalForeground = Color(0xFFD9E5F5)
}

private val BaasshTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 42.sp,
        letterSpacing = (-1.5).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.9).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.7).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.35).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        letterSpacing = 0.8.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 9.sp,
        lineHeight = 12.sp,
        letterSpacing = 0.7.sp,
    ),
)

@Composable
fun BaasshTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = BaasshColors.Cyan,
            onPrimary = BaasshColors.Void,
            primaryContainer = BaasshColors.CyanDeep,
            onPrimaryContainer = BaasshColors.Void,
            secondary = BaasshColors.Magenta,
            onSecondary = BaasshColors.Void,
            tertiary = BaasshColors.Lime,
            onTertiary = BaasshColors.Void,
            background = BaasshColors.Void,
            onBackground = BaasshColors.Text,
            surface = BaasshColors.Surface,
            onSurface = BaasshColors.Text,
            surfaceVariant = BaasshColors.SurfaceRaised,
            onSurfaceVariant = BaasshColors.Muted,
            outline = BaasshColors.LineStrong,
            error = BaasshColors.Red,
            onError = BaasshColors.Void,
        ),
        typography = BaasshTypography,
        content = content,
    )
}

@Composable
fun BaasshBackground(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(BaasshColors.Void, BaasshColors.Background, BaasshColors.Void),
                ),
            ),
    ) {
        content()
    }
}
