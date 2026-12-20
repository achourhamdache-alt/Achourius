package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.PlaylistWithCount
import com.example.model.CollectionKind
import com.example.ui.theme.SunsetAmberOrange

val COLLECTION_ACCENT_SWATCHES: List<Pair<Long, String>> =
  listOf(
    0xFFFF9E43L to "Ambre",
    0xFFB388FFL to "Violet",
    0xFF4F8FF7L to "Crépuscule",
    0xFF26A69AL to "Menthe",
    0xFFE57373L to "Corail",
  )

fun collectionKindIcon(kind: CollectionKind): ImageVector =
  when (kind) {
    CollectionKind.COLLECTION -> Icons.Rounded.CollectionsBookmark
    CollectionKind.FOLDER -> Icons.Rounded.Folder
    CollectionKind.CATEGORY -> Icons.Rounded.Category
    CollectionKind.PLAYLIST -> Icons.AutoMirrored.Rounded.QueueMusic
  }

fun collectionAccentColor(colorHex: Long): Color = Color(colorHex.toInt())

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CollectionFormDialog(
  title: String,
  confirmLabel: String,
  initialName: String = "",
  initialDescription: String = "",
  initialKind: CollectionKind = CollectionKind.PLAYLIST,
  initialParentFolderId: Long? = null,
  initialCategoryTag: String = "",
  initialColorHex: Long = 0xFFFF9E43L,
  availableFolders: List<PlaylistWithCount>,
  editingId: Long? = null,
  onConfirm: (
    name: String,
    description: String?,
    kind: CollectionKind,
    parentFolderId: Long?,
    categoryTag: String?,
    colorHex: Long,
  ) -> Unit,
  onDismiss: () -> Unit,
) {
  var name by remember(editingId, initialName) { mutableStateOf(initialName) }
  var description by remember(editingId, initialDescription) { mutableStateOf(initialDescription) }
  var kind by remember(editingId, initialKind) { mutableStateOf(initialKind) }
  var parentFolderId by remember(editingId, initialParentFolderId) { mutableStateOf(initialParentFolderId) }
  var categoryTag by remember(editingId, initialCategoryTag) { mutableStateOf(initialCategoryTag) }
  var colorHex by remember(editingId, initialColorHex) { mutableLongStateOf(initialColorHex) }

  val categorySuggestions = listOf("Musique", "Tutoriels", "Podcasts", "Favoris", "Archives")
  val assignableFolders =
    remember(availableFolders, editingId) {
      availableFolders.filter { it.id != editingId }
    }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Nom") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("new_playlist_name_input"),
        )

        Text(
          text = "Type d'organisation",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          CollectionKind.entries.forEach { item ->
            FilterChip(
              selected = kind == item,
              onClick = {
                kind = item
                if (item == CollectionKind.FOLDER) {
                  parentFolderId = null
                }
              },
              label = { Text(item.label) },
              leadingIcon = {
                Icon(collectionKindIcon(item), contentDescription = null, modifier = Modifier.size(16.dp))
              },
              modifier = Modifier.testTag("collection_kind_chip_${item.name.lowercase()}"),
            )
          }
        }

        if (kind != CollectionKind.FOLDER && assignableFolders.isNotEmpty()) {
          Text(
            text = "Dossier parent (optionnel)",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            FilterChip(
              selected = parentFolderId == null,
              onClick = { parentFolderId = null },
              label = { Text("Racine") },
            )
            assignableFolders.forEach { folder ->
              FilterChip(
                selected = parentFolderId == folder.id,
                onClick = { parentFolderId = folder.id },
                label = { Text(folder.name) },
                leadingIcon = {
                  Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                modifier = Modifier.testTag("collection_parent_chip_${folder.id}"),
              )
            }
          }
        }

        OutlinedTextField(
          value = categoryTag,
          onValueChange = { categoryTag = it },
          label = { Text("Catégorie ou étiquette (optionnelle)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("collection_category_input"),
        )

        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          categorySuggestions.forEach { tag ->
            FilterChip(
              selected = categoryTag.equals(tag, ignoreCase = true),
              onClick = { categoryTag = if (categoryTag.equals(tag, true)) "" else tag },
              label = { Text(tag) },
            )
          }
        }

        OutlinedTextField(
          value = description,
          onValueChange = { description = it },
          label = { Text("Note ou description (optionnelle)") },
          maxLines = 2,
          modifier = Modifier.fillMaxWidth().testTag("collection_description_input"),
        )

        Text(
          text = "Couleur distinctive",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )
        Row(
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          COLLECTION_ACCENT_SWATCHES.forEach { (hex, label) ->
            val selected = colorHex == hex
            Box(
              modifier =
                Modifier.size(34.dp)
                  .clip(CircleShape)
                  .background(Color(hex.toInt()))
                  .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color =
                      if (selected) MaterialTheme.colorScheme.onSurface
                      else Color.White.copy(alpha = 0.4f),
                    shape = CircleShape,
                  )
                  .clickable { colorHex = hex },
              contentAlignment = Alignment.Center,
            ) {
              if (selected) {
                Icon(
                  imageVector = Icons.Rounded.Check,
                  contentDescription = label,
                  tint = Color.White,
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (name.isNotBlank()) {
            onConfirm(
              name.trim(),
              description.trim().takeIf { it.isNotEmpty() },
              kind,
              if (kind == CollectionKind.FOLDER) null else parentFolderId,
              categoryTag.trim().takeIf { it.isNotEmpty() },
              colorHex,
            )
          }
        },
        enabled = name.isNotBlank(),
        modifier = Modifier.testTag("collection_dialog_confirm_button"),
      ) {
        Text(confirmLabel)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Annuler") }
    },
  )
}

@Composable
fun DuplicateClustersBannerCard(
  clustersCount: Int,
  totalDuplicateRecords: Int,
  showDuplicatesOnly: Boolean,
  onToggleDuplicatesOnly: () -> Unit,
  modifier: Modifier = Modifier,
) {
  if (clustersCount <= 0) return

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = SunsetAmberOrange.copy(alpha = 0.14f),
    border = BorderStroke(1.dp, SunsetAmberOrange.copy(alpha = 0.5f)),
    modifier = modifier.fillMaxWidth().testTag("duplicates_filter_banner"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        Icons.Rounded.ContentCopy,
        contentDescription = null,
        tint = SunsetAmberOrange,
        modifier = Modifier.size(18.dp),
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = "$clustersCount groupe(s) de doublons détecté(s)",
          style = MaterialTheme.typography.labelLarge,
        )
        Text(
          text = "$totalDuplicateRecords entrées similaires dans l'historique",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      FilterChip(
        selected = showDuplicatesOnly,
        onClick = onToggleDuplicatesOnly,
        label = { Text(if (showDuplicatesOnly) "Tout voir" else "Doublons") },
        modifier = Modifier.testTag("toggle_duplicates_filter_chip"),
      )
    }
  }
}
