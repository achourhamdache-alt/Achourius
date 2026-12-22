package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RestorePage
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemSecurityUpdateGood
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.diagnostics.SystemDiagnosticReport
import com.example.data.local.AchouriusDatabase
import com.example.data.local.ApkUpdateVerifier
import com.example.data.local.ApkVerificationReport
import com.example.data.local.InstalledAppIdentity
import com.example.data.local.PlaylistWithCount
import com.example.data.local.UserSettings
import com.example.data.local.VaultIntegrityReport
import com.example.data.local.VaultSnapshotInfo
import com.example.data.update.OtaUpdateState
import com.example.data.update.RemoteBuildConfig
import com.example.data.update.RemoteUpdateSessionState
import com.example.model.AppThemeMode
import com.example.model.BackupInspectionSummary
import com.example.model.BackupScheduleFrequency
import com.example.model.DataCapStatus
import com.example.model.PreferredQuality
import com.example.model.SelectiveBackupOptions
import com.example.model.UserAgentMode
import com.example.ui.components.AdvancedBackupCard
import com.example.ui.components.MaintenanceDiagnosticsCard
import com.example.ui.components.OtaUpdateCard
import com.example.ui.components.RemoteUpdateCard
import com.example.ui.components.SmartManagementCard
import com.example.ui.components.formatTimestamp
import com.example.ui.theme.MintSuccess

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProtectionSettingsScreen(
  totalCount: Int,
  completedCount: Int,
  preservedFailedCount: Int,
  playlistCount: Int,
  integrityReport: VaultIntegrityReport,
  vaultSnapshots: List<VaultSnapshotInfo>,
  installedIdentity: InstalledAppIdentity?,
  isVerifyingApk: Boolean,
  apkVerificationReport: ApkVerificationReport?,
  apkVerificationError: String?,
  settings: UserSettings,
  suggestBackupName: () -> String,
  onExportBackup: (Uri) -> Unit,
  onImportBackup: (Uri) -> Unit,
  onRunIntegrityAudit: () -> Unit,
  onCreateVaultSnapshot: () -> Unit,
  onRestoreLatestVaultSnapshot: () -> Unit,
  onVerifyApkUpdate: (Uri, String, String?) -> Unit,
  onShowMessage: (String) -> Unit,
  onPreferredQualityChange: (PreferredQuality) -> Unit,
  onWifiOnlyChange: (Boolean) -> Unit,
  onAutoClipboardChange: (Boolean) -> Unit,
  onUserAgentModeChange: (UserAgentMode) -> Unit,
  onDarkThemeChange: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
  onThemeModeChange: (AppThemeMode) -> Unit = { mode ->
    onDarkThemeChange(mode != AppThemeMode.LIGHT)
  },
  remoteBuildConfig: RemoteBuildConfig = RemoteBuildConfig(),
  hasRemoteGitHubToken: Boolean = false,
  remoteTokenHint: String = "",
  isTestingRemoteConnection: Boolean = false,
  remoteConnectionStatus: String? = null,
  remoteUpdateState: RemoteUpdateSessionState = RemoteUpdateSessionState(),
  onSaveRemoteConfig: (RemoteBuildConfig, String?) -> Unit = { _, _ -> },
  onClearRemoteToken: () -> Unit = {},
  onTestRemoteConnection: (RemoteBuildConfig, String?) -> Unit = { _, _ -> },
  onInspectProjectZip: (Uri, String) -> Unit = { _, _ -> },
  onTriggerRemoteBuild: (RemoteBuildConfig, String?) -> Unit = { _, _ -> },
  onCancelRemoteBuild: () -> Unit = {},
  onInstallVerifiedRemoteApk: () -> Unit = {},
  otaUpdateState: OtaUpdateState = OtaUpdateState(),
  onCheckOtaUpdate: () -> Unit = {},
  onDownloadAndVerifyOta: () -> Unit = {},
  onCancelOta: () -> Unit = {},
  onInstallVerifiedOtaApk: () -> Unit = {},
  diagnosticReport: SystemDiagnosticReport? = null,
  isRunningDiagnostics: Boolean = false,
  isCleaningCache: Boolean = false,
  isVerifyingBackups: Boolean = false,
  isRepairingIndexes: Boolean = false,
  lastCacheCleanupMessage: String? = null,
  lastIndexRepairMessage: String? = null,
  suggestDiagnosticReportFileName: () -> String = { "achourius-diagnostic.json" },
  buildDiagnosticReportJsonOrNull: () -> String? = { null },
  onRefreshDiagnosticsSilent: () -> Unit = {},
  onRunFullDiagnostics: () -> Unit = {},
  onRunSafeCacheCleanup: () -> Unit = {},
  onVerifyBackupsMaintenance: () -> Unit = {},
  onRepairIndexesWithoutDataLoss: () -> Unit = {},
  onExportDiagnosticReport: (Uri) -> Unit = {},
  playlists: List<PlaylistWithCount> = emptyList(),
  duplicateClustersCount: Int = 0,
  duplicateItemsCount: Int = 0,
  dataCapStatus: DataCapStatus? = null,
  onAutoResumeChange: (Boolean) -> Unit = {},
  onResumeEligibleNow: () -> Unit = {},
  onMinFreeStorageChange: (Int) -> Unit = {},
  onDataSaverChange: (Boolean) -> Unit = {},
  onMonthlyDataLimitChange: (Int) -> Unit = {},
  onOpenDuplicatesInHistory: () -> Unit = {},
  inspectedBackupSummary: BackupInspectionSummary? = null,
  inspectedBackupError: String? = null,
  isRunningScheduledBackup: Boolean = false,
  suggestSelectiveBackupName: () -> String = suggestBackupName,
  onExportSelectiveBackup: (Uri, SelectiveBackupOptions) -> Unit = { uri, _ -> onExportBackup(uri) },
  onScheduledFrequencyChange: (BackupScheduleFrequency) -> Unit = {},
  onRunScheduledBackupNow: () -> Unit = {},
  onInspectBackupFile: (Uri, String) -> Unit = { _, _ -> },
  onClearBackupInspection: () -> Unit = {},
) {
  val context = LocalContext.current
  var expectedSha256Input by remember { mutableStateOf("") }

  LaunchedEffect(Unit) {
    onRefreshDiagnosticsSilent()
  }

  val exportLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
      if (uri != null) onExportBackup(uri)
    }

  val importLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
      if (uri != null) onImportBackup(uri)
    }

  val apkVerifyLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
      if (uri != null) {
        val displayName = resolveDisplayName(context, uri) ?: "update.apk"
        onVerifyApkUpdate(uri, displayName, expectedSha256Input)
      }
    }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier.widthIn(max = 680.dp).fillMaxSize().testTag("protection_list"),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      item {
        Text(
          text = "Protection & Paramètres",
          style = MaterialTheme.typography.headlineMedium,
        )
      }

      // Data Protection & Backup Card
      item {
        Card(
          modifier = Modifier.fillMaxWidth(),
          shape = MaterialTheme.shapes.large,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, MintSuccess.copy(alpha = 0.45f)),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(Icons.Rounded.Security, contentDescription = null, tint = MintSuccess)
              Text(
                text = "Protection absolue (Room v${AchouriusDatabase.CURRENT_SCHEMA_VERSION})",
                style = MaterialTheme.typography.titleMedium,
              )
            }

            Text(
              text =
                "Liens, historique, playlists et paramètres sont protégés par migration contrôlée testée sur copie, instantanés automatiques pré-mise à jour et contrôle SHA-256.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              StatTile(label = "Liens", value = totalCount.toString(), modifier = Modifier.weight(1f))
              StatTile(
                label = "Terminés",
                value = completedCount.toString(),
                modifier = Modifier.weight(1f),
              )
              StatTile(
                label = "Conservés",
                value = preservedFailedCount.toString(),
                modifier = Modifier.weight(1f),
              )
              StatTile(
                label = "Playlists",
                value = playlistCount.toString(),
                modifier = Modifier.weight(1f),
              )
            }

            Button(
              onClick = { exportLauncher.launch(suggestBackupName()) },
              modifier = Modifier.fillMaxWidth().testTag("export_backup_button"),
            ) {
              Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Exporter sauvegarde complète (SHA-256)")
            }

            OutlinedButton(
              onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
              modifier = Modifier.fillMaxWidth().testTag("import_backup_button"),
            ) {
              Icon(Icons.Rounded.RestorePage, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Importer & fusionner (restauration vérifiée)")
            }
          }
        }
      }

      // Smart Management Card (Duplicates, Auto-resume, Disk Reserve, Data Cap)
      item {
        SmartManagementCard(
          settings = settings,
          duplicateClustersCount = duplicateClustersCount,
          duplicateItemsCount = duplicateItemsCount,
          dataCapStatus = dataCapStatus,
          onAutoResumeChange = onAutoResumeChange,
          onResumeEligibleNow = onResumeEligibleNow,
          onMinFreeStorageChange = onMinFreeStorageChange,
          onDataSaverChange = onDataSaverChange,
          onMonthlyDataLimitChange = onMonthlyDataLimitChange,
          onOpenDuplicatesInHistory = onOpenDuplicatesInHistory,
        )
      }

      // Advanced Backup Center (Selective Export, Scheduled Backups, Pre-Restore Integrity Check)
      item {
        AdvancedBackupCard(
          settings = settings,
          playlists = playlists,
          inspectedSummary = inspectedBackupSummary,
          inspectedError = inspectedBackupError,
          isRunningScheduledBackup = isRunningScheduledBackup,
          suggestSelectiveBackupName = suggestSelectiveBackupName,
          onExportSelectiveBackup = onExportSelectiveBackup,
          onScheduledFrequencyChange = onScheduledFrequencyChange,
          onRunScheduledBackupNow = onRunScheduledBackupNow,
          onInspectBackupFile = onInspectBackupFile,
          onImportBackup = onImportBackup,
          onClearInspection = onClearBackupInspection,
        )
      }

      // Integrity Audit, Migration Copy Test & Local Vault Card
      item {
        val statusColor =
          if (integrityReport.sqliteIntegrityOk && integrityReport.lastMigrationCopyTestPassed) {
            MintSuccess
          } else {
            MaterialTheme.colorScheme.error
          }

        Card(
          modifier = Modifier.fillMaxWidth().testTag("vault_integrity_card"),
          shape = MaterialTheme.shapes.large,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f)),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(Icons.Rounded.Lock, contentDescription = null, tint = statusColor)
              Text(
                text = "Coffre-fort & Contrôle d'intégrité",
                style = MaterialTheme.typography.titleMedium,
              )
            }

            AuditLine(
              label = "Intégrité SQLite (PRAGMA)",
              value =
                if (integrityReport.sqliteIntegrityOk) "OK (saine)"
                else integrityReport.sqliteIntegrityDetail,
            )
            AuditLine(
              label = "Test de migration sur copie",
              value = integrityReport.lastMigrationCopyTestNote,
            )
            AuditLine(
              label = "Sauvegardes pré-mise à jour",
              value = "${integrityReport.preUpdateBackupCount} fichier(s) SQLite protégé(s)",
            )
            AuditLine(
              label = "Instantanés coffre-fort (SHA-256)",
              value =
                "${integrityReport.validSnapshotCount} valide(s)" +
                  if (integrityReport.corruptedSnapshotCount > 0) {
                    ", ${integrityReport.corruptedSnapshotCount} ignoré(s)"
                  } else {
                    ""
                  },
            )
            if (integrityReport.recoveredInterruptedCount > 0) {
              AuditLine(
                label = "Récupération après interruption",
                value = "${integrityReport.recoveredInterruptedCount} opération(s) récupérée(s)",
              )
            }
            if (integrityReport.missingExternalFiles > 0) {
              AuditLine(
                label = "Fichiers externes déplacés",
                value = "${integrityReport.missingExternalFiles} (liens conservés dans l'historique)",
              )
            }

            vaultSnapshots.firstOrNull { it.checksumValid }?.let { latest ->
              Text(
                text =
                  "Dernier instantané vérifié : ${formatTimestamp(latest.createdAt)} • ${latest.recordCount} liens, ${latest.playlistCount} playlists",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = onRunIntegrityAudit,
                modifier = Modifier.weight(1f).testTag("run_integrity_audit_button"),
              ) {
                Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Contrôler")
              }
              Button(
                onClick = onCreateVaultSnapshot,
                modifier = Modifier.weight(1f).testTag("create_vault_snapshot_button"),
              ) {
                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Instantané")
              }
            }

            if (vaultSnapshots.any { it.checksumValid && (it.recordCount > 0 || it.playlistCount > 0) }) {
              OutlinedButton(
                onClick = onRestoreLatestVaultSnapshot,
                modifier = Modifier.fillMaxWidth().testTag("restore_vault_snapshot_button"),
              ) {
                Icon(Icons.Rounded.RestorePage, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Restaurer le dernier instantané coffre-fort")
              }
            }
          }
        }
      }

      // Secure Update & Signing Key Guard Card
      item {
        Card(
          modifier = Modifier.fillMaxWidth().testTag("update_security_card"),
          shape = MaterialTheme.shapes.large,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val isDebugSigned = installedIdentity?.isDebugSigned == true
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                Icons.Rounded.SystemSecurityUpdateGood,
                contentDescription = null,
                tint = if (isDebugSigned) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
              )
              Text(
                text =
                  if (isDebugSigned) {
                    "Sécurité des mises à jour & Signature Debug"
                  } else {
                    "Sécurité des mises à jour & Signature Release"
                  },
                style = MaterialTheme.typography.titleMedium,
              )
            }

            Text(
              text =
                if (isDebugSigned) {
                  "Cette installation est signée avec un certificat Debug (CN=Android Debug). Pour recevoir les futures mises à jour OTA Release, une transition unique par sauvegarde/restauration sera nécessaire. Chaque APK doit conserver l'identifiant (${context.packageName}) et progresser en versionCode."
                } else {
                  "Chaque mise à jour APK doit provenir de la même clé Release, conserver le même identifiant (${context.packageName}) et progresser strictement en versionCode. Toute signature différente est refusée sans jamais désinstaller l'application."
                },
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val fullCertSha256 =
              installedIdentity?.pinnedKeySha256
                ?: installedIdentity?.signingCertSha256List?.firstOrNull()

            AuditLine(
              label = "Identité installée",
              value =
                "${installedIdentity?.packageName ?: context.packageName} • v${installedIdentity?.versionName ?: integrityReport.appVersionName} (code ${installedIdentity?.versionCode ?: integrityReport.appVersionCode})",
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text =
                    if (isDebugSigned) {
                      "Certificat Debug actif (CN=Android Debug — SHA-256)"
                    } else {
                      "Clé de signature Release verrouillée (SHA-256)"
                    },
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = ApkUpdateVerifier.formatShortFingerprint(fullCertSha256),
                  style = MaterialTheme.typography.bodyMedium,
                  color = if (isDebugSigned) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                )
                if (!installedIdentity?.signingCertSubjectDn.isNullOrBlank()) {
                  Text(
                    text = "Émetteur : ${installedIdentity.signingCertSubjectDn}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              if (!fullCertSha256.isNullOrBlank()) {
                IconButton(
                  onClick = {
                    val cm =
                      context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val clipLabel =
                      if (isDebugSigned) "Empreinte Debug SHA-256" else "Clé Release SHA-256"
                    cm?.setPrimaryClip(ClipData.newPlainText(clipLabel, fullCertSha256))
                    onShowMessage("Empreinte SHA-256 du certificat copiée.")
                  }
                ) {
                  Icon(Icons.Rounded.ContentCopy, contentDescription = "Copier la signature")
                }
              }
            }

            OutlinedTextField(
              value = expectedSha256Input,
              onValueChange = { expectedSha256Input = it },
              modifier = Modifier.fillMaxWidth().testTag("expected_apk_sha256_input"),
              label = { Text("Empreinte SHA-256 attendue de l'APK (obligatoire)") },
              placeholder = { Text("64 caractères hexadécimaux requis") },
              singleLine = true,
            )

            Button(
              onClick = {
                apkVerifyLauncher.launch(
                  arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")
                )
              },
              enabled = !isVerifyingApk,
              modifier = Modifier.fillMaxWidth().testTag("verify_apk_button"),
            ) {
              if (isVerifyingApk) {
                CircularProgressIndicator(
                  modifier = Modifier.size(18.dp),
                  strokeWidth = 2.dp,
                  color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(8.dp))
                Text("Vérification cryptographique…")
              } else {
                Icon(Icons.Rounded.SystemSecurityUpdateGood, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Vérifier un fichier APK avant mise à jour")
              }
            }

            if (apkVerificationError != null) {
              Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = apkVerificationError,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onErrorContainer,
                  modifier = Modifier.padding(12.dp),
                )
              }
            }

            apkVerificationReport?.let { report ->
              val reportBg =
                if (report.allowed) MintSuccess.copy(alpha = 0.14f)
                else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
              val reportBorder =
                if (report.allowed) MintSuccess else MaterialTheme.colorScheme.error

              Surface(
                color = reportBg,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, reportBorder),
                modifier = Modifier.fillMaxWidth().testTag("apk_verification_report"),
              ) {
                Column(
                  modifier = Modifier.padding(12.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Text(
                    text = "${report.candidateFileName} — ${if (report.allowed) "VALIDÉ" else "REFUSÉ"}",
                    style = MaterialTheme.typography.titleSmall,
                    color = reportBorder,
                  )
                  Text(
                    text = report.summaryMessage,
                    style = MaterialTheme.typography.bodySmall,
                  )
                  HorizontalDivider()
                  report.checks.forEach { check ->
                    Row(
                      verticalAlignment = Alignment.Top,
                      horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                      Icon(
                        imageVector =
                          if (check.passed) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel,
                        contentDescription = null,
                        tint = if (check.passed) MintSuccess else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                      )
                      Column {
                        Text(
                          text = check.check.label,
                          style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                          text = check.detail,
                          style = MaterialTheme.typography.bodySmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                    }
                  }
                  Text(
                    text = report.antiUninstallNotice,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }

      // GitHub Releases OTA JSON Manifest Checker & Verifier
      item {
        OtaUpdateCard(
          config = remoteBuildConfig,
          installedIdentity = installedIdentity,
          otaState = otaUpdateState,
          onCheckOtaUpdate = onCheckOtaUpdate,
          onDownloadAndVerifyOta = onDownloadAndVerifyOta,
          onCancelOta = onCancelOta,
          onInstallVerifiedOtaApk = onInstallVerifiedOtaApk,
        )
      }

      // Maintenance & Diagnostic Center
      item {
        MaintenanceDiagnosticsCard(
          report = diagnosticReport,
          isRunningDiagnostics = isRunningDiagnostics,
          isCleaningCache = isCleaningCache,
          isVerifyingBackups = isVerifyingBackups,
          isRepairingIndexes = isRepairingIndexes,
          lastCacheCleanupMessage = lastCacheCleanupMessage,
          lastIndexRepairMessage = lastIndexRepairMessage,
          suggestReportFileName = suggestDiagnosticReportFileName,
          buildReportJsonOrNull = buildDiagnosticReportJsonOrNull,
          onRunFullCheck = onRunFullDiagnostics,
          onRunSafeCacheCleanup = onRunSafeCacheCleanup,
          onVerifyBackups = onVerifyBackupsMaintenance,
          onRepairIndexesWithoutDataLoss = onRepairIndexesWithoutDataLoss,
          onExportReport = onExportDiagnosticReport,
          onShowMessage = onShowMessage,
        )
      }

      // Phone-only Remote Build & Update System (AI Studio ZIP -> GitHub Actions -> Verified APK Install)
      item {
        RemoteUpdateCard(
          config = remoteBuildConfig,
          hasToken = hasRemoteGitHubToken,
          tokenHint = remoteTokenHint,
          isTestingConnection = isTestingRemoteConnection,
          connectionStatus = remoteConnectionStatus,
          sessionState = remoteUpdateState,
          onSaveConfig = onSaveRemoteConfig,
          onClearToken = onClearRemoteToken,
          onTestConnection = onTestRemoteConnection,
          onInspectZip = onInspectProjectZip,
          onTriggerRemoteBuild = onTriggerRemoteBuild,
          onCancelRemoteBuild = onCancelRemoteBuild,
          onInstallVerifiedApk = onInstallVerifiedRemoteApk,
          onShowMessage = onShowMessage,
        )
      }

      // Download & Extraction Preferences
      item {
        Card(
          modifier = Modifier.fillMaxWidth(),
          shape = MaterialTheme.shapes.large,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                Icons.Rounded.FileDownload,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
              )
              Text("Préférences de téléchargement", style = MaterialTheme.typography.titleMedium)
            }

            Text(
              text = "Qualité sélectionnée par défaut",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              PreferredQuality.entries.forEach { quality ->
                FilterChip(
                  selected = settings.preferredQuality == quality,
                  onClick = { onPreferredQualityChange(quality) },
                  label = { Text(quality.label) },
                )
              }
            }

            Text(
              text = "Profil de requête réseau (User-Agent)",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              UserAgentMode.entries.forEach { mode ->
                FilterChip(
                  selected = settings.userAgentMode == mode,
                  onClick = { onUserAgentModeChange(mode) },
                  label = { Text(mode.label) },
                )
              }
            }

            HorizontalDivider()

            SettingToggleRow(
              title = "Wi-Fi uniquement",
              subtitle = "Met en pause les téléchargements sur réseau mobile",
              checked = settings.wifiOnly,
              onCheckedChange = onWifiOnlyChange,
              testTag = "wifi_only_switch",
            )

            SettingToggleRow(
              title = "Détection automatique du presse-papier",
              subtitle = "Propose d'analyser les liens copiés à l'ouverture",
              checked = settings.autoClipboardDetect,
              onCheckedChange = onAutoClipboardChange,
              testTag = "clipboard_switch",
            )

            SettingToggleRow(
              title = "Thème sombre crépuscule",
              subtitle = "Active les modes sombres crépuscule ou AMOLED",
              checked = settings.darkTheme,
              onCheckedChange = onDarkThemeChange,
              testTag = "dark_theme_switch",
            )

            Text(
              text = "Apparence (Clair, Sombre, AMOLED)",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              AppThemeMode.entries.forEach { mode ->
                FilterChip(
                  selected = settings.themeMode == mode,
                  onClick = { onThemeModeChange(mode) },
                  label = { Text(mode.label) },
                  modifier = Modifier.testTag("theme_mode_chip_${mode.name.lowercase()}"),
                )
              }
            }
          }
        }
      }

      // Platform Respect & Identity Card
      item {
        Card(
          modifier = Modifier.fillMaxWidth(),
          shape = MaterialTheme.shapes.large,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
              Text("Respect des plateformes & Identité", style = MaterialTheme.typography.titleMedium)
            }
            Text(
              text =
                "Achourius Downloader privilégie exclusivement les flux publics, métadonnées officielles et sessions autorisées par l'utilisateur. Aucun contournement de DRM ou de contrôle d'accès.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                Icons.Rounded.Verified,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
              )
              Text(
                text = "Version ${integrityReport.appVersionName} (code ${integrityReport.appVersionCode}) • ${context.packageName}",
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

private fun resolveDisplayName(context: Context, uri: Uri): String? {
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

@Composable
private fun AuditLine(label: String, value: String) {
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = value,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurface,
    )
  }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
  Card(
    modifier = modifier,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    shape = MaterialTheme.shapes.small,
  ) {
    Column(
      modifier = Modifier.padding(10.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(
        text = value,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun SettingToggleRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  testTag: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
      Text(text = title, style = MaterialTheme.typography.titleMedium)
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      modifier = Modifier.testTag(testTag),
    )
  }
}
