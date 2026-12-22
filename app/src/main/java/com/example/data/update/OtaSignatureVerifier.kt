package com.example.data.update

import android.util.Base64
import com.example.BuildConfig
import com.google.crypto.tink.subtle.Ed25519Verify
import java.security.GeneralSecurityException

sealed interface OtaSignatureVerificationResult {
  data object Valid : OtaSignatureVerificationResult

  data class Invalid(val reason: String) : OtaSignatureVerificationResult
}

/**
 * Verifies detached RFC 8032 Ed25519 signatures over the EXACT raw UTF-8 bytes of
 * `ota-manifest.json` using Google Tink (`tink-android`, API 24+ compatible).
 *
 * Security invariant: strictly **fail-closed**. If the embedded public key is blank/unconfigured,
 * if the detached signature is missing, malformed, or cryptographically invalid, verification
 * returns [OtaSignatureVerificationResult.Invalid] and the manifest must NEVER be parsed or used.
 */
object OtaSignatureVerifier {
  const val ED25519_PUBLIC_KEY_BYTES = 32
  const val ED25519_SIGNATURE_BYTES = 64
  private val hexRegex = Regex("^[a-fA-F0-9]+$")

  fun configuredPublicKey(): String = BuildConfig.OTA_MANIFEST_PUBLIC_KEY.trim()

  fun verifyDetachedSignature(
    rawManifestBytes: ByteArray,
    detachedSignatureEncoded: String?,
    publicKeyEncoded: String? = configuredPublicKey(),
  ): OtaSignatureVerificationResult {
    if (rawManifestBytes.isEmpty()) {
      return OtaSignatureVerificationResult.Invalid(
        "Manifeste OTA vide : vérification Ed25519 refusée."
      )
    }

    val cleanKey = publicKeyEncoded?.trim().orEmpty()
    if (cleanKey.isEmpty()) {
      return OtaSignatureVerificationResult.Invalid(
        "Clé publique Ed25519 OTA non configurée — mise à jour bloquée par sécurité (fail-closed)."
      )
    }

    val cleanSig = detachedSignatureEncoded?.trim().orEmpty()
    if (cleanSig.isEmpty()) {
      return OtaSignatureVerificationResult.Invalid(
        "Signature détachée Ed25519 absente (ota-manifest.json.sig requis)."
      )
    }

    val publicKeyBytes =
      decodeKeyOrSigBytes(cleanKey, ED25519_PUBLIC_KEY_BYTES)
        ?: return OtaSignatureVerificationResult.Invalid(
          "Clé publique Ed25519 OTA invalide (32 octets bruts encodés Base64 ou hex requis)."
        )

    val signatureBytes =
      decodeKeyOrSigBytes(cleanSig, ED25519_SIGNATURE_BYTES)
        ?: return OtaSignatureVerificationResult.Invalid(
          "Signature Ed25519 malformée (64 octets bruts encodés Base64 ou hex requis)."
        )

    return try {
      val verifier = Ed25519Verify(publicKeyBytes)
      verifier.verify(signatureBytes, rawManifestBytes)
      OtaSignatureVerificationResult.Valid
    } catch (_: GeneralSecurityException) {
      OtaSignatureVerificationResult.Invalid(
        "Signature Ed25519 invalide : le manifeste OTA a été altéré ou signé par une clé non autorisée."
      )
    } catch (_: IllegalArgumentException) {
      OtaSignatureVerificationResult.Invalid(
        "Clé publique ou signature Ed25519 invalide."
      )
    }
  }

  private fun decodeKeyOrSigBytes(encoded: String, expectedLength: Int): ByteArray? {
    val compact = encoded.replace("\\s".toRegex(), "")
    // Support pure raw hex (64 hex chars for 32B key, 128 hex chars for 64B signature)
    if (compact.length == expectedLength * 2 && hexRegex.matches(compact)) {
      val out = ByteArray(expectedLength)
      for (i in 0 until expectedLength) {
        out[i] = compact.substring(i * 2, i * 2 + 2).toInt(16).toByte()
      }
      return out
    }
    // Support standard or URL-safe Base64 (with or without padding)
    val decoded =
      runCatching { Base64.decode(compact, Base64.DEFAULT) }.getOrNull()
        ?: runCatching { Base64.decode(compact, Base64.URL_SAFE or Base64.NO_PADDING) }.getOrNull()
        ?: return null
    return decoded.takeIf { it.size == expectedLength }
  }
}
