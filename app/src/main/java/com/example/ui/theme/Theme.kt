package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale

@Immutable
data class SemanticColors(
    val success: Color,
    val successContainer: Color,
    val onSuccess: Color,
    val warning: Color,
    val warningContainer: Color,
    val onWarning: Color,
    val critical: Color,
    val criticalContainer: Color,
    val onCritical: Color,
    val neutral: Color,
    val neutralContainer: Color,
    val onNeutral: Color,
    val info: Color,
    val infoContainer: Color,
    val onInfo: Color,
    val gold: Color,
    val goldContainer: Color,
    val onGold: Color
)

private val LightSemanticColors = SemanticColors(
    success = NaturalGreen,
    successContainer = LightSuccessContainer,
    onSuccess = Color.White,
    warning = WarmAmber,
    warningContainer = LightWarningContainer,
    onWarning = Color(0xFF332200),
    critical = SoftRed,
    criticalContainer = LightCriticalContainer,
    onCritical = Color.White,
    neutral = LightNeutral,
    neutralContainer = LightNeutralContainer,
    onNeutral = PrimaryDarkText,
    info = CalmBlue,
    infoContainer = LightInfoContainer,
    onInfo = Color.White,
    gold = MutedGold,
    goldContainer = LightTertiaryContainer,
    onGold = Color(0xFF2E210B)
)

private val DarkSemanticColors = SemanticColors(
    success = DarkSuccess,
    successContainer = DarkSuccessContainer,
    onSuccess = Color(0xFF0A291D),
    warning = DarkWarning,
    warningContainer = DarkWarningContainer,
    onWarning = Color(0xFF2B1E05),
    critical = DarkCritical,
    criticalContainer = DarkCriticalContainer,
    onCritical = Color(0xFF33100E),
    neutral = DarkNeutral,
    neutralContainer = DarkNeutralContainer,
    onNeutral = DarkOnBackground,
    info = DarkInfo,
    infoContainer = DarkInfoContainer,
    onInfo = Color(0xFF0D2329),
    gold = DarkTertiary,
    goldContainer = DarkTertiaryContainer,
    onGold = Color(0xFF2E2009)
)

val LocalSemanticColors = staticCompositionLocalOf { LightSemanticColors }

private val NeverBackLightColorScheme = lightColorScheme(
    primary = DeepTeal,
    onPrimary = Color.White,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = CalmBlue,
    onSecondary = Color.White,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = MutedGold,
    onTertiary = Color(0xFF2E210B),
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    background = SoftGreenWhite,
    onBackground = PrimaryDarkText,
    surface = LightSurface,
    onSurface = PrimaryDarkText,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerLow = SoftGreenWhite,
    surfaceContainerHigh = LightSurfaceVariant,
    error = SoftRed,
    onError = Color.White,
    errorContainer = LightCriticalContainer,
    onErrorContainer = Color(0xFF4D1A17),
    outline = LightOutline,
    outlineVariant = LightOutlineVariant
)

private val NeverBackDarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    background = DeepBlueCharcoal,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnBackground,
    surfaceVariant = SecondaryDarkSurface,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainer = SecondaryDarkSurface,
    surfaceContainerLow = DeepBlueCharcoal,
    surfaceContainerHigh = DarkSurfaceElevated,
    error = DarkCritical,
    onError = DarkOnPrimary,
    errorContainer = DarkCriticalContainer,
    onErrorContainer = Color(0xFFFAD7D5),
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant
)

private val HighContrastLightColorScheme = NeverBackLightColorScheme.copy(
    primary = Color(0xFF143E3C),
    onBackground = Color(0xFF0A1B18),
    onSurface = Color(0xFF0A1B18),
    outline = Color(0xFF5A736D)
)

private val HighContrastDarkColorScheme = NeverBackDarkColorScheme.copy(
    background = Color(0xFF101B20),
    surface = Color(0xFF17252B),
    onBackground = Color(0xFFF6FAF8),
    onSurface = Color(0xFFF6FAF8),
    outline = Color(0xFF7B949A)
)

enum class ThemeMode {
    SYSTEM, LIGHT, DARK
}

@Composable
fun NeverBackTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    highContrast: Boolean = false,
    useDynamicColor: Boolean = false,
    forceRtl: Boolean? = null,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val baseScheme = when {
        useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        highContrast -> if (isDark) HighContrastDarkColorScheme else HighContrastLightColorScheme
        isDark -> NeverBackDarkColorScheme
        else -> NeverBackLightColorScheme
    }

    val semanticColors = if (isDark) DarkSemanticColors else LightSemanticColors
    val isArabicLocale = forceRtl ?: (Locale.getDefault().language == "ar")
    val layoutDirection = if (isArabicLocale) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(
        LocalSemanticColors provides semanticColors,
        LocalLayoutDirection provides layoutDirection
    ) {
        MaterialTheme(
            colorScheme = baseScheme,
            typography = neverBackTypography(useArabicPrimary = isArabicLocale),
            shapes = NeverBackShapes,
            content = content
        )
    }
}
