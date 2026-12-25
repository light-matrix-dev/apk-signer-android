package com.example.engine.detached

import com.example.engine.identity.CertificateFingerprintUtil
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.bouncycastle.util.encoders.Base64
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Locale

@Serializable
data class DetachedSignatureEnvelope(
    val format: String = "LIGHT_SIGN_DETACHED_SIG",
    val version: Int = 1,
    val fileName: String,
    val fileSizeBytes: Long,
    val fileSha256Hex: String,
    val signatureAlgorithm: String,
    val signatureBase64: String,
    val keyAlias: String,
    val signerSubjectDn: String,
    val signerSha256Fingerprint: String,
    val publicCertDerBase64: String,
    val signedAtMillis: Long
)

data class DetachedSignOutcome(
    val success: Boolean,
    val outputSigFile: File? = null,
    val outputSizeBytes: Long = 0L,
    val originalSha256Hex: String? = null,
    val signatureAlgorithm: String? = null,
    val signerAlias: String? = null,
    val signerCommonName: String? = null,
    val errorMessage: String? = null,
    val exceptionType: String? = null
)

data class DetachedVerifyOutcome(
    val isValid: Boolean,
    val fileName: String,
    val fileSizeBytes: Long,
    val sha256Matches: Boolean,
    val cryptoSignatureValid: Boolean,
    val computedSha256Hex: String?,
    val expectedSha256Hex: String?,
    val signatureAlgorithm: String?,
    val signerSubjectDn: String?,
    val signerSha256Fingerprint: String?,
    val keyAlias: String?,
    val signedAtMillis: Long?,
    val message: String
)

class DetachedFileSigningEngine {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun isSupportedExtension(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in SUPPORTED_EXTENSIONS
    }

    fun signFile(
        inputFile: File,
        displayName: String,
        keyAlias: String,
        privateKey: PrivateKey,
        certificate: X509Certificate,
        outputSigFile: File
    ): DetachedSignOutcome {
        if (!inputFile.exists() || !inputFile.isFile || inputFile.length() <= 0L) {
            return DetachedSignOutcome(
                success = false,
                errorMessage = "源文件不存在或为空。",
                exceptionType = "FileNotFoundException"
            )
        }
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext == "pdf") {
            return DetachedSignOutcome(
                success = false,
                errorMessage = "PDF 文件请使用「PDF 原生签名」功能，禁止使用普通 .sig 伪装成 PDF 内嵌数字签名。",
                exceptionType = "IllegalArgumentException"
            )
        }
        if (ext !in SUPPORTED_EXTENSIONS) {
            return DetachedSignOutcome(
                success = false,
                errorMessage = "不支持的文件扩展名 \".$ext\"。支持：${SUPPORTED_EXTENSIONS.joinToString(", ") { ".$it" }}",
                exceptionType = "IllegalArgumentException"
            )
        }
        if (inputFile.canonicalPath == outputSigFile.canonicalPath) {
            return DetachedSignOutcome(
                success = false,
                errorMessage = "禁止覆盖原始文件。",
                exceptionType = "IllegalArgumentException"
            )
        }

        return try {
            val sigAlg = resolveSignatureAlgorithm(privateKey)
            val digest = MessageDigest.getInstance("SHA-256")
            val signer = Signature.getInstance(sigAlg).apply { initSign(privateKey) }

            val buffer = ByteArray(64 * 1024)
            var totalBytes = 0L
            FileInputStream(inputFile).use { fis ->
                while (true) {
                    val read = fis.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                    signer.update(buffer, 0, read)
                    totalBytes += read
                }
            }

            val sha256Hex = digest.digest().joinToString("") { "%02X".format(it) }
            val sigBytes = signer.sign()
            val certDetails = CertificateFingerprintUtil.toCertificateDetails(certificate)

            val envelope = DetachedSignatureEnvelope(
                fileName = displayName,
                fileSizeBytes = totalBytes,
                fileSha256Hex = sha256Hex,
                signatureAlgorithm = sigAlg,
                signatureBase64 = Base64.toBase64String(sigBytes),
                keyAlias = keyAlias,
                signerSubjectDn = certDetails.subjectDn,
                signerSha256Fingerprint = certDetails.sha256Fingerprint,
                publicCertDerBase64 = Base64.toBase64String(certificate.encoded),
                signedAtMillis = System.currentTimeMillis()
            )

            outputSigFile.parentFile?.mkdirs()
            val payload = json.encodeToString(envelope).toByteArray(StandardCharsets.UTF_8)
            outputSigFile.writeBytes(payload)

            val commonName = com.example.domain.model.ApkSigningResult.extractCommonName(certDetails.subjectDn)
            DetachedSignOutcome(
                success = true,
                outputSigFile = outputSigFile,
                outputSizeBytes = outputSigFile.length(),
                originalSha256Hex = sha256Hex,
                signatureAlgorithm = sigAlg,
                signerAlias = keyAlias,
                signerCommonName = commonName
            )
        } catch (e: Exception) {
            outputSigFile.delete()
            DetachedSignOutcome(
                success = false,
                errorMessage = e.message ?: e::class.java.simpleName,
                exceptionType = e::class.java.simpleName
            )
        }
    }

    fun verifyDetachedSignature(
        originalFile: File,
        sigFile: File,
        displayName: String = originalFile.name,
        overridePublicCert: X509Certificate? = null
    ): DetachedVerifyOutcome {
        if (!originalFile.exists() || !originalFile.isFile) {
            return DetachedVerifyOutcome(
                isValid = false,
                fileName = displayName,
                fileSizeBytes = 0L,
                sha256Matches = false,
                cryptoSignatureValid = false,
                computedSha256Hex = null,
                expectedSha256Hex = null,
                signatureAlgorithm = null,
                signerSubjectDn = null,
                signerSha256Fingerprint = null,
                keyAlias = null,
                signedAtMillis = null,
                message = "原始文件不存在。"
            )
        }
        if (!sigFile.exists() || !sigFile.isFile || sigFile.length() == 0L) {
            return DetachedVerifyOutcome(
                isValid = false,
                fileName = displayName,
                fileSizeBytes = originalFile.length(),
                sha256Matches = false,
                cryptoSignatureValid = false,
                computedSha256Hex = null,
                expectedSha256Hex = null,
                signatureAlgorithm = null,
                signerSubjectDn = null,
                signerSha256Fingerprint = null,
                keyAlias = null,
                signedAtMillis = null,
                message = ".sig 签名文件不存在或为空。"
            )
        }

        val envelope = try {
            val raw = sigFile.readText(StandardCharsets.UTF_8)
            json.decodeFromString<DetachedSignatureEnvelope>(raw)
        } catch (e: Exception) {
            return DetachedVerifyOutcome(
                isValid = false,
                fileName = displayName,
                fileSizeBytes = originalFile.length(),
                sha256Matches = false,
                cryptoSignatureValid = false,
                computedSha256Hex = null,
                expectedSha256Hex = null,
                signatureAlgorithm = null,
                signerSubjectDn = null,
                signerSha256Fingerprint = null,
                keyAlias = null,
                signedAtMillis = null,
                message = "无法解析 .sig 文件格式：${e.message ?: e::class.java.simpleName}"
            )
        }

        if (envelope.format != "LIGHT_SIGN_DETACHED_SIG") {
            return DetachedVerifyOutcome(
                isValid = false,
                fileName = displayName,
                fileSizeBytes = originalFile.length(),
                sha256Matches = false,
                cryptoSignatureValid = false,
                computedSha256Hex = null,
                expectedSha256Hex = envelope.fileSha256Hex,
                signatureAlgorithm = envelope.signatureAlgorithm,
                signerSubjectDn = envelope.signerSubjectDn,
                signerSha256Fingerprint = envelope.signerSha256Fingerprint,
                keyAlias = envelope.keyAlias,
                signedAtMillis = envelope.signedAtMillis,
                message = "签名文件格式标识无效：${envelope.format}"
            )
        }

        val cert = overridePublicCert ?: runCatching {
            val certBytes = Base64.decode(envelope.publicCertDerBase64)
            CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate
        }.getOrNull()

        if (cert == null) {
            return DetachedVerifyOutcome(
                isValid = false,
                fileName = displayName,
                fileSizeBytes = originalFile.length(),
                sha256Matches = false,
                cryptoSignatureValid = false,
                computedSha256Hex = null,
                expectedSha256Hex = envelope.fileSha256Hex,
                signatureAlgorithm = envelope.signatureAlgorithm,
                signerSubjectDn = envelope.signerSubjectDn,
                signerSha256Fingerprint = envelope.signerSha256Fingerprint,
                keyAlias = envelope.keyAlias,
                signedAtMillis = envelope.signedAtMillis,
                message = "无法从 .sig 文件中解析有效的 X.509 公钥证书。"
            )
        }

        return try {
            val sigBytes = Base64.decode(envelope.signatureBase64)
            val digest = MessageDigest.getInstance("SHA-256")
            val verifier = Signature.getInstance(envelope.signatureAlgorithm).apply {
                initVerify(cert.publicKey)
            }

            val buffer = ByteArray(64 * 1024)
            var actualSize = 0L
            FileInputStream(originalFile).use { fis ->
                while (true) {
                    val read = fis.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                    verifier.update(buffer, 0, read)
                    actualSize += read
                }
            }

            val computedSha = digest.digest().joinToString("") { "%02X".format(it) }
            val shaMatches = computedSha.equals(envelope.fileSha256Hex, ignoreCase = true) &&
                actualSize == envelope.fileSizeBytes
            val cryptoValid = verifier.verify(sigBytes)
            val certFp = CertificateFingerprintUtil.sha256Fingerprint(cert)
            val fpMatches = if (overridePublicCert == null) {
                certFp.equals(envelope.signerSha256Fingerprint, ignoreCase = true)
            } else {
                true
            }
            val allValid = shaMatches && cryptoValid && fpMatches

            val msg = when {
                allValid -> "验签通过：完整字节 SHA-256 与私钥签名均有效。"
                !shaMatches -> "验签失败：原始文件已被修改（SHA-256 或文件大小与签名记录不匹配）。"
                !cryptoValid -> "验签失败：公钥密码学校验未通过，签名数据可能被篡改或公钥不匹配。"
                else -> "验签失败：签名证书指纹与记录不一致。"
            }

            DetachedVerifyOutcome(
                isValid = allValid,
                fileName = displayName,
                fileSizeBytes = actualSize,
                sha256Matches = shaMatches,
                cryptoSignatureValid = cryptoValid,
                computedSha256Hex = computedSha,
                expectedSha256Hex = envelope.fileSha256Hex,
                signatureAlgorithm = envelope.signatureAlgorithm,
                signerSubjectDn = cert.subjectX500Principal.name,
                signerSha256Fingerprint = certFp,
                keyAlias = envelope.keyAlias,
                signedAtMillis = envelope.signedAtMillis,
                message = msg
            )
        } catch (e: Exception) {
            DetachedVerifyOutcome(
                isValid = false,
                fileName = displayName,
                fileSizeBytes = originalFile.length(),
                sha256Matches = false,
                cryptoSignatureValid = false,
                computedSha256Hex = null,
                expectedSha256Hex = envelope.fileSha256Hex,
                signatureAlgorithm = envelope.signatureAlgorithm,
                signerSubjectDn = envelope.signerSubjectDn,
                signerSha256Fingerprint = envelope.signerSha256Fingerprint,
                keyAlias = envelope.keyAlias,
                signedAtMillis = envelope.signedAtMillis,
                message = "验签异常：${e.message ?: e::class.java.simpleName}"
            )
        }
    }

    private fun resolveSignatureAlgorithm(privateKey: PrivateKey): String {
        return when (privateKey.algorithm.uppercase(Locale.ROOT)) {
            "EC", "ECDSA" -> "SHA256withECDSA"
            "RSA" -> "SHA256withRSA"
            else -> throw IllegalArgumentException("不支持的私钥算法：${privateKey.algorithm}")
        }
    }

    companion object {
        val SUPPORTED_EXTENSIONS = setOf("txt", "md", "json", "xml", "zip")
    }
}
