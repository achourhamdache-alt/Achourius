package com.example.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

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
    bypassPermissionCheckForTest: Boolean = false,
  ): Result<ApkInstallAction> = runCatching {
    require(apkFile.exists() && apkFile.isFile && apkFile.length() > 0L) {
      "Le fichier APK vérifié est introuvable sur l'appareil."
    }
    require(apkFile.name.endsWith(".apk", ignoreCase = true)) {
      "Installation refusée : seul un fichier .apk compilé et vérifié peut être proposé au système Android (une archive .zip n'est pas installable)."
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

  fun verifiedUpdatesDir(context: Context): File =
    File(context.filesDir, "AchouriusDownloader/verified_updates").apply { mkdirs() }
}
