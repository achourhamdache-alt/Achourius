package com.example.ui.components.history

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.HistoryViewMode
import com.example.ui.HistoryFilter
import com.example.ui.components.AutumnGlassCard
import com.example.ui.theme.LocalSunsetGlassPalette
import com.example.ui.theme.SunsetAmberOrange
import com.example.ui.theme.SunsetSoftViolet

/**
 * Compact, scroll-integrated glass header for the redesigned History section.
 * Contains title & counters, quick search, animated 3-mode view switcher (Hybride / Publications /
 * Galerie), horizontal status filters (preserving history_filter_row / history_filter_* testTags),
 * Favorites chip, combined Filters button, and Reorder mode toggle.
 */
@Composable
fun HistoryHeaderBar(
  totalCount: Int,
  completedCount: Int,
  favoriteCount: Int,
  viewMode: HistoryViewMode,
  onViewModeChanged: (HistoryViewMode) -> Unit,
  searchQuery: String,
  onSearchChanged: (String) -> Unit,
  activeFilter: HistoryFilter,
  filterCounts: Map<HistoryFilter, Int>,
  onFilterChanged: (HistoryFilter) -> Unit,
  favoritesOnly: Boolean,
  onToggleFavoritesOnly: () -> Unit,
  extraActiveFiltersCount: Int,
  onOpenFiltersSheet: () -> Unit,
  selectionMode: Boolean,
  onToggleSelectionMode: () -> Unit,
  reorderMode: Boolean,
  onToggleReorderMode: () -> Unit,
  onNewCollection: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val palette = LocalSunsetGlassPalette.current

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // Title row + compact actions
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = "Historique",
          style = MaterialTheme.typography.headlineSmall,
          color = MaterialTheme.colorScheme.onBackground,
          fontWeight = FontWeight.Bold,
        )
        Text(
          text = "$totalCount élément(s) • $completedCount terminé(s) • $favoriteCount favori(s)",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        IconButton(
          onClick = onNewCollection,
          modifier = Modifier.size(48.dp).testTag("create_playlist_chip"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = "Nouvelle collection",
            tint = SunsetSoftViolet,
          )
        }
        IconButton(
          onClick = onToggleReorderMode,
          modifier = Modifier.size(48.dp).testTag("toggle_reorder_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.SwapVert,
            contentDescription = if (reorderMode) "Terminer la réorganisation" else "Réorganiser",
            tint = if (reorderMode) SunsetAmberOrange else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(
          onClick = onToggleSelectionMode,
          modifier = Modifier.size(48.dp).testTag("toggle_multiselect_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Checklist,
            contentDescription = if (selectionMode) "Quitter la sélection" else "Sélection multiple",
            tint = if (selectionMode) SunsetAmberOrange else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    // Search bar
    OutlinedTextField(
      value = searchQuery,
      onValueChange = onSearchChanged,
      placeholder = { Text("Rechercher titre, auteur, lien, plateforme…") },
      leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
      trailingIcon = {
        if (searchQuery.isNotEmpty()) {
          IconButton(
            onClick = { onSearchChanged("") },
            modifier = Modifier.size(48.dp),
          ) {
            Icon(Icons.Rounded.Close, contentDescription = "Effacer la recherche")
          }
        }
      },
      singleLine = true,
      shape = RoundedCornerShape(18.dp),
      colors =
        OutlinedTextFieldDefaults.colors(
          focusedContainerColor = palette.cardFill,
          unfocusedContainerColor = palette.cardFill,
          focusedBorderColor = SunsetAmberOrange,
          unfocusedBorderColor = palette.borderShadow,
        ),
      modifier = Modifier.fillMaxWidth().testTag("history_search_input"),
    )

    // Animated 3-mode selector: Hybride (default), Publications, Galerie
    HistoryViewModeSelector(
      selectedMode = viewMode,
      onSelect = onViewModeChanged,
    )

    // Horizontal quick filter strip: Favorites + Filters sheet trigger + Status pills
    LazyRow(
      modifier = Modifier.fillMaxWidth().testTag("history_filter_row"),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      contentPadding = PaddingValues(end = 8.dp),
    ) {
      item(key = "chip_favorites") {
        FilterChip(
          selected = favoritesOnly,
          onClick = onToggleFavoritesOnly,
          leadingIcon = {
            Icon(
              imageVector = Icons.Rounded.Star,
              contentDescription = null,
              tint = if (favoritesOnly) SunsetAmberOrange else MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(16.dp),
            )
          },
          label = { Text("Favoris ($favoriteCount)") },
          modifier = Modifier.testTag("history_filter_favorites"),
        )
      }

      item(key = "chip_more_filters") {
        AssistChip(
          onClick = onOpenFiltersSheet,
          leadingIcon = {
            Icon(
              imageVector = Icons.Rounded.FilterList,
              contentDescription = null,
              tint = if (extraActiveFiltersCount > 0) SunsetAmberOrange else MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(16.dp),
            )
          },
          label = {
            Text(
              if (extraActiveFiltersCount > 0) "Filtres ($extraActiveFiltersCount)"
              else "Filtres"
            )
          },
          modifier = Modifier.testTag("open_history_filters_button"),
        )
      }

      items(HistoryFilter.entries, key = { "status_${it.name}" }) { itemFilter ->
        val count = filterCounts[itemFilter] ?: 0
        FilterChip(
          selected = activeFilter == itemFilter,
          onClick = { onFilterChanged(itemFilter) },
          label = { Text("${itemFilter.label} ($count)") },
          modifier = Modifier.testTag("history_filter_${itemFilter.name.lowercase()}"),
        )
      }
    }
  }
}

@Composable
private fun HistoryViewModeSelector(
  selectedMode: HistoryViewMode,
  onSelect: (HistoryViewMode) -> Unit,
  modifier: Modifier = Modifier,
) {
  val fontScale = LocalDensity.current.fontScale
  AutumnGlassCard(
    modifier = modifier.fillMaxWidth().testTag("history_view_mode_selector"),
    shape = RoundedCornerShape(18.dp),
  ) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(4.dp)) {
      val tabWidthDp = (maxWidth - 8.dp) / 3f
      val useStackedTabs = tabWidthDp < 118.dp || fontScale >= 1.15f
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        ViewModeTab(
          mode = HistoryViewMode.HYBRID,
          icon = Icons.Rounded.AutoAwesomeMosaic,
          isSelected = selectedMode == HistoryViewMode.HYBRID,
          stacked = useStackedTabs,
          onClick = { onSelect(HistoryViewMode.HYBRID) },
          testTag = "history_view_hybrid",
          modifier = Modifier.weight(1f),
        )
        ViewModeTab(
          mode = HistoryViewMode.FEED,
          icon = Icons.Rounded.ViewAgenda,
          isSelected = selectedMode == HistoryViewMode.FEED,
          stacked = useStackedTabs,
          onClick = { onSelect(HistoryViewMode.FEED) },
          testTag = "history_view_feed",
          modifier = Modifier.weight(1f),
        )
        ViewModeTab(
          mode = HistoryViewMode.GALLERY,
          icon = Icons.Rounded.GridView,
          isSelected = selectedMode == HistoryViewMode.GALLERY,
          stacked = useStackedTabs,
          onClick = { onSelect(HistoryViewMode.GALLERY) },
          testTag = "history_view_gallery",
          modifier = Modifier.weight(1f),
        )
      }
    }
  }
}

@Composable
private fun ViewModeTab(
  mode: HistoryViewMode,
  icon: ImageVector,
  isSelected: Boolean,
  stacked: Boolean,
  onClick: () -> Unit,
  testTag: String,
  modifier: Modifier = Modifier,
) {
  val bg by animateColorAsState(
    targetValue = if (isSelected) SunsetAmberOrange.copy(alpha = 0.22f) else Color.Transparent,
    animationSpec = tween(durationMillis = 180),
    label = "view_mode_bg_${mode.name}",
  )
  val border by animateColorAsState(
    targetValue = if (isSelected) SunsetAmberOrange.copy(alpha = 0.58f) else Color.Transparent,
    animationSpec = tween(durationMillis = 180),
    label = "view_mode_border_${mode.name}",
  )
  val contentColor by animateColorAsState(
    targetValue =
      if (isSelected) MaterialTheme.colorScheme.onSurface
      else MaterialTheme.colorScheme.onSurfaceVariant,
    animationSpec = tween(durationMillis = 180),
    label = "view_mode_fg_${mode.name}",
  )

  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(14.dp),
    color = bg,
    border = BorderStroke(if (isSelected) 1.dp else 0.dp, border),
    modifier =
      modifier
        .heightIn(min = 48.dp)
        .semantics { selected = isSelected }
        .testTag(testTag),
  ) {
    Box(
      contentAlignment = Alignment.Center,
      modifier = Modifier.padding(horizontal = if (stacked) 4.dp else 8.dp, vertical = if (stacked) 6.dp else 8.dp),
    ) {
      if (stacked) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          Icon(
            imageVector = icon,
            contentDescription = mode.label,
            tint = if (isSelected) SunsetAmberOrange else contentColor,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = mode.shortLabel,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
          )
        }
      } else {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.Center,
        ) {
          Icon(
            imageVector = icon,
            contentDescription = mode.label,
            tint = if (isSelected) SunsetAmberOrange else contentColor,
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(5.dp))
          Text(
            text = mode.shortLabel,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }
  }
}
