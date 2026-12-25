package com.example.domain.model

enum class OperationStatus {
    IDLE,
    IMPORTING,
    INSPECTING,
    SIGNING,
    VERIFYING,
    EXPORTING,
    SUCCESS,
    FAILED
}

data class SignatureSchemeSelection(
    val v1Enabled: Boolean = true,
    val v2Enabled: Boolean = true,
    val v3Enabled: Boolean = true
) {
    fun hasAnyEnabled(): Boolean = v1Enabled || v2Enabled || v3Enabled

    fun summaryLabel(): String {
        val enabled = buildList {
            if (v1Enabled) add("v1 (JAR)")
            if (v2Enabled) add("v2")
            if (v3Enabled) add("v3")
        }
        return if (enabled.isEmpty()) "None selected" else enabled.joinToString(" + ")
    }
}

data class CertificateDetails(
    val subjectDn: String,
    val issuerDn: String,
    val serialNumberHex: String,
    val validFromMillis: Long,
    val validUntilMillis: Long,
    val sha256Fingerprint: String,
    val sha1Fingerprint: String,
    val sigAlgName: String,
    val publicKeyAlgorithm: String,
    val keySizeBits: Int,
    val version: Int
)

enum class KeyAlgorithmOption(
    val label: String,
    val algorithm: String,
    val keySizeBits: Int,
    val sigAlg: String
) {
    RSA_2048("RSA 2048-bit (Recommended)", "RSA", 2048, "SHA256withRSA"),
    RSA_3072("RSA 3072-bit", "RSA", 3072, "SHA256withRSA"),
    RSA_4096("RSA 4096-bit", "RSA", 4096, "SHA256withRSA"),
    EC_P256("ECDSA P-256", "EC", 256, "SHA256withECDSA")
}

data class SigningIdentity(
    val id: String,
    val displayName: String,
    val keystoreFormat: String,
    val keyAlias: String,
    val subjectDn: String,
    val validFromMillis: Long,
    val validUntilMillis: Long,
    val sha256Fingerprint: String,
    val sha1Fingerprint: String,
    val publicKeyAlgorithm: String,
    val keySizeBits: Int,
    val createdAtMillis: Long,
    val keystoreFileName: String,
    val publicCertDerBase64: String
)

data class ApkPackageInfo(
    val fileName: String,
    val fileSizeBytes: Long,
    val packageName: String?,
    val versionName: String?,
    val versionCode: Long?,
    val minSdkVersion: Int?,
    val targetSdkVersion: Int?,
    val isSigned: Boolean,
    val isSignatureValid: Boolean,
    val signatureSchemes: List<String>,
    val certificates: List<CertificateDetails>,
    val verificationErrors: List<String>,
    val verificationWarnings: List<String>,
    val hasV3Lineage: Boolean = false,
    val splitName: String? = null,
    val isFeatureSplit: Boolean = false,
    val apkFileSha256: String? = null,
    val isDebuggable: Boolean = false,
    val parseError: String? = null
)

enum class CertificateValidityState {
    VALID,
    EXPIRING_SOON,
    EXPIRED,
    NOT_YET_VALID;

    companion object {
        private const val THIRTY_DAYS_MS = 30L * 24L * 60L * 60L * 1000L

        fun evaluate(
            validFromMillis: Long,
            validUntilMillis: Long,
            nowMillis: Long = System.currentTimeMillis()
        ): CertificateValidityState = when {
            nowMillis < validFromMillis -> NOT_YET_VALID
            nowMillis > validUntilMillis -> EXPIRED
            validUntilMillis - nowMillis <= THIRTY_DAYS_MS -> EXPIRING_SOON
            else -> VALID
        }
    }
}

data class ApkVerificationResult(
    val fileName: String,
    val fileSizeBytes: Long,
    val isVerified: Boolean,
    val schemesDetected: List<String>,
    val certificates: List<CertificateDetails>,
    val packageInfo: ApkPackageInfo?,
    val errors: List<String>,
    val warnings: List<String>,
    val hasSigningLineage: Boolean = false,
    val lineageCertificateFingerprints: List<String> = emptyList()
)

enum class SigningFailureStep(val label: String) {
    READ_SOURCE("读取源APK"),
    LOAD_KEYSTORE("加载PKCS12"),
    EXECUTE_APKSIG("执行apksig"),
    WRITE_OUTPUT("写入输出流")
}

data class ApkSigningResult(
    val signedSuccessfully: Boolean,
    val verifiedSuccessfully: Boolean,
    val signingError: String? = null,
    val verificationError: String? = null,
    val outputFileName: String? = null,
    val outputDestinationLabel: String? = null,
    val outputDestinationUri: String? = null,
    val outputFileSizeBytes: Long = 0L,
    val outputFileExists: Boolean = false,
    val signerAlias: String? = null,
    val signerCommonName: String? = null,
    val failureStep: SigningFailureStep? = null,
    val failureExceptionType: String? = null,
    val failureDetail: String? = null,
    val schemesApplied: List<String> = emptyList(),
    val signerFingerprint: String? = null,
    val outputFileSha256: String? = null,
    val verificationResult: ApkVerificationResult? = null
) {
    val isCompleteSuccess: Boolean
        get() = signedSuccessfully && verifiedSuccessfully && outputFileExists && outputFileSizeBytes > 0L

    companion object {
        fun extractCommonName(subjectDn: String?): String {
            if (subjectDn.isNullOrBlank()) return "未知"
            val match = Regex("""(?:^|,)\s*CN=([^,]+)""", RegexOption.IGNORE_CASE).find(subjectDn)
            return match?.groupValues?.getOrNull(1)?.replace("\\,", ",")
                ?.replace("\\=", "=")?.trim()?.ifBlank { subjectDn } ?: subjectDn
        }
    }
}

enum class CompatibilityStatus {
    COMPATIBLE_FOR_UPDATE,
    INCOMPATIBLE_SIGNATURE,
    PACKAGE_NAME_MISMATCH,
    VERSION_CONFLICT,
    UNVERIFIED
}

data class CompatibilityReport(
    val status: CompatibilityStatus,
    val headline: String,
    val reason: String,
    val installedApk: ApkPackageInfo,
    val candidateApk: ApkPackageInfo,
    val minSdkNote: String? = null,
    val lineageNote: String? = null
)

enum class OperationType(val displayLabel: String) {
    SIGN_APK("Sign APK"),
    VERIFY_APK("Verify APK"),
    SIGN_APKS("Sign APKS"),
    SIGN_XAPK("Sign XAPK"),
    SIGN_DETACHED_FILE("Sign File (.sig)"),
    VERIFY_DETACHED_FILE("Verify File (.sig)"),
    SIGN_PDF("Sign PDF"),
    CREATE_IDENTITY("Create Identity"),
    EXPORT_BACKUP("Export Backup"),
    RESTORE_BACKUP("Restore Identity"),
    COMPATIBILITY_CHECK("Compatibility Check")
}

enum class OperationOutcome(val displayLabel: String) {
    SUCCESS("Success"),
    FAILED("Failed")
}

data class OperationRecord(
    val id: Long = 0L,
    val timestampMillis: Long,
    val sourceApkName: String,
    val outputApkName: String?,
    val operationType: OperationType,
    val signingIdentityFingerprint: String?,
    val result: OperationOutcome,
    val detailMessage: String
)
