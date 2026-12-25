package com.example.engine.inspector

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.example.domain.model.ApkPackageInfo
import com.example.domain.model.ApkVerificationResult
import com.example.engine.identity.CertificateFingerprintUtil
import com.example.engine.signing.ApkSigningEngine
import java.io.File
import java.util.zip.ZipFile

class ApkInspector(
    private val context: Context?,
    private val signingEngine: ApkSigningEngine
) {

    fun inspectApk(
        apkFile: File,
        displayName: String = apkFile.name
    ): ApkPackageInfo {
        if (!apkFile.exists() || !apkFile.isFile || apkFile.length() == 0L) {
            return ApkPackageInfo(
                fileName = displayName,
                fileSizeBytes = 0L,
                packageName = null,
                versionName = null,
                versionCode = null,
                minSdkVersion = null,
                targetSdkVersion = null,
                isSigned = false,
                isSignatureValid = false,
                signatureSchemes = emptyList(),
                certificates = emptyList(),
                verificationErrors = listOf("APK file is missing or empty."),
                verificationWarnings = emptyList(),
                parseError = "APK file is missing or empty."
            )
        }

        var manifestInfo = ParsedManifestInfo()
        var parseError: String? = null
        var axmlParseFailure: String? = null

        try {
            ZipFile(apkFile).use { zip ->
                val manifestEntry = zip.getEntry("AndroidManifest.xml")
                    ?: throw IllegalArgumentException("Missing AndroidManifest.xml — file is not a valid Android APK.")
                if (manifestEntry.size > 16 * 1024 * 1024) {
                    throw IllegalArgumentException("AndroidManifest.xml exceeds maximum expected size.")
                }
                val manifestBytes = zip.getInputStream(manifestEntry).use { it.readBytes() }
                try {
                    manifestInfo = BinaryManifestParser.parse(manifestBytes)
                } catch (e: Exception) {
                    axmlParseFailure = e.message ?: e::class.java.simpleName
                }
            }
        } catch (e: Exception) {
            parseError = "Invalid APK archive: ${e.message ?: e::class.java.simpleName}"
        }

        // Supplement with Android PackageManager if available on device and any field was missing
        val ctx = context
        var recoveredByPm = false
        if (ctx != null && parseError == null &&
            (manifestInfo.packageName == null || manifestInfo.versionCode == null || manifestInfo.minSdkVersion == null)
        ) {
            runCatching {
                val pm = ctx.packageManager
                val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageArchiveInfo(
                        apkFile.absolutePath,
                        PackageManager.PackageInfoFlags.of(0)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
                }
                if (pkgInfo != null) {
                    recoveredByPm = true
                    val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        pkgInfo.longVersionCode
                    } else {
                        @Suppress("DEPRECATION")
                        pkgInfo.versionCode.toLong()
                    }
                    manifestInfo = manifestInfo.copy(
                        packageName = manifestInfo.packageName ?: pkgInfo.packageName,
                        versionName = manifestInfo.versionName ?: pkgInfo.versionName,
                        versionCode = manifestInfo.versionCode ?: vCode,
                        minSdkVersion = manifestInfo.minSdkVersion ?: pkgInfo.applicationInfo?.minSdkVersion,
                        targetSdkVersion = manifestInfo.targetSdkVersion ?: pkgInfo.applicationInfo?.targetSdkVersion,
                        isDebuggable = manifestInfo.isDebuggable ||
                            ((pkgInfo.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                    )
                }
            }
        }

        if (parseError == null && axmlParseFailure != null && !recoveredByPm) {
            parseError = "Invalid APK archive: $axmlParseFailure"
        }

        val verifyResult = signingEngine.verifyApk(
            apkFile = apkFile,
            displayName = displayName,
            minCheckedPlatformVersion = manifestInfo.minSdkVersion
        )

        val fileSha256 = runCatching { CertificateFingerprintUtil.sha256FileHex(apkFile) }.getOrNull()

        return ApkPackageInfo(
            fileName = displayName,
            fileSizeBytes = apkFile.length(),
            packageName = manifestInfo.packageName,
            versionName = manifestInfo.versionName,
            versionCode = manifestInfo.versionCode,
            minSdkVersion = manifestInfo.minSdkVersion,
            targetSdkVersion = manifestInfo.targetSdkVersion,
            isSigned = verifyResult.certificates.isNotEmpty() || verifyResult.schemesDetected.isNotEmpty(),
            isSignatureValid = verifyResult.isVerified,
            signatureSchemes = verifyResult.schemesDetected,
            certificates = verifyResult.certificates,
            verificationErrors = verifyResult.errors,
            verificationWarnings = verifyResult.warnings,
            hasV3Lineage = verifyResult.hasSigningLineage,
            parseError = parseError,
            splitName = manifestInfo.splitName,
            isFeatureSplit = manifestInfo.isFeatureSplit,
            apkFileSha256 = fileSha256,
            isDebuggable = manifestInfo.isDebuggable
        )
    }

    fun inspectAndVerify(
        apkFile: File,
        displayName: String = apkFile.name,
        minCheckedPlatformVersionOverride: Int? = null
    ): ApkVerificationResult {
        val pkgInfo = inspectApk(apkFile, displayName)
        val effectiveMinSdk = minCheckedPlatformVersionOverride ?: pkgInfo.minSdkVersion
        val verify = signingEngine.verifyApk(
            apkFile = apkFile,
            displayName = displayName,
            minCheckedPlatformVersion = effectiveMinSdk
        )
        val combinedErrors = buildList {
            if (pkgInfo.parseError != null) add(pkgInfo.parseError)
            addAll(verify.errors)
        }.distinct()

        val isFullyVerified = verify.isVerified && pkgInfo.parseError == null
        return verify.copy(
            isVerified = isFullyVerified,
            packageInfo = pkgInfo,
            errors = combinedErrors
        )
    }
}
