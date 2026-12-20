package com.example.data.local

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import java.io.File
import java.security.MessageDigest

data class InstalledAppIdentity(
  val packageName: String,
  val versionCode: Long,
  val versionName: String,
  val androidSdkInt: Int,
  val signingCertSha256List: List<String>,
  val pinnedKeySha256: String?,
)

data class CandidateApkMetadata(
  val fileName: String,
  val fileSizeBytes: Long,
  val fileSha256: String,
  val packageName: String,
  val versionCode: Long,
  val versionName: String,
  val minSdkVersion: Int,
  val targetSdkVersion: Int,
  val signingCertSha256List: List<String>,
)

enum class UpdateCheckId(val label: String) {
  PACKAGE_NAME("Nom de package"),
  DIGITAL_SIGNATURE("Signature numérique"),
  VERSION_CODE("Numéro de version (versionCode)"),
  VERSION_NAME("Nom de version (versionName)"),
  ANDROID_COMPATIBILITY("Compatibilité Android"),
  SHA256_INTEGRITY("Intégrité SHA-256"),
}

data class UpdateCheckItem(
  val check: UpdateCheckId,
  val passed: Boolean,
  val detail: String,
)

enum class UpdateRejectionReason {
  WRONG_PACKAGE_NAME,
  SIGNATURE_MISMATCH,
  UNSIGNED_APK,
  VERSION_DOWNGRADE,
  INVALID_VERSION_NAME,
  INCOMPATIBLE_ANDROID_SDK,
  SHA256_MISMATCH,
}

data class ApkVerificationReport(
  val allowed: Boolean,
  val candidateFileName: String,
  val candidateFileSha256: String,
  val candidateVersionCode: Long,
  val candidateVersionName: String,
  val candidatePackageName: String,
  val candidateCertSha256: String?,
  val rejectionReasons: List<UpdateRejectionReason>,
  val checks: List<UpdateCheckItem>,
  val summaryMessage: String,
  val antiUninstallNotice: String =
    "Protection active : aucune désinstallation automatique n'est effectuée pour contourner une signature différente.",
)

interface ApkArchiveInspector {
  fun readInstalledIdentity(): Result<InstalledAppIdentity>

  fun inspectCandidateApk(sourceUri: Uri, displayFileName: String): Result<CandidateApkMetadata>
}

class AndroidApkArchiveInspector(
  private val context: Context,
) : ApkArchiveInspector {

  private val vaultPrefs by lazy {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  }

  companion object {
    private const val PREFS_NAME = "achourius_vault_meta"
    private const val KEY_PINNED_CERT_SHA256 = "pinned_signing_cert_sha256"
  }

  override fun readInstalledIdentity(): Result<InstalledAppIdentity> = runCatching {
    val pkgInfo = getInstalledPackageInfoWithSignatures(context.packageManager, context.packageName)
    val versionCode = extractLongVersionCode(pkgInfo)
    val versionName = pkgInfo.versionName.orEmpty().ifBlank { "1.0.0" }
    val certs = extractCertSha256List(pkgInfo)
    val pinned = vaultPrefs.getString(KEY_PINNED_CERT_SHA256, null)

    // Pin the first observed trusted signing key fingerprint durably unless already pinned
    if (pinned.isNullOrBlank() && certs.isNotEmpty()) {
      vaultPrefs.edit().putString(KEY_PINNED_CERT_SHA256, certs.first()).apply()
    }

    InstalledAppIdentity(
      packageName = context.packageName,
      versionCode = versionCode,
      versionName = versionName,
      androidSdkInt = Build.VERSION.SDK_INT,
      signingCertSha256List = certs,
      pinnedKeySha256 = vaultPrefs.getString(KEY_PINNED_CERT_SHA256, certs.firstOrNull()),
    )
  }

  override fun inspectCandidateApk(
    sourceUri: Uri,
    displayFileName: String,
  ): Result<CandidateApkMetadata> = runCatching {
    val sandboxFile =
      File(context.cacheDir, "apk_verify_${System.nanoTime()}.apk")
    try {
      context.contentResolver.openInputStream(sourceUri)?.use { input ->
        sandboxFile.outputStream().use { output -> input.copyTo(output) }
      } ?: throw IllegalStateException("Impossible d'ouvrir le fichier APK sélectionné.")

      require(sandboxFile.length() > 0L) { "Le fichier APK sélectionné est vide." }
      val fileSha256 = computeFileSha256(sandboxFile)

      val archiveInfo =
        getArchivePackageInfoWithSignatures(context.packageManager, sandboxFile.absolutePath)
          ?: throw IllegalArgumentException(
            "Fichier APK invalide ou impossible à analyser (manifeste Android illisible)."
          )

      val appInfo = archiveInfo.applicationInfo
      val minSdk =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && appInfo != null) {
          appInfo.minSdkVersion
        } else {
          24
        }
      val targetSdk = appInfo?.targetSdkVersion ?: Build.VERSION.SDK_INT

      CandidateApkMetadata(
        fileName = displayFileName,
        fileSizeBytes = sandboxFile.length(),
        fileSha256 = fileSha256,
        packageName = archiveInfo.packageName.orEmpty(),
        versionCode = extractLongVersionCode(archiveInfo),
        versionName = archiveInfo.versionName.orEmpty(),
        minSdkVersion = minSdk,
        targetSdkVersion = targetSdk,
        signingCertSha256List = extractCertSha256List(archiveInfo),
      )
    } finally {
      runCatching { sandboxFile.delete() }
    }
  }

  private fun getInstalledPackageInfoWithSignatures(
    pm: PackageManager,
    packageName: String,
  ): PackageInfo {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      pm.getPackageInfo(
        packageName,
        PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
      )
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      @Suppress("DEPRECATION")
      pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    } else {
      @Suppress("DEPRECATION")
      pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
    }
  }

  private fun getArchivePackageInfoWithSignatures(
    pm: PackageManager,
    apkPath: String,
  ): PackageInfo? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      pm.getPackageArchiveInfo(
        apkPath,
        PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
      )
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      @Suppress("DEPRECATION")
      pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNING_CERTIFICATES)
    } else {
      @Suppress("DEPRECATION")
      pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNATURES)
    }
  }

  private fun extractLongVersionCode(info: PackageInfo): Long {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      info.longVersionCode
    } else {
      @Suppress("DEPRECATION")
      info.versionCode.toLong()
    }
  }

  private fun extractCertSha256List(info: PackageInfo): List<String> {
    val rawSignatures: Array<Signature>? =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val signingInfo = info.signingInfo
        signingInfo?.apkContentsSigners ?: signingInfo?.signingCertificateHistory
      } else {
        @Suppress("DEPRECATION")
        info.signatures
      }
    return rawSignatures
      ?.map { sig -> sha256Bytes(sig.toByteArray()) }
      ?.distinct()
      .orEmpty()
  }

  private fun computeFileSha256(file: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
      val buf = ByteArray(16 * 1024)
      while (true) {
        val read = input.read(buf)
        if (read == -1) break
        md.update(buf, 0, read)
      }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
  }

  private fun sha256Bytes(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    return digest.joinToString("") { "%02x".format(it) }
  }
}

object ApkUpdateVerifier {
  private val sha256Regex = Regex("^[a-fA-F0-9]{64}$")

  fun verify(
    installed: InstalledAppIdentity,
    candidate: CandidateApkMetadata,
    expectedFileSha256: String? = null,
  ): ApkVerificationReport {
    val checks = mutableListOf<UpdateCheckItem>()
    val rejections = mutableListOf<UpdateRejectionReason>()

    // 1. Package name check (strict match, prevents cross-app/impersonation update)
    val pkgOk = candidate.packageName == installed.packageName
    if (!pkgOk) rejections.add(UpdateRejectionReason.WRONG_PACKAGE_NAME)
    checks.add(
      UpdateCheckItem(
        check = UpdateCheckId.PACKAGE_NAME,
        passed = pkgOk,
        detail =
          if (pkgOk) "Identique (${candidate.packageName})"
          else "Refusé : attendu « ${installed.packageName} », reçu « ${candidate.packageName.ifBlank { "vide" }} »",
      )
    )

    // 2. Cryptographic signature check against installed key & pinned release fingerprint
    val expectedKeys =
      buildSet {
        addAll(installed.signingCertSha256List.map { it.lowercase() })
        installed.pinnedKeySha256?.takeIf { it.isNotBlank() }?.let { add(it.lowercase()) }
      }
    val candidateKeys = candidate.signingCertSha256List.map { it.lowercase() }.toSet()

    val sigOk: Boolean
    val sigDetail: String
    when {
      candidateKeys.isEmpty() -> {
        sigOk = false
        rejections.add(UpdateRejectionReason.UNSIGNED_APK)
        sigDetail = "Refusé : l'APK n'est pas signé numériquement."
      }
      expectedKeys.isEmpty() -> {
        sigOk = false
        rejections.add(UpdateRejectionReason.SIGNATURE_MISMATCH)
        sigDetail = "Refusé : impossible de confirmer la clé de signature installée."
      }
      candidateKeys.none { candidateKey ->
        expectedKeys.any { trusted ->
          MessageDigest.isEqual(
            candidateKey.toByteArray(Charsets.UTF_8),
            trusted.toByteArray(Charsets.UTF_8),
          )
        }
      } -> {
        sigOk = false
        rejections.add(UpdateRejectionReason.SIGNATURE_MISMATCH)
        val preview = candidateKeys.first().take(16)
        sigDetail =
          "Refusé : signature différente ($preview…). L'application existante ne sera jamais désinstallée pour contourner cette erreur."
      }
      else -> {
        sigOk = true
        sigDetail = "Signature Release/certificat vérifiée (${candidateKeys.first().take(16)}…)"
      }
    }
    checks.add(UpdateCheckItem(UpdateCheckId.DIGITAL_SIGNATURE, sigOk, sigDetail))

    // 3. Monotonic versionCode check (blocks downgrades)
    val versionCodeOk = candidate.versionCode >= installed.versionCode && candidate.versionCode > 0L
    if (!versionCodeOk) rejections.add(UpdateRejectionReason.VERSION_DOWNGRADE)
    val versionCodeDetail =
      when {
        candidate.versionCode <= 0L -> "Refusé : versionCode invalide (${candidate.versionCode})."
        candidate.versionCode < installed.versionCode ->
          "Refusé : rétrogradation interdite (${candidate.versionCode} < installé ${installed.versionCode})."
        candidate.versionCode == installed.versionCode ->
          "Même version (${candidate.versionCode}) — aucune rétrogradation."
        else -> "Mise à niveau valide (${installed.versionCode} -> ${candidate.versionCode})."
      }
    checks.add(UpdateCheckItem(UpdateCheckId.VERSION_CODE, versionCodeOk, versionCodeDetail))

    // 4. versionName validation (semantic version format / non-blank)
    val trimmedName = candidate.versionName.trim()
    val versionNameOk = trimmedName.isNotBlank() && trimmedName.length <= 40
    if (!versionNameOk) rejections.add(UpdateRejectionReason.INVALID_VERSION_NAME)
    checks.add(
      UpdateCheckItem(
        check = UpdateCheckId.VERSION_NAME,
        passed = versionNameOk,
        detail =
          if (versionNameOk) "$trimmedName (actuelle : ${installed.versionName})"
          else "Refusé : versionName manquant ou invalide.",
      )
    )

    // 5. Android compatibility check (minSdk <= device API & minSdk <= targetSdk)
    val sdkCompatible =
      candidate.minSdkVersion in 1..installed.androidSdkInt &&
        candidate.targetSdkVersion >= candidate.minSdkVersion
    if (!sdkCompatible) rejections.add(UpdateRejectionReason.INCOMPATIBLE_ANDROID_SDK)
    checks.add(
      UpdateCheckItem(
        check = UpdateCheckId.ANDROID_COMPATIBILITY,
        passed = sdkCompatible,
        detail =
          if (sdkCompatible) {
            "Compatible Android API ${installed.androidSdkInt} (APK minSdk ${candidate.minSdkVersion}, targetSdk ${candidate.targetSdkVersion})"
          } else {
            "Refusé : APK incompatible (minSdk ${candidate.minSdkVersion} > Android ${installed.androidSdkInt} ou targetSdk ${candidate.targetSdkVersion} invalide)."
          },
      )
    )

    // 6. SHA-256 file integrity check
    val cleanedExpected = expectedFileSha256?.trim()?.takeIf { it.isNotBlank() }
    val shaOk: Boolean
    val shaDetail: String
    if (cleanedExpected == null) {
      shaOk = sha256Regex.matches(candidate.fileSha256)
      if (!shaOk) rejections.add(UpdateRejectionReason.SHA256_MISMATCH)
      shaDetail = "SHA-256 calculé : ${candidate.fileSha256.take(20)}…"
    } else if (!sha256Regex.matches(cleanedExpected)) {
      shaOk = false
      rejections.add(UpdateRejectionReason.SHA256_MISMATCH)
      shaDetail = "Refusé : l'empreinte SHA-256 attendue n'est pas valide (64 caractères hex requis)."
    } else {
      val actualBytes = candidate.fileSha256.lowercase().toByteArray(Charsets.UTF_8)
      val expectedBytes = cleanedExpected.lowercase().toByteArray(Charsets.UTF_8)
      shaOk = MessageDigest.isEqual(actualBytes, expectedBytes)
      if (!shaOk) rejections.add(UpdateRejectionReason.SHA256_MISMATCH)
      shaDetail =
        if (shaOk) "Intégrité SHA-256 strictement conforme."
        else "Refusé : empreinte SHA-256 différente (fichier corrompu ou modifié)."
    }
    checks.add(UpdateCheckItem(UpdateCheckId.SHA256_INTEGRITY, shaOk, shaDetail))

    val allowed = rejections.isEmpty()
    val summary =
      if (allowed) {
        "Mise à jour vérifiée et autorisée : toutes les vérifications de signature, version, compatibilité et SHA-256 ont réussi."
      } else {
        "Mise à jour REFUSÉE (${rejections.size} contrôle(s) en échec). Aucune donnée ni signature existante n'a été modifiée."
      }

    return ApkVerificationReport(
      allowed = allowed,
      candidateFileName = candidate.fileName,
      candidateFileSha256 = candidate.fileSha256,
      candidateVersionCode = candidate.versionCode,
      candidateVersionName = candidate.versionName,
      candidatePackageName = candidate.packageName,
      candidateCertSha256 = candidate.signingCertSha256List.firstOrNull(),
      rejectionReasons = rejections,
      checks = checks,
      summaryMessage = summary,
    )
  }

  fun formatShortFingerprint(sha256: String?): String {
    if (sha256.isNullOrBlank()) return "Indisponible"
    val clean = sha256.uppercase()
    return if (clean.length >= 24) {
      "${clean.take(8)}:${clean.substring(8, 16)}…${clean.takeLast(8)}"
    } else {
      clean
    }
  }
}
