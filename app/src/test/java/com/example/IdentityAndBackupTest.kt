package com.example

import com.example.domain.model.KeyAlgorithmOption
import com.example.engine.identity.CertificateFingerprintUtil
import com.example.engine.identity.KeystoreCryptoManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IdentityAndBackupTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `A1 generate RSA identity, verify certificate and SHA-256 fingerprint`() {
        val manager = KeystoreCryptoManager(File(tempFolder.root, "ids1"))
        val identity = manager.createIdentity(
            displayName = "Release Identity",
            subjectDn = "CN=LightSign Release, O=LightSign, C=US",
            keyAlias = "release_key",
            password = "StrongPassword123".toCharArray(),
            validityYears = 25,
            algorithmOption = KeyAlgorithmOption.RSA_2048
        )

        assertEquals("PKCS12", identity.keystoreFormat)
        assertEquals("release_key", identity.keyAlias)
        assertTrue(identity.sha256Fingerprint.matches(Regex("^([0-9A-F]{2}:){31}[0-9A-F]{2}$")))

        val cert = manager.decodePublicCertificate(identity.publicCertDerBase64)
        assertNotNull(cert)
        assertEquals(identity.sha256Fingerprint, CertificateFingerprintUtil.sha256Fingerprint(cert!!))

        val unlocked = manager.unlockKeyMaterial(identity, "StrongPassword123".toCharArray())
        assertEquals("RSA", unlocked.privateKey.algorithm)
        assertEquals(identity.sha256Fingerprint, CertificateFingerprintUtil.sha256Fingerprint(unlocked.certificateChain.first()))
    }

    @Test
    fun `A2 export encrypted AES-256-GCM backup and restore with matching fingerprint`() {
        val sourceDir = File(tempFolder.root, "device_a")
        val targetDir = File(tempFolder.root, "device_b")
        val sourceManager = KeystoreCryptoManager(sourceDir)
        val targetManager = KeystoreCryptoManager(targetDir)

        val original = sourceManager.createIdentity(
            displayName = "ECDSA Identity",
            subjectDn = "CN=AppSigner EC, O=Security, C=US",
            keyAlias = "ec_release",
            password = "IdentityPwd!99".toCharArray(),
            validityYears = 10,
            algorithmOption = KeyAlgorithmOption.EC_P256
        )

        val backupBytes = sourceManager.exportEncryptedBackup(
            identity = original,
            identityPassword = "IdentityPwd!99".toCharArray(),
            backupPassword = "BackupVault#2026".toCharArray()
        )
        val backupText = String(backupBytes)
        assertTrue(backupText.contains("LIGHT_SIGN_ENCRYPTED_BACKUP"))
        assertFalse(backupText.contains("IdentityPwd!99"))
        assertFalse(backupText.contains("BackupVault#2026"))

        // Wrong backup password must fail authenticated decryption
        var wrongPasswordFailed = false
        try {
            targetManager.restoreFromBackupOrKeystore(backupBytes, "WrongPassword".toCharArray())
        } catch (_: Exception) {
            wrongPasswordFailed = true
        }
        assertTrue("Wrong password must fail backup restore", wrongPasswordFailed)

        // Correct password restores exact certificate fingerprint and usable private key
        val restored = targetManager.restoreFromBackupOrKeystore(
            rawBytes = backupBytes,
            password = "BackupVault#2026".toCharArray()
        )
        assertEquals(original.sha256Fingerprint, restored.sha256Fingerprint)
        assertEquals(original.keyAlias, restored.keyAlias)

        val unlockedRestored = targetManager.unlockKeyMaterial(restored, "BackupVault#2026".toCharArray())
        assertEquals(
            original.sha256Fingerprint,
            CertificateFingerprintUtil.sha256Fingerprint(unlockedRestored.certificateChain.first())
        )
    }
}
