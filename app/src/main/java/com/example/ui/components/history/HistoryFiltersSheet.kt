package com.example.ui.components.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CopyAll
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.HistoryDateFilter
import com.example.model.PlatformType
import com.example.ui.HistoryFilter
import com.example.ui.theme.SunsetAmberOrange

/**
 * Combinable filter bottom sheet for History: Status, Platform, Date, Favorites, and Duplicates.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HistoryFiltersSheet(
  activeStatusFilter: HistoryFilter,
  statusCounts: Map<HistoryFilter, Int>,
  activePlatformFilter: PlatformType?,
  platformCounts: Map<PlatformType, Int>,
  activeDateFilter: HistoryDateFilter,
  favoritesOnly: Boolean,
  favoriteCount: Int,
  duplicatesOnly: Boolean,
  duplicateRecordCount: Int,
  onSelectStatus: (HistoryFilter) -> Unit,
  onSelectPlatform: (PlatformType?) -> Unit,
  onSelectDate: (HistoryDateFilter) -> Unit,
  onToggleFavoritesOnly: (Boolean) -> Unit,
  onToggleDuplicatesOnly: (Boolean) -> Unit,
  onResetAll: () -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    modifier = Modifier.testTag("history_filters_sheet"),
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp)
          .padding(bottom = 28.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "Filtres avancés",
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onSurface,
          fontWeight = FontWeight.Bold,
        )
        OutlinedButton(
          onClick = onResetAll,
          modifier = Modifier.testTag("reset_history_filters_button"),
        ) {
          Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
          Text("Réinitialiser", modifier = Modifier.padding(start = 6.dp))
        }
      }

      // Quick toggles
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = "Sélection rapide",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          fontWeight = FontWeight.SemiBold,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FilterChip(
            selected = favoritesOnly,
            onClick = { onToggleFavoritesOnly(!favoritesOnly) },
            leadingIcon = {
              Icon(
                Icons.Rounded.Star,
                contentDescription = null,
                tint = if (favoritesOnly) SunsetAmberOrange else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
              )
            },
            label = { Text("Favoris uniquement ($favoriteCount)") },
            modifier = Modifier.testTag("sheet_filter_favorites_only"),
          )
          FilterChip(
            selected = duplicatesOnly,
            onClick = { onToggleDuplicatesOnly(!duplicatesOnly) },
            leadingIcon = {
              Icon(Icons.Rounded.CopyAll, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            label = { Text("Doublons ($duplicateRecordCount)") },
            modifier = Modifier.testTag("sheet_filter_duplicates_only"),
          )
        }
      }

      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

      // Status
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = "Statut",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          fontWeight = FontWeight.SemiBold,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          HistoryFilter.entries.forEach { st ->
            FilterChip(
              selected = activeStatusFilter == st,
              onClick = { onSelectStatus(st) },
              label = { Text("${st.label} (${statusCounts[st] ?: 0})") },
            )
          }
        }
      }

      // Date
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = "Date d'ajout",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          fontWeight = FontWeight.SemiBold,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          HistoryDateFilter.entries.forEach { df ->
            FilterChip(
              selected = activeDateFilter == df,
              onClick = { onSelectDate(df) },
              label = { Text(df.label) },
              modifier = Modifier.testTag("sheet_date_filter_${df.name}"),
            )
          }
        }
      }

      // Platform
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = "Plateforme",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          fontWeight = FontWeight.SemiBold,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FilterChip(
            selected = activePlatformFilter == null,
            onClick = { onSelectPlatform(null) },
            label = { Text("Toutes") },
            modifier = Modifier.testTag("sheet_platform_filter_ALL"),
          )
          PlatformType.entries.forEach { pf ->
            val count = platformCounts[pf] ?: 0
            if (count > 0 || activePlatformFilter == pf) {
              FilterChip(
                selected = activePlatformFilter == pf,
                onClick = { onSelectPlatform(if (activePlatformFilter == pf) null else pf) },
                label = { Text("${pf.displayName} ($count)") },
                modifier = Modifier.testTag("sheet_platform_filter_${pf.name}"),
              )
            }
          }
        }
      }

      Button(
        onClick = onDismiss,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
      ) {
        Text("Appliquer")
      }
    }
  }
}
