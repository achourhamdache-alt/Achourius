package com.example.data.update

import android.content.Context
import android.net.Uri
import android.os.Build
import com.example.data.local.AchouriusDatabase
import com.example.data.local.InstalledAppIdentity
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

data class ZipSourceFileEntry(
  val relativePath: String,
  val bytes: ByteArray,
  val gitBlobSha1: String,
)

data class ZipCompatibilityCheck(
  val title: String,
  val passed: Boolean,
  val detail: String,
)

data class ProjectZipInspectionReport(
  val zipFileName: String,
  val zipSizeBytes: Long,
  val zipSha256: String,
  val isCompatibleForRemoteBuild: Boolean,
  val detectedApplicationId: String?,
  val detectedVersionCode: Long?,
  val detectedVersionName: String?,
  val detectedMinSdk: Int?,
  val detectedTargetSdk: Int?,
  val detectedSchemaVersion: Int?,
  val hasReleaseSigningConfig: Boolean,
  val hasWorkflowFile: Boolean,
  val sourceFileCount: Int,
  val checks: List<ZipCompatibilityCheck>,
  val blockingReasons: List<String>,
  val summaryMessage: String,
  val sourceNotApkNotice: String =
    "Une archive ZIP de code source n'est pas un APK installable. Elle doit obligatoirement être compilée à distance (GitHub Actions) puis vérifiée avant installation.",
)

class ProjectZipCompatibilityInspector(
  private val context: Context,
) {
  companion object {
    private const val MAX_ENTRY_BYTES = 12 * 1024 * 1024 // 12 MB per source file
    private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 120L * 1024L * 1024L // 120 MB safety cap
    private const val MAX_ENTRY_COUNT = 4500

    private val excludedPrefixes =
      listOf(
        ".git/",
        ".gradle/",
        "build/",
        "app/build/",
        ".idea/",
        ".cxx/",
        "app/.cxx/",
      )

    private val excludedExactOrExtensions =
      setOf(
        "local.properties",
        ".DS_Store",
        "my-upload-key.jks",
      )
  }

  data class ParsedZipArchive(
    val report: ProjectZipInspectionReport,
    val entries: List<ZipSourceFileEntry>,
  )

  fun inspectSourceZip(
    zipUri: Uri,
    displayFileName: String,
    installed: InstalledAppIdentity,
  ): Result<ParsedZipArchive> = runCatching {
    val inputStream =
      context.contentResolver.openInputStream(zipUri)
        ?: throw IllegalStateException("Impossible d'ouvrir l'archive ZIP sélectionnée.")

    inputStream.use { stream ->
      inspectStream(stream, displayFileName, installed)
    }
  }

  internal fun inspectStream(
    inputStream: InputStream,
    displayFileName: String,
    installed: InstalledAppIdentity,
  ): ParsedZipArchive {
    val rawZipBytes = inputStream.readBytes()
    require(rawZipBytes.isNotEmpty()) { "L'archive ZIP sélectionnée est vide." }

    // Reject if user accidentally selected an already-compiled APK pretending to be a source ZIP
    val zipSha256 = sha256Hex(rawZipBytes)
    val rawEntries = LinkedHashMap<String, ByteArray>()
    var totalUncompressed = 0L
    var entryCount = 0

    ZipInputStream(rawZipBytes.inputStream()).use { zis ->
      while (true) {
        val entry = zis.nextEntry ?: break
        if (entry.isDirectory) {
          zis.closeEntry()
          continue
        }
        val normalizedRaw = entry.name.replace('\\', '/').trimStart('/')
        if (normalizedRaw.contains("..") || normalizedRaw.startsWith("/")) {
          throw IllegalArgumentException("Archive ZIP rejetée : chemin non sécurisé ($normalizedRaw).")
        }
        entryCount++
        require(entryCount <= MAX_ENTRY_COUNT) {
          "Archive trop volumineuse ($entryCount fichiers max autorisés : $MAX_ENTRY_COUNT)."
        }

        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        while (true) {
          val read = zis.read(chunk)
          if (read == -1) break
          totalUncompressed += read
          require(totalUncompressed <= MAX_TOTAL_UNCOMPRESSED_BYTES) {
            "Archive ZIP rejetée : taille décompressée excessive."
          }
          require(buffer.size() + read <= MAX_ENTRY_BYTES) {
            "Fichier trop volumineux dans l'archive : $normalizedRaw"
          }
          buffer.write(chunk, 0, read)
        }
        rawEntries[normalizedRaw] = buffer.toByteArray()
        zis.closeEntry()
      }
    }

    require(rawEntries.isNotEmpty()) { "L'archive ZIP ne contient aucun fichier exploitable." }

    // Strip optional single wrapper directory (e.g., "achourius-downloader/app/build.gradle.kts")
    val cleanedEntries = normalizeRootDirectory(rawEntries)

    val filteredEntries =
      cleanedEntries.entries
        .filter { (path, _) -> shouldIncludeInRemoteGitTree(path) }
        .map { (path, bytes) ->
          ZipSourceFileEntry(
            relativePath = path,
            bytes = bytes,
            gitBlobSha1 = computeGitBlobSha1(bytes),
          )
        }

    val byPath = filteredEntries.associateBy { it.relativePath }
    val containsAndroidDex = rawEntries.keys.any { it == "classes.dex" }
    val appGradleText =
      byPath["app/build.gradle.kts"]?.bytes?.toString(Charsets.UTF_8)
        ?: byPath["app/build.gradle"]?.bytes?.toString(Charsets.UTF_8)
    val settingsGradleText =
      byPath["settings.gradle.kts"]?.bytes?.toString(Charsets.UTF_8)
        ?: byPath["settings.gradle"]?.bytes?.toString(Charsets.UTF_8)
    val manifestText = byPath["app/src/main/AndroidManifest.xml"]?.bytes?.toString(Charsets.UTF_8)
    val dbText = byPath["app/src/main/java/com/example/data/local/AchouriusDatabase.kt"]?.bytes?.toString(Charsets.UTF_8)
    val hasWorkflow = byPath.containsKey(RemoteBuildWorkflowTemplate.DEFAULT_WORKFLOW_PATH)

    val appId = extractStringProperty(appGradleText, "applicationId")
    val versionCode = extractNumericProperty(appGradleText, "versionCode")?.toLong()
    val versionName = extractStringProperty(appGradleText, "versionName")
    val minSdk = extractNumericProperty(appGradleText, "minSdk")
    val targetSdk = extractNumericProperty(appGradleText, "targetSdk")
    val schemaVersion =
      extractNumericProperty(dbText, "CURRENT_SCHEMA_VERSION")
        ?: extractRoomAnnotationVersion(dbText)
    val hasDestructiveMigration =
      dbText?.contains("fallbackToDestructiveMigration", ignoreCase = true) == true
    val hasReleaseSigning =
      appGradleText?.contains("signingConfigs") == true &&
        appGradleText.contains("release")

    val checks = mutableListOf<ZipCompatibilityCheck>()
    val blockingReasons = mutableListOf<String>()

    // 1. Must be Android Gradle source archive (not an APK or unrelated ZIP)
    val isValidSourceProject =
      !containsAndroidDex && appGradleText != null && settingsGradleText != null && manifestText != null
    if (!isValidSourceProject) {
      val reason =
        if (containsAndroidDex) {
          "Ce fichier est un APK compilé et non une archive ZIP de code source AI Studio."
        } else {
          "Structure Gradle Android introuvable (app/build.gradle.kts, settings.gradle.kts ou AndroidManifest.xml manquant)."
        }
      blockingReasons.add(reason)
      checks.add(ZipCompatibilityCheck("Archive source Gradle Android", false, reason))
    } else {
      checks.add(
        ZipCompatibilityCheck(
          "Archive source Gradle Android",
          true,
          "${filteredEntries.size} fichiers sources prêts pour compilation distante.",
        )
      )
    }

    // 2. Application ID match
    val pkgOk = appId != null && appId == installed.packageName
    if (!pkgOk) {
      val reason =
        "Identifiant incompatible : attendu « ${installed.packageName} », trouvé « ${appId ?: "absent"} »."
      blockingReasons.add(reason)
      checks.add(ZipCompatibilityCheck("Identifiant applicationId", false, reason))
    } else {
      checks.add(ZipCompatibilityCheck("Identifiant applicationId", true, "Conforme ($appId)"))
    }

    // 3. Version code progression (must strictly increase)
    val versionOk = versionCode != null && versionCode > installed.versionCode
    if (!versionOk) {
      val reason =
        if (versionCode == null) "versionCode introuvable dans app/build.gradle.kts."
        else "Progression requise : ZIP versionCode $versionCode doit être strictement supérieur à la version installée (${installed.versionCode})."
      blockingReasons.add(reason)
      checks.add(ZipCompatibilityCheck("Version du projet", false, reason))
    } else {
      checks.add(
        ZipCompatibilityCheck(
          "Version du projet",
          true,
          "v${versionName ?: "?"} (code $versionCode, installé : ${installed.versionCode})",
        )
      )
    }

    // 4. Android SDK compatibility
    val effectiveMinSdk = minSdk ?: 24
    val deviceSdk = installed.androidSdkInt.takeIf { it > 0 } ?: Build.VERSION.SDK_INT
    val sdkOk = effectiveMinSdk in 1..deviceSdk
    if (!sdkOk) {
      val reason = "Incompatibilité Android : minSdk $effectiveMinSdk > API appareil $deviceSdk."
      blockingReasons.add(reason)
      checks.add(ZipCompatibilityCheck("Compatibilité Android", false, reason))
    } else {
      checks.add(
        ZipCompatibilityCheck(
          "Compatibilité Android",
          true,
          "minSdk $effectiveMinSdk compatible avec Android API $deviceSdk",
        )
      )
    }

    // 5. Room database data preservation check
    val currentDbVersion = AchouriusDatabase.CURRENT_SCHEMA_VERSION
    val dbSafe = !hasDestructiveMigration && (schemaVersion == null || schemaVersion >= currentDbVersion)
    if (!dbSafe) {
      val reason =
        if (hasDestructiveMigration) {
          "Migration destructive détectée dans AchouriusDatabase : refusé pour protéger vos données."
        } else {
          "Rétrogradation de base Room détectée (v$schemaVersion < v$currentDbVersion)."
        }
      blockingReasons.add(reason)
      checks.add(ZipCompatibilityCheck("Protection base Room", false, reason))
    } else {
      checks.add(
        ZipCompatibilityCheck(
          "Protection base Room",
          true,
          "Schéma v${schemaVersion ?: currentDbVersion} non destructif confirmé.",
        )
      )
    }

    // 6. Signing configuration & workflow readiness (informational / warning if absent)
    checks.add(
      ZipCompatibilityCheck(
        "Configuration signature & workflow",
        hasReleaseSigning,
        if (hasReleaseSigning) {
          if (hasWorkflow) "Signature Release et workflow GitHub Actions présents."
          else "Signature Release présente (le workflow GitHub Actions sera ajouté automatiquement)."
        } else {
          "Configuration signingConfigs.release absente de build.gradle.kts."
        },
      )
    )
    if (!hasReleaseSigning) {
      blockingReasons.add("Le projet ZIP doit conserver signingConfigs.release pour signer avec la même clé.")
    }

    val compatible = blockingReasons.isEmpty()
    val summary =
      if (compatible) {
        "Archive source AI Studio compatible (${filteredEntries.size} fichiers). Prête pour compilation distante sur GitHub Actions."
      } else {
        "Archive source incompatible (${blockingReasons.size} blocage(s)). Compilation distante bloquée ; aucune donnée modifiée."
      }

    val report =
      ProjectZipInspectionReport(
        zipFileName = displayFileName,
        zipSizeBytes = rawZipBytes.size.toLong(),
        zipSha256 = zipSha256,
        isCompatibleForRemoteBuild = compatible,
        detectedApplicationId = appId,
        detectedVersionCode = versionCode,
        detectedVersionName = versionName,
        detectedMinSdk = minSdk,
        detectedTargetSdk = targetSdk,
        detectedSchemaVersion = schemaVersion,
        hasReleaseSigningConfig = hasReleaseSigning,
        hasWorkflowFile = hasWorkflow,
        sourceFileCount = filteredEntries.size,
        checks = checks,
        blockingReasons = blockingReasons,
        summaryMessage = summary,
      )

    return ParsedZipArchive(report = report, entries = filteredEntries)
  }

  private fun normalizeRootDirectory(rawEntries: Map<String, ByteArray>): Map<String, ByteArray> {
    if (rawEntries.containsKey("app/build.gradle.kts") || rawEntries.containsKey("settings.gradle.kts")) {
      return rawEntries
    }
    val topPrefixes = rawEntries.keys.mapNotNull { path -> path.substringBefore('/', "").takeIf { path.contains('/') } }.toSet()
    if (topPrefixes.size == 1) {
      val singlePrefix = topPrefixes.first() + "/"
      val stripped =
        rawEntries.mapNotNull { (path, bytes) ->
          if (path.startsWith(singlePrefix)) path.removePrefix(singlePrefix) to bytes else null
        }.toMap()
      if (stripped.containsKey("app/build.gradle.kts") || stripped.containsKey("settings.gradle.kts")) {
        return stripped
      }
    }
    return rawEntries
  }

  private fun shouldIncludeInRemoteGitTree(path: String): Boolean {
    if (path.isBlank()) return false
    if (excludedPrefixes.any { path.startsWith(it) }) return false
    val fileName = path.substringAfterLast('/')
    if (fileName in excludedExactOrExtensions) return false
    if (fileName.endsWith(".jks") || fileName.endsWith(".keystore") || fileName == ".env") {
      // Preserve debug.keystore if present? Never leak release jks or .env secrets!
      if (fileName != "debug.keystore") return false
    }
    return true
  }

  private fun extractStringProperty(source: String?, key: String): String? {
    if (source.isNullOrBlank()) return null
    val match = Regex("""\b$key\s*=?\s*(?:[^"\n]*\?:\s*)?["']([^"']+)["']""").find(source)
    return match?.groupValues?.getOrNull(1)?.trim()
  }

  private fun extractNumericProperty(source: String?, key: String): Int? {
    if (source.isNullOrBlank()) return null
    val match = Regex("""\b$key\s*=?\s*(?:[^\d\n]*\?:\s*)?(\d+)""").find(source)
    return match?.groupValues?.getOrNull(1)?.toIntOrNull()
  }

  private fun extractRoomAnnotationVersion(source: String?): Int? {
    if (source.isNullOrBlank()) return null
    val match = Regex("""@Database\([^)]*\bversion\s*=\s*(\d+)""").find(source)
    return match?.groupValues?.getOrNull(1)?.toIntOrNull()
  }

  internal fun computeGitBlobSha1(bytes: ByteArray): String {
    val header = "blob ${bytes.size}\u0000".toByteArray(Charsets.US_ASCII)
    val md = MessageDigest.getInstance("SHA-1")
    md.update(header)
    md.update(bytes)
    return md.digest().joinToString("") { "%02x".format(it) }
  }

  private fun sha256Hex(bytes: ByteArray): String {
    val md = MessageDigest.getInstance("SHA-256").digest(bytes)
    return md.joinToString("") { "%02x".format(it) }
  }
}
