package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.example.model.AppThemeMode
import com.example.ui.theme.LocalSunsetGlassPalette

/**
 * Full-bleed Autumn Sunset backdrop combining twilight blue, soft violet, and warm amber orange
 * with a gentle solar halo and soft horizon mist, respecting Light, Dark, and True AMOLED modes.
 */
@Composable
fun AutumnSunsetBackdrop(
  modifier: Modifier = Modifier,
  content: @Composable BoxScope.() -> Unit,
) {
  val palette = LocalSunsetGlassPalette.current
  val isAmoled = palette.themeMode == AppThemeMode.AMOLED

  // Lightweight breathing motion on the solar halo only (zero CPU overhead, GPU radial gradient)
  val infiniteTransition = rememberInfiniteTransition(label = "solar_halo_breath")
  val haloPulse by
    infiniteTransition.animateFloat(
      initialValue = 0.96f,
      targetValue = 1.05f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 7200, easing = FastOutSlowInEasing),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "solar_halo_scale",
    )

  Box(modifier = modifier.fillMaxSize().background(palette.baseBackground)) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val w = size.width
      val h = size.height
      if (w <= 0f || h <= 0f) return@Canvas

      // 1. Multi-stop autumn sky gradient: twilight blue -> light violet -> warm amber -> base
      val skyStops =
        if (isAmoled) {
          arrayOf(
            0.00f to palette.skyTop,
            0.14f to palette.skyMidViolet,
            0.26f to palette.skyWarmAmber,
            0.40f to palette.baseBackground,
            1.00f to palette.baseBackground,
          )
        } else {
          arrayOf(
            0.00f to palette.skyTop,
            0.18f to palette.skyMidViolet,
            0.34f to palette.skyWarmAmber,
            0.58f to palette.baseBackground,
            1.00f to palette.baseBackground,
          )
        }
      drawRect(
        brush = Brush.verticalGradient(colorStops = skyStops, startY = 0f, endY = h),
        size = size,
      )

      // 2. Solar halo (warm amber core + soft orange/violet aura)
      val sunCenter = Offset(x = w * 0.78f, y = h * (if (isAmoled) 0.11f else 0.14f))
      val haloRadius = (w.coerceAtLeast(360f) * 0.62f) * haloPulse
      drawCircle(
        brush =
          Brush.radialGradient(
            colors =
              listOf(
                palette.solarHaloCore,
                palette.solarHaloEdge,
                palette.skyMidViolet.copy(alpha = if (isAmoled) 0.12f else 0.22f),
                Color.Transparent,
              ),
            center = sunCenter,
            radius = haloRadius,
          ),
        radius = haloRadius,
        center = sunCenter,
      )

      // 3. Soft autumn mist bands across the horizon
      val mistCenterLeft = Offset(x = w * 0.22f, y = h * 0.26f)
      val mistRadiusLeft = w * 0.72f
      drawCircle(
        brush =
          Brush.radialGradient(
            colors =
              listOf(
                palette.mistColor,
                palette.mistColor.copy(alpha = palette.mistColor.alpha * 0.4f),
                Color.Transparent,
              ),
            center = mistCenterLeft,
            radius = mistRadiusLeft,
          ),
        radius = mistRadiusLeft,
        center = mistCenterLeft,
      )

      if (!isAmoled) {
        val mistCenterLow = Offset(x = w * 0.62f, y = h * 0.42f)
        val mistRadiusLow = w * 0.68f
        drawCircle(
          brush =
            Brush.radialGradient(
              colors = listOf(palette.mistColor.copy(alpha = palette.mistColor.alpha * 0.55f), Color.Transparent),
              center = mistCenterLow,
              radius = mistRadiusLow,
            ),
          radius = mistRadiusLow,
          center = mistCenterLow,
        )
      }
    }

    content()
  }
}
