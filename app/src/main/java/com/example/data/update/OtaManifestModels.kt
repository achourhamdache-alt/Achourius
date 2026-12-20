package com.example.data.update

import com.example.data.local.InstalledAppIdentity
import org.json.JSONObject

data class OtaReleaseManifest(
  val version: String,
  val buildNumber: Long,
  val releaseDate: String,
  val releaseNotes: String,
  val downloadUrl: String,
  val sha256: String,
  val packageName: String? = null,
  val minSdk: Int? = null,
  val targetSdk: Int? = null,
  val apkFileName: String? = null,
  val apkSizeBytes: Long? = null,
  val expectedSigningCertSha256: String? = null,
  val tagName: String? = null,
  val resolvedAssetApiUrl: String? = null,
)

data class OtaPreflightCompatibility(
  val isUpdateNewer: Boolean,
  val isCompatible: Boolean,
  val issues: List<String>,
  val summary: String,
)

object OtaManifestParser {
  private val sha256Regex = Regex("^[a-fA-F0-9]{64}$")

  fun parse(
    rawJson: String,
    resolvedAssetApiUrl: String? = null,
  ): Result<OtaReleaseManifest> = runCatching {
    val cleanJson = rawJson.trim()
    require(cleanJson.isNotEmpty()) { "Le manifeste JSON OTA est vide." }

    val obj = JSONObject(cleanJson)

    val version =
      obj.optString("version").ifBlank { obj.optString("versionName") }.trim()
    require(version.isNotEmpty()) { "Champ obligatoire manquant dans le manifeste OTA : version." }

    val buildNumber =
      when {
        obj.has("buildNumber") -> obj.optLong("buildNumber", -1L)
        obj.has("versionCode") -> obj.optLong("versionCode", -1L)
        else -> -1L
      }
    require(buildNumber > 0L) {
      "Numéro de build invalide ou absent dans le manifeste OTA (buildNumber=$buildNumber)."
    }

    val releaseDate =
      obj.optString("releaseDate")
        .ifBlank { obj.optString("date") }
        .ifBlank { obj.optString("publishedAt") }
        .trim()
    require(releaseDate.isNotEmpty()) {
      "Date de publication manquante dans le manifeste OTA (releaseDate)."
    }

    val releaseNotes =
      obj.optString("releaseNotes")
        .ifBlank { obj.optString("notes") }
        .ifBlank { obj.optString("body") }
        .trim()

    val downloadUrl =
      obj.optString("downloadUrl")
        .ifBlank { obj.optString("apkUrl") }
        .ifBlank { obj.optString("url") }
        .trim()
    require(downloadUrl.startsWith("https://", ignoreCase = true)) {
      "URL de téléchargement OTA refusée : HTTPS strictement requis ($downloadUrl)."
    }

    val sha256 =
      obj.optString("sha256")
        .ifBlank { obj.optString("apkSha256") }
        .trim()
        .lowercase()
    require(sha256Regex.matches(sha256)) {
      "Empreinte SHA-256 invalide ou absente dans le manifeste OTA."
    }

    val certSha =
      obj.optString("signingCertSha256")
        .ifBlank { obj.optString("certSha256") }
        .trim()
        .lowercase()
        .takeIf { it.isNotEmpty() }
    if (certSha != null) {
      require(sha256Regex.matches(certSha)) {
        "Empreinte de certificat public signingCertSha256 invalide dans le manifeste OTA."
      }
    }

    val packageName = obj.optString("packageName").trim().takeIf { it.isNotEmpty() }
    val minSdk = if (obj.has("minSdk")) obj.optInt("minSdk").takeIf { it > 0 } else null
    val targetSdk = if (obj.has("targetSdk")) obj.optInt("targetSdk").takeIf { it > 0 } else null
    val apkFileName = obj.optString("apkFileName").trim().takeIf { it.isNotEmpty() }
    val apkSizeBytes =
      if (obj.has("apkSizeBytes")) obj.optLong("apkSizeBytes").takeIf { it > 0L } else null
    val tagName = obj.optString("tagName").trim().takeIf { it.isNotEmpty() }

    OtaReleaseManifest(
      version = version,
      buildNumber = buildNumber,
      releaseDate = releaseDate,
      releaseNotes = releaseNotes,
      downloadUrl = downloadUrl,
      sha256 = sha256,
      packageName = packageName,
      minSdk = minSdk,
      targetSdk = targetSdk,
      apkFileName = apkFileName,
      apkSizeBytes = apkSizeBytes,
      expectedSigningCertSha256 = certSha,
      tagName = tagName,
      resolvedAssetApiUrl = resolvedAssetApiUrl,
    )
  }

  fun evaluateCompatibility(
    installed: InstalledAppIdentity,
    manifest: OtaReleaseManifest,
  ): OtaPreflightCompatibility {
    val issues = mutableListOf<String>()

    if (manifest.packageName != null && manifest.packageName != installed.packageName) {
      issues.add(
        "Identifiant incompatible : attendu « ${installed.packageName} », manifeste « ${manifest.packageName} »."
      )
    }

    if (manifest.minSdk != null && manifest.minSdk > installed.androidSdkInt) {
      issues.add(
        "Android incompatible : minSdk ${manifest.minSdk} > API appareil ${installed.androidSdkInt}."
      )
    }

    if (manifest.expectedSigningCertSha256 != null) {
      val trusted =
        buildSet {
          addAll(installed.signingCertSha256List.map { it.lowercase() })
          installed.pinnedKeySha256?.takeIf { it.isNotBlank() }?.let { add(it.lowercase()) }
        }
      if (trusted.isNotEmpty() && manifest.expectedSigningCertSha256.lowercase() !in trusted) {
        issues.add(
          "Clé de signature Release différente de celle installée sur cet appareil."
        )
      }
    }

    val isNewer = manifest.buildNumber > installed.versionCode
    if (manifest.buildNumber < installed.versionCode) {
      issues.add(
        "Rétrogradation refusée : build OTA #${manifest.buildNumber} < installé #${installed.versionCode}."
      )
    }

    val compatible = issues.isEmpty()
    val summary =
      when {
        !compatible -> issues.joinToString(" ")
        isNewer ->
          "Nouvelle version disponible : v${manifest.version} (build #${manifest.buildNumber} > #${installed.versionCode})."
        else ->
          "Votre application est déjà à jour (v${installed.versionName}, build #${installed.versionCode})."
      }

    return OtaPreflightCompatibility(
      isUpdateNewer = isNewer,
      isCompatible = compatible,
      issues = issues,
      summary = summary,
    )
  }
}
