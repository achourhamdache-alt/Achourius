package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ApkUpdateVerifier
import com.example.data.local.InstalledAppIdentity
import com.example.data.update.OtaStage
import com.example.data.update.OtaUpdateState
import com.example.data.update.RemoteBuildConfig
import com.example.ui.theme.MintSuccess
import com.example.ui.theme.SunsetAmberOrange
import com.example.ui.theme.SunsetSoftViolet

@Composable
fun OtaUpdateCard(
  config: RemoteBuildConfig,
  installedIdentity: InstalledAppIdentity?,
  otaState: OtaUpdateState,
  onCheckOtaUpdate: () -> Unit,
  onDownloadAndVerifyOta: () -> Unit,
  onCancelOta: () -> Unit,
  onInstallVerifiedOtaApk: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val accentTint =
    when (otaState.stage) {
      OtaStage.UP_TO_DATE,
      OtaStage.READY_TO_INSTALL -> MintSuccess
      OtaStage.UPDATE_AVAILABLE -> SunsetAmberOrange
      OtaStage.FAILED_PRESERVED -> MaterialTheme.colorScheme.error
      else -> SunsetSoftViolet
    }

  val sourceLabel =
    when {
      config.otaManifestUrl.startsWith("https://", ignoreCase = true) ->
        config.otaManifestUrl
      config.owner.isNotBlank() && config.repo.isNotBlank() ->
        "github.com/${config.owner}/${config.repo} (Releases)"
      else -> "Aucune source OTA configurée — renseignez propriétaire/dépôt GitHub ci-dessous"
    }

  AutumnGlassCard(
    modifier = modifier.fillMaxWidth().testTag("ota_update_card"),
    elevated = true,
    accentBorderTint = accentTint,
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.NewReleases,
          contentDescription = null,
          tint = accentTint,
        )
        Text(
          text = "Mises à jour OTA (GitHub Releases)",
          style = MaterialTheme.typography.titleMedium,
        )
      }

      Text(
        text =
          "Vérifie la signature Ed25519 détachée (ota-manifest.json.sig) du manifeste JSON (version, build, date, notes, URL HTTPS, SHA-256, packageName, certificat), télécharge l'APK Release et re-vérifie la signature avant installation.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Text(
        text =
          "Installée : v${installedIdentity?.versionName ?: "1.0.0"} (build #${installedIdentity?.versionCode ?: 1}) • Source : $sourceLabel",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )

      Button(
        onClick = onCheckOtaUpdate,
        enabled = !otaState.stage.isBusy,
        modifier = Modifier.fillMaxWidth().testTag("check_ota_update_button"),
      ) {
        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Rechercher une mise à jour OTA")
      }

      if (otaState.stage.isBusy) {
        Column(
          verticalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.testTag("ota_progress_indicator"),
        ) {
          Text(
            text = "${otaState.stage.label} : ${otaState.statusMessage}",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
          )
          if (otaState.stage == OtaStage.DOWNLOADING_APK && otaState.downloadProgress > 0f) {
            LinearProgressIndicator(
              progress = { otaState.downloadProgress.coerceIn(0f, 1f) },
              modifier = Modifier.fillMaxWidth(),
            )
          } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          }
          OutlinedButton(
            onClick = onCancelOta,
            modifier = Modifier.fillMaxWidth().testTag("cancel_ota_update_button"),
          ) {
            Text("Annuler la vérification OTA")
          }
        }
      }

      otaState.manifest?.let { manifest ->
        val cardTint =
          if (otaState.stage == OtaStage.UP_TO_DATE || otaState.stage == OtaStage.READY_TO_INSTALL) {
            MintSuccess
          } else {
            SunsetAmberOrange
          }
        Surface(
          color = cardTint.copy(alpha = 0.08f),
          shape = MaterialTheme.shapes.medium,
          border = BorderStroke(1.dp, cardTint.copy(alpha = 0.65f)),
          modifier = Modifier.fillMaxWidth().testTag("ota_manifest_details"),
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
                imageVector = Icons.Rounded.Verified,
                contentDescription = null,
                tint = cardTint,
                modifier = Modifier.size(16.dp),
              )
              Text(
                text =
                  if (otaState.stage == OtaStage.UP_TO_DATE) {
                    "À jour : v${manifest.version} (build #${manifest.buildNumber})"
                  } else {
                    "Release détectée : v${manifest.version} (build #${manifest.buildNumber})"
                  },
                style = MaterialTheme.typography.titleSmall,
                color = cardTint,
                fontWeight = FontWeight.SemiBold,
              )
            }
            Text(
              text = "Date : ${manifest.releaseDate}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = "SHA-256 : ${ApkUpdateVerifier.formatShortFingerprint(manifest.sha256)}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            manifest.expectedSigningCertSha256?.let { certSha ->
              Text(
                text = "Certificat Release : ${ApkUpdateVerifier.formatShortFingerprint(certSha)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            if (manifest.releaseNotes.isNotBlank()) {
              HorizontalDivider()
              Text(
                text = manifest.releaseNotes,
                style = MaterialTheme.typography.bodySmall,
              )
            }
          }
        }
      }

      if (otaState.stage == OtaStage.UPDATE_AVAILABLE) {
        Button(
          onClick = onDownloadAndVerifyOta,
          modifier = Modifier.fillMaxWidth().testTag("download_verify_ota_apk_button"),
        ) {
          Icon(
            Icons.Rounded.DownloadForOffline,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(8.dp))
          Text("Télécharger & vérifier l'APK Release")
        }
      }

      if (otaState.stage == OtaStage.FAILED_PRESERVED) {
        Surface(
          color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
          shape = MaterialTheme.shapes.medium,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
          modifier = Modifier.fillMaxWidth().testTag("ota_error_banner"),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text(
              text = otaState.statusMessage,
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onErrorContainer,
            )
            otaState.errorMessage?.let { err ->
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
                  "Version actuelle, base Room, liens et sauvegardes 100 % préservés.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
              )
            }
          }
        }
      }

      val report = otaState.verificationReport
      if (otaState.stage == OtaStage.READY_TO_INSTALL && report != null) {
        Surface(
          color = MintSuccess.copy(alpha = 0.13f),
          shape = MaterialTheme.shapes.medium,
          border = BorderStroke(1.dp, MintSuccess),
          modifier = Modifier.fillMaxWidth().testTag("ota_ready_install_banner"),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text =
                "APK OTA vérifié : v${report.candidateVersionName} (build #${report.candidateVersionCode})",
              style = MaterialTheme.typography.titleSmall,
              color = MintSuccess,
              fontWeight = FontWeight.Bold,
            )
            Text(
              text =
                "SHA-256 : ${ApkUpdateVerifier.formatShortFingerprint(report.candidateFileSha256)}\nSignature : ${ApkUpdateVerifier.formatShortFingerprint(report.candidateCertSha256)}",
              style = MaterialTheme.typography.bodySmall,
            )
            Button(
              onClick = onInstallVerifiedOtaApk,
              modifier = Modifier.fillMaxWidth().testTag("install_verified_ota_apk_button"),
            ) {
              Icon(Icons.Rounded.InstallMobile, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Installer la mise à jour OTA (données conservées)")
            }
          }
        }
      }
    }
  }
}
