package com.example.crypto

import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Zero-trust end-to-end cryptographic engine for PulseCall.
 *
 * - Generates an on-device EC P-256 identity keypair (never leaves the device).
 * - Derives pairwise AES-256-GCM session keys via ECDH P-256 + HKDF-SHA256 for
 *   double-encrypted WebRTC DataChannels (in addition to mandatory WebRTC DTLS-SRTP).
 * - Signs & verifies signaling payloads with ECDSA-SHA256 to prevent spoofing/hijacking.
 * - Computes Signal-style 6-group Safety Codes binding both peers' identity keys and
 *   WebRTC DTLS certificate fingerprints for mathematical MITM verification.
 */
object CryptoManager {

    private const val EC_CURVE = "secp256r1"
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    data class EncodedKeyPair(
        val publicKeyBase64: String,
        val privateKeyBase64: String
    )

    fun generateIdentityKeyPair(): EncodedKeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec(EC_CURVE), SecureRandom())
        val pair: KeyPair = generator.generateKeyPair()
        return EncodedKeyPair(
            publicKeyBase64 = Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP),
            privateKeyBase64 = Base64.encodeToString(pair.private.encoded, Base64.NO_WRAP)
        )
    }

    fun decodePublicKey(base64: String): PublicKey {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
    }

    fun decodePrivateKey(base64: String): PrivateKey {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        return KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(bytes))
    }

    fun signPayload(privateKeyBase64: String, message: String): String {
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(decodePrivateKey(privateKeyBase64))
        signature.update(message.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(signature.sign(), Base64.NO_WRAP)
    }

    fun verifySignature(publicKeyBase64: String, message: String, signatureBase64: String): Boolean {
        return try {
            val signature = Signature.getInstance("SHA256withECDSA")
            signature.initVerify(decodePublicKey(publicKeyBase64))
            signature.update(message.toByteArray(Charsets.UTF_8))
            signature.verify(Base64.decode(signatureBase64, Base64.NO_WRAP))
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Derives a 256-bit pairwise AES key via ECDH P-256 + HKDF-SHA256.
     */
    fun derivePairwiseAesKey(myPrivateKeyBase64: String, peerPublicKeyBase64: String): ByteArray {
        val keyAgreement = KeyAgreement.getInstance("ECDH")
        keyAgreement.init(decodePrivateKey(myPrivateKeyBase64))
        keyAgreement.doPhase(decodePublicKey(peerPublicKeyBase64), true)
        val sharedSecret = keyAgreement.generateSecret()

        // HKDF-Extract with fixed domain salt
        val extractMac = Mac.getInstance("HmacSHA256")
        extractMac.init(SecretKeySpec("PulseCall-E2EE-v1".toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val prk = extractMac.doFinal(sharedSecret)

        // HKDF-Expand (32 bytes)
        val expandMac = Mac.getInstance("HmacSHA256")
        expandMac.init(SecretKeySpec(prk, "HmacSHA256"))
        expandMac.update("PulseCall-DataChannel-AES256GCM".toByteArray(Charsets.UTF_8))
        expandMac.update(0x01.toByte())
        return expandMac.doFinal()
    }

    fun encryptForPeer(
        myPrivateKeyBase64: String,
        peerPublicKeyBase64: String,
        plaintext: String,
        aad: String = "pulsecall-dc"
    ): String {
        val aesKey = derivePairwiseAesKey(myPrivateKeyBase64, peerPublicKeyBase64)
        val iv = ByteArray(GCM_IV_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(aesKey, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteBuffer.allocate(iv.size + ciphertext.size)
            .put(iv)
            .put(ciphertext)
            .array()
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    fun decryptFromPeer(
        myPrivateKeyBase64: String,
        peerPublicKeyBase64: String,
        encodedCiphertext: String,
        aad: String = "pulsecall-dc"
    ): String? {
        return try {
            val combined = Base64.decode(encodedCiphertext, Base64.NO_WRAP)
            if (combined.size <= GCM_IV_BYTES) return null
            val iv = combined.copyOfRange(0, GCM_IV_BYTES)
            val ciphertext = combined.copyOfRange(GCM_IV_BYTES, combined.size)
            val aesKey = derivePairwiseAesKey(myPrivateKeyBase64, peerPublicKeyBase64)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(aesKey, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Generates a short human-readable device identity fingerprint (e.g. A4F9-7C2E-19B0).
     */
    fun computeShortFingerprint(publicKeyBase64: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(publicKeyBase64.toByteArray(Charsets.UTF_8))
        val hex = digest.take(6).joinToString("") { "%02X".format(it) }
        return "${hex.substring(0, 4)}-${hex.substring(4, 8)}-${hex.substring(8, 12)}"
    }

    /**
     * Computes a symmetric 6-group Signal-style Safety Code identical on both phones
     * regardless of who initiated the call or pairing.
     */
    fun computeSafetyCode(
        publicKeyA: String,
        publicKeyB: String,
        dtlsFingerprintA: String = "",
        dtlsFingerprintB: String = ""
    ): String {
        val sortedKeys = listOf(publicKeyA, publicKeyB).sorted()
        val sortedDtls = listOf(dtlsFingerprintA, dtlsFingerprintB)
            .filter { it.isNotBlank() }
            .sorted()
        val material = buildString {
            append("PulseCall-SAS-v1|")
            append(sortedKeys.joinToString("|"))
            if (sortedDtls.isNotEmpty()) {
                append("|DTLS|")
                append(sortedDtls.joinToString("|"))
            }
        }
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(Charsets.UTF_8))
        // Produce 6 groups of 5 numeric digits (30 digits total)
        val groups = (0 until 6).map { idx ->
            val offset = idx * 4
            val unsignedInt = ((hash[offset].toInt() and 0xFF) shl 24) or
                ((hash[offset + 1].toInt() and 0xFF) shl 16) or
                ((hash[offset + 2].toInt() and 0xFF) shl 8) or
                (hash[offset + 3].toInt() and 0xFF)
            val positive = unsignedInt.toLong() and 0xFFFFFFFFL
            "%05d".format(positive % 100000L)
        }
        return groups.joinToString(" ")
    }

    /**
     * Extracts the SHA-256 DTLS certificate fingerprint from a WebRTC SDP string.
     * Used to verify and pin the exact 1-to-1 peer transport certificate.
     */
    fun extractDtlsFingerprint(sdp: String): String {
        val regex = Regex("a=fingerprint:sha-256\\s+([0-9A-Fa-f:]+)")
        return regex.find(sdp)?.groupValues?.getOrNull(1)?.uppercase() ?: ""
    }

    /**
     * Produces a privacy-preserving short device hash for NSD discovery announcements
     * without leaking raw identifiers to passive Wi-Fi listeners.
     */
    fun hashDeviceId(deviceId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("pulsecall-device:$deviceId".toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
