package com.example.engine.bundle

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class BundleFormat(val extension: String, val displayLabel: String) {
    APKS("apks", "APKS 拆分包"),
    XAPK("xapk", "XAPK 扩展安装包")
}

enum class SplitComponentRole(val label: String) {
    BASE("基础包 (Base)"),
    CONFIG("配置拆分 (Config)"),
    FEATURE("功能拆分 (Feature)"),
    UNKNOWN_APK("其他 APK")
}

data class BundleApkComponent(
    val entryPath: String,
    val role: SplitComponentRole,
    val sizeBytes: Long,
    val packageName: String?,
    val versionCode: Long?,
    val versionName: String?,
    val minSdkVersion: Int?,
    val splitName: String?,
    val isFeatureSplit: Boolean,
    val isSigned: Boolean,
    val isSignatureValid: Boolean,
    val schemesDetected: List<String>,
    val sha256Fingerprint: String?,
    val parseError: String? = null
)

data class BundleResourceEntry(
    val entryPath: String,
    val sizeBytes: Long,
    val isObbExpansion: Boolean,
    val isManifestJson: Boolean,
    val sha256Hex: String? = null
)

data class BundleInspectionReport(
    val format: BundleFormat,
    val fileName: String,
    val fileSizeBytes: Long,
    val apkComponents: List<BundleApkComponent>,
    val preservedEntries: List<BundleResourceEntry>,
    val totalArchiveEntries: Int,
    val xapkManifest: XapkManifestInfo? = null,
    val hasPackageMismatch: Boolean = false,
    val hasVersionMismatch: Boolean = false,
    val hasOriginalSignatureMismatch: Boolean = false,
    val issues: List<String> = emptyList(),
    val warnings: List<String> = emptyList()
) {
    val isValidArchive: Boolean
        get() = apkComponents.isNotEmpty() && issues.none { it.startsWith("归档损坏") || it.startsWith("安全拒绝") }
}

data class ComponentSignOutcome(
    val entryPath: String,
    val role: SplitComponentRole,
    val signedOk: Boolean,
    val verifiedOk: Boolean,
    val schemesDetected: List<String>,
    val sha256Fingerprint: String?,
    val outputSizeBytes: Long,
    val errorMessage: String? = null
)

data class BundleSigningReport(
    val format: BundleFormat,
    val sourceFileName: String,
    val outputFileName: String?,
    val outputExists: Boolean,
    val outputSizeBytes: Long,
    val originalSourceUnchanged: Boolean,
    val signedSuccessfully: Boolean,
    val allComponentsVerified: Boolean,
    val allFingerprintsConsistent: Boolean,
    val preservedEntriesIntact: Boolean,
    val signerAlias: String?,
    val signerCommonName: String?,
    val signerSha256Fingerprint: String?,
    val componentOutcomes: List<ComponentSignOutcome>,
    val preservedEntryCount: Int,
    val failureStep: String? = null,
    val failureExceptionType: String? = null,
    val failureDetail: String? = null,
    val notes: List<String> = emptyList()
) {
    val isCompleteSuccess: Boolean
        get() = signedSuccessfully &&
            allComponentsVerified &&
            allFingerprintsConsistent &&
            preservedEntriesIntact &&
            outputExists &&
            outputSizeBytes > 0L
}

@Serializable
data class XapkSplitRef(
    val file: String = "",
    val id: String = ""
)

@Serializable
data class XapkExpansionRef(
    val file: String = "",
    @SerialName("install_location") val installLocation: String = "",
    @SerialName("install_path") val installPath: String = ""
)

@Serializable
data class XapkManifestInfo(
    @SerialName("xapk_version") val xapkVersion: Int = 1,
    @SerialName("package_name") val packageName: String = "",
    val name: String = "",
    @SerialName("version_code") val versionCode: String = "",
    @SerialName("version_name") val versionName: String = "",
    @SerialName("min_sdk_version") val minSdkVersion: String = "",
    @SerialName("target_sdk_version") val targetSdkVersion: String = "",
    @SerialName("split_apks") val splitApks: List<XapkSplitRef> = emptyList(),
    val expansions: List<XapkExpansionRef> = emptyList()
)
