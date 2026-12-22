package com.example.data.update

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class RemotePushSummary(
  val branch: String,
  val commitSha: String,
  val totalFilesInTree: Int,
  val uploadedBlobCount: Int,
  val reusedBlobCount: Int,
)

data class RemoteWorkflowRun(
  val runId: Long,
  val runNumber: Int,
  val status: String,
  val conclusion: String?,
  val htmlUrl: String,
  val createdAtIso: String,
)

data class RemoteDownloadedApk(
  val apkFile: File,
  val expectedSha256: String?,
  val artifactName: String,
  val artifactSizeBytes: Long,
)

class GitHubApiException(
  val statusCode: Int,
  override val message: String,
) : IOException(message)

class GitHubActionsUpdateClient(
  private val httpClient: OkHttpClient =
    OkHttpClient.Builder()
      .retryOnConnectionFailure(true)
      .followRedirects(true)
      .followSslRedirects(false)
      .build(),
  private val apiBaseUrl: String = DEFAULT_GITHUB_API_BASE_URL,
  private val pollIntervalMs: Long = 5_000L,
  private val maxBuildWaitMs: Long = 18L * 60_000L,
  private val extraAllowedDownloadHosts: Set<String> = emptySet(),
) {
  companion object {
    const val DEFAULT_GITHUB_API_BASE_URL = "https://api.github.com"
    private const val ACCEPT_GITHUB_JSON = "application/vnd.github+json"
    private const val API_VERSION = "2022-11-28"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private const val MAX_APK_SIZE_BYTES = 250L * 1024L * 1024L
    private const val MAX_ARTIFACT_ZIP_BYTES = 300L * 1024L * 1024L
    private const val MAX_SHA256_ENTRY_BYTES = 4 * 1024
  }

  private val baseUrlNormalized = apiBaseUrl.trimEnd('/')

  suspend fun verifyRepositoryAccess(
    config: RemoteBuildConfig,
    token: String,
  ): String {
    val clean = config.normalized()
    val url = "$baseUrlNormalized/repos/${clean.owner}/${clean.repo}"
    val json = executeJsonGet(url, token)
    val fullName = json.optString("full_name", "${clean.owner}/${clean.repo}")
    val defaultBranch = json.optString("default_branch", clean.baseBranch)
    val permissions = json.optJSONObject("permissions")
    if (permissions != null && !permissions.optBoolean("push", true)) {
      throw GitHubApiException(
        403,
        "Le jeton GitHub n'a pas la permission d'écriture (Contents/Actions) sur $fullName.",
      )
    }
    return "$fullName (branche par défaut : $defaultBranch)"
  }

  suspend fun pushZipSourcesToBranch(
    config: RemoteBuildConfig,
    token: String,
    zipEntries: List<ZipSourceFileEntry>,
    commitMessage: String,
    onUploadProgress: (uploaded: Int, totalToUpload: Int) -> Unit = { _, _ -> },
  ): RemotePushSummary {
    val clean = config.normalized()
    val effectiveEntries = ensureWorkflowEntryIncluded(zipEntries, clean.workflowFileName)

    val headCommitSha = ensureTargetBranchExists(clean, token)
    val commitObj =
      executeJsonGet(
        "$baseUrlNormalized/repos/${clean.owner}/${clean.repo}/git/commits/$headCommitSha",
        token,
      )
    val baseTreeSha =
      commitObj.optJSONObject("tree")?.optString("sha").orEmpty().ifBlank {
        throw GitHubApiException(500, "Impossible de lire l'arbre Git du commit $headCommitSha.")
      }

    val existingShaByPath = fetchExistingTreeShas(clean, token, baseTreeSha)

    val changedEntries =
      effectiveEntries.filter { entry ->
        val remoteSha = existingShaByPath[entry.relativePath]
        remoteSha == null || !remoteSha.equals(entry.gitBlobSha1, ignoreCase = true)
      }

    val uploadedShaByPath = HashMap<String, String>(changedEntries.size)
    changedEntries.forEachIndexed { index, entry ->
      currentCoroutineContext().ensureActive()
      val createdSha = uploadBlob(clean, token, entry.bytes)
      uploadedShaByPath[entry.relativePath] = createdSha
      onUploadProgress(index + 1, changedEntries.size)
    }

    val treeItems = JSONArray()
    effectiveEntries.forEach { entry ->
      val resolvedSha =
        uploadedShaByPath[entry.relativePath]
          ?: existingShaByPath[entry.relativePath]
          ?: entry.gitBlobSha1
      val mode =
        if (entry.relativePath == "gradlew") "100755" else "100644"
      treeItems.put(
        JSONObject()
          .put("path", entry.relativePath)
          .put("mode", mode)
          .put("type", "blob")
          .put("sha", resolvedSha)
      )
    }

    val newTreeRes =
      executeJsonPost(
        url = "$baseUrlNormalized/repos/${clean.owner}/${clean.repo}/git/trees",
        token = token,
        body = JSONObject().put("tree", treeItems),
      )
    val newTreeSha =
      newTreeRes.optString("sha").ifBlank {
        throw GitHubApiException(500, "GitHub n'a pas retourné le SHA du nouvel arbre.")
      }

    val newCommitRes =
      executeJsonPost(
        url = "$baseUrlNormalized/repos/${clean.owner}/${clean.repo}/git/commits",
        token = token,
        body =
          JSONObject()
            .put("message", commitMessage)
            .put("tree", newTreeSha)
            .put("parents", JSONArray().put(headCommitSha)),
      )
    val newCommitSha =
      newCommitRes.optString("sha").ifBlank {
        throw GitHubApiException(500, "GitHub n'a pas retourné le SHA du nouveau commit.")
      }

    executeJsonPatch(
      url = "$baseUrlNormalized/repos/${clean.owner}/${clean.repo}/git/refs/heads/${clean.branch}",
      token = token,
      body = JSONObject().put("sha", newCommitSha).put("force", true),
    )

    return RemotePushSummary(
      branch = clean.branch,
      commitSha = newCommitSha,
      totalFilesInTree = effectiveEntries.size,
      uploadedBlobCount = changedEntries.size,
      reusedBlobCount = effectiveEntries.size - changedEntries.size,
    )
  }

  suspend fun dispatchWorkflow(
    config: RemoteBuildConfig,
    token: String,
    requestId: String,
  ) {
    val clean = config.normalized()
    val payload =
      JSONObject()
        .put("ref", clean.branch)
        .put(
          "inputs",
          JSONObject()
            .put("build_type", clean.buildType.apiValue)
            .put("request_id", requestId),
        )
    executeNoContentPost(
      url =
        "$baseUrlNormalized/repos/${clean.owner}/${clean.repo}/actions/workflows/${clean.workflowFileName}/dispatches",
      token = token,
      body = payload,
    )
  }

  suspend fun pollRunUntilCompleted(
    config: RemoteBuildConfig,
    token: String,
    dispatchedAtEpochMs: Long,
    onRunUpdate: (RemoteWorkflowRun?) -> Unit = {},
  ): RemoteWorkflowRun {
    val clean = config.normalized()
    val deadlineMs = System.currentTimeMillis() + maxBuildWaitMs

    while (System.currentTimeMillis() <= deadlineMs) {
      currentCoroutineContext().ensureActive()
      val runsUrl =
        "$baseUrlNormalized/repos/${clean.owner}/${clean.repo}/actions/workflows/${clean.workflowFileName}/runs?branch=${clean.branch}&event=workflow_dispatch&per_page=10"
      val json = executeJsonGet(runsUrl, token)
      val runs = json.optJSONArray("workflow_runs") ?: JSONArray()
      val matched = selectLatestMatchingRun(runs, dispatchedAtEpochMs)
      onRunUpdate(matched)

      if (matched != null && matched.status.equals("completed", ignoreCase = true)) {
        return matched
      }

      delay(pollIntervalMs)
    }

    throw GitHubApiException(
      408,
      "Délai d'attente dépassé sur GitHub Actions. L'ancienne version et vos données restent intactes.",
    )
  }

  suspend fun downloadAndExtractApkFromRun(
    config: RemoteBuildConfig,
    token: String,
    runId: Long,
    workingDir: File,
  ): RemoteDownloadedApk {
    val clean = config.normalized()
    workingDir.mkdirs()

    val artifactsUrl =
      "$baseUrlNormalized/repos/${clean.owner}/${clean.repo}/actions/runs/$runId/artifacts"
    val json = executeJsonGet(artifactsUrl, token)
    val artifacts = json.optJSONArray("artifacts") ?: JSONArray()

    var chosenObj: JSONObject? = null
    for (i in 0 until artifacts.length()) {
      val item = artifacts.optJSONObject(i) ?: continue
      if (item.optBoolean("expired", false)) continue
      val name = item.optString("name", "")
      if (name == RemoteBuildWorkflowTemplate.ARTIFACT_NAME) {
        chosenObj = item
        break
      }
      if (chosenObj == null && name.contains("apk", ignoreCase = true)) {
        chosenObj = item
      }
    }
    if (chosenObj == null && artifacts.length() > 0) {
      chosenObj = artifacts.optJSONObject(0)
    }

    val artifactObj =
      chosenObj
        ?: throw GitHubApiException(
          404,
          "Aucun artefact APK trouvé pour le workflow #$runId.",
        )

    val artifactId = artifactObj.optLong("id", -1L)
    val artifactName = artifactObj.optString("name", RemoteBuildWorkflowTemplate.ARTIFACT_NAME)
    val downloadUrl =
      artifactObj.optString("archive_download_url").ifBlank {
        "$baseUrlNormalized/repos/${clean.owner}/${clean.repo}/actions/artifacts/$artifactId/zip"
      }

    val artifactZipFile = File(workingDir, "artifact_${runId}.zip")
    val extractedApkFile = File(workingDir, "remote_candidate_${runId}.apk")
    runCatching { artifactZipFile.delete() }
    runCatching { extractedApkFile.delete() }

    try {
      downloadBinaryFile(downloadUrl, token, artifactZipFile)

      var foundApk = false
      var expectedSha256: String? = null

      ZipInputStream(artifactZipFile.inputStream()).use { zis ->
        while (true) {
          val entry = zis.nextEntry ?: break
          if (entry.isDirectory) {
            zis.closeEntry()
            continue
          }
          val entryName = entry.name.replace('\\', '/')
          if (entryName.contains("..")) {
            throw IOException("Chemin non sécurisé dans l'artefact ZIP : $entryName")
          }
          when {
            entryName.endsWith(".apk", ignoreCase = true) && !foundApk -> {
              var written = 0L
              val buffer = ByteArray(16 * 1024)
              extractedApkFile.outputStream().use { out ->
                while (true) {
                  val read = zis.read(buffer)
                  if (read == -1) break
                  written += read
                  if (written > MAX_APK_SIZE_BYTES) {
                    throw IOException("APK extrait trop volumineux (> 250 Mo).")
                  }
                  out.write(buffer, 0, read)
                }
              }
              foundApk = extractedApkFile.length() > 0L
            }
            entryName.endsWith("apk-sha256.txt", ignoreCase = true) ||
              entryName.endsWith(".sha256", ignoreCase = true) -> {
              val rawDigest = readEntryBoundedUtf8(zis, MAX_SHA256_ENTRY_BYTES)
              val hexMatch = Regex("[a-fA-F0-9]{64}").find(rawDigest)?.value
              if (!hexMatch.isNullOrBlank()) {
                expectedSha256 = hexMatch.lowercase(Locale.ROOT)
              }
            }
          }
          zis.closeEntry()
        }
      }

      if (!foundApk || !extractedApkFile.exists() || extractedApkFile.length() == 0L) {
        runCatching { extractedApkFile.delete() }
        throw IOException("L'artefact téléchargé ne contient aucun fichier .apk valide.")
      }

      return RemoteDownloadedApk(
        apkFile = extractedApkFile,
        expectedSha256 = expectedSha256,
        artifactName = artifactName,
        artifactSizeBytes = extractedApkFile.length(),
      )
    } finally {
      runCatching { artifactZipFile.delete() }
    }
  }

  private fun ensureWorkflowEntryIncluded(
    entries: List<ZipSourceFileEntry>,
    workflowFileName: String,
  ): List<ZipSourceFileEntry> {
    val targetPath = ".github/workflows/$workflowFileName"
    if (entries.any { it.relativePath == targetPath }) {
      return entries
    }
    val workflowBytes = RemoteBuildWorkflowTemplate.workflowYaml.toByteArray(Charsets.UTF_8)
    val workflowEntry =
      ZipSourceFileEntry(
        relativePath = targetPath,
        bytes = workflowBytes,
        gitBlobSha1 = computeGitBlobSha1(workflowBytes),
      )
    return entries + workflowEntry
  }

  private fun ensureTargetBranchExists(
    config: RemoteBuildConfig,
    token: String,
  ): String {
    val targetRefUrl =
      "$baseUrlNormalized/repos/${config.owner}/${config.repo}/git/ref/heads/${config.branch}"
    val existing = runCatching { executeJsonGet(targetRefUrl, token) }.getOrNull()
    val existingSha = existing?.optJSONObject("object")?.optString("sha").orEmpty()
    if (existingSha.isNotBlank()) return existingSha

    // Try baseBranch; if missing, inspect repo default_branch
    var sourceBranch = config.baseBranch
    var baseRef =
      runCatching {
        executeJsonGet(
          "$baseUrlNormalized/repos/${config.owner}/${config.repo}/git/ref/heads/$sourceBranch",
          token,
        )
      }.getOrNull()

    if (baseRef == null) {
      val repoInfo =
        executeJsonGet("$baseUrlNormalized/repos/${config.owner}/${config.repo}", token)
      val defaultBranch = repoInfo.optString("default_branch", "main")
      if (defaultBranch.isNotBlank() && defaultBranch != sourceBranch) {
        sourceBranch = defaultBranch
        baseRef =
          executeJsonGet(
            "$baseUrlNormalized/repos/${config.owner}/${config.repo}/git/ref/heads/$sourceBranch",
            token,
          )
      }
    }

    val baseSha =
      baseRef?.optJSONObject("object")?.optString("sha").orEmpty().ifBlank {
        throw GitHubApiException(
          404,
          "Branche de base « ${config.baseBranch} » introuvable sur ${config.owner}/${config.repo}. Créez un commit initial dans le dépôt GitHub.",
        )
      }

    executeJsonPost(
      url = "$baseUrlNormalized/repos/${config.owner}/${config.repo}/git/refs",
      token = token,
      body = JSONObject().put("ref", "refs/heads/${config.branch}").put("sha", baseSha),
    )
    return baseSha
  }

  private fun fetchExistingTreeShas(
    config: RemoteBuildConfig,
    token: String,
    treeSha: String,
  ): Map<String, String> {
    val treeJson =
      executeJsonGet(
        "$baseUrlNormalized/repos/${config.owner}/${config.repo}/git/trees/$treeSha?recursive=1",
        token,
      )
    val treeArr = treeJson.optJSONArray("tree") ?: return emptyMap()
    val map = HashMap<String, String>(treeArr.length())
    for (i in 0 until treeArr.length()) {
      val node = treeArr.optJSONObject(i) ?: continue
      if (node.optString("type") == "blob") {
        val path = node.optString("path")
        val sha = node.optString("sha")
        if (path.isNotBlank() && sha.isNotBlank()) {
          map[path] = sha
        }
      }
    }
    return map
  }

  private fun uploadBlob(
    config: RemoteBuildConfig,
    token: String,
    bytes: ByteArray,
  ): String {
    val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
    val res =
      executeJsonPost(
        url = "$baseUrlNormalized/repos/${config.owner}/${config.repo}/git/blobs",
        token = token,
        body = JSONObject().put("content", encoded).put("encoding", "base64"),
      )
    return res.optString("sha").ifBlank {
      throw GitHubApiException(500, "Échec lors de l'envoi d'un fichier source vers GitHub.")
    }
  }

  private fun selectLatestMatchingRun(
    runs: JSONArray,
    dispatchedAtEpochMs: Long,
  ): RemoteWorkflowRun? {
    var best: RemoteWorkflowRun? = null
    for (i in 0 until runs.length()) {
      val obj = runs.optJSONObject(i) ?: continue
      val createdIso = obj.optString("created_at", "")
      val createdMs = parseIsoUtcMillis(createdIso)
      if (createdMs > 0L && createdMs < dispatchedAtEpochMs - 60_000L) {
        continue
      }
      val run =
        RemoteWorkflowRun(
          runId = obj.optLong("id", 0L),
          runNumber = obj.optInt("run_number", 0),
          status = obj.optString("status", "queued"),
          conclusion = obj.optString("conclusion").takeIf { it.isNotBlank() && it != "null" },
          htmlUrl = obj.optString("html_url", ""),
          createdAtIso = createdIso,
        )
      if (best == null || run.runId > best.runId) {
        best = run
      }
    }
    return best
  }

  private fun parseIsoUtcMillis(iso: String): Long {
    if (iso.isBlank()) return 0L
    return runCatching {
      val fmt =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
          timeZone = TimeZone.getTimeZone("UTC")
        }
      fmt.parse(iso.replace(Regex("\\.\\d+"), ""))?.time ?: 0L
    }.getOrDefault(0L)
  }

  private fun readEntryBoundedUtf8(zis: ZipInputStream, maxBytes: Int): String {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(1024)
    while (true) {
      val read = zis.read(buf)
      if (read == -1) break
      if (out.size() + read > maxBytes) {
        throw IOException("Fichier .sha256 de l'artefact trop volumineux (> $maxBytes octets).")
      }
      out.write(buf, 0, read)
    }
    return out.toString(Charsets.UTF_8.name())
  }

  private fun downloadBinaryFile(url: String, token: String, destination: File) {
    val isTrustedApi = GitHubOtaReleaseClient.isTrustedGitHubApiUrl(url, baseUrlNormalized)
    val isAllowedHost =
      isTrustedApi || GitHubOtaReleaseClient.isAllowedDownloadUrl(url, extraAllowedDownloadHosts)
    if (!isAllowedHost) {
      throw SecurityException(
        "Téléchargement d'artefact refusé : hôte non autorisé ou connexion non HTTPS."
      )
    }

    val builder =
      Request.Builder()
        .url(url)
        .header("Accept", ACCEPT_GITHUB_JSON)
        .header("X-GitHub-Api-Version", API_VERSION)
        .header("User-Agent", "AchouriusDownloader-Android")
        .get()
    // Strictly attach GitHub PAT only to the trusted GitHub API host
    if (isTrustedApi && token.isNotBlank()) {
      builder.header("Authorization", "Bearer $token")
    }

    httpClient.newCall(builder.build()).execute().use { response ->
      if (!response.isSuccessful) {
        val errorBody = response.body?.string().orEmpty()
        throw mapGitHubError(response.code, errorBody)
      }
      val body =
        response.body
          ?: throw IOException("Réponse vide lors du téléchargement de l'artefact APK.")
      val declaredLength = body.contentLength()
      if (declaredLength > MAX_ARTIFACT_ZIP_BYTES) {
        throw IOException("Artefact ZIP trop volumineux (> 300 Mo).")
      }
      var written = 0L
      val buffer = ByteArray(16 * 1024)
      try {
        body.byteStream().use { input ->
          destination.outputStream().use { output ->
            while (true) {
              val read = input.read(buffer)
              if (read == -1) break
              written += read
              if (written > MAX_ARTIFACT_ZIP_BYTES) {
                throw IOException("Artefact ZIP trop volumineux (> 300 Mo).")
              }
              output.write(buffer, 0, read)
            }
          }
        }
        if (declaredLength > 0L && written != declaredLength) {
          throw IOException(
            "Téléchargement de l'artefact incomplet ($written / $declaredLength octets reçus)."
          )
        }
      } catch (e: Exception) {
        runCatching { destination.delete() }
        throw e
      }
    }
  }

  private fun executeJsonGet(url: String, token: String): JSONObject {
    val request = baseRequestBuilder(url, token).get().build()
    return executeForJson(request)
  }

  private fun executeJsonPost(url: String, token: String, body: JSONObject): JSONObject {
    val request =
      baseRequestBuilder(url, token)
        .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
        .build()
    return executeForJson(request)
  }

  private fun executeJsonPatch(url: String, token: String, body: JSONObject): JSONObject {
    val request =
      baseRequestBuilder(url, token)
        .patch(body.toString().toRequestBody(JSON_MEDIA_TYPE))
        .build()
    return executeForJson(request)
  }

  private fun executeNoContentPost(url: String, token: String, body: JSONObject) {
    val request =
      baseRequestBuilder(url, token)
        .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
        .build()
    httpClient.newCall(request).execute().use { response ->
      val text = response.body?.string().orEmpty()
      if (!response.isSuccessful) {
        throw mapGitHubError(response.code, text)
      }
    }
  }

  private fun baseRequestBuilder(url: String, token: String): Request.Builder {
    val parsed = url.toHttpUrlOrNull()
    if (parsed == null || !GitHubOtaReleaseClient.isTrustedGitHubApiUrl(url, baseUrlNormalized)) {
      throw SecurityException("Requête GitHub refusée : hôte API non fiable.")
    }
    return Request.Builder()
      .url(url)
      .header("Authorization", "Bearer $token")
      .header("Accept", ACCEPT_GITHUB_JSON)
      .header("X-GitHub-Api-Version", API_VERSION)
      .header("User-Agent", "AchouriusDownloader-Android")
  }

  private fun executeForJson(request: Request): JSONObject {
    try {
      httpClient.newCall(request).execute().use { response ->
        val rawBody = response.body?.string().orEmpty()
        if (!response.isSuccessful) {
          throw mapGitHubError(response.code, rawBody)
        }
        return if (rawBody.isBlank()) JSONObject() else JSONObject(rawBody)
      }
    } catch (e: CancellationException) {
      throw e
    }
  }

  private fun mapGitHubError(code: Int, rawBody: String): GitHubApiException {
    val apiMessage =
      runCatching { JSONObject(rawBody).optString("message") }.getOrNull().orEmpty()
    val friendly =
      when (code) {
        401 -> "Jeton GitHub invalide ou expiré (401)."
        403 ->
          "Accès refusé par GitHub (403) : vérifiez les droits Contents (Read/Write) et Actions (Read/Write) du jeton."
        404 ->
          "Ressource GitHub introuvable (404) : vérifiez propriétaire, dépôt ou fichier workflow (${apiMessage.ifBlank { "introuvable" }})."
        422 -> "Requête rejetée par GitHub (422) : ${apiMessage.ifBlank { "paramètres invalides" }}"
        else -> "Erreur GitHub HTTP $code${if (apiMessage.isNotBlank()) " : $apiMessage" else ""}."
      }
    return GitHubApiException(code, friendly)
  }

  private fun computeGitBlobSha1(bytes: ByteArray): String {
    val header = "blob ${bytes.size}\u0000".toByteArray(Charsets.US_ASCII)
    val md = MessageDigest.getInstance("SHA-1")
    md.update(header)
    md.update(bytes)
    return md.digest().joinToString("") { "%02x".format(it) }
  }
}
