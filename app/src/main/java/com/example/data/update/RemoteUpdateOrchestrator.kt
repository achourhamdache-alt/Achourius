package com.example.data.update

import android.content.Context
import android.net.Uri
import com.example.data.local.ApkArchiveInspector
import com.example.data.local.ApkUpdateVerifier
import com.example.data.local.ApkVerificationReport
import com.example.data.local.DownloadRepository
import com.example.data.local.SnapshotSaveOutcome
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class RemoteUpdateStage(val label: String) {
  IDLE("Prêt"),
  INSPECTING_ZIP("Analyse du ZIP"),
  ZIP_READY("ZIP compatible"),
  ZIP_REJECTED("ZIP incompatible"),
  CREATING_BACKUP("Sauvegarde pré-mise à jour"),
  UPLOADING_SOURCES("Envoi vers GitHub"),
  TRIGGERING_WORKFLOW("Déclenchement compilation"),
  COMPILING_REMOTE("Compilation GitHub Actions"),
  DOWNLOADING_APK("Récupération APK"),
  VERIFYING_APK("Vérification intégrité & signature"),
  READY_TO_INSTALL("APK vérifié prêt à installer"),
  FAILED_PRESERVED("Échec — version & données conservées");

  val isBusy: Boolean
    get() =
      this == INSPECTING_ZIP ||
        this == CREATING_BACKUP ||
        this == UPLOADING_SOURCES ||
        this == TRIGGERING_WORKFLOW ||
        this == COMPILING_REMOTE ||
        this == DOWNLOADING_APK ||
        this == VERIFYING_APK
}

data class RemoteUpdateSessionState(
  val stage: RemoteUpdateStage = RemoteUpdateStage.IDLE,
  val zipReport: ProjectZipInspectionReport? = null,
  val statusMessage: String =
    "Sélectionnez l'archive ZIP du projet téléchargée depuis Google AI Studio pour vérifier sa compatibilité et lancer sa compilation distante.",
  val detailMessage: String? = null,
  val uploadProgress: Float = 0f,
  val pushSummary: RemotePushSummary? = null,
  val workflowRun: RemoteWorkflowRun? = null,
  val verificationReport: ApkVerificationReport? = null,
  val verifiedApkPath: String? = null,
  val verifiedApkSizeBytes: Long = 0L,
  val preUpdateSnapshotCreated: Boolean = false,
  val errorMessage: String? = null,
)

class RemoteUpdateOrchestrator(
  private val context: Context,
  private val repository: DownloadRepository,
  private val zipInspector: ProjectZipCompatibilityInspector = ProjectZipCompatibilityInspector(context),
  private val apkInspector: ApkArchiveInspector,
  private val gitHubClient: GitHubActionsUpdateClient = GitHubActionsUpdateClient(),
  private val configStore: RemoteUpdateConfigStore = RemoteUpdateConfigStore(context),
) {
  @Volatile
  private var cachedZipArchive: ProjectZipCompatibilityInspector.ParsedZipArchive? = null

  fun loadConfig(): RemoteBuildConfig = configStore.loadConfig()

  fun hasToken(): Boolean = configStore.hasToken()

  fun maskedTokenHint(): String = configStore.maskedTokenHint()

  fun saveConfig(config: RemoteBuildConfig, newTokenOrNull: String?): Boolean {
    configStore.saveConfig(config)
    return if (!newTokenOrNull.isNullOrBlank()) {
      configStore.saveToken(newTokenOrNull)
    } else {
      true
    }
  }

  fun clearToken() {
    configStore.clearToken()
  }

  suspend fun testConnection(config: RemoteBuildConfig): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        val token =
          configStore.loadToken()
            ?: throw IllegalStateException("Veuillez renseigner votre jeton GitHub (PAT) avant de tester.")
        val clean = config.normalized()
        require(clean.owner.isNotBlank() && clean.repo.isNotBlank()) {
          "Renseignez le propriétaire et le nom du dépôt GitHub."
        }
        gitHubClient.verifyRepositoryAccess(clean, token)
      }
    }

  suspend fun inspectSelectedZip(
    zipUri: Uri,
    displayFileName: String,
  ): RemoteUpdateSessionState =
    withContext(Dispatchers.IO) {
      runCatching {
        val installed = apkInspector.readInstalledIdentity().getOrThrow()
        zipInspector.inspectSourceZip(zipUri, displayFileName, installed).getOrThrow()
      }.fold(
        onSuccess = { parsed ->
          if (parsed.report.isCompatibleForRemoteBuild) {
            cachedZipArchive = parsed
            RemoteUpdateSessionState(
              stage = RemoteUpdateStage.ZIP_READY,
              zipReport = parsed.report,
              statusMessage =
                "Archive source compatible (${parsed.report.sourceFileCount} fichiers). Aucune installation directe possible depuis un ZIP : lancez la compilation distante GitHub Actions.",
              detailMessage = parsed.report.sourceNotApkNotice,
            )
          } else {
            cachedZipArchive = null
            RemoteUpdateSessionState(
              stage = RemoteUpdateStage.ZIP_REJECTED,
              zipReport = parsed.report,
              statusMessage = "Archive ZIP incompatible pour cette mise à jour.",
              detailMessage = parsed.report.blockingReasons.joinToString("\n"),
              errorMessage = parsed.report.summaryMessage,
            )
          }
        },
        onFailure = { err ->
          cachedZipArchive = null
          RemoteUpdateSessionState(
            stage = RemoteUpdateStage.ZIP_REJECTED,
            statusMessage = "Impossible d'analyser l'archive ZIP.",
            errorMessage =
              "${err.localizedMessage ?: "Fichier ZIP illisible."}\nL'application actuelle et ses données restent intactes.",
          )
        },
      )
    }

  suspend fun executeRemoteBuildAndVerify(
    config: RemoteBuildConfig,
    onProgress: (RemoteUpdateSessionState) -> Unit,
  ): RemoteUpdateSessionState =
    withContext(Dispatchers.IO) {
      val archive = cachedZipArchive
      if (archive == null || !archive.report.isCompatibleForRemoteBuild) {
        val rejected =
          RemoteUpdateSessionState(
            stage = RemoteUpdateStage.FAILED_PRESERVED,
            zipReport = archive?.report,
            statusMessage = "Aucune archive ZIP compatible sélectionnée.",
            errorMessage =
              "Sélectionnez d'abord une archive ZIP source valide d'Achourius Downloader.",
          )
        onProgress(rejected)
        return@withContext rejected
      }

      val token = configStore.loadToken()
      val cleanConfig = config.normalized()
      if (!cleanConfig.isReady(!token.isNullOrBlank()) || token == null) {
        val missing =
          RemoteUpdateSessionState(
            stage = RemoteUpdateStage.FAILED_PRESERVED,
            zipReport = archive.report,
            statusMessage = "Configuration GitHub Actions incomplète.",
            errorMessage =
              "Renseignez le propriétaire GitHub, le nom du dépôt et un jeton PAT (droits Contents + Actions).",
          )
        onProgress(missing)
        return@withContext missing
      }

      val stagingDir = File(context.cacheDir, "remote_apk_staging").apply { mkdirs() }
      var downloadedApk: RemoteDownloadedApk? = null

      try {
        // Step 1: Mandatory pre-update snapshot protecting Room DB, links, history & playlists
        onProgress(
          RemoteUpdateSessionState(
            stage = RemoteUpdateStage.CREATING_BACKUP,
            zipReport = archive.report,
            statusMessage = "Création d'un instantané protégé (SQLite + SHA-256) avant compilation…",
          )
        )
        val snapshotOutcome = repository.createProtectedSnapshot("pre_remote_build_update")
        val snapshotCreated =
          snapshotOutcome is SnapshotSaveOutcome.Saved ||
            snapshotOutcome is SnapshotSaveOutcome.SkippedEmptyPreservingValidBackup

        // Step 2: Incremental upload of modified source blobs from ZIP to dedicated GitHub branch
        onProgress(
          RemoteUpdateSessionState(
            stage = RemoteUpdateStage.UPLOADING_SOURCES,
            zipReport = archive.report,
            preUpdateSnapshotCreated = snapshotCreated,
            statusMessage =
              "Envoi des sources vers ${cleanConfig.owner}/${cleanConfig.repo} (${cleanConfig.branch})…",
          )
        )
        val commitMsg =
          "Achourius mobile update build: ${archive.report.zipFileName} (v${archive.report.detectedVersionName ?: "?"})"
        val pushSummary =
          gitHubClient.pushZipSourcesToBranch(
            config = cleanConfig,
            token = token,
            zipEntries = archive.entries,
            commitMessage = commitMsg,
          ) { uploaded, total ->
            val ratio = if (total <= 0) 1f else uploaded.toFloat() / total.toFloat()
            onProgress(
              RemoteUpdateSessionState(
                stage = RemoteUpdateStage.UPLOADING_SOURCES,
                zipReport = archive.report,
                preUpdateSnapshotCreated = snapshotCreated,
                uploadProgress = ratio,
                statusMessage =
                  if (total == 0) "Tous les fichiers sources sont déjà à jour sur GitHub."
                  else "Envoi vers GitHub : $uploaded / $total fichier(s) modifié(s)…",
              )
            )
          }

        // Step 3: Trigger remote workflow_dispatch
        onProgress(
          RemoteUpdateSessionState(
            stage = RemoteUpdateStage.TRIGGERING_WORKFLOW,
            zipReport = archive.report,
            preUpdateSnapshotCreated = snapshotCreated,
            pushSummary = pushSummary,
            statusMessage =
              "Déclenchement de GitHub Actions (${cleanConfig.buildType.apiValue})…",
          )
        )
        val dispatchedAtMs = System.currentTimeMillis()
        val requestId = UUID.randomUUID().toString().take(8)
        gitHubClient.dispatchWorkflow(cleanConfig, token, requestId)

        // Step 4: Poll remote build execution until completed
        onProgress(
          RemoteUpdateSessionState(
            stage = RemoteUpdateStage.COMPILING_REMOTE,
            zipReport = archive.report,
            preUpdateSnapshotCreated = snapshotCreated,
            pushSummary = pushSummary,
            statusMessage = "Compilation Android distante en cours sur GitHub Actions…",
          )
        )
        val completedRun =
          gitHubClient.pollRunUntilCompleted(cleanConfig, token, dispatchedAtMs) { runInfo ->
            val runLabel =
              if (runInfo == null) "En attente du démarrage du runner GitHub…"
              else "Run #${runInfo.runNumber} (${runInfo.status}) en cours…"
            onProgress(
              RemoteUpdateSessionState(
                stage = RemoteUpdateStage.COMPILING_REMOTE,
                zipReport = archive.report,
                preUpdateSnapshotCreated = snapshotCreated,
                pushSummary = pushSummary,
                workflowRun = runInfo,
                statusMessage = runLabel,
              )
            )
          }

        if (!completedRun.conclusion.equals("success", ignoreCase = true)) {
          val failState =
            RemoteUpdateSessionState(
              stage = RemoteUpdateStage.FAILED_PRESERVED,
              zipReport = archive.report,
              preUpdateSnapshotCreated = snapshotCreated,
              pushSummary = pushSummary,
              workflowRun = completedRun,
              statusMessage =
                "La compilation distante a échoué (statut : ${completedRun.conclusion ?: "échec"}).",
              errorMessage =
                "L'ancienne version installée, vos téléchargements et vos sauvegardes sont entièrement conservés. Aucune désinstallation effectuée.",
            )
          onProgress(failState)
          return@withContext failState
        }

        // Step 5: Download and extract compiled APK + SHA-256 checksum
        onProgress(
          RemoteUpdateSessionState(
            stage = RemoteUpdateStage.DOWNLOADING_APK,
            zipReport = archive.report,
            preUpdateSnapshotCreated = snapshotCreated,
            pushSummary = pushSummary,
            workflowRun = completedRun,
            statusMessage = "Téléchargement de l'APK compilé depuis GitHub Actions…",
          )
        )
        downloadedApk =
          gitHubClient.downloadAndExtractApkFromRun(
            config = cleanConfig,
            token = token,
            runId = completedRun.runId,
            workingDir = stagingDir,
          )

        // Step 6: Mandatory verification of SHA-256 integrity, signing certificate, versionCode, and SDK
        onProgress(
          RemoteUpdateSessionState(
            stage = RemoteUpdateStage.VERIFYING_APK,
            zipReport = archive.report,
            preUpdateSnapshotCreated = snapshotCreated,
            pushSummary = pushSummary,
            workflowRun = completedRun,
            statusMessage = "Vérification SHA-256, signature numérique et versionCode…",
          )
        )
        val installed = apkInspector.readInstalledIdentity().getOrThrow()
        val candidate =
          apkInspector
            .inspectCandidateApk(Uri.fromFile(downloadedApk.apkFile), downloadedApk.apkFile.name)
            .getOrThrow()
        val report =
          ApkUpdateVerifier.verify(
            installed = installed,
            candidate = candidate,
            expectedFileSha256 = downloadedApk.expectedSha256,
            requireExpectedSha256 = true,
          )

        if (!report.allowed) {
          runCatching { downloadedApk.apkFile.delete() }
          val rejected =
            RemoteUpdateSessionState(
              stage = RemoteUpdateStage.FAILED_PRESERVED,
              zipReport = archive.report,
              preUpdateSnapshotCreated = snapshotCreated,
              pushSummary = pushSummary,
              workflowRun = completedRun,
              verificationReport = report,
              statusMessage = "APK compilé refusé par le contrôle de sécurité.",
              errorMessage =
                "${report.summaryMessage}\nL'ancienne version et toutes vos données restent préservées.",
            )
          onProgress(rejected)
          return@withContext rejected
        }

        // Promote verified APK to FileProvider-exposed directory and remove stale staging files
        val verifiedDir = AndroidApkInstaller.verifiedUpdatesDir(context)
        verifiedDir.listFiles()?.forEach { old ->
          if (old.isFile && old.name.endsWith(".apk")) runCatching { old.delete() }
        }
        val destFile =
          File(
            verifiedDir,
            "achourius-update-v${report.candidateVersionName}-c${report.candidateVersionCode}.apk",
          )
        downloadedApk.apkFile.copyTo(destFile, overwrite = true)
        runCatching { downloadedApk.apkFile.delete() }

        val readyState =
          RemoteUpdateSessionState(
            stage = RemoteUpdateStage.READY_TO_INSTALL,
            zipReport = archive.report,
            preUpdateSnapshotCreated = snapshotCreated,
            pushSummary = pushSummary,
            workflowRun = completedRun,
            verificationReport = report,
            verifiedApkPath = destFile.absolutePath,
            verifiedApkSizeBytes = destFile.length(),
            statusMessage =
              "APK vérifié et prêt pour mise à niveau Android (v${report.candidateVersionName}, code ${report.candidateVersionCode}). Vos données existantes seront conservées.",
          )
        onProgress(readyState)
        return@withContext readyState
      } catch (cancel: CancellationException) {
        runCatching { downloadedApk?.apkFile?.delete() }
        val cancelledState =
          RemoteUpdateSessionState(
            stage = RemoteUpdateStage.FAILED_PRESERVED,
            zipReport = archive.report,
            statusMessage = "Mise à jour distante annulée.",
            errorMessage =
              "Opération interrompue par l'utilisateur. L'ancienne version et toutes vos données sont conservées.",
          )
        onProgress(cancelledState)
        throw cancel
      } catch (err: Throwable) {
        runCatching { downloadedApk?.apkFile?.delete() }
        val failedState =
          RemoteUpdateSessionState(
            stage = RemoteUpdateStage.FAILED_PRESERVED,
            zipReport = archive.report,
            statusMessage = "Échec de la mise à jour distante.",
            errorMessage =
              "${err.localizedMessage ?: "Erreur réseau ou GitHub."}\nL'ancienne version, vos téléchargements et vos sauvegardes sont conservés sans aucune désinstallation.",
          )
        onProgress(failedState)
        return@withContext failedState
      }
    }
}
