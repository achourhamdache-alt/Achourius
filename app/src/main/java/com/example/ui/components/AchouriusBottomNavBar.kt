package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.model.AppThemeMode
import com.example.ui.theme.LocalAppThemeMode
import com.example.ui.theme.LocalSunsetGlassPalette

@Immutable
data class BottomNavTab(
  val route: String,
  val label: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
  val testTag: String,
)

/**
 * Minimalist icon-only bottom navigation bar aligned with Achourius Downloader's
 * Autumn Sunset Glassmorphism design across Light, Dark, and AMOLED modes.
 */
@Composable
fun AchouriusBottomNavBar(
  tabs: List<BottomNavTab>,
  currentRoute: String,
  onSelectRoute: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val palette = LocalSunsetGlassPalette.current
  val themeMode = LocalAppThemeMode.current

  val barContainerColor =
    when (themeMode) {
      AppThemeMode.LIGHT -> Color(0xF2FAF8FC)
      AppThemeMode.DARK -> palette.cardElevatedFill
      AppThemeMode.AMOLED -> Color(0xF505070D)
    }

  val topDividerBrush =
    Brush.horizontalGradient(
      colors =
        when (themeMode) {
          AppThemeMode.LIGHT ->
            listOf(
              palette.borderShadow.copy(alpha = 0.25f),
              palette.accentViolet.copy(alpha = 0.18f),
              palette.accentAmber.copy(alpha = 0.24f),
              palette.borderShadow.copy(alpha = 0.25f),
            )
          AppThemeMode.DARK ->
            listOf(
              palette.borderShadow.copy(alpha = 0.30f),
              palette.borderHighlight.copy(alpha = 0.55f),
              palette.accentAmber.copy(alpha = 0.30f),
              palette.borderShadow.copy(alpha = 0.30f),
            )
          AppThemeMode.AMOLED ->
            listOf(
              Color.Transparent,
              palette.borderHighlight.copy(alpha = 0.32f),
              palette.accentAmber.copy(alpha = 0.22f),
              Color.Transparent,
            )
        }
    )

  val safeBottomAndHorizontalInsets =
    WindowInsets.navigationBars
      .union(WindowInsets.displayCutout)
      .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)

  Surface(
    modifier = modifier.fillMaxWidth(),
    color = barContainerColor,
    tonalElevation = 0.dp,
    shadowElevation = if (themeMode == AppThemeMode.LIGHT) 4.dp else 0.dp,
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Box(
        modifier =
          Modifier.fillMaxWidth()
            .height(0.85.dp)
            .background(brush = topDividerBrush)
      )

      Row(
        modifier =
          Modifier.fillMaxWidth()
            .windowInsetsPadding(safeBottomAndHorizontalInsets)
            .height(62.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        tabs.forEach { tab ->
          AchouriusBottomNavItem(
            tab = tab,
            selected = currentRoute == tab.route,
            onClick = { onSelectRoute(tab.route) },
            modifier = Modifier.weight(1f).fillMaxHeight(),
          )
        }
      }
    }
  }
}

@Composable
private fun AchouriusBottomNavItem(
  tab: BottomNavTab,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val palette = LocalSunsetGlassPalette.current
  val themeMode = LocalAppThemeMode.current
  val interactionSource = remember { MutableInteractionSource() }

  val activeTint = palette.accentAmber
  val inactiveTint =
    MaterialTheme.colorScheme.onSurfaceVariant.copy(
      alpha = if (themeMode == AppThemeMode.LIGHT) 0.72f else 0.68f
    )

  val iconTint by
    animateColorAsState(
      targetValue = if (selected) activeTint else inactiveTint,
      animationSpec = tween(durationMillis = 200),
      label = "nav_icon_tint_${tab.route}",
    )

  val iconScale by
    animateFloatAsState(
      targetValue = if (selected) 1.08f else 1.0f,
      animationSpec =
        spring(
          dampingRatio = 0.72f,
          stiffness = Spring.StiffnessMediumLow,
        ),
      label = "nav_icon_scale_${tab.route}",
    )

  val pillProgress by
    animateFloatAsState(
      targetValue = if (selected) 1f else 0f,
      animationSpec =
        spring(
          dampingRatio = 0.80f,
          stiffness = Spring.StiffnessMedium,
        ),
      label = "nav_pill_progress_${tab.route}",
    )

  val pillFillColor by
    animateColorAsState(
      targetValue =
        if (selected) {
          when (themeMode) {
            AppThemeMode.LIGHT -> palette.accentAmber.copy(alpha = 0.14f)
            AppThemeMode.DARK -> palette.accentAmber.copy(alpha = 0.17f)
            AppThemeMode.AMOLED -> palette.accentAmber.copy(alpha = 0.16f)
          }
        } else {
          Color.Transparent
        },
      animationSpec = tween(durationMillis = 200),
      label = "nav_pill_fill_${tab.route}",
    )

  val pillBorderColor by
    animateColorAsState(
      targetValue =
        if (selected) palette.accentAmber.copy(alpha = if (themeMode == AppThemeMode.LIGHT) 0.34f else 0.38f)
        else Color.Transparent,
      animationSpec = tween(durationMillis = 200),
      label = "nav_pill_border_${tab.route}",
    )

  Box(
    modifier =
      modifier
        .testTag(tab.testTag)
        .semantics(mergeDescendants = true) {
          contentDescription = tab.label
        }
        .selectable(
          selected = selected,
          onClick = onClick,
          role = Role.Tab,
          interactionSource = interactionSource,
          indication =
            ripple(
              bounded = false,
              radius = 30.dp,
              color = activeTint,
            ),
        ),
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier = Modifier.size(width = 56.dp, height = 38.dp),
      contentAlignment = Alignment.Center,
    ) {
      Box(
        modifier =
          Modifier.size(width = 56.dp, height = 38.dp)
            .scale(
              scaleX = 0.72f + (0.28f * pillProgress),
              scaleY = 0.80f + (0.20f * pillProgress),
            )
            .alpha(pillProgress)
            .clip(RoundedCornerShape(19.dp))
            .background(color = pillFillColor)
            .border(
              width = 0.85.dp,
              color = pillBorderColor,
              shape = RoundedCornerShape(19.dp),
            ),
      )

      Icon(
        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
        contentDescription = null,
        tint = iconTint,
        modifier = Modifier.size(24.dp).scale(iconScale),
      )
    }

    Box(
      modifier =
        Modifier.align(Alignment.BottomCenter)
          .padding(bottom = 5.dp)
          .size(4.dp)
          .scale(pillProgress.coerceIn(0f, 1f))
          .alpha(pillProgress.coerceIn(0f, 1f))
          .clip(CircleShape)
          .background(activeTint),
    )
  }
}
