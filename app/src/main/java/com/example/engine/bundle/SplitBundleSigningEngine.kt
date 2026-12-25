package com.example.engine.bundle

import com.example.domain.model.ApkSigningResult
import com.example.domain.model.SignatureSchemeSelection
import com.example.engine.identity.CertificateFingerprintUtil
import com.example.engine.inspector.ApkInspector
import com.example.engine.signing.ApkSigningEngine
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class SplitBundleSigningEngine(
    private val signingEngine: ApkSigningEngine,
    private val apkInspector: ApkInspector,
    private val workRootDir: File
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    init {
        workRootDir.mkdirs()
    }

    fun detectFormat(file: File, displayName: String): BundleFormat? {
        val lower = displayName.lowercase(Locale.ROOT)
        if (lower.endsWith(".apks")) return BundleFormat.APKS
        if (lower.endsWith(".xapk")) return BundleFormat.XAPK

        if (!file.exists() || !file.isFile || file.length() == 0L) return null
        return runCatching {
            ZipFile(file).use { zip ->
                val entries = zip.entries().asSequence().map { it.name.lowercase(Locale.ROOT) }.toList()
                val hasManifestJson = entries.any { it == "manifest.json" || it.endsWith("/manifest.json") }
                val hasObb = entries.any { it.endsWith(".obb") }
                val apkCount = entries.count { it.endsWith(".apk") }
                when {
                    apkCount == 0 -> null
                    hasManifestJson || hasObb -> BundleFormat.XAPK
                    apkCount >= 1 && (entries.any { it == "toc.pb" || it == "info.json" || it.contains("splits/") }) ->
                        BundleFormat.APKS
                    apkCount >= 2 -> BundleFormat.APKS
                    else -> null
                }
            }
        }.getOrNull()
    }

    fun inspectBundle(
        bundleFile: File,
        displayName: String,
        forcedFormat: BundleFormat? = null
    ): BundleInspectionReport {
        val detectedFormat = forcedFormat ?: detectFormat(bundleFile, displayName) ?: BundleFormat.APKS
        if (!bundleFile.exists() || !bundleFile.isFile || bundleFile.length() == 0L) {
            return BundleInspectionReport(
                format = detectedFormat,
                fileName = displayName,
                fileSizeBytes = 0L,
                apkComponents = emptyList(),
                preservedEntries = emptyList(),
                totalArchiveEntries = 0,
                issues = listOf("归档损坏：输入文件不存在或为空。")
            )
        }

        val sessionDir = createSessionDir("inspect")
        val issues = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val apkComponents = mutableListOf<BundleApkComponent>()
        val preservedEntries = mutableListOf<BundleResourceEntry>()
        var xapkManifest: XapkManifestInfo? = null
        var totalEntries = 0

        try {
            ZipFile(bundleFile).use { zip ->
                val entryList = zip.entries().asSequence().toList()
                totalEntries = entryList.size

                // First validate all entry paths against ZIP slip
                for (entry in entryList) {
                    if (entry.isDirectory) continue
                    val safePath = normalizeEntryPath(entry.name)
                    if (safePath == null) {
                        issues.add("安全拒绝：压缩包包含非法路径越界条目 \"${entry.name}\"。")
                        return BundleInspectionReport(
                            format = detectedFormat,
                            fileName = displayName,
                            fileSizeBytes = bundleFile.length(),
                            apkComponents = emptyList(),
                            preservedEntries = emptyList(),
                            totalArchiveEntries = totalEntries,
                            issues = issues
                        )
                    }
                }

                // Parse XAPK manifest.json if present (root-level preferred)
                val manifestEntry = entryList.firstOrNull {
                    !it.isDirectory && normalizeEntryPath(it.name)?.equals("manifest.json", ignoreCase = true) == true
                } ?: entryList.firstOrNull {
                    !it.isDirectory && normalizeEntryPath(it.name)?.lowercase(Locale.ROOT)?.endsWith("/manifest.json") == true
                }
                if (manifestEntry != null && manifestEntry.size <= 4 * 1024 * 1024) {
                    val rawJson = zip.getInputStream(manifestEntry).use {
                        it.readBytes().toString(StandardCharsets.UTF_8)
                    }
                    runCatching {
                        xapkManifest = json.decodeFromString<XapkManifestInfo>(rawJson)
                    }.onFailure { err ->
                        warnings.add("manifest.json 解析失败（将按原始字节保留）：${err.message ?: err::class.java.simpleName}")
                    }
                }

                if (detectedFormat == BundleFormat.XAPK && xapkManifest == null) {
                    warnings.add("未找到可解析的 XAPK manifest.json，仍会检查并保留全部内部文件。")
                }

                val manifestSplitMap = xapkManifest?.splitApks
                    ?.associate { (normalizeEntryPath(it.file) ?: it.file) to it.id }
                    .orEmpty()

                var index = 0
                for (entry in entryList) {
                    if (entry.isDirectory) continue
                    val normalizedPath = normalizeEntryPath(entry.name) ?: continue
                    val lower = normalizedPath.lowercase(Locale.ROOT)
                    if (lower.endsWith(".apk")) {
                        index++
                        val tempApk = File(sessionDir, "part_$index.apk")
                        zip.getInputStream(entry).use { input ->
                            copyStreamToFile(input, tempApk)
                        }
                        val info = apkInspector.inspectApk(tempApk, normalizedPath)
                        val role = classifyRole(
                            entryPath = normalizedPath,
                            splitName = info.splitName,
                            isFeatureSplit = info.isFeatureSplit,
                            xapkSplitId = manifestSplitMap[normalizedPath]
                        )
                        val firstFp = info.certificates.firstOrNull()?.sha256Fingerprint
                        apkComponents.add(
                            BundleApkComponent(
                                entryPath = normalizedPath,
                                role = role,
                                sizeBytes = tempApk.length(),
                                packageName = info.packageName,
                                versionCode = info.versionCode,
                                versionName = info.versionName,
                                minSdkVersion = info.minSdkVersion,
                                splitName = info.splitName,
                                isFeatureSplit = info.isFeatureSplit,
                                isSigned = info.isSigned,
                                isSignatureValid = info.isSignatureValid,
                                schemesDetected = info.signatureSchemes,
                                sha256Fingerprint = firstFp,
                                parseError = info.parseError
                            )
                        )
                        if (info.parseError != null) {
                            issues.add("组件解析异常：$normalizedPath (${info.parseError})")
                        }
                        tempApk.delete()
                    } else {
                        val (size, sha256) = zip.getInputStream(entry).use { computeSizeAndSha256(it) }
                        preservedEntries.add(
                            BundleResourceEntry(
                                entryPath = normalizedPath,
                                sizeBytes = size,
                                isObbExpansion = lower.endsWith(".obb"),
                                isManifestJson = lower == "manifest.json" || lower.endsWith("/manifest.json"),
                                sha256Hex = sha256
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            issues.add("归档损坏：无法读取 ${detectedFormat.displayLabel} 结构（${e.message ?: e::class.java.simpleName}）。")
        } finally {
            sessionDir.deleteRecursively()
        }

        if (apkComponents.isEmpty() && issues.none { it.startsWith("归档损坏") || it.startsWith("安全拒绝") }) {
            issues.add("未在压缩包内找到任何 APK 组件，无法按 ${detectedFormat.displayLabel} 处理。")
        }

        val distinctPackages = apkComponents.mapNotNull { it.packageName }.filter { it.isNotBlank() }.distinct()
        val hasPkgMismatch = distinctPackages.size > 1
        if (hasPkgMismatch) {
            issues.add("包名不一致：内部包含多个不同包名（${distinctPackages.joinToString(", ")}）。")
        }

        val distinctVersions = apkComponents.mapNotNull { it.versionCode }.distinct()
        val hasVersionMismatch = distinctVersions.size > 1
        if (hasVersionMismatch) {
            warnings.add("版本号差异：内部 APK 的 versionCode 不完全一致（${distinctVersions.joinToString(", ")}）。")
        }

        val distinctOriginalSigs = apkComponents.mapNotNull { it.sha256Fingerprint }.distinct()
        val hasOrigSigMismatch = distinctOriginalSigs.size > 1
        if (hasOrigSigMismatch) {
            warnings.add("原签名不一致：集合内原有 APK 使用了 ${distinctOriginalSigs.size} 种不同证书指纹，重新签名将统一为同一身份。")
        }

        val baseCount = apkComponents.count { it.role == SplitComponentRole.BASE }
        if (apkComponents.isNotEmpty() && baseCount == 0) {
            warnings.add("未明确识别到 base APK，请确认集合包含主包或检查内部命名。")
        }

        val manifest = xapkManifest
        if (detectedFormat == BundleFormat.XAPK && manifest != null) {
            if (manifest.packageName.isNotBlank() && distinctPackages.isNotEmpty() &&
                distinctPackages.none { it == manifest.packageName }
            ) {
                issues.add("XAPK manifest.json 包名（${manifest.packageName}）与内部 APK（${distinctPackages.joinToString(", ")}）不匹配。")
            }
            manifest.expansions.forEach { exp ->
                val expPath = normalizeEntryPath(exp.file)
                if (expPath != null && preservedEntries.none { it.entryPath == expPath }) {
                    warnings.add("manifest.json 声明的扩展资源未在归档中找到：${exp.file}")
                }
            }
        }

        return BundleInspectionReport(
            format = detectedFormat,
            fileName = displayName,
            fileSizeBytes = bundleFile.length(),
            apkComponents = apkComponents,
            preservedEntries = preservedEntries,
            totalArchiveEntries = totalEntries,
            xapkManifest = xapkManifest,
            hasPackageMismatch = hasPkgMismatch,
            hasVersionMismatch = hasVersionMismatch,
            hasOriginalSignatureMismatch = hasOrigSigMismatch,
            issues = issues,
            warnings = warnings
        )
    }

    fun signAndVerifyBundle(
        sourceBundleFile: File,
        sourceDisplayName: String,
        outputBundleFile: File,
        outputDisplayName: String,
        format: BundleFormat,
        keyAlias: String,
        subjectDn: String,
        expectedSha256Fingerprint: String,
        privateKey: PrivateKey,
        certificateChain: List<X509Certificate>,
        schemes: SignatureSchemeSelection
    ): BundleSigningReport {
        val signerCn = ApkSigningResult.extractCommonName(subjectDn)
        if (!sourceBundleFile.exists() || !sourceBundleFile.isFile || sourceBundleFile.length() == 0L) {
            return failedReport(
                format = format,
                sourceFileName = sourceDisplayName,
                signerAlias = keyAlias,
                signerCn = signerCn,
                signerFp = expectedSha256Fingerprint,
                step = "读取源包",
                exceptionType = "FileNotFoundException",
                detail = "源 ${format.displayLabel} 文件不存在或为空。"
            )
        }
        if (sourceBundleFile.canonicalPath == outputBundleFile.canonicalPath) {
            return failedReport(
                format = format,
                sourceFileName = sourceDisplayName,
                signerAlias = keyAlias,
                signerCn = signerCn,
                signerFp = expectedSha256Fingerprint,
                step = "检查输出路径",
                exceptionType = "IllegalArgumentException",
                detail = "禁止覆盖原始 ${format.displayLabel} 文件，必须写入独立输出文件。"
            )
        }

        val sourceShaBefore = sha256File(sourceBundleFile)
        val sessionDir = createSessionDir("sign")
        val outcomes = mutableListOf<ComponentSignOutcome>()
        val notes = mutableListOf<String>()
        val preservedChecksums = linkedMapOf<String, Pair<Long, String>>()
        val manifestRefMap = mutableMapOf<String, String>()

        try {
            // 1. Validate archive & inspect structure
            val inspection = inspectBundle(sourceBundleFile, sourceDisplayName, format)
            if (inspection.issues.any { it.startsWith("安全拒绝") || it.startsWith("归档损坏") }) {
                return failedReport(
                    format = format,
                    sourceFileName = sourceDisplayName,
                    signerAlias = keyAlias,
                    signerCn = signerCn,
                    signerFp = expectedSha256Fingerprint,
                    step = "解析归档结构",
                    exceptionType = "ZipException",
                    detail = inspection.issues.joinToString("；")
                )
            }
            if (inspection.apkComponents.isEmpty()) {
                return failedReport(
                    format = format,
                    sourceFileName = sourceDisplayName,
                    signerAlias = keyAlias,
                    signerCn = signerCn,
                    signerFp = expectedSha256Fingerprint,
                    step = "解析归档结构",
                    exceptionType = "IllegalStateException",
                    detail = "集合内未发现任何可签名的 APK 组件。"
                )
            }
            if (inspection.hasPackageMismatch) {
                return failedReport(
                    format = format,
                    sourceFileName = sourceDisplayName,
                    signerAlias = keyAlias,
                    signerCn = signerCn,
                    signerFp = expectedSha256Fingerprint,
                    step = "一致性检查",
                    exceptionType = "IllegalStateException",
                    detail = "包名不一致，已拒绝盲目统一签名：${inspection.issues.joinToString("；")}"
                )
            }
            inspection.warnings.forEach { notes.add(it) }
            inspection.xapkManifest?.splitApks?.forEach {
                val p = normalizeEntryPath(it.file) ?: it.file
                manifestRefMap[p] = it.id
            }

            // Record preserved non-APK checksums before repackaging
            inspection.preservedEntries.forEach { res ->
                if (res.sha256Hex != null) {
                    preservedChecksums[res.entryPath] = res.sizeBytes to res.sha256Hex
                }
            }

            // 2. Sign every internal APK and repackage preserving exact directory structure & non-APK bytes
            outputBundleFile.parentFile?.mkdirs()
            if (outputBundleFile.exists()) outputBundleFile.delete()

            val expectedMinSdkByPath = inspection.apkComponents.associate { it.entryPath to it.minSdkVersion }
            val effectiveSchemes = if (inspection.apkComponents.any { (it.minSdkVersion ?: 99) < 24 } && !schemes.v1Enabled) {
                notes.add("检测到集合中存在 minSdk < 24 的组件，已自动启用 v1 (JAR) 以保持兼容。")
                schemes.copy(v1Enabled = true)
            } else {
                schemes
            }

            val roleByPath = inspection.apkComponents.associate { it.entryPath to it.role }

            ZipFile(sourceBundleFile).use { inZip ->
                ZipOutputStream(FileOutputStream(outputBundleFile)).use { outZip ->
                    val entries = inZip.entries().asSequence().toList()
                    var idx = 0
                    for (entry in entries) {
                        if (entry.isDirectory) {
                            val dirName = normalizeEntryPath(entry.name.trimEnd('/')) ?: continue
                            val dirEntry = ZipEntry("$dirName/")
                            outZip.putNextEntry(dirEntry)
                            outZip.closeEntry()
                            continue
                        }

                        val normalizedPath = normalizeEntryPath(entry.name)
                            ?: throw SecurityException("拒绝非法路径条目：${entry.name}")
                        val lower = normalizedPath.lowercase(Locale.ROOT)

                        if (lower.endsWith(".apk")) {
                            idx++
                            val rawPart = File(sessionDir, "in_$idx.apk")
                            val signedPart = File(sessionDir, "out_$idx.apk")
                            inZip.getInputStream(entry).use { copyStreamToFile(it, rawPart) }

                            val minSdk = expectedMinSdkByPath[normalizedPath]
                            val signOutcome = signingEngine.signApk(
                                inputApk = rawPart,
                                outputApk = signedPart,
                                keyAlias = keyAlias,
                                privateKey = privateKey,
                                certificateChain = certificateChain,
                                schemes = effectiveSchemes,
                                minSdkVersionOverride = minSdk
                            )
                            rawPart.delete()

                            val role = roleByPath[normalizedPath] ?: classifyRole(
                                normalizedPath, null, false, manifestRefMap[normalizedPath]
                            )

                            if (!signOutcome.success || !signedPart.exists() || signedPart.length() == 0L) {
                                outcomes.add(
                                    ComponentSignOutcome(
                                        entryPath = normalizedPath,
                                        role = role,
                                        signedOk = false,
                                        verifiedOk = false,
                                        schemesDetected = emptyList(),
                                        sha256Fingerprint = null,
                                        outputSizeBytes = 0L,
                                        errorMessage = signOutcome.errorMessage ?: "签名未产生有效输出"
                                    )
                                )
                                return failedReport(
                                    format = format,
                                    sourceFileName = sourceDisplayName,
                                    signerAlias = keyAlias,
                                    signerCn = signerCn,
                                    signerFp = expectedSha256Fingerprint,
                                    step = "签名内部 APK ($normalizedPath)",
                                    exceptionType = signOutcome.exceptionType ?: "SigningException",
                                    detail = signOutcome.errorMessage ?: "内部 APK 签名失败",
                                    outcomes = outcomes,
                                    preservedCount = preservedChecksums.size,
                                    notes = notes
                                )
                            }

                            // Write signed APK into archive using STORED (optimal for APK/split installers)
                            writeFileStoredToZip(outZip, normalizedPath, signedPart)
                            signedPart.delete()
                        } else {
                            // Preserve non-APK entry byte-for-byte with original compression method when safe
                            val tempRes = File(sessionDir, "res_${UUID.randomUUID()}")
                            inZip.getInputStream(entry).use { copyStreamToFile(it, tempRes) }
                            val useStored = entry.method == ZipEntry.STORED || lower.endsWith(".obb")
                            if (useStored) {
                                writeFileStoredToZip(outZip, normalizedPath, tempRes)
                            } else {
                                val outEntry = ZipEntry(normalizedPath)
                                outEntry.method = ZipEntry.DEFLATED
                                outZip.putNextEntry(outEntry)
                                FileInputStream(tempRes).use { it.copyTo(outZip, 64 * 1024) }
                                outZip.closeEntry()
                            }
                            tempRes.delete()
                        }
                    }
                    outZip.finish()
                }
            }

            // 3. Re-open packaged output and verify every internal APK + preserved entry checksums
            val verifyOutcomes = mutableListOf<ComponentSignOutcome>()
            val verifiedPreserved = mutableMapOf<String, Pair<Long, String>>()
            val seenFingerprints = mutableSetOf<String>()

            ZipFile(outputBundleFile).use { outZip ->
                val entries = outZip.entries().asSequence().toList()
                var vIdx = 0
                for (entry in entries) {
                    if (entry.isDirectory) continue
                    val normalizedPath = normalizeEntryPath(entry.name) ?: continue
                    val lower = normalizedPath.lowercase(Locale.ROOT)
                    if (lower.endsWith(".apk")) {
                        vIdx++
                        val verifyPart = File(sessionDir, "verify_$vIdx.apk")
                        outZip.getInputStream(entry).use { copyStreamToFile(it, verifyPart) }
                        val minSdk = expectedMinSdkByPath[normalizedPath]
                            ?: if (!effectiveSchemes.v1Enabled) 24 else null
                        val vResult = signingEngine.verifyApk(
                            apkFile = verifyPart,
                            displayName = normalizedPath,
                            minCheckedPlatformVersion = minSdk
                        )
                        val fp = vResult.certificates.firstOrNull()?.sha256Fingerprint
                        if (fp != null) seenFingerprints.add(fp.uppercase(Locale.ROOT))
                        val matchesIdentity = fp != null && fp.equals(expectedSha256Fingerprint, ignoreCase = true)
                        val role = roleByPath[normalizedPath] ?: classifyRole(
                            normalizedPath, null, false, manifestRefMap[normalizedPath]
                        )
                        verifyOutcomes.add(
                            ComponentSignOutcome(
                                entryPath = normalizedPath,
                                role = role,
                                signedOk = true,
                                verifiedOk = vResult.isVerified && matchesIdentity,
                                schemesDetected = vResult.schemesDetected,
                                sha256Fingerprint = fp,
                                outputSizeBytes = verifyPart.length(),
                                errorMessage = when {
                                    !vResult.isVerified -> vResult.errors.joinToString("; ").ifBlank { "验签未通过" }
                                    !matchesIdentity -> "签后证书指纹与所选身份不一致"
                                    else -> null
                                }
                            )
                        )
                        verifyPart.delete()
                    } else {
                        val (size, sha) = outZip.getInputStream(entry).use { computeSizeAndSha256(it) }
                        verifiedPreserved[normalizedPath] = size to sha
                    }
                }
            }

            val allVerified = verifyOutcomes.isNotEmpty() && verifyOutcomes.all { it.verifiedOk }
            val allFingerprintsConsistent = seenFingerprints.size == 1 &&
                seenFingerprints.first().equals(expectedSha256Fingerprint, ignoreCase = true)
            val preservedIntact = preservedChecksums.all { (path, pair) ->
                verifiedPreserved[path] == pair
            } && verifiedPreserved.size == preservedChecksums.size

            val sourceUnchanged = sourceShaBefore == sha256File(sourceBundleFile)
            val outputExists = outputBundleFile.exists() && outputBundleFile.length() > 0L
            val outputSize = if (outputExists) outputBundleFile.length() else 0L

            if (!preservedIntact) {
                notes.add("警告：重封装后部分非 APK 元数据或资源校验与原包不一致。")
            }
            if (!allFingerprintsConsistent) {
                notes.add("警告：输出集合内各 APK 的签名证书指纹未完全一致。")
            }

            val firstFailure = verifyOutcomes.firstOrNull { !it.verifiedOk }
            return BundleSigningReport(
                format = format,
                sourceFileName = sourceDisplayName,
                outputFileName = outputDisplayName,
                outputExists = outputExists,
                outputSizeBytes = outputSize,
                originalSourceUnchanged = sourceUnchanged,
                signedSuccessfully = true,
                allComponentsVerified = allVerified,
                allFingerprintsConsistent = allFingerprintsConsistent,
                preservedEntriesIntact = preservedIntact,
                signerAlias = keyAlias,
                signerCommonName = signerCn,
                signerSha256Fingerprint = expectedSha256Fingerprint,
                componentOutcomes = verifyOutcomes,
                preservedEntryCount = verifiedPreserved.size,
                failureStep = when {
                    !allVerified -> "签后逐包验签"
                    !allFingerprintsConsistent -> "签名指纹一致性校验"
                    !preservedIntact -> "元数据与资源完整性校验"
                    else -> null
                },
                failureExceptionType = if (!allVerified || !allFingerprintsConsistent || !preservedIntact) {
                    "BundleVerificationException"
                } else null,
                failureDetail = when {
                    !allVerified -> firstFailure?.let { "${it.entryPath}: ${it.errorMessage}" } ?: "部分内部 APK 验签失败"
                    !allFingerprintsConsistent -> "输出集合中存在多种签名指纹或与选定身份不匹配"
                    !preservedIntact -> "重封装后非 APK 文件数量或 SHA-256 校验不一致"
                    else -> null
                },
                notes = notes
            )
        } catch (e: Throwable) {
            outputBundleFile.delete()
            return failedReport(
                format = format,
                sourceFileName = sourceDisplayName,
                signerAlias = keyAlias,
                signerCn = signerCn,
                signerFp = expectedSha256Fingerprint,
                step = "重封装与处理",
                exceptionType = e::class.java.simpleName,
                detail = e.message ?: e.toString(),
                outcomes = outcomes,
                preservedCount = preservedChecksums.size,
                notes = notes
            )
        } finally {
            sessionDir.deleteRecursively()
        }
    }

    private fun failedReport(
        format: BundleFormat,
        sourceFileName: String,
        signerAlias: String,
        signerCn: String,
        signerFp: String,
        step: String,
        exceptionType: String,
        detail: String,
        outcomes: List<ComponentSignOutcome> = emptyList(),
        preservedCount: Int = 0,
        notes: List<String> = emptyList()
    ) = BundleSigningReport(
        format = format,
        sourceFileName = sourceFileName,
        outputFileName = null,
        outputExists = false,
        outputSizeBytes = 0L,
        originalSourceUnchanged = true,
        signedSuccessfully = false,
        allComponentsVerified = false,
        allFingerprintsConsistent = false,
        preservedEntriesIntact = false,
        signerAlias = signerAlias,
        signerCommonName = signerCn,
        signerSha256Fingerprint = signerFp,
        componentOutcomes = outcomes,
        preservedEntryCount = preservedCount,
        failureStep = step,
        failureExceptionType = exceptionType,
        failureDetail = detail,
        notes = notes
    )

    private fun classifyRole(
        entryPath: String,
        splitName: String?,
        isFeatureSplit: Boolean,
        xapkSplitId: String?
    ): SplitComponentRole {
        val fileName = entryPath.substringAfterLast('/').lowercase(Locale.ROOT)
        val splitLower = (splitName ?: xapkSplitId).orEmpty().lowercase(Locale.ROOT)
        return when {
            fileName == "base.apk" || fileName.startsWith("base-") || splitLower == "base" ->
                SplitComponentRole.BASE
            isFeatureSplit || fileName.contains("feature") || splitLower.startsWith("feature") ->
                SplitComponentRole.FEATURE
            splitLower.startsWith("config.") || fileName.contains("config.") ||
                fileName.startsWith("split_config") ||
                fileName.contains("arm64") || fileName.contains("armeabi") ||
                fileName.contains("x86") || fileName.contains("hdpi") ||
                fileName.contains("mdpi") || fileName.contains("xhdpi") ||
                fileName.contains("xxhdpi") || fileName.contains("xxxhdpi") ->
                SplitComponentRole.CONFIG
            !splitName.isNullOrBlank() && splitName != "base" -> SplitComponentRole.FEATURE
            else -> SplitComponentRole.UNKNOWN_APK
        }
    }

    private fun writeFileStoredToZip(outZip: ZipOutputStream, entryPath: String, file: File) {
        val crc = CRC32()
        var size = 0L
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buffer)
                if (read <= 0) break
                crc.update(buffer, 0, read)
                size += read
            }
        }
        val zipEntry = ZipEntry(entryPath).apply {
            method = ZipEntry.STORED
            this.size = size
            compressedSize = size
            this.crc = crc.value
        }
        outZip.putNextEntry(zipEntry)
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buffer)
                if (read <= 0) break
                outZip.write(buffer, 0, read)
            }
        }
        outZip.closeEntry()
    }

    private fun copyStreamToFile(input: InputStream, dest: File) {
        dest.parentFile?.mkdirs()
        FileOutputStream(dest).use { out ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                out.write(buf, 0, read)
            }
            out.flush()
        }
    }

    private fun computeSizeAndSha256(input: InputStream): Pair<Long, String> {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        var size = 0L
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            md.update(buf, 0, read)
            size += read
        }
        return size to md.digest().joinToString("") { "%02X".format(it) }
    }

    private fun sha256File(file: File): String =
        FileInputStream(file).use { computeSizeAndSha256(it).second }

    private fun createSessionDir(prefix: String): File =
        File(workRootDir, "${prefix}_${UUID.randomUUID()}").apply { mkdirs() }

    companion object {
        fun normalizeEntryPath(raw: String): String? {
            if (raw.isBlank()) return null
            val unified = raw.replace('\\', '/')
            if (unified.startsWith("/") || unified.contains('\u0000')) return null
            if (Regex("^[A-Za-z]:").containsMatchIn(unified)) return null
            val parts = unified.split('/')
            val clean = mutableListOf<String>()
            for (part in parts) {
                when (part) {
                    "", "." -> continue
                    ".." -> return null
                    else -> clean.add(part)
                }
            }
            return if (clean.isEmpty()) null else clean.joinToString("/")
        }
    }
}
