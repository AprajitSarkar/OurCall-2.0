package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.backup.EncryptedBackupManager
import com.example.crypto.LocalVaultCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom

@RunWith(RobolectricTestRunner::class)
class EncryptedBackupCryptoTest {

    @Test
    fun localVault_encryptsAndDecryptsChatTextAndMultiChunkMedia() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val secretMessage = "Top secret OurCall message: meet at 8pm!"

        val stored = LocalVaultCrypto.encryptText(ctx, secretMessage)
        assertTrue(LocalVaultCrypto.isEncryptedText(stored))
        assertFalse(stored.contains("Top secret"))
        assertEquals(secretMessage, LocalVaultCrypto.decryptText(ctx, stored))

        // Multi-chunk streaming encryption (> 2 x 64 KB chunks)
        val rawMedia = ByteArray(180_000).also { SecureRandom().nextBytes(it) }
        val marker = "PLAINTEXT_MARKER_12345".toByteArray(Charsets.UTF_8)
        System.arraycopy(marker, 0, rawMedia, 1024, marker.size)

        val tempFile = File(ctx.filesDir, "test_media_vault.bin")
        LocalVaultCrypto.encryptBytesToLocalFile(ctx, rawMedia, tempFile)
        assertTrue(LocalVaultCrypto.isEncryptedFile(tempFile))

        val rawOnDisk = tempFile.readBytes()
        assertFalse(String(rawOnDisk, Charsets.ISO_8859_1).contains("PLAINTEXT_MARKER_12345"))
        assertEquals(rawMedia.size.toLong(), LocalVaultCrypto.getLocalPlaintextLength(tempFile))

        val decrypted = LocalVaultCrypto.readDecryptedLocalBytes(ctx, tempFile)
        assertArrayEquals(rawMedia, decrypted)
        tempFile.delete()
    }

    @Test
    fun backupCrypto_enforcesPasswordVerificationDeviceLockAndZipAllowlist() {
        val salt = EncryptedBackupManager.generateSalt()
        val password = "MySuperStrongPassword!2026"
        val deviceA = "device-alpha-001"
        val deviceB = "device-beta-002"

        // Portable backup (deviceLocked = false)
        val portableKeys = EncryptedBackupManager.deriveBackupKeys(
            passwordChars = password.toCharArray(),
            salt = salt,
            iterations = 20_000,
            deviceLocked = false,
            deviceId = deviceA
        )
        val verifier = EncryptedBackupManager.buildVerifierToken(portableKeys.verifierKey)
        assertFalse(verifier.contains(password))

        // Correct password on another device succeeds for portable backup
        val otherDeviceKeys = EncryptedBackupManager.deriveBackupKeys(
            passwordChars = password.toCharArray(),
            salt = salt,
            iterations = 20_000,
            deviceLocked = false,
            deviceId = deviceB
        )
        assertTrue(EncryptedBackupManager.verifyPasswordToken(otherDeviceKeys.verifierKey, verifier))

        // Wrong password fails immediately
        val wrongPassKeys = EncryptedBackupManager.deriveBackupKeys(
            passwordChars = "WrongPassword".toCharArray(),
            salt = salt,
            iterations = 20_000,
            deviceLocked = false,
            deviceId = deviceA
        )
        assertFalse(EncryptedBackupManager.verifyPasswordToken(wrongPassKeys.verifierKey, verifier))

        // Device-locked backup (deviceLocked = true)
        val lockedDeviceA = EncryptedBackupManager.deriveBackupKeys(
            passwordChars = password.toCharArray(),
            salt = salt,
            iterations = 20_000,
            deviceLocked = true,
            deviceId = deviceA
        )
        val lockedVerifier = EncryptedBackupManager.buildVerifierToken(lockedDeviceA.verifierKey)
        val lockedDeviceB = EncryptedBackupManager.deriveBackupKeys(
            passwordChars = password.toCharArray(),
            salt = salt,
            iterations = 20_000,
            deviceLocked = true,
            deviceId = deviceB
        )
        assertTrue(EncryptedBackupManager.verifyPasswordToken(lockedDeviceA.verifierKey, lockedVerifier))
        assertFalse(EncryptedBackupManager.verifyPasswordToken(lockedDeviceB.verifierKey, lockedVerifier))

        // Payload encryption round-trip
        val payload = """{"messages":[{"text":"hello encrypted world"}]}""".toByteArray(Charsets.UTF_8)
        val encPayload = EncryptedBackupManager.encryptGcmBytes(portableKeys.payloadKey, payload, "ourcall-backup-payload-v1")
        assertNotEquals(String(payload), String(encPayload, Charsets.ISO_8859_1))
        val decPayload = EncryptedBackupManager.decryptGcmBytes(otherDeviceKeys.payloadKey, encPayload, "ourcall-backup-payload-v1")
        assertArrayEquals(payload, decPayload)

        // Chunked media blob round-trip
        val mediaOut = ByteArrayOutputStream()
        val mediaPlain = "VoiceNoteBytes0123456789".toByteArray(Charsets.UTF_8)
        LocalVaultCrypto.encryptStreamWithKey(
            input = ByteArrayInputStream(mediaPlain),
            output = mediaOut,
            aesKey = portableKeys.mediaKey,
            plaintextLengthHint = mediaPlain.size.toLong(),
            aadPrefix = "backup-blob:000001"
        )
        val mediaDec = ByteArrayOutputStream()
        LocalVaultCrypto.decryptStreamWithKey(
            input = ByteArrayInputStream(mediaOut.toByteArray()),
            output = mediaDec,
            aesKey = otherDeviceKeys.mediaKey,
            aadPrefix = "backup-blob:000001"
        )
        assertArrayEquals(mediaPlain, mediaDec.toByteArray())

        // Strict Zip Slip / Path Traversal allowlist
        assertTrue(EncryptedBackupManager.isAllowedZipEntryName("vault_header.json"))
        assertTrue(EncryptedBackupManager.isAllowedZipEntryName("vault_payload.enc"))
        assertTrue(EncryptedBackupManager.isAllowedZipEntryName("blobs/000001.enc"))
        assertFalse(EncryptedBackupManager.isAllowedZipEntryName("../evil.txt"))
        assertFalse(EncryptedBackupManager.isAllowedZipEntryName("/etc/passwd"))
        assertFalse(EncryptedBackupManager.isAllowedZipEntryName("blobs/../../escape.enc"))
        assertFalse(EncryptedBackupManager.isAllowedZipEntryName("plaintext_messages.json"))

        portableKeys.zeroize()
        otherDeviceKeys.zeroize()
        wrongPassKeys.zeroize()
        lockedDeviceA.zeroize()
        lockedDeviceB.zeroize()
    }
}
