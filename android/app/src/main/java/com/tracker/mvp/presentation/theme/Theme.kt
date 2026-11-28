package com.tracker.mvp.presentation.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object AppColors {
    val Primary = Color(0xFF005C55)
    val PrimaryContainer = Color(0xFF0F766E)
    val OnPrimaryContainer = Color(0xFFA3FAEF)
    val PrimaryFixed = Color(0xFF9CF2E8)
    val PrimaryMintBg = Color(0xFFCCFBF1)
    val OnPrimaryFixedVariant = Color(0xFF00504A)

    val Secondary = Color(0xFF9B4500)
    val SecondaryFixed = Color(0xFFFFDBCA)
    val SecondaryBannerBg = Color(0xFFFFEDE0)
    val OnSecondaryFixedVariant = Color(0xFF763300)

    val BackgroundLight = Color(0xFFF9F9F8)
    val SurfaceCardLight = Color(0xFFFFFFFF)
    val SurfaceContainerLowLight = Color(0xFFF3F4F3)
    val SurfaceContainerLight = Color(0xFFEDEEED)
    val SurfaceContainerHighLight = Color(0xFFE7E8E7)
    val OnSurfaceLight = Color(0xFF191C1C)
    val OnSurfaceVariantLight = Color(0xFF3E4947)
    val OutlineLight = Color(0xFF6E7977)
    val OutlineVariantLight = Color(0xFFBDC9C6)

    val ErrorLight = Color(0xFFBA1A1A)
    val ErrorContainerLight = Color(0xFFFFDAD6)
    val OnErrorContainerLight = Color(0xFF93000A)
}

private val LightColors = lightColorScheme(
    primary = AppColors.Primary,
    onPrimary = Color.White,
    primaryContainer = AppColors.PrimaryMintBg,
    onPrimaryContainer = AppColors.OnPrimaryFixedVariant,
    secondary = AppColors.Secondary,
    onSecondary = Color.White,
    secondaryContainer = AppColors.SecondaryFixed,
    onSecondaryContainer = AppColors.OnSecondaryFixedVariant,
    background = AppColors.BackgroundLight,
    onBackground = AppColors.OnSurfaceLight,
    surface = AppColors.BackgroundLight,
    onSurface = AppColors.OnSurfaceLight,
    surfaceVariant = AppColors.SurfaceContainerLowLight,
    onSurfaceVariant = AppColors.OnSurfaceVariantLight,
    surfaceContainerLowest = AppColors.SurfaceCardLight,
    surfaceContainerLow = AppColors.SurfaceContainerLowLight,
    surfaceContainer = AppColors.SurfaceContainerLight,
    surfaceContainerHigh = AppColors.SurfaceContainerHighLight,
    outline = AppColors.OutlineLight,
    outlineVariant = AppColors.OutlineVariantLight,
    error = AppColors.ErrorLight,
    onError = Color.White,
    errorContainer = AppColors.ErrorContainerLight,
    onErrorContainer = AppColors.OnErrorContainerLight
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF2DD4BF),
    onPrimary = Color(0xFF003732),
    primaryContainer = Color(0xFF00504A),
    onPrimaryContainer = Color(0xFF9CF2E8),
    secondary = Color(0xFFFFB68E),
    onSecondary = Color(0xFF522100),
    secondaryContainer = Color(0xFF763300),
    onSecondaryContainer = Color(0xFFFFDBCA),
    background = Color(0xFF0F1413),
    onBackground = Color(0xFFE7E8E7),
    surface = Color(0xFF0F1413),
    onSurface = Color(0xFFE7E8E7),
    surfaceVariant = Color(0xFF1C2322),
    onSurfaceVariant = Color(0xFFA0ACA9),
    surfaceContainerLowest = Color(0xFF161C1B),
    surfaceContainerLow = Color(0xFF1C2322),
    surfaceContainer = Color(0xFF222A29),
    surfaceContainerHigh = Color(0xFF2A3331),
    outline = Color(0xFF84918E),
    outlineVariant = Color(0xFF3E4947),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val AppTypography = Typography().let { base ->
    base.copy(
        headlineLarge = base.headlineLarge.copy(
            fontSize = 32.sp,
            lineHeight = 38.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.8).sp
        ),
        headlineMedium = base.headlineMedium.copy(
            fontSize = 24.sp,
            lineHeight = 30.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp
        ),
        titleLarge = base.titleLarge.copy(
            fontSize = 20.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.3).sp
        ),
        titleMedium = base.titleMedium.copy(
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp
        ),
        bodyLarge = base.bodyLarge.copy(
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold
        ),
        bodyMedium = base.bodyMedium.copy(
            fontSize = 14.sp,
            lineHeight = 20.sp
        ),
        bodySmall = base.bodySmall.copy(
            fontSize = 12.sp,
            lineHeight = 16.sp
        ),
        labelLarge = base.labelLarge.copy(
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        ),
        labelSmall = base.labelSmall.copy(
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.2.sp
        )
    )
}

@Composable
fun RupeeLedgerTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        content = content
    )
}
