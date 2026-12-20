package com.example.data.diagnostics

enum class MaintenanceStatus(val label: String) {
  OPERATIONAL("Opérationnel"),
  WARNING("Avertissement"),
  ISSUE_DETECTED("Problème détecté");

  companion object {
    fun worstOf(statuses: Iterable<MaintenanceStatus>): MaintenanceStatus {
      var worst = OPERATIONAL
      for (s in statuses) {
        if (s.ordinal > worst.ordinal) {
          worst = s
        }
      }
      return worst
    }
  }
}

data class DiagnosticSectionItem(
  val id: String,
  val title: String,
  val status: MaintenanceStatus,
  val summary: String,
  val details: List<String> = emptyList(),
)

data class AndroidPermissionDiagnostic(
  val permissionName: String,
  val displayLabel: String,
  val status: MaintenanceStatus,
  val detail: String,
)

data class StorageDiagnosticInfo(
  val availableBytes: Long,
  val totalBytes: Long,
  val cacheBytes: Long,
  val vaultBytes: Long,
  val stagedUpdateBytes: Long,
)

data class DownloadStatsDiagnostic(
  val totalLinks: Int,
  val analyzedCount: Int,
  val waitingCount: Int,
  val activeCount: Int,
  val completedCount: Int,
  val failedPreservedCount: Int,
  val missingFilesCount: Int,
  val playlistCount: Int,
  val playlistItemsCount: Int,
)

data class BackupVerificationSummary(
  val status: MaintenanceStatus,
  val validJsonSnapshots: Int,
  val corruptedJsonSnapshots: Int,
  val validPreUpdateDbBackups: Int,
  val corruptedPreUpdateDbBackups: Int,
  val latestValidSnapshotTimestamp: Long?,
  val detail: String,
)

data class SafeCacheCleanupOutcome(
  val filesDeleted: Int,
  val bytesFreed: Long,
  val preservedVaultAndHistory: Boolean = true,
  val message: String,
)

data class IndexRepairOutcome(
  val status: MaintenanceStatus,
  val recordsBefore: Int,
  val recordsAfter: Int,
  val playlistsBefore: Int,
  val playlistsAfter: Int,
  val playlistItemsNormalized: Int,
  val reindexExecuted: Boolean,
  val integrityAfterOk: Boolean,
  val preRepairSnapshotCreated: Boolean,
  val message: String,
)

data class SystemDiagnosticReport(
  val generatedAt: Long = System.currentTimeMillis(),
  val overallStatus: MaintenanceStatus = MaintenanceStatus.OPERATIONAL,
  val overallSummary: String = "Analyse système prête.",
  val roomSection: DiagnosticSectionItem =
    DiagnosticSectionItem("room", "Intégrité de Room", MaintenanceStatus.OPERATIONAL, "En attente"),
  val downloadStats: DownloadStatsDiagnostic =
    DownloadStatsDiagnostic(0, 0, 0, 0, 0, 0, 0, 0, 0),
  val linksSection: DiagnosticSectionItem =
    DiagnosticSectionItem("links", "Liens & Téléchargements", MaintenanceStatus.OPERATIONAL, "0 élément"),
  val backupsSummary: BackupVerificationSummary =
    BackupVerificationSummary(
      status = MaintenanceStatus.WARNING,
      validJsonSnapshots = 0,
      corruptedJsonSnapshots = 0,
      validPreUpdateDbBackups = 0,
      corruptedPreUpdateDbBackups = 0,
      latestValidSnapshotTimestamp = null,
      detail = "En attente de vérification",
    ),
  val storageInfo: StorageDiagnosticInfo =
    StorageDiagnosticInfo(0L, 0L, 0L, 0L, 0L),
  val storageSection: DiagnosticSectionItem =
    DiagnosticSectionItem("storage", "Espace de stockage disponible", MaintenanceStatus.OPERATIONAL, "En attente"),
  val installedVersionSection: DiagnosticSectionItem =
    DiagnosticSectionItem("installed_version", "Version installée", MaintenanceStatus.OPERATIONAL, "En attente"),
  val latestVersionSection: DiagnosticSectionItem =
    DiagnosticSectionItem("latest_version", "Dernière version disponible", MaintenanceStatus.WARNING, "Non vérifiée"),
  val otaSection: DiagnosticSectionItem =
    DiagnosticSectionItem("ota", "État du système OTA", MaintenanceStatus.OPERATIONAL, "En attente"),
  val downloadEngineSection: DiagnosticSectionItem =
    DiagnosticSectionItem("engine", "Moteur de téléchargement", MaintenanceStatus.OPERATIONAL, "En attente"),
  val mediaPlayerSection: DiagnosticSectionItem =
    DiagnosticSectionItem("player", "Lecteur multimédia", MaintenanceStatus.OPERATIONAL, "En attente"),
  val permissions: List<AndroidPermissionDiagnostic> = emptyList(),
  val permissionsSection: DiagnosticSectionItem =
    DiagnosticSectionItem("permissions", "Permissions Android", MaintenanceStatus.OPERATIONAL, "En attente"),
  val lastCacheCleanupMessage: String? = null,
  val lastIndexRepairMessage: String? = null,
)
