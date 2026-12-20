package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.ApkUpdateVerifier
import com.example.data.update.RemoteBuildConfig
import com.example.data.update.RemoteBuildType
import com.example.data.update.RemoteBuildWorkflowTemplate
import com.example.data.update.RemoteUpdateSessionState
import com.example.data.update.RemoteUpdateStage
import com.example.ui.theme.MintSuccess
import com.example.ui.theme.SunsetAmberOrange

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteUpdateCard(
  config: RemoteBuildConfig,
  hasToken: Boolean,
  tokenHint: String,
  isTestingConnection: Boolean,
  connectionStatus: String?,
  sessionState: RemoteUpdateSessionState,
  onSaveConfig: (RemoteBuildConfig, String?) -> Unit,
  onClearToken: () -> Unit,
  onTestConnection: (RemoteBuildConfig, String?) -> Unit,
  onInspectZip: (Uri, String) -> Unit,
  onTriggerRemoteBuild: (RemoteBuildConfig, String?) -> Unit,
  onCancelRemoteBuild: () -> Unit,
  onInstallVerifiedApk: () -> Unit,
  onShowMessage: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var ownerInput by remember(config.owner) { mutableStateOf(config.owner) }
  var repoInput by remember(config.repo) { mutableStateOf(config.repo) }
  var branchInput by remember(config.branch) { mutableStateOf(config.branch) }
  var buildTypeInput by remember(config.buildType) { mutableStateOf(config.buildType) }
  var otaManifestUrlInput by remember(config.otaManifestUrl) { mutableStateOf(config.otaManifestUrl) }
  var tokenInput by remember { mutableStateOf("") }
  var showConfigPanel by remember(config.owner, config.repo, hasToken) {
    mutableStateOf(!config.isReady(hasToken))
  }

  val draftConfig =
    RemoteBuildConfig(
      owner = ownerInput,
      repo = repoInput,
      branch = branchInput,
      baseBranch = config.baseBranch,
      workflowFileName = config.workflowFileName,
      buildType = buildTypeInput,
      otaManifestUrl = otaManifestUrlInput,
    )
  val isConfigReady = draftConfig.isReady(hasToken || tokenInput.isNotBlank())

  val zipPickerLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
      if (uri != null) {
        val fileName = resolveZipDisplayName(context, uri) ?: "achourius-project.zip"
        onInspectZip(uri, fileName)
      }
    }

  val accentTint =
    when (sessionState.stage) {
      RemoteUpdateStage.READY_TO_INSTALL -> MintSuccess
      RemoteUpdateStage.ZIP_REJECTED,
      RemoteUpdateStage.FAILED_PRESERVED -> MaterialTheme.colorScheme.error
      else -> SunsetAmberOrange
    }

  AutumnGlassCard(
    modifier = modifier.fillMaxWidth().testTag("remote_update_card"),
    elevated = true,
    accentBorderTint = accentTint,
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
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
            imageVector = Icons.Rounded.CloudUpload,
            contentDescription = null,
            tint = SunsetAmberOrange,
          )
          Text(
            text = "Mise à jour autonome depuis téléphone (ZIP -> GitHub Actions)",
            style = MaterialTheme.typography.titleMedium,
          )
        }
        IconButton(
          onClick = { showConfigPanel = !showConfigPanel },
          modifier = Modifier.testTag("remote_config_toggle_button"),
        ) {
          Icon(
            imageVector = if (showConfigPanel) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = "Configurer GitHub Actions",
          )
        }
      }

      Text(
        text =
          "Téléchargez le ZIP du projet depuis Google AI Studio sur votre téléphone. Une archive source n'est pas installable directement : Achourius vérifie sa compatibilité, la compile à distance sur GitHub Actions, contrôle l'APK (SHA-256, signature, version) puis propose sa mise à niveau sans perte de données.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      // Expandable GitHub Actions Configuration Panel
      AnimatedVisibility(visible = showConfigPanel) {
        Surface(
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
          shape = MaterialTheme.shapes.medium,
          border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                Icons.Rounded.Settings,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text = "Dépôt GitHub Actions & Jeton chiffré",
                style = MaterialTheme.typography.labelLarge,
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedTextField(
                value = ownerInput,
                onValueChange = { ownerInput = it },
                label = { Text("Propriétaire GitHub") },
                placeholder = { Text("ex: achourius") },
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("remote_owner_input"),
              )
              OutlinedTextField(
                value = repoInput,
                onValueChange = { repoInput = it },
                label = { Text("Dépôt") },
                placeholder = { Text("achourius-downloader") },
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("remote_repo_input"),
              )
            }

            OutlinedTextField(
              value = branchInput,
              onValueChange = { branchInput = it },
              label = { Text("Branche de compilation automatique") },
              placeholder = { Text(RemoteBuildWorkflowTemplate.DEFAULT_BUILD_BRANCH) },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("remote_branch_input"),
            )

            OutlinedTextField(
              value = otaManifestUrlInput,
              onValueChange = { otaManifestUrlInput = it },
              label = { Text("URL manifeste OTA HTTPS (optionnel)") },
              placeholder = { Text("Par défaut : GitHub Releases du dépôt") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("remote_ota_manifest_url_input"),
            )

            Text(
              text = "Type d'APK compilé",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              RemoteBuildType.entries.forEach { type ->
                FilterChip(
                  selected = buildTypeInput == type,
                  onClick = { buildTypeInput = type },
                  label = { Text(type.label) },
                  modifier = Modifier.testTag("remote_build_type_${type.apiValue}"),
                )
              }
            }

            OutlinedTextField(
              value = tokenInput,
              onValueChange = { tokenInput = it },
              label = {
                Text(
                  if (hasToken) "Jeton GitHub PAT ($tokenHint) — chiffré"
                  else "Jeton GitHub PAT (Contents + Actions)"
                )
              },
              placeholder = { Text("github_pat_... ou ghp_...") },
              leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
              visualTransformation = PasswordVisualTransformation(),
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("remote_pat_input"),
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = {
                  onTestConnection(draftConfig, tokenInput.takeIf { it.isNotBlank() })
                },
                enabled = !isTestingConnection && !sessionState.stage.isBusy,
                modifier = Modifier.weight(1f).testTag("remote_test_connection_button"),
              ) {
                if (isTestingConnection) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                  Spacer(Modifier.width(6.dp))
                }
                Text("Tester")
              }
              Button(
                onClick = {
                  onSaveConfig(draftConfig, tokenInput.takeIf { it.isNotBlank() })
                  tokenInput = ""
                },
                enabled = !sessionState.stage.isBusy,
                modifier = Modifier.weight(1f).testTag("remote_save_config_button"),
              ) {
                Text("Enregistrer")
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              TextButton(
                onClick = {
                  val cm =
                    context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                  cm?.setPrimaryClip(
                    ClipData.newPlainText(
                      "Workflow GitHub Actions",
                      RemoteBuildWorkflowTemplate.workflowYaml,
                    )
                  )
                  onShowMessage(
                    "Workflow ${RemoteBuildWorkflowTemplate.DEFAULT_WORKFLOW_PATH} copié (auto-ajouté lors du push)."
                  )
                },
                modifier = Modifier.testTag("remote_copy_workflow_button"),
              ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copier workflow YAML")
              }

              if (hasToken) {
                TextButton(
                  onClick = onClearToken,
                  modifier = Modifier.testTag("remote_clear_token_button"),
                ) {
                  Text("Effacer jeton", color = MaterialTheme.colorScheme.error)
                }
              }
            }

            if (!connectionStatus.isNullOrBlank()) {
              Text(
                text = connectionStatus,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("remote_connection_status"),
              )
            }
          }
        }
      }

      // Step 1: Pick Google AI Studio source ZIP on phone
      Button(
        onClick = {
          zipPickerLauncher.launch(
            arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*")
          )
        },
        enabled = !sessionState.stage.isBusy,
        modifier = Modifier.fillMaxWidth().testTag("select_project_zip_button"),
      ) {
        Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
          if (sessionState.zipReport == null) "1. Sélectionner l'archive ZIP Google AI Studio"
          else "Changer l'archive ZIP (${sessionState.zipReport.zipFileName})"
        )
      }

      // Compatibility inspection breakdown
      sessionState.zipReport?.let { zipReport ->
        val borderColor =
          if (zipReport.isCompatibleForRemoteBuild) MintSuccess else MaterialTheme.colorScheme.error
        Surface(
          color = borderColor.copy(alpha = 0.08f),
          shape = MaterialTheme.shapes.medium,
          border = BorderStroke(1.dp, borderColor.copy(alpha = 0.65f)),
          modifier = Modifier.fillMaxWidth().testTag("zip_compatibility_report"),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text =
                if (zipReport.isCompatibleForRemoteBuild) {
                  "Compatibilité ZIP confirmée (${zipReport.sourceFileCount} fichiers)"
                } else {
                  "Archive ZIP refusée"
                },
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.SemiBold,
              color = borderColor,
            )
            Text(
              text = zipReport.sourceNotApkNotice,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider()
            zipReport.checks.forEach { check ->
              Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = if (check.passed) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel,
                  contentDescription = null,
                  tint = if (check.passed) MintSuccess else MaterialTheme.colorScheme.error,
                  modifier = Modifier.size(16.dp),
                )
                Column {
                  Text(text = check.title, style = MaterialTheme.typography.labelMedium)
                  Text(
                    text = check.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }

      // Step 2: Launch remote compilation on GitHub Actions
      val canTriggerBuild =
        sessionState.zipReport?.isCompatibleForRemoteBuild == true &&
          isConfigReady &&
          !sessionState.stage.isBusy &&
          sessionState.stage != RemoteUpdateStage.READY_TO_INSTALL

      if (sessionState.zipReport?.isCompatibleForRemoteBuild == true &&
        sessionState.stage != RemoteUpdateStage.READY_TO_INSTALL
      ) {
        if (sessionState.stage.isBusy) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              text = "${sessionState.stage.label} : ${sessionState.statusMessage}",
              style = MaterialTheme.typography.bodySmall,
              fontWeight = FontWeight.Medium,
              modifier = Modifier.testTag("remote_build_progress_text"),
            )
            if (sessionState.stage == RemoteUpdateStage.UPLOADING_SOURCES &&
              sessionState.uploadProgress > 0f
            ) {
              LinearProgressIndicator(
                progress = { sessionState.uploadProgress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
              )
            } else {
              LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            OutlinedButton(
              onClick = onCancelRemoteBuild,
              modifier = Modifier.fillMaxWidth().testTag("cancel_remote_build_button"),
            ) {
              Text("Annuler (conserver la version actuelle)")
            }
          }
        } else {
          Button(
            onClick = {
              onTriggerRemoteBuild(draftConfig, tokenInput.takeIf { it.isNotBlank() })
              tokenInput = ""
            },
            enabled = canTriggerBuild,
            modifier = Modifier.fillMaxWidth().testTag("trigger_remote_build_button"),
          ) {
            Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
              if (isConfigReady) "2. Compiler à distance & vérifier l'APK"
              else "Configurez GitHub + Jeton ci-dessus pour compiler"
            )
          }
        }
      }

      // Error / Preserved state banner
      if (sessionState.stage == RemoteUpdateStage.FAILED_PRESERVED ||
        sessionState.stage == RemoteUpdateStage.ZIP_REJECTED
      ) {
        Surface(
          color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
          shape = MaterialTheme.shapes.medium,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
          modifier = Modifier.fillMaxWidth().testTag("remote_update_error_banner"),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text(
              text = sessionState.statusMessage,
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onErrorContainer,
            )
            sessionState.errorMessage?.let { err ->
              Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
              )
            }
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                Icons.Rounded.Shield,
                contentDescription = null,
                tint = MintSuccess,
                modifier = Modifier.size(16.dp),
              )
              Text(
                text =
                  "Version actuelle, base Room, liens et sauvegardes 100 % conservés. Aucune désinstallation automatique.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
              )
            }
          }
        }
      }

      // Verified APK Summary & System Install trigger
      val report = sessionState.verificationReport
      if (sessionState.stage == RemoteUpdateStage.READY_TO_INSTALL && report != null) {
        Surface(
          color = MintSuccess.copy(alpha = 0.13f),
          shape = MaterialTheme.shapes.medium,
          border = BorderStroke(1.dp, MintSuccess),
          modifier = Modifier.fillMaxWidth().testTag("remote_apk_ready_panel"),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = "APK compilé et vérifié (${report.candidateVersionName} • code ${report.candidateVersionCode})",
              style = MaterialTheme.typography.titleSmall,
              color = MintSuccess,
              fontWeight = FontWeight.Bold,
            )
            Text(
              text =
                "SHA-256 : ${ApkUpdateVerifier.formatShortFingerprint(report.candidateFileSha256)}\nSignature : ${ApkUpdateVerifier.formatShortFingerprint(report.candidateCertSha256)}",
              style = MaterialTheme.typography.bodySmall,
            )
            Text(
              text =
                "Sauvegarde pré-mise à jour enregistrée. Toutes vos données existantes seront conservées lors de la mise à niveau Android.",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
              onClick = onInstallVerifiedApk,
              modifier = Modifier.fillMaxWidth().testTag("install_verified_apk_button"),
            ) {
              Icon(Icons.Rounded.InstallMobile, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("3. Installer la mise à jour via Android")
            }
          }
        }
      }
    }
  }
}

private fun resolveZipDisplayName(context: Context, uri: Uri): String? {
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
