package com.example.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.data.local.ApkArchiveInspector
import com.example.data.local.ApkUpdateVerifier
import java.io.File
import java.security.MessageDigest

sealed interface ApkInstallAction {
  data class NeedsUnknownSourcesPermission(
    val settingsIntent: Intent,
    val message: String =
      "Autorisez l'installation d'applications inconnues pour Achourius Downloader dans les paramètres Android, puis relancez l'installation.",
  ) : ApkInstallAction

  data class ReadyToLaunchInstaller(
    val installIntent: Intent,
    val contentUri: Uri,
  ) : ApkInstallAction
}

object AndroidApkInstaller {
  private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

  fun prepareInstallAction(
    context: Context,
    apkFile: File,
    apkInspector: ApkArchiveInspector,
    expectedFileSha256: String,
    expectedCertSha256: String? = null,
    bypassPermissionCheckForTest: Boolean = false,
  ): Result<ApkInstallAction> = runCatching {
    require(apkFile.exists() && apkFile.isFile && apkFile.length() > 0L) {
      "Le fichier APK vérifié est introuvable sur l'appareil."
    }
    require(apkFile.name.endsWith(".apk", ignoreCase = true)) {
      "Installation refusée : seul un fichier .apk compilé et vérifié peut être proposé au système Android (une archive .zip n'est pas installable)."
    }

    val cleanExpectedSha = expectedFileSha256.trim().lowercase()
    require(Regex("^[a-f0-9]{64}$").matches(cleanExpectedSha)) {
      runCatching { apkFile.delete() }
      "Installation refusée : empreinte SHA-256 attendue absente ou invalide."
    }

    // Recompute SHA-256 on the exact file about to be handed to the Android package installer
    val actualSha = computeFileSha256(apkFile)
    if (
      !MessageDigest.isEqual(
        actualSha.toByteArray(Charsets.UTF_8),
        cleanExpectedSha.toByteArray(Charsets.UTF_8),
      )
    ) {
      runCatching { apkFile.delete() }
      throw SecurityException(
        "Installation refusée : le fichier APK a été modifié depuis sa vérification (SHA-256 divergent). Fichier supprimé."
      )
    }

    val installed =
      apkInspector.readInstalledIdentity().getOrElse { err ->
        throw SecurityException(
          "Installation refusée : impossible de relire l'identité installée (${err.localizedMessage ?: "erreur"})."
        )
      }
    val candidate =
      apkInspector.inspectCandidateApk(Uri.fromFile(apkFile), apkFile.name).getOrElse { err ->
        runCatching { apkFile.delete() }
        throw SecurityException(
          "Installation refusée : APK illisible ou corrompu (${err.localizedMessage ?: "erreur"})."
        )
      }

    val finalReport =
      ApkUpdateVerifier.verify(
        installed = installed,
        candidate = candidate,
        expectedFileSha256 = cleanExpectedSha,
        requireExpectedSha256 = true,
      )
    if (!finalReport.allowed) {
      runCatching { apkFile.delete() }
      throw SecurityException(finalReport.summaryMessage)
    }

    val cleanExpectedCert = expectedCertSha256?.replace(":", "")?.trim()?.lowercase()
    if (!cleanExpectedCert.isNullOrBlank()) {
      val actualCert = finalReport.candidateCertSha256?.replace(":", "")?.trim()?.lowercase()
      if (
        actualCert.isNullOrBlank() ||
        !MessageDigest.isEqual(
          actualCert.toByteArray(Charsets.UTF_8),
          cleanExpectedCert.toByteArray(Charsets.UTF_8),
        )
      ) {
        runCatching { apkFile.delete() }
        throw SecurityException(
          "Installation refusée : le certificat de l'APK a changé depuis la vérification initiale. Fichier supprimé."
        )
      }
    }

    if (!bypassPermissionCheckForTest && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val canInstall = context.packageManager.canRequestPackageInstalls()
      if (!canInstall) {
        val settingsIntent =
          Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
          ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
          }
        return@runCatching ApkInstallAction.NeedsUnknownSourcesPermission(settingsIntent)
      }
    }

    val authority = "${context.packageName}.fileprovider"
    val contentUri = FileProvider.getUriForFile(context, authority, apkFile)
    val installIntent =
      Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(contentUri, APK_MIME_TYPE)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }

    ApkInstallAction.ReadyToLaunchInstaller(
      installIntent = installIntent,
      contentUri = contentUri,
    )
  }

  private fun computeFileSha256(file: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(16 * 1024)
    file.inputStream().use { input ->
      while (true) {
        val read = input.read(buffer)
        if (read == -1) break
        md.update(buffer, 0, read)
      }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
  }

  fun verifiedUpdatesDir(context: Context): File =
    File(context.filesDir, "AchouriusDownloader/verified_updates").apply { mkdirs() }
}
