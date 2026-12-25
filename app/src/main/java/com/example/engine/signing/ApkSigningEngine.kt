package com.example.engine.signing

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import com.android.apksig.apk.ApkFormatException
import com.example.domain.model.ApkVerificationResult
import com.example.domain.model.SignatureSchemeSelection
import com.example.engine.identity.CertificateFingerprintUtil
import java.io.File
import java.security.PrivateKey
import java.security.cert.X509Certificate

data class SigningEngineOutcome(
    val success: Boolean,
    val errorMessage: String? = null,
    val exceptionType: String? = null,
    val schemesRequested: List<String> = emptyList()
)

interface ApkSigningEngine {
    fun signApk(
        inputApk: File,
        outputApk: File,
        keyAlias: String,
        privateKey: PrivateKey,
        certificateChain: List<X509Certificate>,
        schemes: SignatureSchemeSelection,
        minSdkVersionOverride: Int? = null
    ): SigningEngineOutcome

    fun verifyApk(
        apkFile: File,
        displayName: String = apkFile.name,
        minCheckedPlatformVersion: Int? = null
    ): ApkVerificationResult
}

class ApksigApkSigningEngine : ApkSigningEngine {

    override fun signApk(
        inputApk: File,
        outputApk: File,
        keyAlias: String,
        privateKey: PrivateKey,
        certificateChain: List<X509Certificate>,
        schemes: SignatureSchemeSelection,
        minSdkVersionOverride: Int?
    ): SigningEngineOutcome {
        if (!inputApk.exists() || !inputApk.isFile || inputApk.length() == 0L) {
            return SigningEngineOutcome(
                success = false,
                errorMessage = "Input APK file is missing or empty.",
                exceptionType = "FileNotFoundException"
            )
        }
        if (inputApk.canonicalPath == outputApk.canonicalPath) {
            return SigningEngineOutcome(
                success = false,
                errorMessage = "Refusing to overwrite the original APK file. Output must be a separate file.",
                exceptionType = "IllegalArgumentException"
            )
        }
        if (!schemes.hasAnyEnabled()) {
            return SigningEngineOutcome(
                success = false,
                errorMessage = "At least one APK Signature Scheme (v1, v2, or v3) must be enabled.",
                exceptionType = "IllegalArgumentException"
            )
        }
        if (certificateChain.isEmpty()) {
            return SigningEngineOutcome(
                success = false,
                errorMessage = "Signing identity has no X.509 certificate.",
                exceptionType = "IllegalStateException"
            )
        }

        val requested = buildList {
            if (schemes.v1Enabled) add("v1 (JAR)")
            if (schemes.v2Enabled) add("v2")
            if (schemes.v3Enabled) add("v3")
        }

        if (!schemes.v1Enabled && minSdkVersionOverride != null && minSdkVersionOverride in 1..23) {
            return SigningEngineOutcome(
                success = false,
                errorMessage = "当前 APK 最低支持 API $minSdkVersionOverride（低于 24），必须启用 v1 (JAR) 签名方案。",
                exceptionType = "IllegalArgumentException",
                schemesRequested = requested
            )
        }

        return try {
            outputApk.parentFile?.mkdirs()
            if (outputApk.exists()) {
                outputApk.delete()
            }

            val signerName = keyAlias.ifBlank { "CERT" }
                .replace(Regex("[^A-Za-z0-9_.-]"), "_")
                .take(32)
                .ifBlank { "CERT" }

            val signerConfig = ApkSigner.SignerConfig.Builder(
                signerName,
                privateKey,
                certificateChain
            ).build()

            val builder = ApkSigner.Builder(listOf(signerConfig))
                .setInputApk(inputApk)
                .setOutputApk(outputApk)
                .setV1SigningEnabled(schemes.v1Enabled)
                .setV2SigningEnabled(schemes.v2Enabled)
                .setV3SigningEnabled(schemes.v3Enabled)
                .setCreatedBy("LIGHT SIGN")

            if (minSdkVersionOverride != null && minSdkVersionOverride > 0) {
                builder.setMinSdkVersion(minSdkVersionOverride)
            } else if (!schemes.v1Enabled) {
                // If user explicitly disabled v1, apksig requires minSdk >= 24 unless v1 is enabled
                builder.setMinSdkVersion(24)
            }

            builder.build().sign()

            if (!outputApk.exists() || outputApk.length() == 0L) {
                return SigningEngineOutcome(
                    success = false,
                    errorMessage = "Signing completed without producing a valid output APK.",
                    exceptionType = "IOException",
                    schemesRequested = requested
                )
            }

            SigningEngineOutcome(
                success = true,
                schemesRequested = requested
            )
        } catch (e: ApkFormatException) {
            outputApk.delete()
            SigningEngineOutcome(
                success = false,
                errorMessage = e.message ?: "Malformed or unsupported APK format.",
                exceptionType = e::class.java.simpleName,
                schemesRequested = requested
            )
        } catch (e: IllegalStateException) {
            outputApk.delete()
            SigningEngineOutcome(
                success = false,
                errorMessage = e.message ?: "Signing configuration rejected.",
                exceptionType = e::class.java.simpleName,
                schemesRequested = requested
            )
        } catch (e: LinkageError) {
            outputApk.delete()
            SigningEngineOutcome(
                success = false,
                errorMessage = "当前系统运行时不支持所选签名方案（Android 7.x 请尝试仅启用 v2/v3）：${e.message ?: e::class.java.simpleName}",
                exceptionType = e::class.java.simpleName,
                schemesRequested = requested
            )
        } catch (e: Exception) {
            outputApk.delete()
            SigningEngineOutcome(
                success = false,
                errorMessage = e.message ?: e::class.java.simpleName,
                exceptionType = e::class.java.simpleName,
                schemesRequested = requested
            )
        }
    }

    override fun verifyApk(
        apkFile: File,
        displayName: String,
        minCheckedPlatformVersion: Int?
    ): ApkVerificationResult {
        if (!apkFile.exists() || !apkFile.isFile || apkFile.length() == 0L) {
            return ApkVerificationResult(
                fileName = displayName,
                fileSizeBytes = 0L,
                isVerified = false,
                schemesDetected = emptyList(),
                certificates = emptyList(),
                packageInfo = null,
                errors = listOf("APK file is missing or empty."),
                warnings = emptyList()
            )
        }

        return try {
            val verifierBuilder = ApkVerifier.Builder(apkFile)
            if (minCheckedPlatformVersion != null && minCheckedPlatformVersion > 0) {
                verifierBuilder.setMinCheckedPlatformVersion(minCheckedPlatformVersion)
            }
            val result = verifierBuilder
                .build()
                .verify()

            val schemes = buildList {
                if (result.isVerifiedUsingV1Scheme) add("v1 (JAR)")
                if (result.isVerifiedUsingV2Scheme) add("v2")
                if (result.isVerifiedUsingV3Scheme) add("v3")
                if (result.isVerifiedUsingV31Scheme) add("v3.1")
                if (result.isVerifiedUsingV4Scheme) add("v4")
            }

            val certs = result.signerCertificates.map {
                CertificateFingerprintUtil.toCertificateDetails(it)
            }

            val errors = result.allErrors.map { issue ->
                "[${issue.issue}] $issue"
            }.distinct()
            val warnings = result.warnings.map { issue ->
                "[${issue.issue}] $issue"
            }

            val lineageFingerprints = mutableListOf<String>()
            var hasLineage = false
            runCatching {
                val lineage = result.signingCertificateLineage
                if (lineage != null) {
                    val certsInLineage = lineage.certificatesInLineage
                    if (certsInLineage.isNotEmpty()) {
                        hasLineage = true
                        certsInLineage.forEach { cert ->
                            lineageFingerprints.add(CertificateFingerprintUtil.sha256Fingerprint(cert))
                        }
                    }
                }
            }

            ApkVerificationResult(
                fileName = displayName,
                fileSizeBytes = apkFile.length(),
                isVerified = result.isVerified,
                schemesDetected = schemes,
                certificates = certs,
                packageInfo = null,
                errors = if (!result.isVerified && errors.isEmpty()) {
                    listOf("APK signature verification failed (no valid signature scheme verified).")
                } else {
                    errors
                },
                warnings = warnings,
                hasSigningLineage = hasLineage,
                lineageCertificateFingerprints = lineageFingerprints.distinct()
            )
        } catch (e: ApkFormatException) {
            ApkVerificationResult(
                fileName = displayName,
                fileSizeBytes = apkFile.length(),
                isVerified = false,
                schemesDetected = emptyList(),
                certificates = emptyList(),
                packageInfo = null,
                errors = listOf("Malformed or unsupported APK archive: ${e.message ?: e::class.java.simpleName}"),
                warnings = emptyList()
            )
        } catch (e: LinkageError) {
            ApkVerificationResult(
                fileName = displayName,
                fileSizeBytes = apkFile.length(),
                isVerified = false,
                schemesDetected = emptyList(),
                certificates = emptyList(),
                packageInfo = null,
                errors = listOf("当前系统运行时不支持该验签接口：${e.message ?: e::class.java.simpleName}"),
                warnings = emptyList()
            )
        } catch (e: Exception) {
            ApkVerificationResult(
                fileName = displayName,
                fileSizeBytes = apkFile.length(),
                isVerified = false,
                schemesDetected = emptyList(),
                certificates = emptyList(),
                packageInfo = null,
                errors = listOf("Verification error: ${e.message ?: e::class.java.simpleName}"),
                warnings = emptyList()
            )
        }
    }
}
