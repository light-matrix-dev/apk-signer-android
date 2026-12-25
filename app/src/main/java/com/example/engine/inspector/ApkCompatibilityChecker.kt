package com.example.engine.inspector

import com.example.domain.model.ApkPackageInfo
import com.example.domain.model.CompatibilityReport
import com.example.domain.model.CompatibilityStatus

object ApkCompatibilityChecker {

    fun compare(
        installedApk: ApkPackageInfo,
        candidateApk: ApkPackageInfo,
        installedLineageFingerprints: List<String> = emptyList(),
        candidateLineageFingerprints: List<String> = emptyList()
    ): CompatibilityReport {
        val minSdkNote = buildMinSdkNote(installedApk.minSdkVersion, candidateApk.minSdkVersion)

        // 1. Structural / cryptographic verification gate
        if (installedApk.parseError != null || candidateApk.parseError != null) {
            return CompatibilityReport(
                status = CompatibilityStatus.UNVERIFIED,
                headline = "UNVERIFIED",
                reason = buildString {
                    append("Cannot verify update compatibility because one or both APKs failed structural inspection. ")
                    installedApk.parseError?.let { append("Base APK: $it ") }
                    candidateApk.parseError?.let { append("Update APK: $it") }
                }.trim(),
                installedApk = installedApk,
                candidateApk = candidateApk,
                minSdkNote = minSdkNote
            )
        }

        if (!installedApk.isSignatureValid || !candidateApk.isSignatureValid ||
            installedApk.certificates.isEmpty() || candidateApk.certificates.isEmpty()
        ) {
            val details = buildList {
                if (!installedApk.isSignatureValid) {
                    add("Current APK signature could not be verified (${installedApk.verificationErrors.firstOrNull() ?: "unsigned or invalid"}). ")
                }
                if (!candidateApk.isSignatureValid) {
                    add("Candidate update APK signature could not be verified (${candidateApk.verificationErrors.firstOrNull() ?: "unsigned or invalid"}).")
                }
            }.joinToString("")

            return CompatibilityReport(
                status = CompatibilityStatus.UNVERIFIED,
                headline = "UNVERIFIED",
                reason = details.ifBlank { "One or both APKs lack a valid verified signature." },
                installedApk = installedApk,
                candidateApk = candidateApk,
                minSdkNote = minSdkNote
            )
        }

        // 2. Package name check
        val pkgA = installedApk.packageName
        val pkgB = candidateApk.packageName
        if (pkgA.isNullOrBlank() || pkgB.isNullOrBlank()) {
            return CompatibilityReport(
                status = CompatibilityStatus.UNVERIFIED,
                headline = "UNVERIFIED",
                reason = "Package name could not be extracted from AndroidManifest.xml in one or both APKs.",
                installedApk = installedApk,
                candidateApk = candidateApk,
                minSdkNote = minSdkNote
            )
        }
        if (pkgA != pkgB) {
            return CompatibilityReport(
                status = CompatibilityStatus.PACKAGE_NAME_MISMATCH,
                headline = "PACKAGE NAME MISMATCH",
                reason = "Package names do not match: '$pkgA' cannot be updated by '$pkgB'. Android treats these as separate applications.",
                installedApk = installedApk,
                candidateApk = candidateApk,
                minSdkNote = minSdkNote
            )
        }

        // 3. Signing certificate identity & lineage check
        val installedFingerprints = installedApk.certificates.map { it.sha256Fingerprint }.toSet()
        val candidateFingerprints = candidateApk.certificates.map { it.sha256Fingerprint }.toSet()

        val exactMatch = installedFingerprints == candidateFingerprints
        val lineageAuthorized = !exactMatch &&
            candidateLineageFingerprints.isNotEmpty() &&
            installedFingerprints.any { it in candidateLineageFingerprints }

        val lineageNote = when {
            lineageAuthorized -> "APK v3 signing certificate lineage authorizes key rotation from the prior certificate."
            installedApk.hasV3Lineage || candidateApk.hasV3Lineage -> "APK v3 signing certificate lineage detected."
            else -> null
        }

        if (!exactMatch && !lineageAuthorized) {
            return CompatibilityReport(
                status = CompatibilityStatus.INCOMPATIBLE_SIGNATURE,
                headline = "INCOMPATIBLE SIGNATURE",
                reason = "Signing certificates do not match (and no valid v3 key rotation lineage authorizes the new key). Android PackageManager will reject this update with INSTALL_FAILED_UPDATE_INCOMPATIBLE.",
                installedApk = installedApk,
                candidateApk = candidateApk,
                minSdkNote = minSdkNote,
                lineageNote = lineageNote
            )
        }

        // 4. Version code check
        val verA = installedApk.versionCode
        val verB = candidateApk.versionCode
        if (verA == null || verB == null) {
            return CompatibilityReport(
                status = CompatibilityStatus.UNVERIFIED,
                headline = "UNVERIFIED",
                reason = "Version code is missing from AndroidManifest.xml in one or both APKs.",
                installedApk = installedApk,
                candidateApk = candidateApk,
                minSdkNote = minSdkNote,
                lineageNote = lineageNote
            )
        }

        if (verB < verA) {
            return CompatibilityReport(
                status = CompatibilityStatus.VERSION_CONFLICT,
                headline = "VERSION CONFLICT",
                reason = "Candidate versionCode ($verB) is lower than current versionCode ($verA). Standard Android updates reject version downgrades (INSTALL_FAILED_VERSION_DOWNGRADE).",
                installedApk = installedApk,
                candidateApk = candidateApk,
                minSdkNote = minSdkNote,
                lineageNote = lineageNote
            )
        }

        if (verB == verA) {
            return CompatibilityReport(
                status = CompatibilityStatus.VERSION_CONFLICT,
                headline = "VERSION CONFLICT",
                reason = "Both APKs declare identical versionCode ($verA). Increment the candidate APK's versionCode above $verA for a standard over-the-top update.",
                installedApk = installedApk,
                candidateApk = candidateApk,
                minSdkNote = minSdkNote,
                lineageNote = lineageNote
            )
        }

        return CompatibilityReport(
            status = CompatibilityStatus.COMPATIBLE_FOR_UPDATE,
            headline = "COMPATIBLE FOR UPDATE",
            reason = "Package '$pkgB' matches, signing identity verified (${candidateFingerprints.first()}), and versionCode advances from $verA to $verB.",
            installedApk = installedApk,
            candidateApk = candidateApk,
            minSdkNote = minSdkNote,
            lineageNote = lineageNote
        )
    }

    private fun buildMinSdkNote(baseMinSdk: Int?, candidateMinSdk: Int?): String? {
        if (baseMinSdk == null && candidateMinSdk == null) return null
        if (baseMinSdk != null && candidateMinSdk != null && candidateMinSdk > baseMinSdk) {
            return "Notice: minSdkVersion increased from API $baseMinSdk to API $candidateMinSdk. Devices on older Android versions will no longer be eligible for this update."
        }
        return "minSdkVersion: Base API ${baseMinSdk ?: "?"} -> Update API ${candidateMinSdk ?: "?"}"
    }
}
