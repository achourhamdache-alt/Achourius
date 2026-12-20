package com.example.ui.components

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.PlaylistWithCount
import com.example.data.local.UserSettings
import com.example.model.BackupInspectionSummary
import com.example.model.BackupScheduleFrequency
import com.example.model.SelectiveBackupOptions
import com.example.ui.theme.MintSuccess
import com.example.ui.theme.SunsetAmberOrange

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdvancedBackupCard(
  settings: UserSettings,
  playlists: List<PlaylistWithCount>,
  inspectedSummary: BackupInspectionSummary?,
  inspectedError: String?,
  isRunningScheduledBackup: Boolean,
  suggestSelectiveBackupName: () -> String,
  onExportSelectiveBackup: (Uri, SelectiveBackupOptions) -> Unit,
  onScheduledFrequencyChange: (BackupScheduleFrequency) -> Unit,
  onRunScheduledBackupNow: () -> Unit,
  onInspectBackupFile: (Uri, String) -> Unit,
  onImportBackup: (Uri) -> Unit,
  onClearInspection: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var options by remember { mutableStateOf(SelectiveBackupOptions()) }
  var lastInspectedUri by remember { mutableStateOf<Uri?>(null) }

  val selectiveExportLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
      if (uri != null) {
        onExportSelectiveBackup(uri, options)
      }
    }

  val inspectLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
      if (uri != null) {
        lastInspectedUri = uri
        val fileName = resolveBackupDisplayName(context, uri) ?: "sauvegarde.json"
        onInspectBackupFile(uri, fileName)
      }
    }

  Card(
    modifier = modifier.fillMaxWidth().testTag("advanced_backup_card"),
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(
          text = "Centre de sauvegarde avancé",
          style = MaterialTheme.typography.titleMedium,
        )
      }

      // 1. Scheduled Backups
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(
          Icons.Rounded.Schedule,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(18.dp),
        )
        Text("Sauvegardes programmées", style = MaterialTheme.typography.titleSmall)
      }

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        BackupScheduleFrequency.entries.forEach { freq ->
          FilterChip(
            selected = settings.scheduledBackupFrequency == freq,
            onClick = { onScheduledFrequencyChange(freq) },
            label = { Text(freq.label) },
            modifier = Modifier.testTag("backup_schedule_chip_${freq.name.lowercase()}"),
          )
        }
      }

      Text(
        text =
          if (settings.lastScheduledBackupAt > 0L) {
            "Dernière exécution programmée : ${formatTimestamp(settings.lastScheduledBackupAt)}"
          } else {
            "Aucune sauvegarde programmée enregistrée pour le moment"
          },
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      OutlinedButton(
        onClick = onRunScheduledBackupNow,
        enabled = !isRunningScheduledBackup,
        modifier = Modifier.fillMaxWidth().testTag("run_scheduled_backup_button"),
      ) {
        if (isRunningScheduledBackup) {
          CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          Spacer(Modifier.width(8.dp))
          Text("Sauvegarde programmée en cours…")
        } else {
          Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("Exécuter une sauvegarde coffre-fort maintenant")
        }
      }

      HorizontalDivider()

      // 2. Selective Export
      Text("Exportation sélective (JSON + SHA-256)", style = MaterialTheme.typography.titleSmall)

      SelectiveOptionRow(
        label = "Liens et historique des téléchargements",
        checked = options.includeRecords,
        onCheckedChange = { options = options.copy(includeRecords = it) },
        testTag = "selective_opt_records",
      )
      if (options.includeRecords) {
        SelectiveOptionRow(
          label = "Uniquement les téléchargements terminés",
          checked = options.onlyCompletedRecords,
          onCheckedChange = { options = options.copy(onlyCompletedRecords = it) },
          testTag = "selective_opt_completed_only",
        )
      }
      SelectiveOptionRow(
        label = "Collections, dossiers, catégories et playlists",
        checked = options.includeCollectionsAndPlaylists,
        onCheckedChange = { options = options.copy(includeCollectionsAndPlaylists = it) },
        testTag = "selective_opt_collections",
      )
      SelectiveOptionRow(
        label = "Statistiques détaillées et journal d'utilisation",
        checked = options.includeUsageStatistics,
        onCheckedChange = { options = options.copy(includeUsageStatistics = it) },
        testTag = "selective_opt_stats",
      )
      SelectiveOptionRow(
        label = "Paramètres et égaliseur audio",
        checked = options.includeSettingsAndEqualizer,
        onCheckedChange = { options = options.copy(includeSettingsAndEqualizer = it) },
        testTag = "selective_opt_settings",
      )

      if (playlists.isNotEmpty() && options.includeRecords) {
        Text(
          text = "Portée des liens :",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          FilterChip(
            selected = options.restrictToPlaylistId == null,
            onClick = { options = options.copy(restrictToPlaylistId = null) },
            label = { Text("Tous les liens") },
          )
          playlists.forEach { col ->
            FilterChip(
              selected = options.restrictToPlaylistId == col.id,
              onClick = { options = options.copy(restrictToPlaylistId = col.id) },
              label = { Text(col.name) },
            )
          }
        }
      }

      Button(
        onClick = { selectiveExportLauncher.launch(suggestSelectiveBackupName()) },
        enabled = options.hasAnySelection,
        modifier = Modifier.fillMaxWidth().testTag("export_selective_backup_button"),
      ) {
        Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Exporter la sélection (SHA-256)")
      }

      HorizontalDivider()

      // 3. Integrity Inspection & Verified Restore
      Text("Vérification d'intégrité & inspection avant restauration", style = MaterialTheme.typography.titleSmall)

      OutlinedButton(
        onClick = { inspectLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
        modifier = Modifier.fillMaxWidth().testTag("inspect_backup_button"),
      ) {
        Icon(
          Icons.AutoMirrored.Rounded.ManageSearch,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text("Inspecter et vérifier l'intégrité d'une sauvegarde")
      }

      if (inspectedError != null) {
        Surface(
          color = MaterialTheme.colorScheme.errorContainer,
          shape = MaterialTheme.shapes.small,
          modifier = Modifier.fillMaxWidth().testTag("inspected_backup_error"),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text(
              text = inspectedError,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onErrorContainer,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }

      inspectedSummary?.let { summary ->
        val borderColor = if (summary.checksumValid) MintSuccess else SunsetAmberOrange
        Surface(
          color = borderColor.copy(alpha = 0.12f),
          border = BorderStroke(1.dp, borderColor),
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier.fillMaxWidth().testTag("inspected_backup_summary"),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = if (summary.checksumValid) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                contentDescription = null,
                tint = borderColor,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text =
                  "${summary.fileName} • ${if (summary.checksumValid) "SHA-256 valide" else "Format hérité sans SHA-256"}",
                style = MaterialTheme.typography.labelLarge,
                color = borderColor,
              )
            }
            Text(
              text =
                "Version app ${summary.appVersion} • Schéma v${summary.schemaVersion} • Exporté le ${formatTimestamp(summary.exportedAt)}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text =
                "Contenu : ${summary.recordCount} lien(s), ${summary.collectionCount} collection(s), ${summary.usageEventCount} événement(s) stats" +
                  if (summary.hasSettings) ", paramètres inclus." else ".",
              style = MaterialTheme.typography.bodySmall,
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.End,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              TextButton(onClick = onClearInspection) { Text("Fermer") }
              lastInspectedUri?.let { uri ->
                Spacer(Modifier.width(8.dp))
                Button(
                  onClick = { onImportBackup(uri) },
                  modifier = Modifier.testTag("restore_inspected_backup_button"),
                ) {
                  Text("Restaurer ce fichier")
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun SelectiveOptionRow(
  label: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  testTag: String,
) {
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .clickable { onCheckedChange(!checked) }
        .padding(vertical = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Checkbox(
      checked = checked,
      onCheckedChange = onCheckedChange,
      modifier = Modifier.testTag(testTag),
    )
    Text(
      text = label,
      style = MaterialTheme.typography.bodyMedium,
      modifier = Modifier.weight(1f),
    )
  }
}

private fun resolveBackupDisplayName(context: Context, uri: Uri): String? {
  return runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
      ?.use { cursor ->
        if (cursor.moveToFirst()) {
          val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          if (idx >= 0) cursor.getString(idx) else null
        } else {
          null
        }
      }
  }.getOrNull()
}
