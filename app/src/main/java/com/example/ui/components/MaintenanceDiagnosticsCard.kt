package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BuildCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.diagnostics.MaintenanceStatus
import com.example.data.diagnostics.SystemDiagnosticReport
import com.example.ui.theme.MintSuccess
import com.example.ui.theme.SunsetAmberOrange
import com.example.ui.theme.SunsetSoftViolet

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MaintenanceDiagnosticsCard(
  report: SystemDiagnosticReport?,
  isRunningDiagnostics: Boolean,
  isCleaningCache: Boolean,
  isVerifyingBackups: Boolean,
  isRepairingIndexes: Boolean,
  lastCacheCleanupMessage: String?,
  lastIndexRepairMessage: String?,
  suggestReportFileName: () -> String,
  buildReportJsonOrNull: () -> String?,
  onRunFullCheck: () -> Unit,
  onRunSafeCacheCleanup: () -> Unit,
  onVerifyBackups: () -> Unit,
  onRepairIndexesWithoutDataLoss: () -> Unit,
  onExportReport: (Uri) -> Unit,
  onShowMessage: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var showDetailedRows by remember { mutableStateOf(true) }
  var showPermissionsBreakdown by remember { mutableStateOf(false) }

  val exportReportLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
      if (uri != null) {
        onExportReport(uri)
      }
    }

  val overallStatus = report?.overallStatus ?: MaintenanceStatus.WARNING
  val accentColor = statusColor(overallStatus)

  AutumnGlassCard(
    modifier = modifier.fillMaxWidth().testTag("maintenance_center_card"),
    elevated = true,
    accentBorderTint = accentColor,
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Header + Overall App Health Status
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(
            imageVector = Icons.Rounded.HealthAndSafety,
            contentDescription = null,
            tint = accentColor,
          )
          Column {
            Text(
              text = "Centre de maintenance & diagnostic",
              style = MaterialTheme.typography.titleMedium,
            )
            Text(
              text = "État général de l'application",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        MaintenanceStatusBadge(
          status = overallStatus,
          modifier = Modifier.testTag("overall_diagnostic_status_badge"),
        )
      }

      Text(
        text =
          report?.overallSummary
            ?: "Analyse système prête. Lancez une vérification complète pour contrôler tous les modules.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      // Primary Action: Full Check
      Button(
        onClick = onRunFullCheck,
        enabled = !isRunningDiagnostics,
        modifier = Modifier.fillMaxWidth().testTag("maintenance_full_check_button"),
      ) {
        if (isRunningDiagnostics) {
          CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.onPrimary,
          )
          Spacer(Modifier.width(8.dp))
          Text("Vérification complète en cours…")
        } else {
          Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("Vérification complète")
        }
      }

      // Secondary Maintenance Tools Grid
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(
          onClick = onRunSafeCacheCleanup,
          enabled = !isCleaningCache,
          modifier = Modifier.weight(1f).testTag("maintenance_clean_cache_button"),
        ) {
          if (isCleaningCache) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          } else {
            Icon(
              Icons.Rounded.CleaningServices,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
          }
          Spacer(Modifier.width(6.dp))
          Text("Nettoyer cache", maxLines = 1)
        }

        OutlinedButton(
          onClick = onVerifyBackups,
          enabled = !isVerifyingBackups,
          modifier = Modifier.weight(1f).testTag("maintenance_verify_backups_button"),
        ) {
          if (isVerifyingBackups) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          } else {
            Icon(
              Icons.AutoMirrored.Rounded.FactCheck,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
          }
          Spacer(Modifier.width(6.dp))
          Text("Vérifier sauvegardes", maxLines = 1)
        }
      }

      OutlinedButton(
        onClick = onRepairIndexesWithoutDataLoss,
        enabled = !isRepairingIndexes,
        modifier = Modifier.fillMaxWidth().testTag("maintenance_repair_indexes_button"),
      ) {
        if (isRepairingIndexes) {
          CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        } else {
          Icon(
            Icons.Rounded.BuildCircle,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
        }
        Spacer(Modifier.width(8.dp))
        Text("Réparer les index sans perte de données")
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(
          onClick = { exportReportLauncher.launch(suggestReportFileName()) },
          modifier = Modifier.weight(1f).testTag("maintenance_export_report_button"),
        ) {
          Icon(Icons.Rounded.IosShare, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Exporter rapport", maxLines = 1)
        }

        OutlinedButton(
          onClick = {
            val json = buildReportJsonOrNull()
            if (json.isNullOrBlank()) {
              onShowMessage("Lancez d'abord une vérification complète pour copier le rapport.")
            } else {
              val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
              cm?.setPrimaryClip(ClipData.newPlainText("Rapport diagnostic Achourius", json))
              onShowMessage("Rapport de diagnostic copié (aucune clé privée incluse).")
            }
          },
          modifier = Modifier.testTag("maintenance_copy_report_button"),
        ) {
          Icon(
            Icons.Rounded.ContentCopy,
            contentDescription = "Copier le rapport",
            modifier = Modifier.size(16.dp),
          )
          Spacer(Modifier.width(6.dp))
          Text("Copier")
        }
      }

      // Action Feedback Banners
      lastCacheCleanupMessage?.let { msg ->
        FeedbackBanner(
          text = msg,
          tint = MintSuccess,
          modifier = Modifier.testTag("maintenance_cache_feedback"),
        )
      }
      lastIndexRepairMessage?.let { msg ->
        FeedbackBanner(
          text = msg,
          tint = SunsetSoftViolet,
          modifier = Modifier.testTag("maintenance_repair_feedback"),
        )
      }

      // Non-destructive protection guarantee notice
      Surface(
        color = MintSuccess.copy(alpha = 0.09f),
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(0.8.dp, MintSuccess.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.padding(10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Shield,
            contentDescription = null,
            tint = MintSuccess,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text =
              "Garantie zéro perte : aucune réparation ou nettoyage du cache ne supprime l'historique, les téléchargements ou les sauvegardes.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }

      HorizontalDivider()

      // Toggle detailed diagnostic sections
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .clickable { showDetailedRows = !showDetailedRows }
            .padding(vertical = 4.dp)
            .testTag("maintenance_toggle_details"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "État détaillé des 11 sous-systèmes",
          style = MaterialTheme.typography.titleSmall,
        )
        Icon(
          imageVector =
            if (showDetailedRows) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
          contentDescription = if (showDetailedRows) "Masquer les détails" else "Afficher les détails",
        )
      }

      if (showDetailedRows && report != null) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          DiagnosticRowItem(
            icon = Icons.Rounded.HealthAndSafety,
            title = "État général de l'application",
            status = report.overallStatus,
            summary = report.overallSummary,
            tag = "diag_row_overall",
          )
          DiagnosticRowItem(
            icon = Icons.Rounded.Storage,
            title = report.roomSection.title,
            status = report.roomSection.status,
            summary = report.roomSection.summary,
            details = report.roomSection.details,
            tag = "diag_row_room",
          )
          DiagnosticRowItem(
            icon = Icons.Rounded.Link,
            title = report.linksSection.title,
            status = report.linksSection.status,
            summary = report.linksSection.summary,
            details = report.linksSection.details,
            tag = "diag_row_links",
          )
          DiagnosticRowItem(
            icon = Icons.Rounded.Backup,
            title = "État des sauvegardes",
            status = report.backupsSummary.status,
            summary = report.backupsSummary.detail,
            details =
              listOf(
                "Instantanés JSON (SHA-256) : ${report.backupsSummary.validJsonSnapshots} valide(s), ${report.backupsSummary.corruptedJsonSnapshots} corrompu(s)",
                "Bases pré-mise à jour (.db) : ${report.backupsSummary.validPreUpdateDbBackups} saine(s), ${report.backupsSummary.corruptedPreUpdateDbBackups} corrompue(s)",
              ),
            tag = "diag_row_backups",
          )
          DiagnosticRowItem(
            icon = Icons.Rounded.SdStorage,
            title = report.storageSection.title,
            status = report.storageSection.status,
            summary = report.storageSection.summary,
            details = report.storageSection.details,
            tag = "diag_row_storage",
          )
          DiagnosticRowItem(
            icon = Icons.Rounded.Info,
            title = report.installedVersionSection.title,
            status = report.installedVersionSection.status,
            summary = report.installedVersionSection.summary,
            details = report.installedVersionSection.details,
            tag = "diag_row_installed_version",
          )
          DiagnosticRowItem(
            icon = Icons.Rounded.Update,
            title = report.latestVersionSection.title,
            status = report.latestVersionSection.status,
            summary = report.latestVersionSection.summary,
            details = report.latestVersionSection.details,
            tag = "diag_row_latest_version",
          )
          DiagnosticRowItem(
            icon = Icons.Rounded.SystemUpdateAlt,
            title = report.otaSection.title,
            status = report.otaSection.status,
            summary = report.otaSection.summary,
            details = report.otaSection.details,
            tag = "diag_row_ota",
          )
          DiagnosticRowItem(
            icon = Icons.Rounded.CloudDownload,
            title = report.downloadEngineSection.title,
            status = report.downloadEngineSection.status,
            summary = report.downloadEngineSection.summary,
            details = report.downloadEngineSection.details,
            tag = "diag_row_engine",
          )
          DiagnosticRowItem(
            icon = Icons.Rounded.PlayCircle,
            title = report.mediaPlayerSection.title,
            status = report.mediaPlayerSection.status,
            summary = report.mediaPlayerSection.summary,
            details = report.mediaPlayerSection.details,
            tag = "diag_row_player",
          )

          // Permissions Android row with expandable breakdown
          Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            shape = MaterialTheme.shapes.medium,
            border =
              BorderStroke(0.8.dp, statusColor(report.permissionsSection.status).copy(alpha = 0.4f)),
            modifier =
              Modifier
                .fillMaxWidth()
                .clickable { showPermissionsBreakdown = !showPermissionsBreakdown }
                .testTag("diag_row_permissions"),
          ) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  modifier = Modifier.weight(1f),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.AdminPanelSettings,
                    contentDescription = null,
                    tint = statusColor(report.permissionsSection.status),
                    modifier = Modifier.size(18.dp),
                  )
                  Text(
                    text = report.permissionsSection.title,
                    style = MaterialTheme.typography.titleSmall,
                  )
                }
                MaintenanceStatusBadge(status = report.permissionsSection.status)
              }
              Text(
                text = report.permissionsSection.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              if (showPermissionsBreakdown) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  report.permissions.forEach { perm ->
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                      Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                          text = perm.displayLabel,
                          style = MaterialTheme.typography.labelMedium,
                        )
                        Text(
                          text = perm.detail,
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                      MaintenanceStatusBadge(status = perm.status, compact = true)
                    }
                  }
                }
              } else {
                Text(
                  text = "Touchez pour afficher le détail des ${report.permissions.size} permissions",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
fun MaintenanceStatusBadge(
  status: MaintenanceStatus,
  modifier: Modifier = Modifier,
  compact: Boolean = false,
) {
  val tint = statusColor(status)
  val icon =
    when (status) {
      MaintenanceStatus.OPERATIONAL -> Icons.Rounded.CheckCircle
      MaintenanceStatus.WARNING -> Icons.Rounded.Warning
      MaintenanceStatus.ISSUE_DETECTED -> Icons.Rounded.Error
    }
  Surface(
    color = tint.copy(alpha = 0.16f),
    shape = RoundedCornerShape(999.dp),
    border = BorderStroke(0.8.dp, tint.copy(alpha = 0.55f)),
    modifier = modifier,
  ) {
    Row(
      modifier =
        Modifier.padding(
          horizontal = if (compact) 8.dp else 10.dp,
          vertical = if (compact) 3.dp else 4.dp,
        ),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = status.label,
        tint = tint,
        modifier = Modifier.size(if (compact) 12.dp else 14.dp),
      )
      Text(
        text = status.label,
        style =
          if (compact) MaterialTheme.typography.labelSmall
          else MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = tint,
      )
    }
  }
}

@Composable
private fun DiagnosticRowItem(
  icon: ImageVector,
  title: String,
  status: MaintenanceStatus,
  summary: String,
  tag: String,
  details: List<String> = emptyList(),
) {
  val tint = statusColor(status)
  var expanded by remember { mutableStateOf(false) }

  Surface(
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    shape = MaterialTheme.shapes.medium,
    border = BorderStroke(0.8.dp, tint.copy(alpha = 0.35f)),
    modifier =
      Modifier
        .fillMaxWidth()
        .let { m -> if (details.isNotEmpty()) m.clickable { expanded = !expanded } else m }
        .testTag(tag),
  ) {
    Column(
      modifier = Modifier.padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f).padding(end = 6.dp),
        ) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
          )
        }
        MaintenanceStatusBadge(status = status, compact = true)
      }
      Text(
        text = summary,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (expanded && details.isNotEmpty()) {
        Column(
          modifier = Modifier.padding(top = 4.dp),
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          details.forEach { line ->
            Text(
              text = "• $line",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun FeedbackBanner(
  text: String,
  tint: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = tint.copy(alpha = 0.12f),
    shape = MaterialTheme.shapes.small,
    border = BorderStroke(0.8.dp, tint.copy(alpha = 0.45f)),
    modifier = modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.padding(10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = Icons.Rounded.FolderSpecial,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(16.dp),
      )
      Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}

@Composable
private fun statusColor(status: MaintenanceStatus): Color =
  when (status) {
    MaintenanceStatus.OPERATIONAL -> MintSuccess
    MaintenanceStatus.WARNING -> SunsetAmberOrange
    MaintenanceStatus.ISSUE_DETECTED -> MaterialTheme.colorScheme.error
  }
