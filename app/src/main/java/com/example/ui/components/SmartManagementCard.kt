package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DataSaverOn
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.UserSettings
import com.example.model.DataCapStatus
import com.example.ui.theme.MintSuccess
import com.example.ui.theme.SunsetAmberOrange

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartManagementCard(
  settings: UserSettings,
  duplicateClustersCount: Int,
  duplicateItemsCount: Int,
  dataCapStatus: DataCapStatus?,
  onAutoResumeChange: (Boolean) -> Unit,
  onResumeEligibleNow: () -> Unit,
  onMinFreeStorageChange: (Int) -> Unit,
  onDataSaverChange: (Boolean) -> Unit,
  onMonthlyDataLimitChange: (Int) -> Unit,
  onOpenDuplicatesInHistory: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val storagePresetsMb = listOf(250, 500, 1024, 2048)
  val dataLimitPresetsMb = listOf(500, 1024, 2048, 5120, 10240)

  Card(
    modifier = modifier.fillMaxWidth().testTag("smart_management_card"),
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, SunsetAmberOrange.copy(alpha = 0.4f)),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = SunsetAmberOrange)
        Text(
          text = "Gestion intelligente",
          style = MaterialTheme.typography.titleMedium,
        )
      }

      // 1. Duplicate Detection Status
      Surface(
        shape = RoundedCornerShape(12.dp),
        color =
          if (duplicateClustersCount > 0) SunsetAmberOrange.copy(alpha = 0.12f)
          else MintSuccess.copy(alpha = 0.10f),
        border =
          BorderStroke(
            0.8.dp,
            if (duplicateClustersCount > 0) SunsetAmberOrange.copy(alpha = 0.4f)
            else MintSuccess.copy(alpha = 0.35f),
          ),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              Icons.Rounded.ContentCopy,
              contentDescription = null,
              tint = if (duplicateClustersCount > 0) SunsetAmberOrange else MintSuccess,
              modifier = Modifier.size(18.dp),
            )
            Column {
              Text(
                text = "Détection proactive des doublons",
                style = MaterialTheme.typography.labelLarge,
              )
              Text(
                text =
                  if (duplicateClustersCount > 0) {
                    "$duplicateClustersCount groupe(s) similaires ($duplicateItemsCount entrées)"
                  } else {
                    "Aucun doublon détecté dans votre bibliothèque"
                  },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          if (duplicateClustersCount > 0) {
            TextButton(
              onClick = onOpenDuplicatesInHistory,
              modifier = Modifier.testTag("open_duplicates_history_button"),
            ) {
              Text("Voir")
            }
          }
        }
      }

      // 2. Auto-Resume on Reconnect
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
          Text("Reprise automatique sur reconnexion", style = MaterialTheme.typography.titleSmall)
          Text(
            text = "Relance automatiquement les téléchargements en pause ou erreur réseau dès que la connexion revient",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = settings.autoResumeOnReconnect,
          onCheckedChange = onAutoResumeChange,
          modifier = Modifier.testTag("auto_resume_switch"),
        )
      }

      OutlinedButton(
        onClick = onResumeEligibleNow,
        modifier = Modifier.fillMaxWidth().testTag("resume_eligible_now_button"),
      ) {
        Icon(Icons.Rounded.PlayCircle, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Reprendre maintenant les tâches interrompues")
      }

      HorizontalDivider()

      // 3. Disk Space Control (Minimum Free Reserve)
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(
          Icons.Rounded.SdStorage,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(18.dp),
        )
        Text(
          text = "Réserve minimale d'espace libre protégée",
          style = MaterialTheme.typography.titleSmall,
        )
      }
      Text(
        text =
          "Bloque ou met en pause tout nouveau téléchargement si l'espace libre passe sous ${formatMbLabel(settings.minFreeStorageMb)}.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        storagePresetsMb.forEach { mb ->
          FilterChip(
            selected = settings.minFreeStorageMb == mb,
            onClick = { onMinFreeStorageChange(mb) },
            label = { Text(formatMbLabel(mb)) },
            modifier = Modifier.testTag("min_free_storage_chip_$mb"),
          )
        }
      }

      HorizontalDivider()

      // 4. Data Consumption Cap
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f).padding(end = 12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            Icons.Rounded.DataSaverOn,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(18.dp),
          )
          Column {
            Text("Limitation de consommation de données", style = MaterialTheme.typography.titleSmall)
            Text(
              text = "Plafond mensuel de téléchargement",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        Switch(
          checked = settings.dataSaverEnabled,
          onCheckedChange = onDataSaverChange,
          modifier = Modifier.testTag("data_saver_switch"),
        )
      }

      if (dataCapStatus != null) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = "Consommé ce mois : ${formatBytes(dataCapStatus.usedBytesThisMonth)}",
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Medium,
            )
            Text(
              text = "Plafond : ${formatMbLabel(settings.monthlyDataLimitMb)}",
              style = MaterialTheme.typography.labelSmall,
              color =
                if (dataCapStatus.isLimitReached && settings.dataSaverEnabled) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          LinearProgressIndicator(
            progress = { dataCapStatus.usageFraction.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
          )
        }
      }

      if (settings.dataSaverEnabled) {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          dataLimitPresetsMb.forEach { mb ->
            FilterChip(
              selected = settings.monthlyDataLimitMb == mb,
              onClick = { onMonthlyDataLimitChange(mb) },
              label = { Text(formatMbLabel(mb)) },
              modifier = Modifier.testTag("monthly_data_limit_chip_$mb"),
            )
          }
        }
      }
    }
  }
}

private fun formatMbLabel(mb: Int): String =
  if (mb >= 1024 && mb % 1024 == 0) "${mb / 1024} Go" else "$mb Mo"
