package com.activetrainer.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.activetrainer.R
import com.activetrainer.i18n.AppLanguage

// Matches the canvas design system in com.activetrainer.game.Studio.
private val Colors = darkColorScheme(
    primary = Color(0xFFC8F04B),
    onPrimary = Color(0xFF0B0D10),
    primaryContainer = Color(0xFF2A3312),
    onPrimaryContainer = Color(0xFFE4F7B0),
    secondary = Color(0xFF7DD3FC),
    onSecondary = Color(0xFF0B0D10),
    background = Color(0xFF0B0D10),
    onBackground = Color(0xFFF4F5F6),
    surface = Color(0xFF14171B),
    onSurface = Color(0xFFF4F5F6),
    surfaceVariant = Color(0xFF1B1F25),
    onSurfaceVariant = Color(0xFFA4ABB6),
    surfaceContainer = Color(0xFF14171B),
    surfaceContainerHigh = Color(0xFF1B1F25),
    surfaceContainerHighest = Color(0xFF22272E),
    outline = Color(0xFF3A4048),
    outlineVariant = Color(0xFF2A2F36),
    error = Color(0xFFF87171),
)

val WarningColor = Color(0xFFFDE047)

private val VazirmatnFontFamily = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_semibold, FontWeight.Medium),
    Font(R.font.vazirmatn_semibold, FontWeight.SemiBold),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

private val InterFontFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_semibold, FontWeight.Bold),
)

private fun typographyWith(base: Typography, family: FontFamily): Typography = Typography(
    displayLarge = base.displayLarge.copy(fontFamily = family),
    displayMedium = base.displayMedium.copy(fontFamily = family),
    displaySmall = base.displaySmall.copy(fontFamily = family),
    headlineLarge = base.headlineLarge.copy(fontFamily = family),
    headlineMedium = base.headlineMedium.copy(fontFamily = family),
    headlineSmall = base.headlineSmall.copy(fontFamily = family),
    titleLarge = base.titleLarge.copy(fontFamily = family),
    titleMedium = base.titleMedium.copy(fontFamily = family),
    titleSmall = base.titleSmall.copy(fontFamily = family),
    bodyLarge = base.bodyLarge.copy(fontFamily = family),
    bodyMedium = base.bodyMedium.copy(fontFamily = family),
    bodySmall = base.bodySmall.copy(fontFamily = family),
    labelLarge = base.labelLarge.copy(fontFamily = family),
    labelMedium = base.labelMedium.copy(fontFamily = family),
    labelSmall = base.labelSmall.copy(fontFamily = family),
)

private const val LARGE_TEXT_SCALE = 1.2f

@Composable
fun ActiveKidsTheme(
    language: AppLanguage = AppLanguage.ENGLISH,
    largeText: Boolean = false,
    content: @Composable () -> Unit,
) {
    val defaultTypo = Typography()
    val typography = remember(language) {
        typographyWith(defaultTypo, if (language == AppLanguage.PERSIAN) VazirmatnFontFamily else InterFontFamily)
    }
    val direction = if (language.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    val density = LocalDensity.current
    val scaled = if (largeText) Density(density.density, density.fontScale * LARGE_TEXT_SCALE) else density
    CompositionLocalProvider(LocalLayoutDirection provides direction, LocalDensity provides scaled) {
        MaterialTheme(colorScheme = Colors, typography = typography, content = content)
    }
}
