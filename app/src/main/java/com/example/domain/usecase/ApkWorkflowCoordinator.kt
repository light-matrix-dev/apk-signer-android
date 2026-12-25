package com.example.domain.usecase

import com.example.data.repository.OperationHistoryRepository
import com.example.data.repository.SigningIdentityRepository
import com.example.domain.model.ApkPackageInfo
import com.example.domain.model.ApkSigningResult
import com.example.domain.model.ApkVerificationResult
import com.example.domain.model.CompatibilityReport
import com.example.domain.model.OperationOutcome
import com.example.domain.model.OperationType
import com.example.domain.model.SignatureSchemeSelection
import com.example.domain.model.SigningIdentity
import com.example.engine.inspector.ApkCompatibilityChecker
import com.example.engine.inspector.ApkInspector
import com.example.engine.signing.ApkSigningEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Arrays

class ApkWorkflowCoordinator(
    private val signingEngine: ApkSigningEngine,
    private val apkInspector: ApkInspector,
    private val identityRepository: SigningIdentityRepository,
    private val historyRepository: OperationHistoryRepository
) {

    suspend fun inspectApk(apkFile: File, displayName: String): ApkPackageInfo =
        withContext(Dispatchers.IO) {
            apkInspector.inspectApk(apkFile, displayName)
        }

    suspend fun verifyApkAndRecord(apkFile: File, displayName: String): ApkVerificationResult =
        withContext(Dispatchers.IO) {
            val result = apkInspector.inspectAndVerify(apkFile, displayName)
            val fingerprint = result.certificates.firstOrNull()?.sha256Fingerprint
            historyRepository.record(
                sourceApkName = displayName,
                outputApkName = null,
                operationType = OperationType.VERIFY_APK,
                signingIdentityFingerprint = fingerprint,
                result = if (result.isVerified) OperationOutcome.SUCCESS else OperationOutcome.FAILED,
                detailMessage = if (result.isVerified) {
                    "Verified (${result.schemesDetected.joinToString(", ")})"
                } else {
                    result.errors.firstOrNull() ?: "Verification failed"
                }
            )
            result
        }

    suspend fun signAndVerifyToFile(
        inputApk: File,
        inputDisplayName: String,
        outputApk: File,
        outputDisplayName: String,
        identity: SigningIdentity,
        password: CharArray,
        schemes: SignatureSchemeSelection,
        minSdkOverride: Int? = null
    ): ApkSigningResult = withContext(Dispatchers.IO) {
        val signerCn = ApkSigningResult.extractCommonName(identity.subjectDn)
        try {
            if (!inputApk.exists() || !inputApk.isFile || inputApk.length() <= 0L) {
                val msg = "源 APK 文件不存在或为空（${inputDisplayName}）。"
                historyRepository.record(
                    sourceApkName = inputDisplayName,
                    outputApkName = null,
                    operationType = OperationType.SIGN_APK,
                    signingIdentityFingerprint = identity.sha256Fingerprint,
                    result = OperationOutcome.FAILED,
                    detailMessage = "读取源APK失败: $msg"
                )
                return@withContext ApkSigningResult(
                    signedSuccessfully = false,
                    verifiedSuccessfully = false,
                    signingError = msg,
                    signerAlias = identity.keyAlias,
                    signerCommonName = signerCn,
                    signerFingerprint = identity.sha256Fingerprint,
                    failureStep = com.example.domain.model.SigningFailureStep.READ_SOURCE,
                    failureExceptionType = "FileNotFoundException",
                    failureDetail = msg
                )
            }

            val unlocked = try {
                identityRepository.unlockForSigning(identity, password)
            } catch (e: Exception) {
                val excType = e::class.java.simpleName
                val msg = e.message ?: "无法解锁签名身份（密码错误或 PKCS#12 文件损坏）。"
                historyRepository.record(
                    sourceApkName = inputDisplayName,
                    outputApkName = null,
                    operationType = OperationType.SIGN_APK,
                    signingIdentityFingerprint = identity.sha256Fingerprint,
                    result = OperationOutcome.FAILED,
                    detailMessage = "Key unlock failed: $msg"
                )
                return@withContext ApkSigningResult(
                    signedSuccessfully = false,
                    verifiedSuccessfully = false,
                    signingError = msg,
                    signerAlias = identity.keyAlias,
                    signerCommonName = signerCn,
                    signerFingerprint = identity.sha256Fingerprint,
                    failureStep = com.example.domain.model.SigningFailureStep.LOAD_KEYSTORE,
                    failureExceptionType = excType,
                    failureDetail = msg
                )
            } finally {
                Arrays.fill(password, '\u0000')
            }

            val signOutcome = signingEngine.signApk(
                inputApk = inputApk,
                outputApk = outputApk,
                keyAlias = identity.keyAlias,
                privateKey = unlocked.privateKey,
                certificateChain = unlocked.certificateChain,
                schemes = schemes,
                minSdkVersionOverride = minSdkOverride
            )

            if (!signOutcome.success) {
                val err = signOutcome.errorMessage ?: "APK signing failed."
                val excType = signOutcome.exceptionType ?: "SigningException"
                historyRepository.record(
                    sourceApkName = inputDisplayName,
                    outputApkName = null,
                    operationType = OperationType.SIGN_APK,
                    signingIdentityFingerprint = identity.sha256Fingerprint,
                    result = OperationOutcome.FAILED,
                    detailMessage = "Signing failed: $err"
                )
                return@withContext ApkSigningResult(
                    signedSuccessfully = false,
                    verifiedSuccessfully = false,
                    signingError = err,
                    signerAlias = identity.keyAlias,
                    signerCommonName = signerCn,
                    schemesApplied = signOutcome.schemesRequested,
                    signerFingerprint = identity.sha256Fingerprint,
                    failureStep = com.example.domain.model.SigningFailureStep.EXECUTE_APKSIG,
                    failureExceptionType = excType,
                    failureDetail = err
                )
            }

            // Verify working output actually exists and is non-empty
            val outputExists = outputApk.exists() && outputApk.isFile
            val outputSize = if (outputExists) outputApk.length() else 0L
            if (!outputExists || outputSize <= 0L) {
                val msg = "apksig 未生成有效的输出文件（exists=$outputExists, length=$outputSize）。"
                historyRepository.record(
                    sourceApkName = inputDisplayName,
                    outputApkName = null,
                    operationType = OperationType.SIGN_APK,
                    signingIdentityFingerprint = identity.sha256Fingerprint,
                    result = OperationOutcome.FAILED,
                    detailMessage = "Signing failed: $msg"
                )
                return@withContext ApkSigningResult(
                    signedSuccessfully = false,
                    verifiedSuccessfully = false,
                    signingError = msg,
                    outputFileExists = outputExists,
                    outputFileSizeBytes = outputSize,
                    signerAlias = identity.keyAlias,
                    signerCommonName = signerCn,
                    schemesApplied = signOutcome.schemesRequested,
                    signerFingerprint = identity.sha256Fingerprint,
                    failureStep = com.example.domain.model.SigningFailureStep.EXECUTE_APKSIG,
                    failureExceptionType = "IOException",
                    failureDetail = msg
                )
            }

            // Mandatory post-signing cryptographic verification
            val verifyMinSdk = minSdkOverride ?: if (!schemes.v1Enabled) 24 else null
            val verifyResult = apkInspector.inspectAndVerify(
                apkFile = outputApk,
                displayName = outputDisplayName,
                minCheckedPlatformVersionOverride = verifyMinSdk
            )
            val fingerprintMatches = verifyResult.certificates.any {
                it.sha256Fingerprint.equals(identity.sha256Fingerprint, ignoreCase = true)
            }

            if (!verifyResult.isVerified || !fingerprintMatches) {
                val verifyErr = buildString {
                    if (!verifyResult.isVerified) {
                        append(verifyResult.errors.joinToString("; ").ifBlank { "Output APK failed signature verification." })
                    }
                    if (!fingerprintMatches) {
                        if (isNotEmpty()) append(" ")
                        append("Output certificate fingerprint does not match selected signing identity.")
                    }
                }
                historyRepository.record(
                    sourceApkName = inputDisplayName,
                    outputApkName = outputDisplayName,
                    operationType = OperationType.SIGN_APK,
                    signingIdentityFingerprint = identity.sha256Fingerprint,
                    result = OperationOutcome.FAILED,
                    detailMessage = "Signed but verification failed: $verifyErr"
                )
                return@withContext ApkSigningResult(
                    signedSuccessfully = true,
                    verifiedSuccessfully = false,
                    verificationError = verifyErr,
                    outputFileName = outputDisplayName,
                    outputFileExists = outputExists,
                    outputFileSizeBytes = outputSize,
                    signerAlias = identity.keyAlias,
                    signerCommonName = signerCn,
                    schemesApplied = verifyResult.schemesDetected.ifEmpty { signOutcome.schemesRequested },
                    signerFingerprint = identity.sha256Fingerprint,
                    verificationResult = verifyResult,
                    failureStep = com.example.domain.model.SigningFailureStep.EXECUTE_APKSIG,
                    failureExceptionType = "SignatureVerificationException",
                    failureDetail = verifyErr
                )
            }

            historyRepository.record(
                sourceApkName = inputDisplayName,
                outputApkName = outputDisplayName,
                operationType = OperationType.SIGN_APK,
                signingIdentityFingerprint = identity.sha256Fingerprint,
                result = OperationOutcome.SUCCESS,
                detailMessage = "Signed & verified (${verifyResult.schemesDetected.joinToString(", ")})"
            )

            ApkSigningResult(
                signedSuccessfully = true,
                verifiedSuccessfully = true,
                outputFileName = outputDisplayName,
                outputFileExists = true,
                outputFileSizeBytes = outputSize,
                signerAlias = identity.keyAlias,
                signerCommonName = signerCn,
                schemesApplied = verifyResult.schemesDetected,
                signerFingerprint = identity.sha256Fingerprint,
                outputFileSha256 = verifyResult.packageInfo?.apkFileSha256,
                verificationResult = verifyResult
            )
        } finally {
            Arrays.fill(password, '\u0000')
        }
    }

    suspend fun compareApksAndRecord(
        installedFile: File,
        installedName: String,
        candidateFile: File,
        candidateName: String
    ): CompatibilityReport = withContext(Dispatchers.IO) {
        val installedVerify = apkInspector.inspectAndVerify(installedFile, installedName)
        val candidateVerify = apkInspector.inspectAndVerify(candidateFile, candidateName)
        val installedInfo = installedVerify.packageInfo ?: apkInspector.inspectApk(installedFile, installedName)
        val candidateInfo = candidateVerify.packageInfo ?: apkInspector.inspectApk(candidateFile, candidateName)

        val report = ApkCompatibilityChecker.compare(
            installedApk = installedInfo,
            candidateApk = candidateInfo,
            installedLineageFingerprints = installedVerify.lineageCertificateFingerprints,
            candidateLineageFingerprints = candidateVerify.lineageCertificateFingerprints
        )

        historyRepository.record(
            sourceApkName = installedName,
            outputApkName = candidateName,
            operationType = OperationType.COMPATIBILITY_CHECK,
            signingIdentityFingerprint = candidateInfo.certificates.firstOrNull()?.sha256Fingerprint,
            result = OperationOutcome.SUCCESS,
            detailMessage = "${report.headline}: ${report.reason}"
        )
        report
    }
}
