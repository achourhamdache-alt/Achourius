package com.example

import android.util.Base64
import com.example.data.update.OtaSignatureVerificationResult
import com.example.data.update.OtaSignatureVerifier
import com.google.crypto.tink.subtle.Ed25519Sign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests for Ed25519 manifest signature verification using **ephemeral** in-memory keys.
 * Also explicitly tests Android API 24 compatibility via Robolectric (`sdk = [24]`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24])
class OtaEd25519SignatureTest {

  private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

  @Test
  fun `verifies valid base64 and hex detached ed25519 signature on API 24`() {
    val keyPair = Ed25519Sign.KeyPair.newKeyPair()
    val signer = Ed25519Sign(keyPair.privateKey)
    val rawManifest =
      """{"version":"1.0.1","buildNumber":2,"packageName":"com.aistudio.achourius.dlkwmz"}"""
        .toByteArray(Charsets.UTF_8)
    val sigBytes = signer.sign(rawManifest)

    val pubB64 = Base64.encodeToString(keyPair.publicKey, Base64.NO_WRAP)
    val sigB64 = Base64.encodeToString(sigBytes, Base64.NO_WRAP)
    assertEquals(
      OtaSignatureVerificationResult.Valid,
      OtaSignatureVerifier.verifyDetachedSignature(rawManifest, sigB64, pubB64),
    )

    val pubHex = keyPair.publicKey.toHex()
    val sigHex = sigBytes.toHex()
    assertEquals(
      OtaSignatureVerificationResult.Valid,
      OtaSignatureVerifier.verifyDetachedSignature(rawManifest, sigHex, pubHex),
    )
  }

  @Test
  fun `fails closed when embedded public key is blank or unconfigured`() {
    val keyPair = Ed25519Sign.KeyPair.newKeyPair()
    val signer = Ed25519Sign(keyPair.privateKey)
    val rawManifest = """{"version":"1.0.1","buildNumber":2}""".toByteArray(Charsets.UTF_8)
    val sigB64 = Base64.encodeToString(signer.sign(rawManifest), Base64.NO_WRAP)

    val resultDefault = OtaSignatureVerifier.verifyDetachedSignature(rawManifest, sigB64, "")
    assertTrue(resultDefault is OtaSignatureVerificationResult.Invalid)
    assertTrue(
      (resultDefault as OtaSignatureVerificationResult.Invalid)
        .reason
        .contains("non configurée", ignoreCase = true)
    )
  }

  @Test
  fun `rejects missing signature tampered manifest bytes wrong key and malformed inputs`() {
    val keyPair = Ed25519Sign.KeyPair.newKeyPair()
    val otherPair = Ed25519Sign.KeyPair.newKeyPair()
    val signer = Ed25519Sign(keyPair.privateKey)
    val rawManifest = """{"version":"1.0.1","buildNumber":2}""".toByteArray(Charsets.UTF_8)
    val sigBytes = signer.sign(rawManifest)

    val pubB64 = Base64.encodeToString(keyPair.publicKey, Base64.NO_WRAP)
    val otherPubB64 = Base64.encodeToString(otherPair.publicKey, Base64.NO_WRAP)
    val sigB64 = Base64.encodeToString(sigBytes, Base64.NO_WRAP)

    // Missing signature
    assertTrue(
      OtaSignatureVerifier.verifyDetachedSignature(rawManifest, null, pubB64)
        is OtaSignatureVerificationResult.Invalid
    )
    assertTrue(
      OtaSignatureVerifier.verifyDetachedSignature(rawManifest, "   ", pubB64)
        is OtaSignatureVerificationResult.Invalid
    )

    // Single whitespace/byte mutation must fail
    val tamperedWhitespace = """{"version":"1.0.1", "buildNumber":2}""".toByteArray(Charsets.UTF_8)
    assertTrue(
      OtaSignatureVerifier.verifyDetachedSignature(tamperedWhitespace, sigB64, pubB64)
        is OtaSignatureVerificationResult.Invalid
    )

    // Wrong public key
    assertTrue(
      OtaSignatureVerifier.verifyDetachedSignature(rawManifest, sigB64, otherPubB64)
        is OtaSignatureVerificationResult.Invalid
    )

    // Truncated signature
    val truncatedSig = Base64.encodeToString(sigBytes.copyOf(32), Base64.NO_WRAP)
    assertTrue(
      OtaSignatureVerifier.verifyDetachedSignature(rawManifest, truncatedSig, pubB64)
        is OtaSignatureVerificationResult.Invalid
    )

    // Empty manifest
    assertTrue(
      OtaSignatureVerifier.verifyDetachedSignature(ByteArray(0), sigB64, pubB64)
        is OtaSignatureVerificationResult.Invalid
    )
  }
}
