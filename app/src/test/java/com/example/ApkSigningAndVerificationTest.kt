package com.example

import com.example.domain.model.KeyAlgorithmOption
import com.example.domain.model.SignatureSchemeSelection
import com.example.engine.identity.CertificateFingerprintUtil
import com.example.engine.identity.KeystoreCryptoManager
import com.example.engine.inspector.ApkInspector
import com.example.engine.signing.ApksigApkSigningEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ApkSigningAndVerificationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `B1 sign real APK with generated identity, preserve original, and verify output fingerprint`() {
        val cryptoManager = KeystoreCryptoManager(File(tempFolder.root, "keys"))
        val signingEngine = ApksigApkSigningEngine()
        val inspector = ApkInspector(null, signingEngine)

        val identity = cryptoManager.createIdentity(
            displayName = "Signer A",
            subjectDn = "CN=Signer A",
            keyAlias = "signer_a",
            password = "SignPass123!".toCharArray(),
            validityYears = 25,
            algorithmOption = KeyAlgorithmOption.RSA_2048
        )
        val unlocked = cryptoManager.unlockKeyMaterial(identity, "SignPass123!".toCharArray())

        val originalApk = TestApkFactory.createUnsignedApk(
            targetFile = File(tempFolder.root, "unsigned.apk"),
            packageName = "com.lightsign.demo",
            versionCode = 1,
            versionName = "1.0.0",
            minSdkVersion = 24
        )
        val originalHash = CertificateFingerprintUtil.sha256RawHex(originalApk.readBytes())

        val signedApk = File(tempFolder.root, "signed.apk")
        val signOutcome = signingEngine.signApk(
            inputApk = originalApk,
            outputApk = signedApk,
            keyAlias = identity.keyAlias,
            privateKey = unlocked.privateKey,
            certificateChain = unlocked.certificateChain,
            schemes = SignatureSchemeSelection(v1Enabled = true, v2Enabled = true, v3Enabled = true)
        )

        assertTrue("Signing failed: ${signOutcome.errorMessage}", signOutcome.success)
        assertTrue(signedApk.exists())
        // Original APK is untouched
        assertEquals(originalHash, CertificateFingerprintUtil.sha256RawHex(originalApk.readBytes()))
        // Output APK differs from original
        assertNotEquals(originalHash, CertificateFingerprintUtil.sha256RawHex(signedApk.readBytes()))

        // Verify signed APK
        val verified = inspector.inspectAndVerify(signedApk, "signed.apk")
        assertTrue("Verification failed: ${verified.errors}", verified.isVerified)
        assertTrue(verified.schemesDetected.contains("v2"))
        assertTrue(verified.schemesDetected.contains("v3"))
        assertEquals(identity.sha256Fingerprint, verified.certificates.first().sha256Fingerprint)
        assertEquals("com.lightsign.demo", verified.packageInfo?.packageName)
        assertEquals(1L, verified.packageInfo?.versionCode)
    }

    @Test
    fun `C1 detect tampered signed APK and reject invalid or malformed APK formats`() {
        val cryptoManager = KeystoreCryptoManager(File(tempFolder.root, "keys_c"))
        val signingEngine = ApksigApkSigningEngine()
        val inspector = ApkInspector(null, signingEngine)

        val identity = cryptoManager.createIdentity(
            displayName = "TamperTest",
            subjectDn = "CN=TamperTest",
            keyAlias = "tamper",
            password = "Pass1234!".toCharArray(),
            validityYears = 10
        )
        val unlocked = cryptoManager.unlockKeyMaterial(identity, "Pass1234!".toCharArray())

        val input = TestApkFactory.createUnsignedApk(File(tempFolder.root, "base.apk"))
        val signed = File(tempFolder.root, "base-signed.apk")
        assertTrue(
            signingEngine.signApk(
                inputApk = input,
                outputApk = signed,
                keyAlias = identity.keyAlias,
                privateKey = unlocked.privateKey,
                certificateChain = unlocked.certificateChain,
                schemes = SignatureSchemeSelection(v1Enabled = true, v2Enabled = true, v3Enabled = true)
            ).success
        )

        // Tamper with payload by rewriting a ZIP entry while keeping META-INF signature files
        val tampered = File(tempFolder.root, "tampered.apk")
        ZipFile(signed).use { srcZip ->
            ZipOutputStream(tampered.outputStream()).use { zos ->
                val entries = srcZip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    zos.putNextEntry(ZipEntry(entry.name))
                    if (entry.name == "assets/info.txt") {
                        zos.write("TAMPERED_PAYLOAD".toByteArray())
                    } else {
                        srcZip.getInputStream(entry).use { it.copyTo(zos) }
                    }
                    zos.closeEntry()
                }
            }
        }

        val tamperedVerify = inspector.inspectAndVerify(tampered, "tampered.apk")
        assertFalse("Tampered APK must NOT verify", tamperedVerify.isVerified)
        assertTrue(tamperedVerify.errors.isNotEmpty())

        // Malformed / non-APK file
        val garbage = File(tempFolder.root, "not_an_apk.apk").apply {
            writeText("not a valid zip archive at all")
        }
        val garbageVerify = inspector.inspectAndVerify(garbage, "not_an_apk.apk")
        assertFalse(garbageVerify.isVerified)
        assertTrue(garbageVerify.errors.isNotEmpty())

        // Overwrite protection check
        val overwriteAttempt = signingEngine.signApk(
            inputApk = input,
            outputApk = input,
            keyAlias = identity.keyAlias,
            privateKey = unlocked.privateKey,
            certificateChain = unlocked.certificateChain,
            schemes = SignatureSchemeSelection()
        )
        assertFalse("Engine must refuse to overwrite original APK", overwriteAttempt.success)
    }

    @Test
    fun `B2 inspect and re-sign real compiled Android APK when present`() {
        val realApk = File("build/outputs/apk/debug/app-debug.apk")
        if (!realApk.exists()) return

        val cryptoManager = KeystoreCryptoManager(File(tempFolder.root, "real_keys"))
        val signingEngine = ApksigApkSigningEngine()
        val inspector = ApkInspector(null, signingEngine)

        val inspectedOriginal = inspector.inspectApk(realApk, "app-debug.apk")
        assertEquals("com.aistudio.lightsign.kxzpmr", inspectedOriginal.packageName)
        assertEquals(1L, inspectedOriginal.versionCode)
        assertEquals("1.0", inspectedOriginal.versionName)
        assertEquals(24, inspectedOriginal.minSdkVersion)
        assertTrue(inspectedOriginal.isSignatureValid)

        val newIdentity = cryptoManager.createIdentity(
            displayName = "ReSign Release",
            subjectDn = "CN=LightSign ReSign",
            keyAlias = "resign",
            password = "ReSignPwd!2026".toCharArray(),
            validityYears = 25
        )
        val unlocked = cryptoManager.unlockKeyMaterial(newIdentity, "ReSignPwd!2026".toCharArray())
        val resignedOut = File(tempFolder.root, "app-resigned.apk")

        val outcome = signingEngine.signApk(
            inputApk = realApk,
            outputApk = resignedOut,
            keyAlias = newIdentity.keyAlias,
            privateKey = unlocked.privateKey,
            certificateChain = unlocked.certificateChain,
            schemes = SignatureSchemeSelection(v1Enabled = true, v2Enabled = true, v3Enabled = true),
            minSdkVersionOverride = inspectedOriginal.minSdkVersion
        )
        assertTrue("Re-signing failed: ${outcome.errorMessage}", outcome.success)

        val verifiedResigned = inspector.inspectAndVerify(resignedOut, "app-resigned.apk")
        assertTrue("Re-signed APK verification failed: ${verifiedResigned.errors}", verifiedResigned.isVerified)
        assertEquals(newIdentity.sha256Fingerprint, verifiedResigned.certificates.first().sha256Fingerprint)
        assertTrue(
            "Expected v2 and v3 schemes, got: ${verifiedResigned.schemesDetected}",
            verifiedResigned.schemesDetected.containsAll(listOf("v2", "v3"))
        )
    }
}
