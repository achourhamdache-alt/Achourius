package com.example.data.update

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

class GitHubOtaReleaseClient(
  private val httpClient: OkHttpClient =
    OkHttpClient.Builder()
      .retryOnConnectionFailure(true)
      .followRedirects(true)
      .followSslRedirects(false)
      .build(),
  private val apiBaseUrl: String = GitHubActionsUpdateClient.DEFAULT_GITHUB_API_BASE_URL,
  private val otaPublicKeyEncoded: () -> String = OtaSignatureVerifier::configuredPublicKey,
  private val extraAllowedDownloadHosts: Set<String> = emptySet(),
) {
  companion object {
    private const val ACCEPT_GITHUB_JSON = "application/vnd.github+json"
    private const val ACCEPT_OCTET_STREAM = "application/octet-stream"
    private const val API_VERSION = "2022-11-28"
    private const val MAX_APK_BYTES = 250L * 1024L * 1024L
    private const val MAX_MANIFEST_BYTES = 1L * 1024L * 1024L
    private const val MAX_SIG_BYTES = 8L * 1024L

    private val DEFAULT_ALLOWED_DOWNLOAD_HOSTS =
      setOf(
        "github.com",
        "api.github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com",
      )

    fun isTrustedGitHubApiUrl(rawUrl: String, configuredApiBaseUrl: String): Boolean {
      val parsed = rawUrl.toHttpUrlOrNull() ?: return false
      if (!parsed.scheme.equals("https", ignoreCase = true)) return false
      if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
      val baseHost = configuredApiBaseUrl.toHttpUrlOrNull()?.host ?: "api.github.com"
      return parsed.host.equals(baseHost, ignoreCase = true)
    }

    fun isAllowedDownloadUrl(rawUrl: String, extraHosts: Set<String> = emptySet()): Boolean {
      val parsed = rawUrl.toHttpUrlOrNull() ?: return false
      if (!parsed.scheme.equals("https", ignoreCase = true)) return false
      if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
      val host = parsed.host.lowercase()
      return host in DEFAULT_ALLOWED_DOWNLOAD_HOSTS ||
        extraHosts.any { it.equals(host, ignoreCase = true) }
    }
  }

  private val baseUrlNormalized = apiBaseUrl.trimEnd('/')

  suspend fun fetchLatestManifest(
    config: RemoteBuildConfig,
    token: String?,
  ): OtaReleaseManifest {
    val clean = config.normalized()
    val effectivePubKey = otaPublicKeyEncoded()

    // Direct custom HTTPS manifest URL takes precedence if configured — NEVER sends GitHub PAT to non-GitHub hosts
    if (clean.otaManifestUrl.isNotBlank()) {
      require(clean.otaManifestUrl.startsWith("https://", ignoreCase = true)) {
        "URL du manifeste OTA refusée : HTTPS strictement requis."
      }
      val sendToken = isTrustedGitHubApiUrl(clean.otaManifestUrl, baseUrlNormalized)
      val rawBytes =
        executeBytesGet(
          url = clean.otaManifestUrl,
          token = if (sendToken) token else null,
          acceptHeader = "application/json",
          isGitHubApi = sendToken,
          maxBytes = MAX_MANIFEST_BYTES,
        )
      val sigUrl = "${clean.otaManifestUrl}.sig"
      val sigBytes =
        executeBytesGet(
          url = sigUrl,
          token = if (isTrustedGitHubApiUrl(sigUrl, baseUrlNormalized)) token else null,
          acceptHeader = ACCEPT_OCTET_STREAM,
          isGitHubApi = isTrustedGitHubApiUrl(sigUrl, baseUrlNormalized),
          maxBytes = MAX_SIG_BYTES,
        )
      return OtaManifestParser.parseVerified(
        rawManifestBytes = rawBytes,
        detachedSignatureEncoded = sigBytes.toString(Charsets.UTF_8),
        publicKeyEncoded = effectivePubKey,
      ).getOrThrow()
    }

    require(clean.owner.isNotBlank() && clean.repo.isNotBlank()) {
      "Configurez le propriétaire et le dépôt GitHub (ou une URL de manifeste OTA HTTPS)."
    }

    val releaseUrl = "$baseUrlNormalized/repos/${clean.owner}/${clean.repo}/releases/latest"
    val releaseJsonStr =
      executeBytesGet(
        url = releaseUrl,
        token = token,
        acceptHeader = ACCEPT_GITHUB_JSON,
        isGitHubApi = true,
        maxBytes = MAX_MANIFEST_BYTES,
      ).toString(Charsets.UTF_8)
    val releaseObj = JSONObject(releaseJsonStr)
    val assets = releaseObj.optJSONArray("assets") ?: JSONArray()

    var manifestAssetUrl: String? = null
    var manifestSigAssetUrl: String? = null
    val apkAssetsByName = mutableMapOf<String, Pair<String?, String?>>()

    for (i in 0 until assets.length()) {
      val item = assets.optJSONObject(i) ?: continue
      val name = item.optString("name", "")
      val apiUrl = item.optString("url", "")
      val browserUrl = item.optString("browser_download_url", "")
      when {
        name.equals(RemoteBuildWorkflowTemplate.OTA_MANIFEST_ASSET_NAME, ignoreCase = true) -> {
          manifestAssetUrl =
            if (!token.isNullOrBlank() && apiUrl.isNotBlank() && isTrustedGitHubApiUrl(apiUrl, baseUrlNormalized)) {
              apiUrl
            } else {
              browserUrl.ifBlank { apiUrl }
            }
        }
        name.equals(RemoteBuildWorkflowTemplate.OTA_MANIFEST_SIG_ASSET_NAME, ignoreCase = true) -> {
          manifestSigAssetUrl =
            if (!token.isNullOrBlank() && apiUrl.isNotBlank() && isTrustedGitHubApiUrl(apiUrl, baseUrlNormalized)) {
              apiUrl
            } else {
              browserUrl.ifBlank { apiUrl }
            }
        }
        name.endsWith(".apk", ignoreCase = true) -> {
          apkAssetsByName[name.lowercase()] =
            apiUrl.takeIf { it.isNotBlank() } to browserUrl.takeIf { it.isNotBlank() }
        }
      }
    }

    val chosenManifestUrl =
      manifestAssetUrl
        ?: throw IOException(
          "La dernière GitHub Release (${releaseObj.optString("tag_name")}) ne contient pas de manifeste ${RemoteBuildWorkflowTemplate.OTA_MANIFEST_ASSET_NAME}."
        )
    val chosenSigUrl =
      manifestSigAssetUrl
        ?: throw SecurityException(
          "La dernière GitHub Release ne contient pas de signature détachée ${RemoteBuildWorkflowTemplate.OTA_MANIFEST_SIG_ASSET_NAME} (manifeste non signé refusé)."
        )

    val manifestIsApi = isTrustedGitHubApiUrl(chosenManifestUrl, baseUrlNormalized)
    val manifestRawBytes =
      executeBytesGet(
        url = chosenManifestUrl,
        token = if (manifestIsApi) token else null,
        acceptHeader = if (manifestIsApi) ACCEPT_OCTET_STREAM else "application/json",
        isGitHubApi = manifestIsApi,
        maxBytes = MAX_MANIFEST_BYTES,
      )

    val sigIsApi = isTrustedGitHubApiUrl(chosenSigUrl, baseUrlNormalized)
    val sigRawBytes =
      executeBytesGet(
        url = chosenSigUrl,
        token = if (sigIsApi) token else null,
        acceptHeader = ACCEPT_OCTET_STREAM,
        isGitHubApi = sigIsApi,
        maxBytes = MAX_SIG_BYTES,
      )

    val parsed =
      OtaManifestParser.parseVerified(
        rawManifestBytes = manifestRawBytes,
        detachedSignatureEncoded = sigRawBytes.toString(Charsets.UTF_8),
        publicKeyEncoded = effectivePubKey,
      ).getOrThrow()

    if (!isAllowedDownloadUrl(parsed.downloadUrl, extraAllowedDownloadHosts)) {
      throw SecurityException(
        "Domaine de téléchargement APK OTA non autorisé : ${parsed.downloadUrl}"
      )
    }

    val matchedAsset =
      parsed.apkFileName?.lowercase()?.let { apkAssetsByName[it] }
        ?: apkAssetsByName.values.firstOrNull { (_, browserUrl) -> browserUrl == parsed.downloadUrl }
        ?: apkAssetsByName.entries.singleOrNull()?.value
    return parsed.copy(resolvedAssetApiUrl = matchedAsset?.first)
  }

  suspend fun downloadApkFromManifest(
    manifest: OtaReleaseManifest,
    token: String?,
    destinationFile: File,
    onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
  ): String {
    require(isAllowedDownloadUrl(manifest.downloadUrl, extraAllowedDownloadHosts)) {
      "Téléchargement refusé : domaine HTTPS non autorisé pour l'APK OTA (${manifest.downloadUrl})."
    }
    destinationFile.parentFile?.mkdirs()

    val apiAssetUrl = manifest.resolvedAssetApiUrl
    val targetUrl =
      if (!token.isNullOrBlank() && !apiAssetUrl.isNullOrBlank() && isTrustedGitHubApiUrl(apiAssetUrl, baseUrlNormalized)) {
        apiAssetUrl
      } else {
        manifest.downloadUrl
      }

    val reqBuilder =
      Request.Builder()
        .url(targetUrl)
        .header("User-Agent", "AchouriusDownloader-Android-OTA")
        .get()

    if (targetUrl == apiAssetUrl && !token.isNullOrBlank()) {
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
      val declaredLength = body.contentLength()
      val totalBytes = declaredLength.takeIf { it > 0L } ?: (manifest.apkSizeBytes ?: -1L)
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
      if (declaredLength > 0L && written != declaredLength) {
        throw IOException(
          "Téléchargement APK OTA incomplet ($written / $declaredLength octets reçus)."
        )
      }
      if (manifest.apkSizeBytes != null && manifest.apkSizeBytes > 0L && written != manifest.apkSizeBytes) {
        throw IOException(
          "Taille APK OTA non conforme au manifeste ($written / ${manifest.apkSizeBytes} octets)."
        )
      }
      return md.digest().joinToString("") { "%02x".format(it) }
    }
  }

  private fun executeBytesGet(
    url: String,
    token: String?,
    acceptHeader: String,
    isGitHubApi: Boolean = false,
    maxBytes: Long,
  ): ByteArray {
    val builder =
      Request.Builder()
        .url(url)
        .header("Accept", acceptHeader)
        .header("User-Agent", "AchouriusDownloader-Android-OTA")
        .get()

    if (isGitHubApi && !token.isNullOrBlank() && isTrustedGitHubApiUrl(url, baseUrlNormalized)) {
      builder.header("Authorization", "Bearer $token")
      builder.header("X-GitHub-Api-Version", API_VERSION)
    }

    httpClient.newCall(builder.build()).execute().use { response ->
      val body = response.body
      if (!response.isSuccessful) {
        val rawErr = runCatching { body?.string().orEmpty() }.getOrDefault("")
        val apiMsg = runCatching { JSONObject(rawErr).optString("message") }.getOrNull().orEmpty()
        val msg =
          when (response.code) {
            401 -> "Jeton GitHub invalide ou expiré (401)."
            403 -> "Limite ou accès GitHub refusé (403) : ${apiMsg.ifBlank { "vérifiez le jeton" }}."
            404 -> "Aucune GitHub Release publiée trouvée (404)."
            else -> "Erreur GitHub HTTP ${response.code}${if (apiMsg.isNotBlank()) " : $apiMsg" else ""}."
          }
        throw GitHubApiException(response.code, msg)
      }
      if (body == null) {
        throw IOException("Réponse vide reçue depuis le serveur OTA.")
      }
      val declaredLength = body.contentLength()
      val out = java.io.ByteArrayOutputStream()
      val buf = ByteArray(8 * 1024)
      var total = 0L
      body.byteStream().use { input ->
        while (true) {
          val read = input.read(buf)
          if (read == -1) break
          total += read
          if (total > maxBytes) {
            throw IOException("Réponse OTA refusée : taille supérieure à la limite autorisée.")
          }
          out.write(buf, 0, read)
        }
      }
      if (declaredLength > 0L && total != declaredLength) {
        throw IOException("Réponse OTA incomplète ($total / $declaredLength octets).")
      }
      return out.toByteArray()
    }
  }
}
