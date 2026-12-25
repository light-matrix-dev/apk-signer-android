package com.example

import com.example.domain.model.CompatibilityStatus
import com.example.domain.model.SignatureSchemeSelection
import com.example.engine.identity.KeystoreCryptoManager
import com.example.engine.inspector.ApkCompatibilityChecker
import com.example.engine.inspector.ApkInspector
import com.example.engine.signing.ApksigApkSigningEngine
import org.junit.Assert.assertEquals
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
class CompatibilityCheckerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `D1 compatibility checker detects compatible update, signature mismatch, package mismatch, version downgrade, and unverified`() {
        val crypto = KeystoreCryptoManager(File(tempFolder.root, "compat_keys"))
        val engine = ApksigApkSigningEngine()
        val inspector = ApkInspector(null, engine)

        val idA = crypto.createIdentity("Key A", "CN=KeyA", "key_a", "PassA123".toCharArray(), 20)
        val idB = crypto.createIdentity("Key B", "CN=KeyB", "key_b", "PassB123".toCharArray(), 20)
        val unlockedA = crypto.unlockKeyMaterial(idA, "PassA123".toCharArray())
        val unlockedB = crypto.unlockKeyMaterial(idB, "PassB123".toCharArray())

        fun makeSigned(name: String, pkg: String, vCode: Int, useA: Boolean): File {
            val raw = TestApkFactory.createUnsignedApk(
                File(tempFolder.root, "$name-raw.apk"),
                packageName = pkg,
                versionCode = vCode,
                versionName = "$vCode.0"
            )
            val out = File(tempFolder.root, "$name.apk")
            val unlocked = if (useA) unlockedA else unlockedB
            val alias = if (useA) idA.keyAlias else idB.keyAlias
            assertTrue(
                engine.signApk(
                    raw, out, alias, unlocked.privateKey, unlocked.certificateChain, SignatureSchemeSelection()
                ).success
            )
            return out
        }

        val apkV1KeyA = inspector.inspectApk(makeSigned("v1a", "com.app.one", 1, true))
        val apkV2KeyA = inspector.inspectApk(makeSigned("v2a", "com.app.one", 2, true))
        val apkV2KeyB = inspector.inspectApk(makeSigned("v2b", "com.app.one", 2, false))
        val apkV2OtherPkg = inspector.inspectApk(makeSigned("v2other", "com.app.two", 2, true))
        val apkUnsigned = inspector.inspectApk(
            TestApkFactory.createUnsignedApk(File(tempFolder.root, "unsigned.apk"), "com.app.one", 2)
        )

        val compatible = ApkCompatibilityChecker.compare(apkV1KeyA, apkV2KeyA)
        assertEquals(CompatibilityStatus.COMPATIBLE_FOR_UPDATE, compatible.status)

        val sigMismatch = ApkCompatibilityChecker.compare(apkV1KeyA, apkV2KeyB)
        assertEquals(CompatibilityStatus.INCOMPATIBLE_SIGNATURE, sigMismatch.status)

        val pkgMismatch = ApkCompatibilityChecker.compare(apkV1KeyA, apkV2OtherPkg)
        assertEquals(CompatibilityStatus.PACKAGE_NAME_MISMATCH, pkgMismatch.status)

        val downgrade = ApkCompatibilityChecker.compare(apkV2KeyA, apkV1KeyA)
        assertEquals(CompatibilityStatus.VERSION_CONFLICT, downgrade.status)

        val sameVersion = ApkCompatibilityChecker.compare(apkV1KeyA, apkV1KeyA)
        assertEquals(CompatibilityStatus.VERSION_CONFLICT, sameVersion.status)

        val unverified = ApkCompatibilityChecker.compare(apkV1KeyA, apkUnsigned)
        assertEquals(CompatibilityStatus.UNVERIFIED, unverified.status)
    }
}
