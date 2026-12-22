package com.example.data.update

import android.content.Context
import android.net.Uri
import com.example.data.local.ApkArchiveInspector
import com.example.data.local.ApkUpdateVerifier
import com.example.data.local.ApkVerificationReport
import com.example.data.local.DownloadRepository
import com.example.data.local.SnapshotSaveOutcome
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class OtaStage(val label: String) {
  IDLE("Prêt"),
  CHECKING_MANIFEST("Vérification du manifeste OTA"),
  UP_TO_DATE("À jour"),
  UPDATE_AVAILABLE("Mise à jour disponible"),
  CREATING_BACKUP("Sauvegarde pré-mise à jour"),
  DOWNLOADING_APK("Téléchargement APK Release"),
  VERIFYING_APK("Vérification SHA-256 & signature"),
  READY_TO_INSTALL("Mise à jour OTA vérifiée"),
  FAILED_PRESERVED("Échec — version & données conservées");

  val isBusy: Boolean
    get() =
      this == CHECKING_MANIFEST ||
        this == CREATING_BACKUP ||
        this == DOWNLOADING_APK ||
        this == VERIFYING_APK
}

data class OtaUpdateState(
  val stage: OtaStage = OtaStage.IDLE,
  val installedVersionCode: Long = 0L,
  val installedVersionName: String = "",
  val manifest: OtaReleaseManifest? = null,
  val preflight: OtaPreflightCompatibility? = null,
  val downloadProgress: Float = 0f,
  val verificationReport: ApkVerificationReport? = null,
  val verifiedApkPath: String? = null,
  val preUpdateSnapshotCreated: Boolean = false,
  val statusMessage: String =
    "Vérifiez les dernières GitHub Releases via le manifeste JSON OTA signé Ed25519 et vérifié SHA-256.",
  val errorMessage: String? = null,
)

class OtaUpdateManager(
  private val context: Context,
  private val repository: DownloadRepository,
  private val apkInspector: ApkArchiveInspector,
  private val otaClient: GitHubOtaReleaseClient = GitHubOtaReleaseClient(),
  private val configStore: RemoteUpdateConfigStore = RemoteUpdateConfigStore(context),
) {
  suspend fun checkForUpdates(config: RemoteBuildConfig): OtaUpdateState =
    withContext(Dispatchers.IO) {
      val cleanConfig = config.normalized()
      val installed =
        apkInspector.readInstalledIdentity().getOrElse { err ->
          return@withContext OtaUpdateState(
            stage = OtaStage.FAILED_PRESERVED,
            statusMessage = "Impossible de lire l'identité de l'application installée.",
            errorMessage = err.localizedMessage,
          )
        }

      if (!cleanConfig.canCheckOta()) {
        return@withContext OtaUpdateState(
          stage = OtaStage.FAILED_PRESERVED,
          installedVersionCode = installed.versionCode,
          installedVersionName = installed.versionName,
          statusMessage = "Source OTA non configurée.",
          errorMessage =
            "Renseignez le propriétaire et le dépôt GitHub (ou une URL HTTPS vers ota-manifest.json).",
        )
      }

      runCatching {
        val token = configStore.loadToken()
        val manifest = otaClient.fetchLatestManifest(cleanConfig, token)
        val preflight = OtaManifestParser.evaluateCompatibility(installed, manifest)
        manifest to preflight
      }.fold(
        onSuccess = { (manifest, preflight) ->
          when {
            !preflight.isCompatible ->
              OtaUpdateState(
                stage = OtaStage.FAILED_PRESERVED,
                installedVersionCode = installed.versionCode,
                installedVersionName = installed.versionName,
                manifest = manifest,
                preflight = preflight,
                statusMessage = "Version OTA incompatible détectée.",
                errorMessage =
                  "${preflight.summary}\nAucune donnée ni version existante n'a été modifiée.",
              )
            preflight.isUpdateNewer ->
              OtaUpdateState(
                stage = OtaStage.UPDATE_AVAILABLE,
                installedVersionCode = installed.versionCode,
                installedVersionName = installed.versionName,
                manifest = manifest,
                preflight = preflight,
                statusMessage = preflight.summary,
              )
            else ->
              OtaUpdateState(
                stage = OtaStage.UP_TO_DATE,
                installedVersionCode = installed.versionCode,
                installedVersionName = installed.versionName,
                manifest = manifest,
                preflight = preflight,
                statusMessage = preflight.summary,
              )
          }
        },
        onFailure = { err ->
          OtaUpdateState(
            stage = OtaStage.FAILED_PRESERVED,
            installedVersionCode = installed.versionCode,
            installedVersionName = installed.versionName,
            statusMessage = "Échec de vérification OTA.",
            errorMessage =
              "${err.localizedMessage ?: "Manifeste OTA inaccessible."}\nVotre version actuelle et vos données restent conservées.",
          )
        },
      )
    }

  suspend fun downloadAndVerifyOtaApk(
    config: RemoteBuildConfig,
    manifest: OtaReleaseManifest,
    onProgress: (OtaUpdateState) -> Unit,
  ): OtaUpdateState =
    withContext(Dispatchers.IO) {
      val cleanConfig = config.normalized()
      val installed =
        apkInspector.readInstalledIdentity().getOrElse { err ->
          val errState =
            OtaUpdateState(
              stage = OtaStage.FAILED_PRESERVED,
              manifest = manifest,
              statusMessage = "Identité locale illisible.",
              errorMessage = err.localizedMessage,
            )
          onProgress(errState)
          return@withContext errState
        }

      val preflight = OtaManifestParser.evaluateCompatibility(installed, manifest)
      if (!preflight.isCompatible) {
        val blocked =
          OtaUpdateState(
            stage = OtaStage.FAILED_PRESERVED,
            installedVersionCode = installed.versionCode,
            installedVersionName = installed.versionName,
            manifest = manifest,
            preflight = preflight,
            statusMessage = "Mise à jour OTA bloquée avant téléchargement.",
            errorMessage = preflight.summary,
          )
        onProgress(blocked)
        return@withContext blocked
      }

      val stagingDir = File(context.cacheDir, "ota_apk_staging").apply { mkdirs() }
      val stagingApk =
        File(stagingDir, manifest.apkFileName ?: "achourius-ota-b${manifest.buildNumber}.apk")
      runCatching { stagingApk.delete() }

      try {
        // 1. Pre-update Vault snapshot protecting DB, downloads & playlists
        onProgress(
          OtaUpdateState(
            stage = OtaStage.CREATING_BACKUP,
            installedVersionCode = installed.versionCode,
            installedVersionName = installed.versionName,
            manifest = manifest,
            preflight = preflight,
            statusMessage = "Création d'un instantané protégé avant téléchargement OTA…",
          )
        )
        val snapshotOutcome = repository.createProtectedSnapshot("pre_ota_release_update")
        val snapshotOk =
          snapshotOutcome is SnapshotSaveOutcome.Saved ||
            snapshotOutcome is SnapshotSaveOutcome.SkippedEmptyPreservingValidBackup

        // 2. Download signed Release APK & compute SHA-256 on the fly
        onProgress(
          OtaUpdateState(
            stage = OtaStage.DOWNLOADING_APK,
            installedVersionCode = installed.versionCode,
            installedVersionName = installed.versionName,
            manifest = manifest,
            preflight = preflight,
            preUpdateSnapshotCreated = snapshotOk,
            statusMessage = "Téléchargement de ${manifest.apkFileName ?: "l'APK Release"}…",
          )
        )
        val token = configStore.loadToken()
        val streamedSha256 =
          otaClient.downloadApkFromManifest(
            manifest = manifest,
            token = token,
            destinationFile = stagingApk,
          ) { downloaded, total ->
            val ratio = if (total > 0L) downloaded.toFloat() / total.toFloat() else 0f
            onProgress(
              OtaUpdateState(
                stage = OtaStage.DOWNLOADING_APK,
                installedVersionCode = installed.versionCode,
                installedVersionName = installed.versionName,
                manifest = manifest,
                preflight = preflight,
                preUpdateSnapshotCreated = snapshotOk,
                downloadProgress = ratio.coerceIn(0f, 1f),
                statusMessage = "Téléchargement APK OTA (${downloaded / 1024} Ko)…",
              )
            )
          }

        // Strict constant-time digest check against manifest SHA-256
        val digestMatch =
          MessageDigest.isEqual(
            streamedSha256.lowercase().toByteArray(Charsets.UTF_8),
            manifest.sha256.lowercase().toByteArray(Charsets.UTF_8),
          )
        if (!digestMatch) {
          runCatching { stagingApk.delete() }
          val shaFail =
            OtaUpdateState(
              stage = OtaStage.FAILED_PRESERVED,
              installedVersionCode = installed.versionCode,
              installedVersionName = installed.versionName,
              manifest = manifest,
              preflight = preflight,
              preUpdateSnapshotCreated = snapshotOk,
              statusMessage = "APK OTA refusé : empreinte SHA-256 non conforme.",
              errorMessage =
                "Attendu : ${manifest.sha256.take(16)}…, reçu : ${streamedSha256.take(16)}…. Fichier supprimé ; version actuelle conservée.",
            )
          onProgress(shaFail)
          return@withContext shaFail
        }

        // 3. Cryptographic APK signature, packageName, versionCode, and SDK verification
        onProgress(
          OtaUpdateState(
            stage = OtaStage.VERIFYING_APK,
            installedVersionCode = installed.versionCode,
            installedVersionName = installed.versionName,
            manifest = manifest,
            preflight = preflight,
            preUpdateSnapshotCreated = snapshotOk,
            statusMessage = "Contrôle signature Release, SHA-256 et compatibilité…",
          )
        )
        val candidate =
          apkInspector.inspectCandidateApk(Uri.fromFile(stagingApk), stagingApk.name).getOrThrow()
        val report =
          ApkUpdateVerifier.verify(
            installed = installed,
            candidate = candidate,
            expectedFileSha256 = manifest.sha256,
            requireExpectedSha256 = true,
          )

        val expectedManifestCert = manifest.expectedSigningCertSha256?.trim()?.lowercase()
        val manifestCertOk =
          !expectedManifestCert.isNullOrBlank() &&
            candidate.signingCertSha256List.any {
              MessageDigest.isEqual(
                it.lowercase().toByteArray(Charsets.UTF_8),
                expectedManifestCert.toByteArray(Charsets.UTF_8),
              )
            }

        if (!report.allowed || !manifestCertOk) {
          runCatching { stagingApk.delete() }
          val reasonText =
            if (!manifestCertOk) {
              "La signature du fichier téléchargé ne correspond pas au certificat annoncé dans le manifeste OTA."
            } else {
              report.summaryMessage
            }
          val sigFail =
            OtaUpdateState(
              stage = OtaStage.FAILED_PRESERVED,
              installedVersionCode = installed.versionCode,
              installedVersionName = installed.versionName,
              manifest = manifest,
              preflight = preflight,
              preUpdateSnapshotCreated = snapshotOk,
              verificationReport = report,
              statusMessage = "APK OTA bloqué par la sécurité.",
              errorMessage =
                "$reasonText\nL'ancienne version et toutes vos données restent préservées.",
            )
          onProgress(sigFail)
          return@withContext sigFail
        }

        // Strict equality with manifest buildNumber AND strictly greater than installed versionCode
        if (candidate.versionCode != manifest.buildNumber || candidate.versionCode <= installed.versionCode) {
          runCatching { stagingApk.delete() }
          val versionMismatch =
            OtaUpdateState(
              stage = OtaStage.FAILED_PRESERVED,
              installedVersionCode = installed.versionCode,
              installedVersionName = installed.versionName,
              manifest = manifest,
              preflight = preflight,
              preUpdateSnapshotCreated = snapshotOk,
              verificationReport = report,
              statusMessage = "Incohérence de version dans l'APK téléchargé.",
              errorMessage =
                "Build APK (${candidate.versionCode}) incompatible avec manifeste (${manifest.buildNumber}) / installé (${installed.versionCode}).",
            )
          onProgress(versionMismatch)
          return@withContext versionMismatch
        }

        // Promote verified APK into FileProvider-exposed directory
        val verifiedDir = AndroidApkInstaller.verifiedUpdatesDir(context)
        verifiedDir.listFiles()?.forEach { old ->
          if (old.isFile && old.name.endsWith(".apk")) runCatching { old.delete() }
        }
        val finalFile =
          File(
            verifiedDir,
            "achourius-ota-v${report.candidateVersionName}-b${report.candidateVersionCode}.apk",
          )
        stagingApk.copyTo(finalFile, overwrite = true)
        runCatching { stagingApk.delete() }

        val ready =
          OtaUpdateState(
            stage = OtaStage.READY_TO_INSTALL,
            installedVersionCode = installed.versionCode,
            installedVersionName = installed.versionName,
            manifest = manifest,
            preflight = preflight,
            preUpdateSnapshotCreated = snapshotOk,
            verificationReport = report,
            verifiedApkPath = finalFile.absolutePath,
            statusMessage =
              "Mise à jour OTA v${report.candidateVersionName} (build #${report.candidateVersionCode}) vérifiée et prête.",
          )
        onProgress(ready)
        return@withContext ready
      } catch (cancel: CancellationException) {
        runCatching { stagingApk.delete() }
        val cancelled =
          OtaUpdateState(
            stage = OtaStage.FAILED_PRESERVED,
            installedVersionCode = installed.versionCode,
            installedVersionName = installed.versionName,
            manifest = manifest,
            preflight = preflight,
            statusMessage = "Téléchargement OTA annulé.",
            errorMessage = "Version actuelle et données conservées.",
          )
        onProgress(cancelled)
        throw cancel
      } catch (err: Throwable) {
        runCatching { stagingApk.delete() }
        val failed =
          OtaUpdateState(
            stage = OtaStage.FAILED_PRESERVED,
            installedVersionCode = installed.versionCode,
            installedVersionName = installed.versionName,
            manifest = manifest,
            preflight = preflight,
            statusMessage = "Échec du téléchargement ou du contrôle OTA.",
            errorMessage =
              "${err.localizedMessage ?: "Erreur OTA."}\nL'ancienne version et vos sauvegardes sont intactes.",
          )
        onProgress(failed)
        return@withContext failed
      }
    }
}
