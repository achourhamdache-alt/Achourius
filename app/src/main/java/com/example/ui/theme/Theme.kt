package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.AppThemeMode

@Immutable
data class SunsetGlassPalette(
  val themeMode: AppThemeMode,
  val baseBackground: Color,
  val cardFill: Color,
  val cardElevatedFill: Color,
  val borderHighlight: Color,
  val borderShadow: Color,
  val shadowElevation: Dp,
  val skyTop: Color,
  val skyMidViolet: Color,
  val skyWarmAmber: Color,
  val solarHaloCore: Color,
  val solarHaloEdge: Color,
  val mistColor: Color,
  val accentAmber: Color,
  val accentViolet: Color,
  val accentTwilight: Color,
)

private val LightGlassPalette =
  SunsetGlassPalette(
    themeMode = AppThemeMode.LIGHT,
    baseBackground = SlateLightBg,
    cardFill = Color(0xD4FFFFFF),
    cardElevatedFill = Color(0xEBFFFFFF),
    borderHighlight = Color(0xCCFFFFFF),
    borderShadow = Color(0x283B4C7A),
    shadowElevation = 4.dp,
    skyTop = Color(0xFFDCE3F6),
    skyMidViolet = Color(0xFFEDE1FA),
    skyWarmAmber = Color(0xFFFDE6CC),
    solarHaloCore = Color(0x99FBBF24),
    solarHaloEdge = Color(0x4DFB923C),
    mistColor = Color(0xAAFFFDF9),
    accentAmber = Color(0xFFD97706),
    accentViolet = Color(0xFF7C3AED),
    accentTwilight = Color(0xFF2E4374),
  )

private val DarkGlassPalette =
  SunsetGlassPalette(
    themeMode = AppThemeMode.DARK,
    baseBackground = MidnightBg,
    cardFill = Color(0xB319223E),
    cardElevatedFill = Color(0xCC202B4D),
    borderHighlight = Color(0x3DFFEAD5),
    borderShadow = Color(0x2EA78BFA),
    shadowElevation = 3.dp,
    skyTop = SunsetTwilightBlue,
    skyMidViolet = Color(0xFF3E356B),
    skyWarmAmber = Color(0xFF7C3D26),
    solarHaloCore = Color(0x88FBBF24),
    solarHaloEdge = Color(0x4DFB923C),
    mistColor = Color(0x45C4B5FD),
    accentAmber = SunsetAmberOrange,
    accentViolet = SunsetSoftLavender,
    accentTwilight = SkyBlue,
  )

private val AmoledGlassPalette =
  SunsetGlassPalette(
    themeMode = AppThemeMode.AMOLED,
    baseBackground = AmoledBg,
    cardFill = Color(0xDD0B0E16),
    cardElevatedFill = Color(0xEB111522),
    borderHighlight = Color(0x38FFF1E0),
    borderShadow = Color(0x26A78BFA),
    shadowElevation = 0.dp,
    skyTop = Color(0xFF131B33),
    skyMidViolet = Color(0xFF271F45),
    skyWarmAmber = Color(0xFF4F2612),
    solarHaloCore = Color(0x66FBBF24),
    solarHaloEdge = Color(0x33FB923C),
    mistColor = Color(0x28A78BFA),
    accentAmber = SunsetSolarGold,
    accentViolet = SunsetSoftLavender,
    accentTwilight = SkyBlue,
  )

val LocalAppThemeMode = staticCompositionLocalOf { AppThemeMode.DARK }
val LocalSunsetGlassPalette = staticCompositionLocalOf { DarkGlassPalette }

private val AchouriusDarkScheme =
  darkColorScheme(
    primary = SunsetAmberOrange,
    onPrimary = OnWarmAmber,
    primaryContainer = AmberContainer,
    onPrimaryContainer = OnAmberContainer,
    secondary = SunsetSoftLavender,
    onSecondary = Color(0xFF1F1240),
    secondaryContainer = MidnightSurfaceHigh,
    onSecondaryContainer = Color(0xFFEDE9FE),
    tertiary = SkyBlue,
    onTertiary = Color(0xFF001E2E),
    tertiaryContainer = CyanContainer,
    onTertiaryContainer = OnCyanContainer,
    background = MidnightBg,
    onBackground = Color(0xFFF8FAFC),
    surface = MidnightSurface,
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = MidnightSurfaceVariant,
    onSurfaceVariant = Color(0xFFCBD5E1),
    surfaceContainerHigh = MidnightSurfaceHigh,
    error = CoralError,
    errorContainer = CoralErrorContainer,
    onErrorContainer = Color(0xFFFFE4E6),
    outline = Color(0xFF3E4B73),
  )

private val AchouriusAmoledScheme =
  darkColorScheme(
    primary = SunsetSolarGold,
    onPrimary = OnWarmAmber,
    primaryContainer = Color(0xFF3D1E04),
    onPrimaryContainer = Color(0xFFFEF3C7),
    secondary = SunsetSoftLavender,
    onSecondary = Color(0xFF1C0E3D),
    secondaryContainer = AmoledSurfaceHigh,
    onSecondaryContainer = Color(0xFFEDE9FE),
    tertiary = SkyBlue,
    onTertiary = Color(0xFF001E2E),
    tertiaryContainer = Color(0xFF0F263B),
    onTertiaryContainer = Color(0xFFBAE6FD),
    background = AmoledBg,
    onBackground = Color(0xFFFFFFFF),
    surface = AmoledSurface,
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = AmoledSurfaceVariant,
    onSurfaceVariant = Color(0xFFD5DCE8),
    surfaceContainerHigh = AmoledSurfaceHigh,
    error = CoralError,
    errorContainer = CoralErrorContainer,
    onErrorContainer = Color(0xFFFFE4E6),
    outline = Color(0xFF2D3347),
  )

private val AchouriusLightScheme =
  lightColorScheme(
    primary = CobaltPrimaryLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFEF3C7),
    onPrimaryContainer = Color(0xFF78350F),
    secondary = TealSecondaryLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0E7FF),
    onSecondaryContainer = Color(0xFF1E293B),
    tertiary = AmberTertiaryLight,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEDE9FE),
    onTertiaryContainer = Color(0xFF4C1D95),
    background = SlateLightBg,
    onBackground = Color(0xFF13192C),
    surface = SlateLightSurface,
    onSurface = Color(0xFF13192C),
    surfaceVariant = SlateLightSurfaceVariant,
    onSurfaceVariant = Color(0xFF3F4963),
    surfaceContainerHigh = Color(0xFFF3EEF7),
    error = Color(0xFFDC2626),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
    outline = Color(0xFFC5BDD4),
  )

val AchouriusShapes =
  Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
  )

@Composable
fun AchouriusTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  themeMode: AppThemeMode? = null,
  content: @Composable () -> Unit,
) {
  val resolvedMode =
    themeMode ?: if (darkTheme) AppThemeMode.DARK else AppThemeMode.LIGHT

  val (scheme, glassPalette) =
    when (resolvedMode) {
      AppThemeMode.LIGHT -> AchouriusLightScheme to LightGlassPalette
      AppThemeMode.DARK -> AchouriusDarkScheme to DarkGlassPalette
      AppThemeMode.AMOLED -> AchouriusAmoledScheme to AmoledGlassPalette
    }

  CompositionLocalProvider(
    LocalAppThemeMode provides resolvedMode,
    LocalSunsetGlassPalette provides glassPalette,
  ) {
    MaterialTheme(
      colorScheme = scheme,
      typography = AchouriusTypography,
      shapes = AchouriusShapes,
      content = content,
    )
  }
}
