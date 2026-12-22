package com.example.data.update

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class RemoteBuildType(val apiValue: String, val label: String) {
  RELEASE("release", "Release (clé upload)"),
  DEBUG("debug", "Debug (clé debug)");

  companion object {
    fun fromApiValue(raw: String?): RemoteBuildType =
      entries.firstOrNull { it.apiValue.equals(raw, ignoreCase = true) } ?: RELEASE
  }
}

data class RemoteBuildConfig(
  val owner: String = "",
  val repo: String = "",
  val branch: String = RemoteBuildWorkflowTemplate.DEFAULT_BUILD_BRANCH,
  val baseBranch: String = "main",
  val workflowFileName: String = RemoteBuildWorkflowTemplate.DEFAULT_WORKFLOW_FILE_NAME,
  val buildType: RemoteBuildType = RemoteBuildType.RELEASE,
  val otaManifestUrl: String = "",
) {
  fun normalized(): RemoteBuildConfig =
    copy(
      owner = owner.trim(),
      repo = repo.trim(),
      branch = branch.trim().ifBlank { RemoteBuildWorkflowTemplate.DEFAULT_BUILD_BRANCH },
      baseBranch = baseBranch.trim().ifBlank { "main" },
      workflowFileName =
        workflowFileName.trim().ifBlank { RemoteBuildWorkflowTemplate.DEFAULT_WORKFLOW_FILE_NAME },
      otaManifestUrl = otaManifestUrl.trim(),
    )

  fun isReady(hasToken: Boolean): Boolean {
    val clean = normalized()
    return clean.owner.isNotBlank() &&
      clean.repo.isNotBlank() &&
      clean.branch.isNotBlank() &&
      clean.workflowFileName.isNotBlank() &&
      hasToken
  }

  fun canCheckOta(): Boolean {
    val clean = normalized()
    return clean.otaManifestUrl.startsWith("https://", ignoreCase = true) ||
      (clean.owner.isNotBlank() && clean.repo.isNotBlank())
  }
}

interface TokenCipher {
  fun encrypt(plainText: String): Pair<String, String>?

  fun decrypt(ivB64: String, cipherB64: String): String?
}

object AndroidKeystoreTokenCipher : TokenCipher {
  private const val KEYSTORE_ALIAS = "achourius_remote_github_pat_v1"
  private const val ANDROID_KEYSTORE = "AndroidKeyStore"
  private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"

  override fun encrypt(plainText: String): Pair<String, String>? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
    return runCatching {
      val key = getOrCreateKeystoreSecretKey() ?: return null
      val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
      cipher.init(Cipher.ENCRYPT_MODE, key)
      val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
      val ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
      val cipherB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
      ivB64 to cipherB64
    }.getOrNull()
  }

  override fun decrypt(ivB64: String, cipherB64: String): String? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
    return runCatching {
      val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
      val key = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey ?: return null
      val iv = Base64.decode(ivB64, Base64.NO_WRAP)
      val cipherBytes = Base64.decode(cipherB64, Base64.NO_WRAP)
      val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
      String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }.getOrNull()
  }

  private fun getOrCreateKeystoreSecretKey(): SecretKey? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
    val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey)?.let { return it }
    val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec =
      KeyGenParameterSpec.Builder(
          KEYSTORE_ALIAS,
          KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .build()
    keyGenerator.init(spec)
    return keyGenerator.generateKey()
  }
}

class RemoteUpdateConfigStore(
  context: Context,
  private val tokenCipher: TokenCipher = AndroidKeystoreTokenCipher,
) {
  private val prefs =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  companion object {
    const val PREFS_NAME = "achourius_remote_update_prefs"
    private const val KEY_OWNER = "github_owner"
    private const val KEY_REPO = "github_repo"
    private const val KEY_BRANCH = "github_branch"
    private const val KEY_BASE_BRANCH = "github_base_branch"
    private const val KEY_WORKFLOW_FILE = "github_workflow_file"
    private const val KEY_BUILD_TYPE = "github_build_type"
    private const val KEY_OTA_MANIFEST_URL = "ota_manifest_url"

    private const val KEY_TOKEN_CIPHERTEXT = "github_pat_cipher_v1"
    private const val KEY_TOKEN_IV = "github_pat_iv_v1"
    private const val LEGACY_KEY_TOKEN_FALLBACK = "github_pat_local_v1"
  }

  fun loadConfig(): RemoteBuildConfig {
    return RemoteBuildConfig(
      owner = prefs.getString(KEY_OWNER, "").orEmpty(),
      repo = prefs.getString(KEY_REPO, "").orEmpty(),
      branch =
        prefs.getString(KEY_BRANCH, RemoteBuildWorkflowTemplate.DEFAULT_BUILD_BRANCH)
          ?: RemoteBuildWorkflowTemplate.DEFAULT_BUILD_BRANCH,
      baseBranch = prefs.getString(KEY_BASE_BRANCH, "main") ?: "main",
      workflowFileName =
        prefs.getString(KEY_WORKFLOW_FILE, RemoteBuildWorkflowTemplate.DEFAULT_WORKFLOW_FILE_NAME)
          ?: RemoteBuildWorkflowTemplate.DEFAULT_WORKFLOW_FILE_NAME,
      buildType = RemoteBuildType.fromApiValue(prefs.getString(KEY_BUILD_TYPE, null)),
      otaManifestUrl = prefs.getString(KEY_OTA_MANIFEST_URL, "").orEmpty(),
    )
  }

  fun saveConfig(config: RemoteBuildConfig) {
    val clean = config.normalized()
    prefs.edit()
      .putString(KEY_OWNER, clean.owner)
      .putString(KEY_REPO, clean.repo)
      .putString(KEY_BRANCH, clean.branch)
      .putString(KEY_BASE_BRANCH, clean.baseBranch)
      .putString(KEY_WORKFLOW_FILE, clean.workflowFileName)
      .putString(KEY_BUILD_TYPE, clean.buildType.apiValue)
      .putString(KEY_OTA_MANIFEST_URL, clean.otaManifestUrl)
      .apply()
  }

  fun hasToken(): Boolean = !loadToken().isNullOrBlank()

  /**
   * Encrypts and stores the GitHub PAT exclusively via [tokenCipher] (AndroidKeyStore in production).
   * Fail-closed: never falls back to plaintext or reversible Base64 encoding.
   * Returns `true` if persisted securely (or cleared), `false` if encryption failed.
   */
  fun saveToken(rawToken: String?): Boolean {
    val clean = rawToken?.trim().orEmpty()
    if (clean.isEmpty()) {
      clearToken()
      return true
    }

    val encrypted = tokenCipher.encrypt(clean)
    return if (encrypted != null) {
      val (ivB64, cipherB64) = encrypted
      prefs.edit()
        .putString(KEY_TOKEN_IV, ivB64)
        .putString(KEY_TOKEN_CIPHERTEXT, cipherB64)
        .remove(LEGACY_KEY_TOKEN_FALLBACK)
        .apply()
      true
    } else {
      // Fail closed: do NOT persist token in plaintext or Base64; scrub any legacy fallback
      clearToken()
      false
    }
  }

  fun loadToken(): String? {
    if (prefs.contains(LEGACY_KEY_TOKEN_FALLBACK)) {
      prefs.edit().remove(LEGACY_KEY_TOKEN_FALLBACK).apply()
    }
    val ivB64 = prefs.getString(KEY_TOKEN_IV, null)
    val cipherB64 = prefs.getString(KEY_TOKEN_CIPHERTEXT, null)
    if (ivB64.isNullOrBlank() || cipherB64.isNullOrBlank()) return null
    return tokenCipher.decrypt(ivB64, cipherB64)?.takeIf { it.isNotBlank() }
  }

  fun clearToken() {
    prefs.edit()
      .remove(KEY_TOKEN_IV)
      .remove(KEY_TOKEN_CIPHERTEXT)
      .remove(LEGACY_KEY_TOKEN_FALLBACK)
      .apply()
  }

  fun maskedTokenHint(): String {
    val token = loadToken() ?: return ""
    return when {
      token.length <= 8 -> "••••••••"
      else -> "${token.take(4)}••••••••${token.takeLast(4)}"
    }
  }
}
