package com.example

import com.example.data.saf.DualOutputManager
import com.example.domain.model.KeyAlgorithmOption
import com.example.domain.model.SignatureSchemeSelection
import com.example.engine.bundle.BundleFormat
import com.example.engine.bundle.SplitBundleSigningEngine
import com.example.engine.bundle.SplitComponentRole
import com.example.engine.detached.DetachedFileSigningEngine
import com.example.engine.identity.KeystoreCryptoManager
import com.example.engine.inspector.ApkInspector
import com.example.engine.pdf.PdfCapabilityStatus
import com.example.engine.pdf.PdfNativeSignatureEngine
import com.example.engine.signing.ApksigApkSigningEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class MultiFormatSigningTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createIdentity(
        manager: KeystoreCryptoManager,
        alias: String = "release_key",
        alg: KeyAlgorithmOption = KeyAlgorithmOption.RSA_2048,
        password: String = "Str0ngPass!"
    ) = manager.createIdentity(
        displayName = "Test Identity $alias",
        subjectDn = "CN=LIGHT SIGN Test, O=Local, C=CN",
        keyAlias = alias,
        password = password.toCharArray(),
        validityYears = 25,
        algorithmOption = alg
    )

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(file.readBytes())
        return md.digest().joinToString("") { "%02X".format(it) }
    }

    // ---- Phase 2: APKS ----

    @Test
    fun apksBundle_nestedSplitsAndMetadata_signsAllConsistentlyAndPreservesOriginal() {
        val crypto = KeystoreCryptoManager(tempFolder.newFolder("ids_apks"))
        val idA = createIdentity(crypto, alias = "old_key")
        val idB = createIdentity(crypto, alias = "new_key")
        val unlockedA = crypto.unlockKeyMaterial(idA, "Str0ngPass!".toCharArray())
        val unlockedB = crypto.unlockKeyMaterial(idB, "Str0ngPass!".toCharArray())

        val engine = ApksigApkSigningEngine()
        val inspector = ApkInspector(context = null, signingEngine = engine)
        val bundleEngine = SplitBundleSigningEngine(engine, inspector, tempFolder.newFolder("bw_apks"))

        val rawBase = TestApkFactory.createUnsignedApk(tempFolder.newFile("b.apk"), "com.demo.split", 12, "1.2.0", 24)
        val rawCfg = TestApkFactory.createUnsignedApk(tempFolder.newFile("c.apk"), "com.demo.split", 12, "1.2.0", 24)
        val rawFeat = TestApkFactory.createUnsignedApk(tempFolder.newFile("f.apk"), "com.demo.split", 12, "1.2.0", 24)

        // Intentionally sign base with idA and leave config unsigned / feat with idA to verify unified re-signing
        val signedBaseOrig = tempFolder.newFile("b_s.apk")
        assertTrue(engine.signApk(rawBase, signedBaseOrig, idA.keyAlias, unlockedA.privateKey, unlockedA.certificateChain, SignatureSchemeSelection(true, true, false), 24).success)

        val tocBytes = "TOC_PB_BINARY_METADATA_12345".toByteArray(StandardCharsets.UTF_8)
        val unknownBytes = "UNKNOWN_CUSTOM_META_KEEP_EXACT".toByteArray(StandardCharsets.UTF_8)

        val sourceApks = File(tempFolder.root, "app.apks")
        ZipOutputStream(sourceApks.outputStream()).use { zos ->
            addFileToZip(zos, "splits/base.apk", signedBaseOrig)
            addFileToZip(zos, "splits/split_config.arm64_v8a.apk", rawCfg)
            addFileToZip(zos, "splits/split_feature_pay.apk", rawFeat)
            addBytesToZip(zos, "toc.pb", tocBytes)
            addBytesToZip(zos, "meta/unknown.dat", unknownBytes)
        }
        val origShaBefore = sha256(sourceApks)

        val inspect = bundleEngine.inspectBundle(sourceApks, "app.apks", BundleFormat.APKS)
        assertTrue(inspect.isValidArchive)
        assertEquals(3, inspect.apkComponents.size)
        assertEquals(2, inspect.preservedEntries.size)
        assertTrue(inspect.apkComponents.any { it.role == SplitComponentRole.BASE })
        assertTrue(inspect.apkComponents.any { it.role == SplitComponentRole.CONFIG })
        assertTrue(inspect.apkComponents.any { it.role == SplitComponentRole.FEATURE })

        val outApks = File(tempFolder.root, "app_signed.apks")
        val report = bundleEngine.signAndVerifyBundle(
            sourceBundleFile = sourceApks,
            sourceDisplayName = "app.apks",
            outputBundleFile = outApks,
            outputDisplayName = "app_signed.apks",
            format = BundleFormat.APKS,
            keyAlias = idB.keyAlias,
            subjectDn = idB.subjectDn,
            expectedSha256Fingerprint = idB.sha256Fingerprint,
            privateKey = unlockedB.privateKey,
            certificateChain = unlockedB.certificateChain,
            schemes = SignatureSchemeSelection(v1Enabled = true, v2Enabled = true, v3Enabled = true)
        )

        assertTrue("APKS sign report failed: ${report.failureDetail}", report.isCompleteSuccess)
        assertTrue(report.allComponentsVerified)
        assertTrue(report.allFingerprintsConsistent)
        assertTrue(report.preservedEntriesIntact)
        assertTrue(report.originalSourceUnchanged)
        assertEquals(origShaBefore, sha256(sourceApks))
        assertEquals(3, report.componentOutcomes.size)
        assertEquals(2, report.preservedEntryCount)

        ZipFile(outApks).use { zip ->
            assertEquals("TOC_PB_BINARY_METADATA_12345", zip.getInputStream(zip.getEntry("toc.pb")).readBytes().toString(StandardCharsets.UTF_8))
            assertEquals("UNKNOWN_CUSTOM_META_KEEP_EXACT", zip.getInputStream(zip.getEntry("meta/unknown.dat")).readBytes().toString(StandardCharsets.UTF_8))
        }
    }

    @Test
    fun apksBundle_packageMismatchAndZipSlip_areRejected() {
        val crypto = KeystoreCryptoManager(tempFolder.newFolder("ids_apks_err"))
        val id = createIdentity(crypto)
        val unlocked = crypto.unlockKeyMaterial(id, "Str0ngPass!".toCharArray())
        val engine = ApksigApkSigningEngine()
        val bundleEngine = SplitBundleSigningEngine(engine, ApkInspector(null, engine), tempFolder.newFolder("bw_err"))

        val apkA = TestApkFactory.createUnsignedApk(tempFolder.newFile("a1.apk"), "com.alpha.app", 1, "1.0", 24)
        val apkB = TestApkFactory.createUnsignedApk(tempFolder.newFile("b1.apk"), "com.beta.app", 1, "1.0", 24)
        val mismatchApks = File(tempFolder.root, "mismatch.apks")
        ZipOutputStream(mismatchApks.outputStream()).use { zos ->
            addFileToZip(zos, "base.apk", apkA)
            addFileToZip(zos, "split_config.en.apk", apkB)
        }
        val report = bundleEngine.signAndVerifyBundle(
            sourceBundleFile = mismatchApks,
            sourceDisplayName = "mismatch.apks",
            outputBundleFile = File(tempFolder.root, "mismatch_signed.apks"),
            outputDisplayName = "mismatch_signed.apks",
            format = BundleFormat.APKS,
            keyAlias = id.keyAlias,
            subjectDn = id.subjectDn,
            expectedSha256Fingerprint = id.sha256Fingerprint,
            privateKey = unlocked.privateKey,
            certificateChain = unlocked.certificateChain,
            schemes = SignatureSchemeSelection(true, true, true)
        )
        assertFalse(report.isCompleteSuccess)
        assertTrue(report.failureDetail.orEmpty().contains("包名不一致"))

        val slipApks = File(tempFolder.root, "slip.apks")
        ZipOutputStream(slipApks.outputStream()).use { zos ->
            addBytesToZip(zos, "../evil.apk", byteArrayOf(1, 2, 3))
        }
        val slipInspect = bundleEngine.inspectBundle(slipApks, "slip.apks", BundleFormat.APKS)
        assertFalse(slipInspect.isValidArchive)
        assertTrue(slipInspect.issues.any { it.startsWith("安全拒绝") })
    }

    // ---- Phase 3: XAPK ----

    @Test
    fun xapkBundle_preservesManifestAndObb_andSignsAllApks() {
        val crypto = KeystoreCryptoManager(tempFolder.newFolder("ids_xapk"))
        val id = createIdentity(crypto, alias = "xapk_key")
        val unlocked = crypto.unlockKeyMaterial(id, "Str0ngPass!".toCharArray())
        val engine = ApksigApkSigningEngine()
        val bundleEngine = SplitBundleSigningEngine(engine, ApkInspector(null, engine), tempFolder.newFolder("bw_xapk"))

        val baseApk = TestApkFactory.createUnsignedApk(tempFolder.newFile("xb.apk"), "com.demo.game", 5, "2.0.0", 24)
        val langApk = TestApkFactory.createUnsignedApk(tempFolder.newFile("xl.apk"), "com.demo.game", 5, "2.0.0", 24)
        val obbPayload = ByteArray(4096) { (it * 31 % 251).toByte() }
        val iconPayload = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val manifestJson = """
            {
              "xapk_version": 2,
              "package_name": "com.demo.game",
              "name": "Demo Game",
              "version_code": "5",
              "version_name": "2.0.0",
              "split_apks": [
                {"file": "com.demo.game.apk", "id": "base"},
                {"file": "config.en.apk", "id": "config.en"}
              ],
              "expansions": [
                {"file": "Android/obb/com.demo.game/main.5.com.demo.game.obb", "install_location": "EXTERNAL_STORAGE", "install_path": "Android/obb/com.demo.game/main.5.com.demo.game.obb"}
              ]
            }
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val srcXapk = File(tempFolder.root, "game.xapk")
        ZipOutputStream(srcXapk.outputStream()).use { zos ->
            addBytesToZip(zos, "manifest.json", manifestJson)
            addBytesToZip(zos, "icon.png", iconPayload)
            addFileToZip(zos, "com.demo.game.apk", baseApk)
            addFileToZip(zos, "config.en.apk", langApk)
            addBytesToZip(zos, "Android/obb/com.demo.game/main.5.com.demo.game.obb", obbPayload)
        }
        val origSha = sha256(srcXapk)

        assertEquals(BundleFormat.XAPK, bundleEngine.detectFormat(srcXapk, "game.xapk"))
        val outXapk = File(tempFolder.root, "game_signed.xapk")
        val report = bundleEngine.signAndVerifyBundle(
            sourceBundleFile = srcXapk,
            sourceDisplayName = "game.xapk",
            outputBundleFile = outXapk,
            outputDisplayName = "game_signed.xapk",
            format = BundleFormat.XAPK,
            keyAlias = id.keyAlias,
            subjectDn = id.subjectDn,
            expectedSha256Fingerprint = id.sha256Fingerprint,
            privateKey = unlocked.privateKey,
            certificateChain = unlocked.certificateChain,
            schemes = SignatureSchemeSelection(true, true, true)
        )

        assertTrue("XAPK sign failed: ${report.failureDetail}", report.isCompleteSuccess)
        assertTrue(report.allComponentsVerified)
        assertTrue(report.allFingerprintsConsistent)
        assertTrue(report.preservedEntriesIntact)
        assertEquals(origSha, sha256(srcXapk))
        assertEquals(3, report.preservedEntryCount) // manifest.json, icon.png, .obb

        ZipFile(outXapk).use { zip ->
            val outObb = zip.getInputStream(zip.getEntry("Android/obb/com.demo.game/main.5.com.demo.game.obb")).readBytes()
            assertTrue(obbPayload.contentEquals(outObb))
            val outIcon = zip.getInputStream(zip.getEntry("icon.png")).readBytes()
            assertTrue(iconPayload.contentEquals(outIcon))
        }
    }

    // ---- Phase 4: Detached .sig ----

    @Test
    fun detachedFiles_allFormats_signVerifyAndDetectTamper() {
        val crypto = KeystoreCryptoManager(tempFolder.newFolder("ids_det"))
        val rsaId = createIdentity(crypto, alias = "rsa_det", alg = KeyAlgorithmOption.RSA_2048)
        val ecId = createIdentity(crypto, alias = "ec_det", alg = KeyAlgorithmOption.EC_P256)
        val rsaMat = crypto.unlockKeyMaterial(rsaId, "Str0ngPass!".toCharArray())
        val ecMat = crypto.unlockKeyMaterial(ecId, "Str0ngPass!".toCharArray())
        val det = DetachedFileSigningEngine()

        val zipFile = File(tempFolder.root, "archive.zip")
        ZipOutputStream(zipFile.outputStream()).use { zos ->
            addBytesToZip(zos, "hello.txt", "zip content".toByteArray(StandardCharsets.UTF_8))
        }

        val samples = listOf(
            File(tempFolder.root, "document.txt").apply { writeText("Hello LIGHT SIGN 中文内容") },
            File(tempFolder.root, "notes.md").apply { writeText("# Title\n- item 1") },
            File(tempFolder.root, "config.json").apply { writeText("""{"offline":true}""") },
            File(tempFolder.root, "data.xml").apply { writeText("<root><ok>true</ok></root>") },
            zipFile
        )

        samples.forEachIndexed { idx, file ->
            val origSha = sha256(file)
            val useEc = idx % 2 == 1
            val mat = if (useEc) ecMat else rsaMat
            val id = if (useEc) ecId else rsaId
            val sigFile = File(tempFolder.root, "${file.name}.sig")

            val sOut = det.signFile(file, file.name, id.keyAlias, mat.privateKey, mat.certificateChain.first(), sigFile)
            assertTrue("Sign failed for ${file.name}: ${sOut.errorMessage}", sOut.success)
            assertEquals(origSha, sha256(file))

            val vOk = det.verifyDetachedSignature(file, sigFile, file.name)
            assertTrue("Verify failed for ${file.name}: ${vOk.message}", vOk.isValid)

            // Tamper 1 byte on a copy
            val tampered = File(tempFolder.root, "tampered_${file.name}")
            val bytes = file.readBytes()
            bytes[bytes.lastIndex] = (bytes[bytes.lastIndex].toInt() xor 0x01).toByte()
            tampered.writeBytes(bytes)

            val vFail = det.verifyDetachedSignature(tampered, sigFile, file.name)
            assertFalse("Tampered file MUST fail verification: ${file.name}", vFail.isValid)
        }

        // PDF MUST be rejected from detached .sig
        val fakePdf = File(tempFolder.root, "doc.pdf").apply { writeText("%PDF-1.4\n") }
        val rejected = det.signFile(fakePdf, "doc.pdf", rsaId.keyAlias, rsaMat.privateKey, rsaMat.certificateChain.first(), File(tempFolder.root, "doc.pdf.sig"))
        assertFalse(rejected.success)
        assertTrue(rejected.errorMessage.orEmpty().contains("PDF 原生签名"))
    }

    // ---- Phase 5: PDF Native Signature ----

    @Test
    fun pdfNativeSignature_classicXref_signsVerifiesAndDetectsTamper() {
        val crypto = KeystoreCryptoManager(tempFolder.newFolder("ids_pdf"))
        val id = createIdentity(crypto, alias = "pdf_signer")
        val unlocked = crypto.unlockKeyMaterial(id, "Str0ngPass!".toCharArray())
        val pdfEngine = PdfNativeSignatureEngine()

        val classicPdf = File(tempFolder.root, "classic.pdf")
        classicPdf.writeBytes(buildMinimalClassicPdf())

        val inspection = pdfEngine.inspectPdf(classicPdf, "classic.pdf")
        assertEquals(PdfCapabilityStatus.CLASSIC_XREF_SUPPORTED, inspection.capability)

        val signedPdf = File(tempFolder.root, "classic_signed.pdf")
        val signOut = pdfEngine.signClassicPdf(
            inputPdf = classicPdf,
            outputPdf = signedPdf,
            outputDisplayName = "classic_signed.pdf",
            keyAlias = id.keyAlias,
            privateKey = unlocked.privateKey,
            certificateChain = unlocked.certificateChain
        )
        assertTrue("PDF sign failed: ${signOut.errorMessage}", signOut.success)
        assertTrue(signedPdf.length() > classicPdf.length())

        val verifyOk = pdfEngine.verifyPdfSignature(signedPdf)
        assertTrue("PDF CMS verify failed: ${verifyOk.message}", verifyOk.isValid)
        assertTrue(verifyOk.byteRangeCoverAll)
        assertEquals("adbe.pkcs7.detached", verifyOk.subFilter)

        // Tamper 1 byte in document body -> CMS verify MUST fail
        val tamperedPdf = File(tempFolder.root, "classic_tampered.pdf")
        val tBytes = signedPdf.readBytes()
        val markerIdx = String(tBytes, StandardCharsets.ISO_8859_1).indexOf("LIGHT SIGN")
        assertTrue(markerIdx > 0)
        tBytes[markerIdx] = 'X'.code.toByte()
        tamperedPdf.writeBytes(tBytes)

        val verifyFail = pdfEngine.verifyPdfSignature(tamperedPdf)
        assertFalse("Tampered PDF must fail verification", verifyFail.isValid)
    }

    @Test
    fun pdfNativeSignature_encryptedAndXrefStream_areHonestlyRejected() {
        val crypto = KeystoreCryptoManager(tempFolder.newFolder("ids_pdf_rej"))
        val id = createIdentity(crypto)
        val unlocked = crypto.unlockKeyMaterial(id, "Str0ngPass!".toCharArray())
        val pdfEngine = PdfNativeSignatureEngine()

        val encPdf = File(tempFolder.root, "encrypted.pdf").apply {
            writeText("%PDF-1.4\n1 0 obj\n<< /Encrypt 2 0 R >>\nendobj\nxref\n0 1\n0000000000 65535 f \ntrailer\n<< /Size 1 /Encrypt 2 0 R >>\nstartxref\n0\n%%EOF\n")
        }
        assertEquals(PdfCapabilityStatus.UNSUPPORTED_ENCRYPTED, pdfEngine.inspectPdf(encPdf).capability)
        val encOut = pdfEngine.signClassicPdf(encPdf, File(tempFolder.root, "enc_out.pdf"), "enc_out.pdf", id.keyAlias, unlocked.privateKey, unlocked.certificateChain)
        assertFalse(encOut.success)
        assertTrue(encOut.isUnsupportedFormat)

        val streamPdf = File(tempFolder.root, "modern.pdf").apply {
            writeText("%PDF-1.7\n1 0 obj\n<< /Type /XRef /Size 2 >>\nstream\n...\nendstream\nendobj\nstartxref\n9\n%%EOF\n")
        }
        assertEquals(PdfCapabilityStatus.UNSUPPORTED_XREF_STREAM, pdfEngine.inspectPdf(streamPdf).capability)
        val streamOut = pdfEngine.signClassicPdf(streamPdf, File(tempFolder.root, "mod_out.pdf"), "mod_out.pdf", id.keyAlias, unlocked.privateKey, unlocked.certificateChain)
        assertFalse(streamOut.success)
        assertTrue(streamOut.isUnsupportedFormat)
    }

    // ---- Phase 7: Dual Output A/B Naming & Conflict Rules ----

    @Test
    fun dualOutputNaming_andCollisionResolution_followSpec() {
        assertEquals("app_signed.apk", DualOutputManager.buildApkSpec("app.apk").formalFileName)
        assertEquals("app_signed.apk.bak", DualOutputManager.buildApkSpec("app.apk").backupFileName)
        assertEquals("split_signed.apks", DualOutputManager.buildApksSpec("split.apks").formalFileName)
        assertEquals("game_signed.xapk", DualOutputManager.buildXapkSpec("game.xapk").formalFileName)
        assertEquals("document.txt.sig", DualOutputManager.buildDetachedSigSpec("document.txt").formalFileName)
        assertEquals("document.txt.sig.bak", DualOutputManager.buildDetachedSigSpec("document.txt").backupFileName)
        assertEquals("report_signed.pdf", DualOutputManager.buildPdfSpec("report.pdf").formalFileName)

        assertEquals(
            "app_signed_1.apk",
            DualOutputManager.resolveNonCollidingFileName("app_signed.apk", setOf("app_signed.apk"))
        )
        assertEquals(
            "app_signed_2.apk.bak",
            DualOutputManager.resolveNonCollidingFileName(
                "app_signed.apk.bak",
                setOf("app_signed.apk.bak", "app_signed_1.apk.bak")
            )
        )
        assertEquals(
            "document.txt_1.sig",
            DualOutputManager.resolveNonCollidingFileName("document.txt.sig", setOf("document.txt.sig"))
        )
    }

    private fun addFileToZip(zos: ZipOutputStream, entryName: String, file: File) {
        addBytesToZip(zos, entryName, file.readBytes())
    }

    private fun addBytesToZip(zos: ZipOutputStream, entryName: String, bytes: ByteArray) {
        zos.putNextEntry(ZipEntry(entryName))
        zos.write(bytes)
        zos.closeEntry()
    }

    private fun buildMinimalClassicPdf(): ByteArray {
        val baos = ByteArrayOutputStream()
        val offsets = mutableListOf<Int>()
        fun write(s: String) = baos.write(s.toByteArray(StandardCharsets.ISO_8859_1))

        write("%PDF-1.4\n")
        offsets.add(baos.size())
        write("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

        offsets.add(baos.size())
        write("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n")

        offsets.add(baos.size())
        write("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R >>\nendobj\n")

        val streamBody = "BT /F1 12 Tf 72 720 Td (LIGHT SIGN Classic PDF Test) Tj ET"
        offsets.add(baos.size())
        write("4 0 obj\n<< /Length ${streamBody.length} >>\nstream\n$streamBody\nendstream\nendobj\n")

        val xrefOffset = baos.size()
        write("xref\n0 ${offsets.size + 1}\n")
        write("0000000000 65535 f \n")
        offsets.forEach { off ->
            write(String.format("%010d 00000 n \n", off))
        }
        write("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
        return baos.toByteArray()
    }
}
