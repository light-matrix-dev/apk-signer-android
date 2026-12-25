package com.example.engine.pdf

import com.example.domain.model.ApkSigningResult
import com.example.engine.identity.CertificateFingerprintUtil
import org.bouncycastle.cert.jcajce.JcaCertStore
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cms.CMSProcessableByteArray
import org.bouncycastle.cms.CMSSignedData
import org.bouncycastle.cms.CMSSignedDataGenerator
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder
import org.bouncycastle.util.encoders.Hex
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class PdfCapabilityStatus(val label: String) {
    CLASSIC_XREF_SUPPORTED("支持原生签章（经典 ASCII xref）"),
    UNSUPPORTED_XREF_STREAM("暂不支持（PDF 1.5+ 压缩交叉引用流 / ObjStm）"),
    UNSUPPORTED_ENCRYPTED("暂不支持（已加密 PDF）"),
    INVALID_PDF("无效的 PDF 文件")
}

data class PdfInspectionReport(
    val fileName: String,
    val fileSizeBytes: Long,
    val pdfVersion: String?,
    val isEncrypted: Boolean,
    val hasClassicXref: Boolean,
    val hasXrefStream: Boolean,
    val existingSignatureCount: Int,
    val capability: PdfCapabilityStatus,
    val assessmentMessage: String
)

data class PdfSignOutcome(
    val success: Boolean,
    val outputFileName: String? = null,
    val outputSizeBytes: Long = 0L,
    val standard: String = "ISO 32000-1 / adbe.pkcs7.detached",
    val signerAlias: String? = null,
    val signerCommonName: String? = null,
    val signerSha256Fingerprint: String? = null,
    val isUnsupportedFormat: Boolean = false,
    val errorMessage: String? = null,
    val exceptionType: String? = null
)

data class PdfVerifyOutcome(
    val isValid: Boolean,
    val hasNativeSignature: Boolean,
    val byteRangeCoverAll: Boolean,
    val signerSubjectDn: String?,
    val signerSha256Fingerprint: String?,
    val subFilter: String?,
    val message: String
)

/**
 * Honest ISO 32000-1 native PDF signature evaluator, signer, and verifier.
 *
 * - Supports unencrypted classic ASCII-xref PDFs via incremental update + detached PKCS#7/CMS
 *   (`/Filter /Adobe.PPKLite`, `/SubFilter /adbe.pkcs7.detached`, `/ByteRange`, `/Contents`).
 * - Explicitly REFUSES encrypted PDFs and PDF 1.5+ compressed `/Type /XRef` / `/Type /ObjStm`
 *   files rather than corrupting them or faking a PDF signature with a `.sig` sidecar.
 */
class PdfNativeSignatureEngine {
    private val bcProvider = BouncyCastleProvider()

    fun inspectPdf(pdfFile: File, displayName: String = pdfFile.name): PdfInspectionReport {
        if (!pdfFile.exists() || !pdfFile.isFile || pdfFile.length() < 8L) {
            return PdfInspectionReport(
                fileName = displayName,
                fileSizeBytes = pdfFile.length().coerceAtLeast(0L),
                pdfVersion = null,
                isEncrypted = false,
                hasClassicXref = false,
                hasXrefStream = false,
                existingSignatureCount = 0,
                capability = PdfCapabilityStatus.INVALID_PDF,
                assessmentMessage = "文件不存在、为空或过小，不是有效的 PDF 文档。"
            )
        }

        val bytes = pdfFile.readBytes()
        val latin = String(bytes, StandardCharsets.ISO_8859_1)
        val headerMatch = Regex("^%PDF-(\\d+\\.\\d+)").find(latin)
            ?: return PdfInspectionReport(
                fileName = displayName,
                fileSizeBytes = bytes.size.toLong(),
                pdfVersion = null,
                isEncrypted = false,
                hasClassicXref = false,
                hasXrefStream = false,
                existingSignatureCount = 0,
                capability = PdfCapabilityStatus.INVALID_PDF,
                assessmentMessage = "缺少 %PDF- 文件头标识，无法识别为 PDF 文档。"
            )

        val version = headerMatch.groupValues[1]
        val isEncrypted = Regex("/Encrypt\\b").containsMatchIn(latin)
        val hasClassicXref = Regex("(?:^|[\\r\\n])xref\\s*[\\r\\n]").containsMatchIn(latin)
        val hasXrefStream = Regex("/Type\\s*/XRef\\b").containsMatchIn(latin)
        val sigCount = Regex("/Type\\s*/Sig\\b").findAll(latin).count()

        val (capability, message) = when {
            isEncrypted -> PdfCapabilityStatus.UNSUPPORTED_ENCRYPTED to
                "检测到 /Encrypt 加密字典。当前离线轻量化引擎未内置完整 PDF 解密器，请先解除 PDF 密码保护后再签章；绝不会用 .sig 伪装 PDF 原生签名。"
            hasXrefStream -> PdfCapabilityStatus.UNSUPPORTED_XREF_STREAM to
                "检测到 PDF 1.5+ 压缩交叉引用流 (/Type /XRef)。为避免破坏对象流，当前内置引擎仅支持经典 ASCII xref 增量签章；完整支持现代 PDF 需要接入 pdfbox-android 或 iText 等专用 PDF 排版解析库。"
            !hasClassicXref -> PdfCapabilityStatus.INVALID_PDF to
                "未找到标准的 ASCII xref 交叉引用表，无法安全执行增量更新签章。"
            else -> PdfCapabilityStatus.CLASSIC_XREF_SUPPORTED to
                "该 PDF 为未加密经典 ASCII xref 结构，支持写入符合 ISO 32000-1 标准的原生分离式 CMS 数字签名 (/SubFilter /adbe.pkcs7.detached)。"
        }

        return PdfInspectionReport(
            fileName = displayName,
            fileSizeBytes = bytes.size.toLong(),
            pdfVersion = version,
            isEncrypted = isEncrypted,
            hasClassicXref = hasClassicXref,
            hasXrefStream = hasXrefStream,
            existingSignatureCount = sigCount,
            capability = capability,
            assessmentMessage = message
        )
    }

    fun signClassicPdf(
        inputPdf: File,
        outputPdf: File,
        outputDisplayName: String,
        keyAlias: String,
        privateKey: PrivateKey,
        certificateChain: List<X509Certificate>,
        reason: String = "Signed locally with LIGHT SIGN"
    ): PdfSignOutcome {
        val inspection = inspectPdf(inputPdf, inputPdf.name)
        val signerCert = certificateChain.firstOrNull()
            ?: return PdfSignOutcome(
                success = false,
                errorMessage = "缺少用于 PDF 签章的 X.509 证书。",
                exceptionType = "IllegalStateException"
            )
        val signerCn = ApkSigningResult.extractCommonName(signerCert.subjectX500Principal.name)
        val signerFp = CertificateFingerprintUtil.sha256Fingerprint(signerCert)

        if (inspection.capability != PdfCapabilityStatus.CLASSIC_XREF_SUPPORTED) {
            return PdfSignOutcome(
                success = false,
                signerAlias = keyAlias,
                signerCommonName = signerCn,
                signerSha256Fingerprint = signerFp,
                isUnsupportedFormat = inspection.capability != PdfCapabilityStatus.INVALID_PDF,
                errorMessage = inspection.assessmentMessage,
                exceptionType = "UnsupportedPdfStructureException"
            )
        }
        if (inputPdf.canonicalPath == outputPdf.canonicalPath) {
            return PdfSignOutcome(
                success = false,
                errorMessage = "禁止覆盖原始 PDF 文件。",
                exceptionType = "IllegalArgumentException"
            )
        }

        return try {
            val origBytes = inputPdf.readBytes()
            val latin = String(origBytes, StandardCharsets.ISO_8859_1)

            val prevStartXref = parseLastStartXref(latin)
                ?: throw IllegalStateException("无法解析 PDF startxref 偏移量。")
            val trailerDict = parseLastTrailerDict(latin)
                ?: throw IllegalStateException("无法解析 PDF trailer 字典。")
            val prevSize = Regex("/Size\\s+(\\d+)").find(trailerDict)?.groupValues?.get(1)?.toIntOrNull()
                ?: throw IllegalStateException("trailer 缺少 /Size。")
            val rootObjNum = Regex("/Root\\s+(\\d+)\\s+0\\s+R").find(trailerDict)?.groupValues?.get(1)?.toIntOrNull()
                ?: throw IllegalStateException("trailer 缺少 /Root 引用。")

            val rootDict = extractObjectDict(latin, rootObjNum)
                ?: throw IllegalStateException("无法读取 Catalog 对象 $rootObjNum 0 obj。")
            val pagesObjNum = Regex("/Pages\\s+(\\d+)\\s+0\\s+R").find(rootDict)?.groupValues?.get(1)?.toIntOrNull()
                ?: throw IllegalStateException("Catalog 缺少 /Pages 引用。")
            val firstPageObjNum = findFirstPageObjNum(latin, pagesObjNum)
                ?: throw IllegalStateException("未在 /Pages 树中找到可挂接签章域的页面对象。")
            val pageDict = extractObjectDict(latin, firstPageObjNum)
                ?: throw IllegalStateException("无法读取页面对象 $firstPageObjNum 0 obj。")

            // Allocate new object numbers for incremental update
            val sigObjNum = prevSize
            val widgetObjNum = prevSize + 1
            val newSize = prevSize + 2

            val sigFieldName = "LightSignSig${inspection.existingSignatureCount + 1}"
            val updatedRootDict = attachAcroFormField(rootDict, widgetObjNum)
            val updatedPageDict = attachPageAnnotation(pageDict, widgetObjNum)

            val baos = ByteArrayOutputStream()
            baos.write(origBytes)
            // Ensure leading newline before incremental objects
            if (origBytes.isNotEmpty() && origBytes.last() != '\n'.code.toByte()) {
                baos.write("\n".toByteArray(StandardCharsets.ISO_8859_1))
            }

            val offsets = sortedMapOf<Int, Int>()

            // Updated /Root object
            offsets[rootObjNum] = baos.size()
            baos.write("$rootObjNum 0 obj\n$updatedRootDict\nendobj\n".toByteArray(StandardCharsets.ISO_8859_1))

            // Updated /Page object
            offsets[firstPageObjNum] = baos.size()
            baos.write("$firstPageObjNum 0 obj\n$updatedPageDict\nendobj\n".toByteArray(StandardCharsets.ISO_8859_1))

            // Signature Dictionary object with fixed-width /ByteRange and /Contents placeholders
            val pdfDate = formatPdfDate(System.currentTimeMillis())
            val safeName = sanitizePdfLiteral(signerCn)
            val safeReason = sanitizePdfLiteral(reason)
            val contentsPlaceholder = "0".repeat(SIGNATURE_CONTENTS_HEX_LENGTH)

            offsets[sigObjNum] = baos.size()
            val sigHeader = "$sigObjNum 0 obj\n<< /Type /Sig /Filter /Adobe.PPKLite /SubFilter /adbe.pkcs7.detached " +
                "/M ($pdfDate) /Name ($safeName) /Reason ($safeReason) /ByteRange "
            baos.write(sigHeader.toByteArray(StandardCharsets.ISO_8859_1))
            val byteRangeOffset = baos.size()
            val byteRangePlaceholder = "[0000000000 0000000000 0000000000 0000000000]"
            baos.write(byteRangePlaceholder.toByteArray(StandardCharsets.ISO_8859_1))
            baos.write(" /Contents <".toByteArray(StandardCharsets.ISO_8859_1))
            val contentsHexStart = baos.size()
            baos.write(contentsPlaceholder.toByteArray(StandardCharsets.ISO_8859_1))
            val contentsHexEnd = baos.size()
            baos.write("> >>\nendobj\n".toByteArray(StandardCharsets.ISO_8859_1))

            // Signature Widget Annotation object
            offsets[widgetObjNum] = baos.size()
            val widgetObj = "$widgetObjNum 0 obj\n<< /Type /Annot /Subtype /Widget /FT /Sig " +
                "/T ($sigFieldName) /V $sigObjNum 0 R /P $firstPageObjNum 0 R " +
                "/F 132 /Rect [0 0 0 0] >>\nendobj\n"
            baos.write(widgetObj.toByteArray(StandardCharsets.ISO_8859_1))

            // Classic ASCII xref subsections (grouped contiguous runs)
            val newXrefOffset = baos.size()
            baos.write("xref\n".toByteArray(StandardCharsets.ISO_8859_1))
            val sortedObjNums = offsets.keys.toList()
            var i = 0
            while (i < sortedObjNums.size) {
                val startObj = sortedObjNums[i]
                var endObj = startObj
                while (i + 1 < sortedObjNums.size && sortedObjNums[i + 1] == endObj + 1) {
                    i++
                    endObj = sortedObjNums[i]
                }
                val count = endObj - startObj + 1
                baos.write("$startObj $count\n".toByteArray(StandardCharsets.ISO_8859_1))
                for (num in startObj..endObj) {
                    val off = offsets.getValue(num)
                    baos.write(String.format(Locale.US, "%010d 00000 n \n", off).toByteArray(StandardCharsets.ISO_8859_1))
                }
                i++
            }

            // Trailer + startxref + %%EOF
            val newTrailer = "trailer\n<< /Size $newSize /Root $rootObjNum 0 R /Prev $prevStartXref >>\n" +
                "startxref\n$newXrefOffset\n%%EOF\n"
            baos.write(newTrailer.toByteArray(StandardCharsets.ISO_8859_1))

            val pdfBytes = baos.toByteArray()

            // Compute exact byte range excluding `<` through `>`
            val br0 = 0
            val br1 = contentsHexStart - 1 // right before '<'
            val br2 = contentsHexEnd + 1   // right after '>'
            val br3 = pdfBytes.size - br2

            val byteRangeStr = String.format(Locale.US, "[%010d %010d %010d %010d]", br0, br1, br2, br3)
            val brBytes = byteRangeStr.toByteArray(StandardCharsets.ISO_8859_1)
            require(brBytes.size == byteRangePlaceholder.length) { "ByteRange 长度不匹配。" }
            System.arraycopy(brBytes, 0, pdfBytes, byteRangeOffset, brBytes.size)

            // Sign exact concatenated ByteRange slices using detached PKCS#7/CMS
            val signedContent = ByteArray(br1 + br3)
            System.arraycopy(pdfBytes, br0, signedContent, 0, br1)
            System.arraycopy(pdfBytes, br2, signedContent, br1, br3)

            val cmsBytes = generateDetachedCms(signedContent, privateKey, certificateChain)
            val hexCms = Hex.toHexString(cmsBytes).uppercase(Locale.US)
            if (hexCms.length > SIGNATURE_CONTENTS_HEX_LENGTH) {
                throw IllegalStateException("CMS 签名体积超出预留空间 (${hexCms.length} > $SIGNATURE_CONTENTS_HEX_LENGTH)。")
            }
            val paddedHex = hexCms.padEnd(SIGNATURE_CONTENTS_HEX_LENGTH, '0')
            val hexBytes = paddedHex.toByteArray(StandardCharsets.ISO_8859_1)
            System.arraycopy(hexBytes, 0, pdfBytes, contentsHexStart, hexBytes.size)

            outputPdf.parentFile?.mkdirs()
            outputPdf.writeBytes(pdfBytes)

            PdfSignOutcome(
                success = true,
                outputFileName = outputDisplayName,
                outputSizeBytes = outputPdf.length(),
                signerAlias = keyAlias,
                signerCommonName = signerCn,
                signerSha256Fingerprint = signerFp
            )
        } catch (e: Exception) {
            outputPdf.delete()
            PdfSignOutcome(
                success = false,
                signerAlias = keyAlias,
                signerCommonName = signerCn,
                signerSha256Fingerprint = signerFp,
                errorMessage = e.message ?: e::class.java.simpleName,
                exceptionType = e::class.java.simpleName
            )
        }
    }

    fun verifyPdfSignature(pdfFile: File): PdfVerifyOutcome {
        if (!pdfFile.exists() || !pdfFile.isFile || pdfFile.length() == 0L) {
            return PdfVerifyOutcome(
                isValid = false,
                hasNativeSignature = false,
                byteRangeCoverAll = false,
                signerSubjectDn = null,
                signerSha256Fingerprint = null,
                subFilter = null,
                message = "PDF 文件不存在或为空。"
            )
        }

        val bytes = pdfFile.readBytes()
        val latin = String(bytes, StandardCharsets.ISO_8859_1)

        val brMatches = Regex("/ByteRange\\s*\\[\\s*(\\d+)\\s+(\\d+)\\s+(\\d+)\\s+(\\d+)\\s*]").findAll(latin).toList()
        if (brMatches.isEmpty()) {
            return PdfVerifyOutcome(
                isValid = false,
                hasNativeSignature = false,
                byteRangeCoverAll = false,
                signerSubjectDn = null,
                signerSha256Fingerprint = null,
                subFilter = null,
                message = "未在 PDF 中检测到原生 /ByteRange 数字签名。"
            )
        }

        val lastBr = brMatches.last()
        val br0 = lastBr.groupValues[1].toInt()
        val br1 = lastBr.groupValues[2].toInt()
        val br2 = lastBr.groupValues[3].toInt()
        val br3 = lastBr.groupValues[4].toInt()

        val coversAll = (br0 == 0 && br2 > br1 && br2 + br3 == bytes.size)
        if (!coversAll) {
            return PdfVerifyOutcome(
                isValid = false,
                hasNativeSignature = true,
                byteRangeCoverAll = false,
                signerSubjectDn = null,
                signerSha256Fingerprint = null,
                subFilter = null,
                message = "验签失败：/ByteRange 未覆盖完整 PDF 文件字节（文件末尾可能被追加或篡改）。"
            )
        }

        // Extract /Contents <hex> located strictly between br1 and br2
        val gap = String(bytes, br1, br2 - br1, StandardCharsets.ISO_8859_1).trim()
        if (!gap.startsWith("<") || !gap.endsWith(">")) {
            return PdfVerifyOutcome(
                isValid = false,
                hasNativeSignature = true,
                byteRangeCoverAll = true,
                signerSubjectDn = null,
                signerSha256Fingerprint = null,
                subFilter = null,
                message = "验签失败：/Contents 十六进制签名块结构异常。"
            )
        }
        val hexBody = gap.substring(1, gap.length - 1).replace(Regex("\\s+"), "")
        val subFilter = Regex("/SubFilter\\s*/([A-Za-z0-9._-]+)")
            .findAll(latin).lastOrNull()?.groupValues?.get(1)

        return try {
            val cmsRaw = trimTrailingDerPadding(Hex.decode(hexBody))
            val signedContent = ByteArray(br1 + br3)
            System.arraycopy(bytes, br0, signedContent, 0, br1)
            System.arraycopy(bytes, br2, signedContent, br1, br3)

            val cms = CMSSignedData(CMSProcessableByteArray(signedContent), cmsRaw)
            val certStore = cms.certificates
            val signerInfos = cms.signerInfos.signers
            if (signerInfos.isEmpty()) {
                return PdfVerifyOutcome(
                    isValid = false,
                    hasNativeSignature = true,
                    byteRangeCoverAll = true,
                    signerSubjectDn = null,
                    signerSha256Fingerprint = null,
                    subFilter = subFilter,
                    message = "验签失败：CMS 签名容器中没有 SignerInfo 记录。"
                )
            }

            var verifiedCert: X509Certificate? = null
            var allOk = true
            for (signerInfo in signerInfos) {
                val selector = object : org.bouncycastle.util.Selector<org.bouncycastle.cert.X509CertificateHolder> {
                    override fun match(holder: org.bouncycastle.cert.X509CertificateHolder?): Boolean =
                        holder != null && signerInfo.sid.match(holder)

                    override fun clone(): Any = this
                }
                val matches = certStore.getMatches(selector)
                val holder = matches.firstOrNull() ?: run {
                    allOk = false
                    continue
                }
                val cert = JcaX509CertificateConverter()
                    .setProvider(bcProvider)
                    .getCertificate(holder)
                val verifier = JcaSimpleSignerInfoVerifierBuilder()
                    .setProvider(bcProvider)
                    .build(cert)
                if (!signerInfo.verify(verifier)) {
                    allOk = false
                } else if (verifiedCert == null) {
                    verifiedCert = cert
                }
            }

            val fp = verifiedCert?.let { CertificateFingerprintUtil.sha256Fingerprint(it) }
            val dn = verifiedCert?.subjectX500Principal?.name
            PdfVerifyOutcome(
                isValid = allOk && verifiedCert != null,
                hasNativeSignature = true,
                byteRangeCoverAll = true,
                signerSubjectDn = dn,
                signerSha256Fingerprint = fp,
                subFilter = subFilter,
                message = if (allOk && verifiedCert != null) {
                    "原生 PDF 数字签名校验通过（ISO 32000-1 / ${subFilter ?: "adbe.pkcs7.detached"}）。"
                } else {
                    "验签失败：PDF 正文或 CMS 签名内容已被篡改。"
                }
            )
        } catch (e: Exception) {
            PdfVerifyOutcome(
                isValid = false,
                hasNativeSignature = true,
                byteRangeCoverAll = coversAll,
                signerSubjectDn = null,
                signerSha256Fingerprint = null,
                subFilter = subFilter,
                message = "PDF CMS 验签异常：${e.message ?: e::class.java.simpleName}"
            )
        }
    }

    private fun generateDetachedCms(
        content: ByteArray,
        privateKey: PrivateKey,
        certificateChain: List<X509Certificate>
    ): ByteArray {
        val leafCert = certificateChain.first()
        val sigAlg = when (privateKey.algorithm.uppercase(Locale.ROOT)) {
            "EC", "ECDSA" -> "SHA256withECDSA"
            "RSA" -> "SHA256withRSA"
            else -> throw IllegalArgumentException("不支持的私钥算法：${privateKey.algorithm}")
        }
        val contentSigner = JcaContentSignerBuilder(sigAlg)
            .setProvider(bcProvider)
            .build(privateKey)
        val digestProvider = JcaDigestCalculatorProviderBuilder()
            .setProvider(bcProvider)
            .build()
        val gen = CMSSignedDataGenerator()
        gen.addSignerInfoGenerator(
            JcaSignerInfoGeneratorBuilder(digestProvider).build(contentSigner, leafCert)
        )
        gen.addCertificates(JcaCertStore(certificateChain))
        val signedData = gen.generate(CMSProcessableByteArray(content), false)
        return signedData.encoded
    }

    private fun trimTrailingDerPadding(raw: ByteArray): ByteArray {
        if (raw.size < 4 || raw[0] != 0x30.toByte()) return raw
        val lenByte = raw[1].toInt() and 0xFF
        val totalLen = when {
            lenByte < 0x80 -> 2 + lenByte
            else -> {
                val count = lenByte and 0x7F
                if (count == 0 || 2 + count > raw.size) return raw
                var contentLen = 0
                for (i in 0 until count) {
                    contentLen = (contentLen shl 8) or (raw[2 + i].toInt() and 0xFF)
                }
                2 + count + contentLen
            }
        }
        return if (totalLen in 1..raw.size) raw.copyOf(totalLen) else raw
    }

    private fun parseLastStartXref(latin: String): Int? =
        Regex("startxref\\s+(\\d+)").findAll(latin).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()

    private fun parseLastTrailerDict(latin: String): String? {
        val idx = latin.lastIndexOf("trailer")
        if (idx < 0) return null
        val start = latin.indexOf("<<", idx)
        if (start < 0) return null
        return extractBalancedDict(latin, start)
    }

    private fun extractObjectDict(latin: String, objNum: Int): String? {
        val pattern = Regex("(?:^|[\\r\\n])$objNum\\s+0\\s+obj\\s*<<")
        val match = pattern.findAll(latin).lastOrNull() ?: return null
        val dictStart = latin.indexOf("<<", match.range.first)
        if (dictStart < 0) return null
        return extractBalancedDict(latin, dictStart)
    }

    private fun extractBalancedDict(text: String, startIndex: Int): String? {
        var depth = 0
        var i = startIndex
        while (i < text.length - 1) {
            if (text[i] == '<' && text[i + 1] == '<') {
                depth++
                i += 2
                continue
            }
            if (text[i] == '>' && text[i + 1] == '>') {
                depth--
                i += 2
                if (depth == 0) {
                    return text.substring(startIndex, i)
                }
                continue
            }
            i++
        }
        return null
    }

    private fun findFirstPageObjNum(latin: String, pagesObjNum: Int, visited: MutableSet<Int> = mutableSetOf()): Int? {
        if (!visited.add(pagesObjNum)) return null
        val dict = extractObjectDict(latin, pagesObjNum) ?: return null
        val kidsMatch = Regex("/Kids\\s*\\[([^]]*)]").find(dict) ?: return null
        val kidRefs = Regex("(\\d+)\\s+0\\s+R").findAll(kidsMatch.groupValues[1])
            .map { it.groupValues[1].toInt() }
            .toList()
        for (kid in kidRefs) {
            val kidDict = extractObjectDict(latin, kid) ?: continue
            if (Regex("/Type\\s*/Page\\b(?!s)").containsMatchIn(kidDict)) {
                return kid
            }
            if (Regex("/Type\\s*/Pages\\b").containsMatchIn(kidDict)) {
                findFirstPageObjNum(latin, kid, visited)?.let { return it }
            }
        }
        return null
    }

    private fun attachAcroFormField(rootDict: String, widgetObjNum: Int): String {
        val acroMatch = Regex("/AcroForm\\s*<<([^>]*)>>").find(rootDict)
        return if (acroMatch != null) {
            val inner = acroMatch.groupValues[1]
            val updatedInner = if (Regex("/Fields\\s*\\[").containsMatchIn(inner)) {
                val withField = inner.replaceFirst(
                    Regex("/Fields\\s*\\[([^]]*)]"),
                    "/Fields [$1 $widgetObjNum 0 R]"
                )
                if (withField.contains("/SigFlags")) {
                    withField.replaceFirst(Regex("/SigFlags\\s+\\d+"), "/SigFlags 3")
                } else {
                    "$withField /SigFlags 3"
                }
            } else {
                "$inner /Fields [$widgetObjNum 0 R] /SigFlags 3"
            }
            rootDict.replaceRange(acroMatch.range, "/AcroForm <<$updatedInner>>")
        } else {
            val endIdx = rootDict.lastIndexOf(">>")
            rootDict.substring(0, endIdx) + " /AcroForm << /Fields [$widgetObjNum 0 R] /SigFlags 3 >> >>"
        }
    }

    private fun attachPageAnnotation(pageDict: String, widgetObjNum: Int): String {
        val annotsMatch = Regex("/Annots\\s*\\[([^]]*)]").find(pageDict)
        return if (annotsMatch != null) {
            val inner = annotsMatch.groupValues[1].trim()
            val newAnnots = if (inner.isEmpty()) "$widgetObjNum 0 R" else "$inner $widgetObjNum 0 R"
            pageDict.replaceRange(annotsMatch.range, "/Annots [$newAnnots]")
        } else {
            val endIdx = pageDict.lastIndexOf(">>")
            pageDict.substring(0, endIdx) + " /Annots [$widgetObjNum 0 R] >>"
        }
    }

    private fun formatPdfDate(millis: Long): String {
        val sdf = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return "D:${sdf.format(Date(millis))}Z"
    }

    private fun sanitizePdfLiteral(raw: String): String =
        raw.replace("\\", "\\\\")
            .replace("(", "\\(")
            .replace(")", "\\)")
            .replace(Regex("[\\r\\n]"), " ")
            .take(80)

    companion object {
        // 8192 bytes of PKCS#7/CMS hex space — ample for RSA-4096 + cert chain
        private const val SIGNATURE_CONTENTS_HEX_LENGTH = 16384
    }
}
