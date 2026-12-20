package com.example.data.local

import com.example.BuildConfig
import com.example.model.BackupInspectionSummary
import com.example.model.SelectiveBackupOptions
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@JsonClass(generateAdapter = true)
data class AchouriusBackupPayload(
  val formatVersion: Int = 3,
  val schemaVersion: Int = AchouriusDatabase.CURRENT_SCHEMA_VERSION,
  val exportedAt: Long = System.currentTimeMillis(),
  val appVersion: String = BuildConfig.VERSION_NAME,
  val appVersionCode: Int = BuildConfig.VERSION_CODE,
  val records: List<DownloadRecordEntity> = emptyList(),
  val playlists: List<PlaylistEntity> = emptyList(),
  val playlistItems: List<PlaylistItemEntity> = emptyList(),
  val usageEvents: List<UsageEventEntity> = emptyList(),
  val settings: BackupUserSettings? = null,
  val selectiveScope: SelectiveBackupOptions? = null,
  val checksumSha256: String? = null,
)

data class BackupRestoreSummary(
  val importedCount: Int,
  val skippedDuplicates: Int,
  val totalInFile: Int,
  val importedPlaylists: Int = 0,
  val importedPlaylistItems: Int = 0,
  val importedUsageEvents: Int = 0,
  val settingsRestored: Boolean = false,
  val checksumVerified: Boolean = false,
)

data class VerifiedBackupParse(
  val payload: AchouriusBackupPayload,
  val checksumVerified: Boolean,
)

class BackupManager(
  private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
) {
  private val adapter = moshi.adapter(AchouriusBackupPayload::class.java).indent("  ")
  private val canonicalAdapter = moshi.adapter(AchouriusBackupPayload::class.java)

  fun suggestBackupFileName(
    nowMillis: Long = System.currentTimeMillis(),
    selective: Boolean = false,
  ): String {
    val fmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
    val prefix = if (selective) "achourius_selective" else "achourius_backup"
    return "${prefix}_v${AchouriusDatabase.CURRENT_SCHEMA_VERSION}_${fmt.format(Date(nowMillis))}.json"
  }

  fun computeChecksum(payload: AchouriusBackupPayload): String {
    val unsigned = payload.copy(checksumSha256 = null)
    val canonicalJson = canonicalAdapter.toJson(unsigned)
    val digest = MessageDigest.getInstance("SHA-256").digest(canonicalJson.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
  }

  private fun computeLegacyV6Checksum(payload: AchouriusBackupPayload): String {
    val unsigned = payload.copy(checksumSha256 = null)
    val canonicalJson =
      canonicalAdapter
        .toJson(unsigned)
        .replace("\"isFavorite\":false,", "")
        .replace(",\"isFavorite\":false", "")
    val digest = MessageDigest.getInstance("SHA-256").digest(canonicalJson.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
  }

  fun buildSignedPayload(
    records: List<DownloadRecordEntity>,
    playlists: List<PlaylistEntity> = emptyList(),
    playlistItems: List<PlaylistItemEntity> = emptyList(),
    usageEvents: List<UsageEventEntity> = emptyList(),
    settings: BackupUserSettings? = null,
    selectiveScope: SelectiveBackupOptions? = null,
    appVersion: String = BuildConfig.VERSION_NAME,
    appVersionCode: Int = BuildConfig.VERSION_CODE,
    exportedAt: Long = System.currentTimeMillis(),
  ): AchouriusBackupPayload {
    val unsigned =
      AchouriusBackupPayload(
        formatVersion = 3,
        schemaVersion = AchouriusDatabase.CURRENT_SCHEMA_VERSION,
        exportedAt = exportedAt,
        appVersion = appVersion,
        appVersionCode = appVersionCode,
        records = records,
        playlists = playlists,
        playlistItems = playlistItems,
        usageEvents = usageEvents,
        settings = settings,
        selectiveScope = selectiveScope,
        checksumSha256 = null,
      )
    return unsigned.copy(checksumSha256 = computeChecksum(unsigned))
  }

  fun serializeBackup(
    records: List<DownloadRecordEntity>,
    playlists: List<PlaylistEntity> = emptyList(),
    playlistItems: List<PlaylistItemEntity> = emptyList(),
    usageEvents: List<UsageEventEntity> = emptyList(),
    settings: BackupUserSettings? = null,
    selectiveScope: SelectiveBackupOptions? = null,
    appVersion: String = BuildConfig.VERSION_NAME,
    appVersionCode: Int = BuildConfig.VERSION_CODE,
    exportedAt: Long = System.currentTimeMillis(),
  ): String {
    val signed =
      buildSignedPayload(
        records = records,
        playlists = playlists,
        playlistItems = playlistItems,
        usageEvents = usageEvents,
        settings = settings,
        selectiveScope = selectiveScope,
        appVersion = appVersion,
        appVersionCode = appVersionCode,
        exportedAt = exportedAt,
      )
    return adapter.toJson(signed)
  }

  fun writeBackupToStream(
    outputStream: OutputStream,
    records: List<DownloadRecordEntity>,
    appVersion: String = BuildConfig.VERSION_NAME,
    playlists: List<PlaylistEntity> = emptyList(),
    playlistItems: List<PlaylistItemEntity> = emptyList(),
    usageEvents: List<UsageEventEntity> = emptyList(),
    settings: BackupUserSettings? = null,
    selectiveScope: SelectiveBackupOptions? = null,
    appVersionCode: Int = BuildConfig.VERSION_CODE,
  ) {
    val json =
      serializeBackup(
        records = records,
        playlists = playlists,
        playlistItems = playlistItems,
        usageEvents = usageEvents,
        settings = settings,
        selectiveScope = selectiveScope,
        appVersion = appVersion,
        appVersionCode = appVersionCode,
      )
    // Verify round-trip parse & checksum before flushing bytes out
    parseBackupVerified(json).getOrThrow()
    outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
      writer.write(json)
      writer.flush()
    }
  }

  fun parseBackupFromStream(inputStream: InputStream): Result<AchouriusBackupPayload> {
    return parseBackupVerifiedFromStream(inputStream).map { it.payload }
  }

  fun parseBackupVerifiedFromStream(inputStream: InputStream): Result<VerifiedBackupParse> {
    return runCatching {
      val json = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
      parseBackupVerified(json).getOrThrow()
    }
  }

  fun inspectBackupFromStream(
    inputStream: InputStream,
    fileName: String,
  ): Result<BackupInspectionSummary> {
    return parseBackupVerifiedFromStream(inputStream).map { parsed ->
      val p = parsed.payload
      BackupInspectionSummary(
        fileName = fileName,
        formatVersion = p.formatVersion,
        schemaVersion = p.schemaVersion,
        exportedAt = p.exportedAt,
        appVersion = p.appVersion,
        checksumValid = parsed.checksumVerified,
        checksumSha256 = p.checksumSha256,
        recordCount = p.records.size,
        collectionCount = p.playlists.size,
        playlistItemCount = p.playlistItems.size,
        usageEventCount = p.usageEvents.size,
        hasSettings = p.settings != null,
      )
    }
  }

  fun parseBackupVerified(json: String): Result<VerifiedBackupParse> {
    return runCatching {
      require(json.isNotBlank()) { "Le fichier de sauvegarde est vide." }
      val payload =
        adapter.fromJson(json)
          ?: throw IllegalArgumentException("Format JSON de sauvegarde invalide ou corrompu.")
      require(payload.schemaVersion in 1..AchouriusDatabase.CURRENT_SCHEMA_VERSION) {
        "Version de schéma non prise en charge (${payload.schemaVersion})."
      }

      val checksumVerified: Boolean =
        if (payload.formatVersion >= 2 || !payload.checksumSha256.isNullOrBlank()) {
          val expected =
            payload.checksumSha256?.takeIf { it.isNotBlank() }
              ?: throw IllegalArgumentException("Empreinte d'intégrité SHA-256 manquante.")
          val actual = computeChecksum(payload)
          val legacyMatches =
            payload.schemaVersion < AchouriusDatabase.CURRENT_SCHEMA_VERSION &&
              payload.records.none { it.isFavorite } &&
              payload.settings?.historyViewMode == null &&
              computeLegacyV6Checksum(payload).equals(expected, ignoreCase = true)
          require(expected.equals(actual, ignoreCase = true) || legacyMatches) {
            "Contrôle d'intégrité échoué : la sauvegarde est corrompue ou altérée."
          }
          true
        } else {
          // Backward compatible with format v1 exports that predate checksums
          false
        }

      for (rec in payload.records) {
        require(rec.originalUrl.isNotBlank() && rec.status.isNotBlank()) {
          "Entrée invalide ou corrompue détectée dans l'historique."
        }
      }
      for (pl in payload.playlists) {
        require(pl.name.isNotBlank()) { "Playlist ou collection sans nom détectée dans la sauvegarde." }
      }

      VerifiedBackupParse(payload = payload, checksumVerified = checksumVerified)
    }
  }

  fun isSubstantialPayload(payload: AchouriusBackupPayload): Boolean {
    return payload.records.isNotEmpty() ||
      payload.playlists.isNotEmpty() ||
      payload.usageEvents.isNotEmpty()
  }
}
