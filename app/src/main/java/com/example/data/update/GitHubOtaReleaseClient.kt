package com.example.data.update

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

class GitHubOtaReleaseClient(
  private val httpClient: OkHttpClient =
    OkHttpClient.Builder()
      .retryOnConnectionFailure(true)
      .build(),
  private val apiBaseUrl: String = GitHubActionsUpdateClient.DEFAULT_GITHUB_API_BASE_URL,
) {
  companion object {
    private const val ACCEPT_GITHUB_JSON = "application/vnd.github+json"
    private const val ACCEPT_OCTET_STREAM = "application/octet-stream"
    private const val API_VERSION = "2022-11-28"
    private const val MAX_APK_BYTES = 250L * 1024L * 1024L
  }

  private val baseUrlNormalized = apiBaseUrl.trimEnd('/')

  suspend fun fetchLatestManifest(
    config: RemoteBuildConfig,
    token: String?,
  ): OtaReleaseManifest {
    val clean = config.normalized()

    // Direct custom HTTPS manifest URL takes precedence if configured
    if (clean.otaManifestUrl.isNotBlank()) {
      require(clean.otaManifestUrl.startsWith("https://", ignoreCase = true)) {
        "URL du manifeste OTA refusée : HTTPS strictement requis."
      }
      val raw = executeTextGet(clean.otaManifestUrl, token = token, acceptHeader = "application/json")
      return OtaManifestParser.parse(raw).getOrThrow()
    }

    require(clean.owner.isNotBlank() && clean.repo.isNotBlank()) {
      "Configurez le propriétaire et le dépôt GitHub (ou une URL de manifeste OTA HTTPS)."
    }

    val releaseUrl = "$baseUrlNormalized/repos/${clean.owner}/${clean.repo}/releases/latest"
    val releaseJsonStr =
      executeTextGet(
        url = releaseUrl,
        token = token,
        acceptHeader = ACCEPT_GITHUB_JSON,
        isGitHubApi = true,
      )
    val releaseObj = JSONObject(releaseJsonStr)
    val assets = releaseObj.optJSONArray("assets") ?: JSONArray()

    var manifestAssetUrl: String? = null
    var apkAssetName: String? = null
    var apkAssetApiUrl: String? = null
    var apkAssetBrowserUrl: String? = null

    for (i in 0 until assets.length()) {
      val item = assets.optJSONObject(i) ?: continue
      val name = item.optString("name", "")
      val apiUrl = item.optString("url", "")
      val browserUrl = item.optString("browser_download_url", "")
      when {
        name.equals(RemoteBuildWorkflowTemplate.OTA_MANIFEST_ASSET_NAME, ignoreCase = true) -> {
          manifestAssetUrl =
            if (!token.isNullOrBlank() && apiUrl.isNotBlank()) apiUrl else browserUrl.ifBlank { apiUrl }
        }
        name.endsWith(".apk", ignoreCase = true) && apkAssetName == null -> {
          apkAssetName = name
          apkAssetApiUrl = apiUrl.takeIf { it.isNotBlank() }
          apkAssetBrowserUrl = browserUrl.takeIf { it.isNotBlank() }
        }
      }
    }

    val chosenManifestUrl =
      manifestAssetUrl
        ?: throw IOException(
          "La dernière GitHub Release (${releaseObj.optString("tag_name")}) ne contient pas encore de manifeste ${RemoteBuildWorkflowTemplate.OTA_MANIFEST_ASSET_NAME}."
        )

    val useAssetApi = !token.isNullOrBlank() && chosenManifestUrl.contains("/releases/assets/")
    val manifestRaw =
      executeTextGet(
        url = chosenManifestUrl,
        token = token,
        acceptHeader = if (useAssetApi) ACCEPT_OCTET_STREAM else "application/json",
        isGitHubApi = useAssetApi,
      )

    val parsed =
      OtaManifestParser.parse(
        rawJson = manifestRaw,
        resolvedAssetApiUrl = apkAssetApiUrl,
      ).getOrThrow()

    // Ensure resolved asset URL if manifest downloadUrl differs only by API endpoint for private repo access
    return if (parsed.resolvedAssetApiUrl == null && apkAssetBrowserUrl == parsed.downloadUrl) {
      parsed.copy(resolvedAssetApiUrl = apkAssetApiUrl)
    } else {
      parsed
    }
  }

  suspend fun downloadApkFromManifest(
    manifest: OtaReleaseManifest,
    token: String?,
    destinationFile: File,
    onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
  ): String {
    require(manifest.downloadUrl.startsWith("https://", ignoreCase = true)) {
      "Téléchargement refusé : HTTPS strictement requis pour l'APK OTA."
    }
    destinationFile.parentFile?.mkdirs()

    val apiAssetUrl = manifest.resolvedAssetApiUrl
    val usePrivateApiAsset = !token.isNullOrBlank() && !apiAssetUrl.isNullOrBlank()
    val targetUrl = if (usePrivateApiAsset && apiAssetUrl != null) apiAssetUrl else manifest.downloadUrl

    val reqBuilder =
      Request.Builder()
        .url(targetUrl)
        .header("User-Agent", "AchouriusDownloader-Android-OTA")
        .get()

    if (usePrivateApiAsset && token != null) {
      reqBuilder
        .header("Authorization", "Bearer $token")
        .header("Accept", ACCEPT_OCTET_STREAM)
        .header("X-GitHub-Api-Version", API_VERSION)
    }

    httpClient.newCall(reqBuilder.build()).execute().use { response ->
      if (!response.isSuccessful) {
        val code = response.code
        throw GitHubApiException(
          code,
          when (code) {
            401, 403 -> "Accès refusé lors du téléchargement de l'APK OTA ($code)."
            404 -> "Fichier APK introuvable dans la GitHub Release (404)."
            else -> "Erreur HTTP $code lors du téléchargement de l'APK OTA."
          },
        )
      }

      val body =
        response.body ?: throw IOException("Réponse vide lors du téléchargement de l'APK OTA.")
      val totalBytes = body.contentLength().takeIf { it > 0L } ?: (manifest.apkSizeBytes ?: -1L)
      val md = MessageDigest.getInstance("SHA-256")
      var written = 0L
      val buffer = ByteArray(16 * 1024)

      body.byteStream().use { input ->
        destinationFile.outputStream().use { out ->
          while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read == -1) break
            written += read
            if (written > MAX_APK_BYTES) {
              throw IOException("APK OTA refusé : taille supérieure à la limite de 250 Mo.")
            }
            out.write(buffer, 0, read)
            md.update(buffer, 0, read)
            onProgress(written, totalBytes)
          }
        }
      }

      require(written > 0L) { "L'APK OTA téléchargé est vide." }
      return md.digest().joinToString("") { "%02x".format(it) }
    }
  }

  private fun executeTextGet(
    url: String,
    token: String?,
    acceptHeader: String,
    isGitHubApi: Boolean = false,
  ): String {
    val builder =
      Request.Builder()
        .url(url)
        .header("Accept", acceptHeader)
        .header("User-Agent", "AchouriusDownloader-Android-OTA")
        .get()

    if (!token.isNullOrBlank()) {
      builder.header("Authorization", "Bearer $token")
    }
    if (isGitHubApi) {
      builder.header("X-GitHub-Api-Version", API_VERSION)
    }

    httpClient.newCall(builder.build()).execute().use { response ->
      val body = response.body?.string().orEmpty()
      if (!response.isSuccessful) {
        val apiMsg = runCatching { JSONObject(body).optString("message") }.getOrNull().orEmpty()
        val msg =
          when (response.code) {
            401 -> "Jeton GitHub invalide ou expiré (401)."
            403 -> "Limite ou accès GitHub refusé (403) : ${apiMsg.ifBlank { "vérifiez le jeton" }}."
            404 -> "Aucune GitHub Release publiée trouvée (404)."
            else -> "Erreur GitHub HTTP ${response.code}${if (apiMsg.isNotBlank()) " : $apiMsg" else ""}."
          }
        throw GitHubApiException(response.code, msg)
      }
      return body
    }
  }
}
