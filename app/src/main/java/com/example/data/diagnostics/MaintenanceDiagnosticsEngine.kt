package com.example.data.diagnostics

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.StatFs
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.data.download.DownloadEngine
import com.example.data.local.AchouriusDatabase
import com.example.data.local.ApkArchiveInspector
import com.example.data.local.ApkUpdateVerifier
import com.example.data.local.DataVaultManager
import com.example.data.local.DownloadRepository
import com.example.data.local.UserSettings
import com.example.data.update.AndroidApkInstaller
import com.example.data.update.OtaStage
import com.example.data.update.OtaUpdateState
import com.example.data.update.RemoteBuildConfig
import com.example.model.DownloadStatus
import com.example.player.PlaybackUiSnapshot
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class MaintenanceDiagnosticsEngine(
  private val context: Context,
  private val database: AchouriusDatabase,
  private val repository: DownloadRepository,
  private val vaultManager: DataVaultManager,
  private val downloadEngine: DownloadEngine,
  private val apkInspector: ApkArchiveInspector,
) {
  suspend fun runFullDiagnostics(
    settings: UserSettings,
    remoteConfig: RemoteBuildConfig,
    hasGitHubToken: Boolean,
    otaState: OtaUpdateState,
    playbackSnapshot: PlaybackUiSnapshot,
    recoveredInterruptedCount: Int,
    lastCacheCleanupMessage: String? = null,
    lastIndexRepairMessage: String? = null,
  ): SystemDiagnosticReport =
    withContext(Dispatchers.IO) {
      val records = database.downloadRecordDao().getAllRecordsSnapshot()
      val playlists = database.playlistDao().getAllPlaylistsSnapshot()
      val playlistItems = database.playlistDao().getAllPlaylistItemsSnapshot()

      val vaultAudit =
        vaultManager.runIntegrityAudit(
          database = database,
          contentResolver = context.contentResolver,
          records = records,
          playlists = playlists,
          playlistItems = playlistItems,
          recoveredInterruptedCount = recoveredInterruptedCount,
        )

      // 1. Room integrity + foreign keys
      val fkViolationCount =
        runCatching {
          var count = 0
          database.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
            while (cursor.moveToNext()) count++
          }
          count
        }.getOrDefault(0)

      val roomStatus =
        when {
          !vaultAudit.sqliteIntegrityOk || fkViolationCount > 0 || !vaultAudit.lastMigrationCopyTestPassed ->
            MaintenanceStatus.ISSUE_DETECTED
          else -> MaintenanceStatus.OPERATIONAL
        }

      val roomSection =
        DiagnosticSectionItem(
          id = "room",
          title = "Intégrité de Room",
          status = roomStatus,
          summary =
            if (roomStatus == MaintenanceStatus.OPERATIONAL) {
              "SQLite OK • Schéma v${vaultAudit.schemaVersion} • Clés étrangères intègres"
            } else {
              "Anomalie détectée (${vaultAudit.sqliteIntegrityDetail}, FK=$fkViolationCount)"
            },
          details =
            listOf(
              "PRAGMA integrity_check : ${vaultAudit.sqliteIntegrityDetail}",
              "PRAGMA foreign_key_check : $fkViolationCount anomalie(s)",
              "Test de migration sur copie : ${vaultAudit.lastMigrationCopyTestNote}",
              "Opérations interrompues récupérées : ${vaultAudit.recoveredInterruptedCount}",
            ),
        )

      // 2. Links & downloads breakdown
      var analyzed = 0
      var waiting = 0
      var active = 0
      var completed = 0
      var failedPreserved = 0
      for (rec in records) {
        when (DownloadStatus.fromName(rec.status)) {
          DownloadStatus.ANALYZED -> analyzed++
          DownloadStatus.QUEUED,
          DownloadStatus.PAUSED -> waiting++
          DownloadStatus.ANALYZING,
          DownloadStatus.DOWNLOADING -> active++
          DownloadStatus.COMPLETED -> completed++
          DownloadStatus.FAILED,
          DownloadStatus.AUTH_REQUIRED,
          DownloadStatus.DRM_BLOCKED,
          DownloadStatus.PRIVATE_UNAVAILABLE,
          DownloadStatus.NETWORK_ERROR -> failedPreserved++
        }
      }

      val stats =
        DownloadStatsDiagnostic(
          totalLinks = records.size,
          analyzedCount = analyzed,
          waitingCount = waiting,
          activeCount = active,
          completedCount = completed,
          failedPreservedCount = failedPreserved,
          missingFilesCount = vaultAudit.missingExternalFiles,
          playlistCount = playlists.size,
          playlistItemsCount = playlistItems.size,
        )

      val linksStatus =
        when {
          vaultAudit.missingExternalFiles > 0 || failedPreserved > 0 -> MaintenanceStatus.WARNING
          else -> MaintenanceStatus.OPERATIONAL
        }

      val linksSection =
        DiagnosticSectionItem(
          id = "links",
          title = "Liens et téléchargements",
          status = linksStatus,
          summary =
            "${stats.totalLinks} lien(s) • ${stats.completedCount} terminé(s) • ${stats.playlistCount} playlist(s)",
          details =
            listOf(
              "Analysés : $analyzed • En attente/pause : $waiting • Actifs : $active",
              "Terminés : $completed • Échoués conservés : $failedPreserved",
              "Fichiers locaux déplacés/absents : ${vaultAudit.missingExternalFiles} (liens conservés)",
              "Playlists : ${playlists.size} (${playlistItems.size} liaison(s))",
            ),
        )

      // 3. Backups state
      val backupsSummary = vaultManager.verifyAllBackups(records.size, playlists.size)

      // 4. Available storage space & caches
      val statFsInfo = readStorageStatFs(context.filesDir)
      val cacheBytes = vaultManager.computeCacheBytes()
      val vaultBytes = vaultManager.computeVaultBytes()
      val stagedApkBytes = computeDirBytes(AndroidApkInstaller.verifiedUpdatesDir(context))
      val storageInfo =
        StorageDiagnosticInfo(
          availableBytes = statFsInfo.first,
          totalBytes = statFsInfo.second,
          cacheBytes = cacheBytes,
          vaultBytes = vaultBytes,
          stagedUpdateBytes = stagedApkBytes,
        )

      val storageStatus = evaluateStorageStatus(storageInfo)

      val storageSection =
        DiagnosticSectionItem(
          id = "storage",
          title = "Espace de stockage disponible",
          status = storageStatus,
          summary =
            "${formatHumanBytes(storageInfo.availableBytes)} libre(s) sur ${formatHumanBytes(storageInfo.totalBytes)}",
          details =
            listOf(
              "Espace libre : ${formatHumanBytes(storageInfo.availableBytes)}",
              "Cache temporaire nettoyable : ${formatHumanBytes(storageInfo.cacheBytes)}",
              "Coffre-fort protégé (SQLite/JSON) : ${formatHumanBytes(storageInfo.vaultBytes)}",
              "APK vérifiés en attente : ${formatHumanBytes(storageInfo.stagedUpdateBytes)}",
            ),
        )

      // 5. Installed version & pinned signing certificate
      val installed = apkInspector.readInstalledIdentity().getOrNull()
      val certSha =
        installed?.pinnedKeySha256 ?: installed?.signingCertSha256List?.firstOrNull()
      val isDebugSigned = installed?.isDebugSigned == true
      val installedVersionStatus =
        if (installed != null && !certSha.isNullOrBlank() && !isDebugSigned) {
          MaintenanceStatus.OPERATIONAL
        } else {
          MaintenanceStatus.WARNING
        }
      val certLabel =
        if (isDebugSigned) {
          "Signature Debug active (CN=Android Debug) : ${ApkUpdateVerifier.formatShortFingerprint(certSha)}"
        } else {
          "Signature Release verrouillée : ${ApkUpdateVerifier.formatShortFingerprint(certSha)}"
        }
      val installedVersionSection =
        DiagnosticSectionItem(
          id = "installed_version",
          title = "Version installée",
          status = installedVersionStatus,
          summary =
            "v${installed?.versionName ?: BuildConfig.VERSION_NAME} (build #${installed?.versionCode ?: BuildConfig.VERSION_CODE})",
          details =
            buildList {
              add("Package : ${installed?.packageName ?: context.packageName}")
              add("Android SDK : API ${installed?.androidSdkInt ?: Build.VERSION.SDK_INT}")
              add(certLabel)
              if (isDebugSigned) {
                add("Type : Build Debug (non compatible avec les futures mises à jour OTA Release sans réinstallation contrôlée).")
              }
            },
        )

      // 6. Latest available version (from OTA check)
      val manifest = otaState.manifest
      val latestVersionStatus =
        when {
          otaState.stage == OtaStage.FAILED_PRESERVED -> MaintenanceStatus.WARNING
          manifest == null -> MaintenanceStatus.WARNING
          otaState.stage == OtaStage.UPDATE_AVAILABLE -> MaintenanceStatus.WARNING
          else -> MaintenanceStatus.OPERATIONAL
        }
      val latestVersionSection =
        DiagnosticSectionItem(
          id = "latest_version",
          title = "Dernière version disponible",
          status = latestVersionStatus,
          summary =
            when {
              manifest != null ->
                "v${manifest.version} (build #${manifest.buildNumber}) • ${manifest.releaseDate}"
              otaState.stage == OtaStage.FAILED_PRESERVED ->
                "Vérification OTA échouée (${otaState.statusMessage})"
              else -> "Non encore vérifiée (utilisez « Vérifier les mises à jour OTA »)"
            },
          details =
            if (manifest != null) {
              listOf(
                "État : ${otaState.stage.label}",
                "Empreinte SHA-256 : ${ApkUpdateVerifier.formatShortFingerprint(manifest.sha256)}",
                "Notes : ${manifest.releaseNotes.ifBlank { "Aucune" }}",
              )
            } else {
              listOf("Aucune donnée OTA en cache pour cette session.")
            },
        )

      // 7. OTA System state
      val cleanRemote = remoteConfig.normalized()
      val otaConfigured = cleanRemote.canCheckOta()
      val otaStatus =
        when {
          otaState.stage == OtaStage.FAILED_PRESERVED && otaState.errorMessage != null ->
            MaintenanceStatus.WARNING
          !otaConfigured -> MaintenanceStatus.WARNING
          else -> MaintenanceStatus.OPERATIONAL
        }
      val otaSection =
        DiagnosticSectionItem(
          id = "ota",
          title = "État du système OTA",
          status = otaStatus,
          summary =
            when {
              !otaConfigured -> "Source GitHub/OTA à configurer"
              else ->
                "${otaState.stage.label} • ${if (hasGitHubToken) "Jeton PAT chiffré prêt" else "Mode dépôt public"}"
            },
          details =
            listOf(
              "Dépôt configuré : ${
                if (cleanRemote.owner.isNotBlank() && cleanRemote.repo.isNotBlank()) {
                  "${cleanRemote.owner}/${cleanRemote.repo} (${cleanRemote.branch})"
                } else {
                  "Non défini"
                }
              }",
              "Manifeste OTA personnalisé : ${cleanRemote.otaManifestUrl.ifBlank { "GitHub Releases par défaut" }}",
              "Contrôle signature + SHA-256 : Actif (aucune désinstallation auto)",
            ),
        )

      // 8. Download Engine state
      val engineRuntime = downloadEngine.getRuntimeStatus(settings.wifiOnly)
      val engineStatus =
        when {
          !engineRuntime.isNetworkAvailable && (engineRuntime.activeJobCount > 0 || waiting > 0) ->
            MaintenanceStatus.ISSUE_DETECTED
          !engineRuntime.isNetworkAvailable -> MaintenanceStatus.WARNING
          engineRuntime.wifiOnlyMode && !engineRuntime.isOnWifi && waiting > 0 ->
            MaintenanceStatus.WARNING
          else -> MaintenanceStatus.OPERATIONAL
        }
      val downloadEngineSection =
        DiagnosticSectionItem(
          id = "engine",
          title = "Moteur de téléchargement",
          status = engineStatus,
          summary =
            "${engineRuntime.activeJobCount}/${engineRuntime.maxConcurrentDownloads} actif(s) • $waiting en attente • ${
              if (engineRuntime.isNetworkAvailable) {
                if (engineRuntime.isOnWifi) "Wi-Fi connecté" else "Réseau mobile"
              } else {
                "Hors ligne"
              }
            }",
          details =
            listOf(
              "Concurrence maximale : ${engineRuntime.maxConcurrentDownloads} tâches parallèles",
              "Contrainte Wi-Fi uniquement : ${if (engineRuntime.wifiOnlyMode) "Activée" else "Désactivée"}",
              "Profil User-Agent : ${settings.userAgentMode.label}",
              "Qualité par défaut : ${settings.preferredQuality.label}",
            ),
        )

      // 9. Media3 ExoPlayer & Playback Service state
      val playerStatus =
        if (!playbackSnapshot.errorMessage.isNullOrBlank()) MaintenanceStatus.ISSUE_DETECTED
        else MaintenanceStatus.OPERATIONAL
      val mediaPlayerSection =
        DiagnosticSectionItem(
          id = "player",
          title = "Lecteur multimédia",
          status = playerStatus,
          summary =
            when {
              !playbackSnapshot.errorMessage.isNullOrBlank() ->
                "Erreur lecture : ${playbackSnapshot.errorMessage}"
              playbackSnapshot.hasActiveMedia && playbackSnapshot.isPlaying ->
                "En lecture : ${playbackSnapshot.title.ifBlank { "Média actif" }} (${playbackSnapshot.playbackSpeed}x)"
              playbackSnapshot.hasActiveMedia ->
                "En pause : ${playbackSnapshot.title.ifBlank { "Média actif" }}"
              else -> "Media3 ExoPlayer & Service arrière-plan prêts (inactif)"
            },
          details =
            listOf(
              "Vitesse actuelle : ${playbackSnapshot.playbackSpeed}x",
              "Sous-titres : ${if (playbackSnapshot.subtitlesEnabled) "Activés" else "Désactivés"}",
              "Minuteur : ${playbackSnapshot.sleepTimerOption.label}",
              "Écran maintenu allumé : ${if (playbackSnapshot.keepScreenOn) "Oui" else "Non"}",
            ),
        )

      // 10. Android Permissions check (Play-policy compliant, read-only status inspection)
      val permissions = inspectAndroidPermissions()
      val worstPermission = MaintenanceStatus.worstOf(permissions.map { it.status })
      val grantedCount = permissions.count { it.status == MaintenanceStatus.OPERATIONAL }
      val permissionsSection =
        DiagnosticSectionItem(
          id = "permissions",
          title = "Permissions Android",
          status = worstPermission,
          summary = "$grantedCount/${permissions.size} autorisée(s)",
          details = permissions.map { "${it.displayLabel} : ${it.status.label} (${it.detail})" },
        )

      // 11. Overall App Health Status
      val coreStatuses =
        listOf(
          roomStatus,
          linksStatus,
          backupsSummary.status,
          storageStatus,
          installedVersionStatus,
          otaStatus,
          engineStatus,
          playerStatus,
          worstPermission,
        )
      val overallStatus = MaintenanceStatus.worstOf(coreStatuses)
      val issueCount = coreStatuses.count { it == MaintenanceStatus.ISSUE_DETECTED }
      val warningCount = coreStatuses.count { it == MaintenanceStatus.WARNING }
      val overallSummary =
        when (overallStatus) {
          MaintenanceStatus.OPERATIONAL ->
            "Tous les sous-systèmes sont opérationnels. Base Room, sauvegardes, stockage et moteurs vérifiés."
          MaintenanceStatus.WARNING ->
            "$warningCount avertissement(s) non bloquant(s) détecté(s) — aucun problème critique sur vos données."
          MaintenanceStatus.ISSUE_DETECTED ->
            "$issueCount problème(s) critique(s) détecté(s) nécessitant attention (vos données restent protégées)."
        }

      SystemDiagnosticReport(
        generatedAt = System.currentTimeMillis(),
        overallStatus = overallStatus,
        overallSummary = overallSummary,
        roomSection = roomSection,
        downloadStats = stats,
        linksSection = linksSection,
        backupsSummary = backupsSummary,
        storageInfo = storageInfo,
        storageSection = storageSection,
        installedVersionSection = installedVersionSection,
        latestVersionSection = latestVersionSection,
        otaSection = otaSection,
        downloadEngineSection = downloadEngineSection,
        mediaPlayerSection = mediaPlayerSection,
        permissions = permissions,
        permissionsSection = permissionsSection,
        lastCacheCleanupMessage = lastCacheCleanupMessage,
        lastIndexRepairMessage = lastIndexRepairMessage,
      )
    }

  fun exportReportToJson(report: SystemDiagnosticReport): String {
    val root = JSONObject()
    val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    root.put("app", "Achourius Downloader")
    root.put("packageName", context.packageName)
    root.put("generatedAt", fmt.format(Date(report.generatedAt)))
    root.put("overallStatus", report.overallStatus.label)
    root.put("overallSummary", report.overallSummary)
    root.put("privacyGuarantee", "Aucune clé privée, mot de passe ou jeton GitHub inclus.")

    fun sectionToJson(item: DiagnosticSectionItem): JSONObject =
      JSONObject()
        .put("id", item.id)
        .put("title", item.title)
        .put("status", item.status.label)
        .put("summary", item.summary)
        .put("details", JSONArray(item.details))

    val sections =
      JSONArray()
        .put(sectionToJson(report.roomSection))
        .put(sectionToJson(report.linksSection))
        .put(
          JSONObject()
            .put("id", "backups")
            .put("title", "État des sauvegardes")
            .put("status", report.backupsSummary.status.label)
            .put("summary", report.backupsSummary.detail)
            .put("validJsonSnapshots", report.backupsSummary.validJsonSnapshots)
            .put("corruptedJsonSnapshots", report.backupsSummary.corruptedJsonSnapshots)
            .put("validPreUpdateDbBackups", report.backupsSummary.validPreUpdateDbBackups)
            .put("corruptedPreUpdateDbBackups", report.backupsSummary.corruptedPreUpdateDbBackups)
        )
        .put(sectionToJson(report.storageSection))
        .put(sectionToJson(report.installedVersionSection))
        .put(sectionToJson(report.latestVersionSection))
        .put(sectionToJson(report.otaSection))
        .put(sectionToJson(report.downloadEngineSection))
        .put(sectionToJson(report.mediaPlayerSection))
        .put(sectionToJson(report.permissionsSection))

    root.put("sections", sections)
    root.put(
      "stats",
      JSONObject()
        .put("totalLinks", report.downloadStats.totalLinks)
        .put("analyzedCount", report.downloadStats.analyzedCount)
        .put("waitingCount", report.downloadStats.waitingCount)
        .put("activeCount", report.downloadStats.activeCount)
        .put("completedCount", report.downloadStats.completedCount)
        .put("failedPreservedCount", report.downloadStats.failedPreservedCount)
        .put("missingFilesCount", report.downloadStats.missingFilesCount)
        .put("playlistCount", report.downloadStats.playlistCount)
        .put("playlistItemsCount", report.downloadStats.playlistItemsCount),
    )
    root.put(
      "storage",
      JSONObject()
        .put("availableBytes", report.storageInfo.availableBytes)
        .put("totalBytes", report.storageInfo.totalBytes)
        .put("cacheBytes", report.storageInfo.cacheBytes)
        .put("vaultBytes", report.storageInfo.vaultBytes)
        .put("stagedUpdateBytes", report.storageInfo.stagedUpdateBytes),
    )

    return root.toString(2)
  }

  suspend fun exportReportToUri(
    contentResolver: ContentResolver,
    destinationUri: Uri,
    report: SystemDiagnosticReport,
  ): Result<Int> =
    withContext(Dispatchers.IO) {
      runCatching {
        val jsonText = exportReportToJson(report)
        contentResolver.openOutputStream(destinationUri, "wt")?.use { out ->
          out.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.write(jsonText)
            writer.flush()
          }
        }
          ?: contentResolver.openOutputStream(destinationUri)?.use { out ->
            out.bufferedWriter(Charsets.UTF_8).use { writer ->
              writer.write(jsonText)
              writer.flush()
            }
          }
          ?: throw IllegalStateException("Impossible d'ouvrir le fichier de diagnostic.")
        jsonText.length
      }
    }

  fun suggestDiagnosticFileName(): String {
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    return "achourius-diagnostic-$stamp.json"
  }

  private fun inspectAndroidPermissions(): List<AndroidPermissionDiagnostic> {
    val list = mutableListOf<AndroidPermissionDiagnostic>()

    val internetGranted =
      ContextCompat.checkSelfPermission(context, Manifest.permission.INTERNET) ==
        PackageManager.PERMISSION_GRANTED
    list.add(
      AndroidPermissionDiagnostic(
        permissionName = Manifest.permission.INTERNET,
        displayLabel = "Accès réseau (INTERNET)",
        status = if (internetGranted) MaintenanceStatus.OPERATIONAL else MaintenanceStatus.ISSUE_DETECTED,
        detail = if (internetGranted) "Accordée à l'installation" else "Manquante",
      )
    )

    val networkStateGranted =
      ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_NETWORK_STATE) ==
        PackageManager.PERMISSION_GRANTED
    list.add(
      AndroidPermissionDiagnostic(
        permissionName = Manifest.permission.ACCESS_NETWORK_STATE,
        displayLabel = "État réseau / Wi-Fi",
        status = if (networkStateGranted) MaintenanceStatus.OPERATIONAL else MaintenanceStatus.WARNING,
        detail = if (networkStateGranted) "Accordée" else "Indisponible",
      )
    )

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val notifGranted =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      list.add(
        AndroidPermissionDiagnostic(
          permissionName = Manifest.permission.POST_NOTIFICATIONS,
          displayLabel = "Notifications (Android 13+)",
          status = if (notifGranted) MaintenanceStatus.OPERATIONAL else MaintenanceStatus.WARNING,
          detail =
            if (notifGranted) "Autorisée"
            else "Non accordée (contrôles de progression/lecture masqués)",
        )
      )
    } else {
      list.add(
        AndroidPermissionDiagnostic(
          permissionName = "POST_NOTIFICATIONS_LEGACY",
          displayLabel = "Notifications système",
          status = MaintenanceStatus.OPERATIONAL,
          detail = "Autorisées par défaut sous Android ${Build.VERSION.SDK_INT}",
        )
      )
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val canInstall = runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
      list.add(
        AndroidPermissionDiagnostic(
          permissionName = Manifest.permission.REQUEST_INSTALL_PACKAGES,
          displayLabel = "Installation APK OTA (Sources inconnues)",
          status = if (canInstall) MaintenanceStatus.OPERATIONAL else MaintenanceStatus.WARNING,
          detail =
            if (canInstall) "Autorisée pour mises à niveau APK vérifiées"
            else "À autoriser lors de la première installation OTA",
        )
      )
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      val fgMediaGranted =
        ContextCompat.checkSelfPermission(
          context,
          Manifest.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK,
        ) == PackageManager.PERMISSION_GRANTED
      list.add(
        AndroidPermissionDiagnostic(
          permissionName = Manifest.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK,
          displayLabel = "Service média arrière-plan",
          status = if (fgMediaGranted) MaintenanceStatus.OPERATIONAL else MaintenanceStatus.WARNING,
          detail = if (fgMediaGranted) "Active" else "Non accordée",
        )
      )
    }

    return list
  }

  fun collectStorageInfo(): StorageDiagnosticInfo {
    val statFsInfo = readStorageStatFs(context.filesDir)
    val cacheBytes = vaultManager.computeCacheBytes()
    val vaultBytes = vaultManager.computeVaultBytes()
    val stagedApkBytes = computeDirBytes(AndroidApkInstaller.verifiedUpdatesDir(context))
    return StorageDiagnosticInfo(
      availableBytes = statFsInfo.first,
      totalBytes = statFsInfo.second,
      cacheBytes = cacheBytes,
      vaultBytes = vaultBytes,
      stagedUpdateBytes = stagedApkBytes,
    )
  }

  private fun readStorageStatFs(dir: File): Pair<Long, Long> {
    return runCatching {
      val stat = StatFs(dir.absolutePath)
      val avail = stat.availableBytes
      val total = stat.totalBytes
      avail to total
    }.getOrDefault(0L to 0L)
  }

  private fun computeDirBytes(dir: File): Long {
    if (!dir.exists()) return 0L
    var total = 0L
    dir.listFiles()?.forEach { child ->
      total += if (child.isDirectory) computeDirBytes(child) else child.length()
    }
    return total
  }

  companion object {
    internal fun evaluateStorageStatus(storageInfo: StorageDiagnosticInfo): MaintenanceStatus =
      when {
        storageInfo.totalBytes <= 0L -> MaintenanceStatus.WARNING
        storageInfo.availableBytes < 100L * 1024L * 1024L -> MaintenanceStatus.ISSUE_DETECTED
        storageInfo.availableBytes < 500L * 1024L * 1024L ||
          storageInfo.cacheBytes > 150L * 1024L * 1024L -> MaintenanceStatus.WARNING
        else -> MaintenanceStatus.OPERATIONAL
      }

    fun formatHumanBytes(bytes: Long): String {
      if (bytes <= 0L) return "0 o"
      val gb = 1024.0 * 1024.0 * 1024.0
      val mb = 1024.0 * 1024.0
      val kb = 1024.0
      return when {
        bytes >= gb -> String.format(Locale.US, "%.2f Go", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f Mo", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.0f Ko", bytes / kb)
        else -> "$bytes o"
      }
    }
  }
}
