package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.ApkPackageInfo
import com.example.domain.model.ApkVerificationResult
import com.example.domain.model.CompatibilityReport
import com.example.domain.model.CompatibilityStatus
import com.example.domain.model.OperationStatus
import com.example.ui.components.ApkInfoSummaryCard
import com.example.ui.components.CertificateValidityBadge
import com.example.ui.components.FingerprintCopyBox
import com.example.ui.components.InfoKeyValueRow
import com.example.ui.components.OperationStatusBanner
import com.example.ui.components.UiFormatters
import com.example.ui.components.WarningCalloutCard
import com.example.ui.theme.LocalLightSignColors
import com.example.ui.viewmodel.CompatibilityUiState
import com.example.ui.viewmodel.VerifyApkUiState

@Composable
fun VerifyApkScreen(
    uiState: VerifyApkUiState,
    onSelectApkToVerify: (android.net.Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val openApkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onSelectApkToVerify(uri)
        }
    }

    val isBusy = uiState.status in setOf(OperationStatus.IMPORTING, OperationStatus.VERIFYING)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                OperationStatusBanner(
                    status = uiState.status,
                    detail = uiState.statusDetail,
                    errorMessage = uiState.errorMessage
                )
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "APK 密码学签名验证器",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "基于 Google apksig 对 v1、v2、v3 及 v3.1 签名进行真实加密校验；仅存在证书但未通过完整性校验的 APK 绝不会被标记为有效。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                openApkLauncher.launch(
                                    arrayOf(
                                        "application/vnd.android.package-archive",
                                        "application/octet-stream",
                                        "*/*"
                                    )
                                )
                            },
                            enabled = !isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("verify_select_apk_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.VerifiedUser,
                                contentDescription = "选择 APK 进行验签",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("选择 APK 进行验签")
                        }
                    }
                }
            }

            val result = uiState.verificationResult
            if (result != null) {
                item {
                    VerificationVerdictCard(result = result, onCopy = { label, fp ->
                        UiFormatters.copyToClipboard(context, label, fp)
                    })
                }
                if (result.packageInfo != null) {
                    item {
                        ApkInfoSummaryCard(
                            apkInfo = result.packageInfo,
                            title = "安装包详细信息"
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VerificationVerdictCard(
    result: ApkVerificationResult,
    onCopy: (String, String) -> Unit
) {
    val semantic = LocalLightSignColors.current
    val valid = result.isVerified
    val tint = if (valid) semantic.emerald else semantic.red
    val bg = if (valid) semantic.emeraldBg else semantic.redBg

    Card(
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("verification_verdict_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (valid) Icons.Filled.CheckCircle else Icons.Filled.Error,
                    contentDescription = if (valid) "签名有效" else "签名无效",
                    tint = tint
                )
                Column {
                    Text(
                        text = if (valid) "签名校验通过" else "签名无效 / 未通过校验",
                        style = MaterialTheme.typography.titleMedium,
                        color = tint
                    )
                    Text(
                        text = "${result.fileName} (${UiFormatters.formatFileSize(result.fileSizeBytes)})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (result.schemesDetected.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    result.schemesDetected.forEach { scheme ->
                        AssistChip(
                            onClick = {},
                            label = { Text("方案 $scheme") },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                labelColor = MaterialTheme.colorScheme.onSurface
                            )
                        )
                    }
                }
            }

            val fileSha256 = result.packageInfo?.apkFileSha256
            if (!fileSha256.isNullOrBlank()) {
                InfoKeyValueRow("文件 SHA-256", fileSha256, monospace = true)
            }

            if (result.certificates.isNotEmpty()) {
                HorizontalDivider(color = tint.copy(alpha = 0.25f))
                Text(
                    text = "签名证书列表（共 ${result.certificates.size} 个）",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                result.certificates.forEachIndexed { idx, cert ->
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "签名者 #${idx + 1}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                CertificateValidityBadge(
                                    validFromMillis = cert.validFromMillis,
                                    validUntilMillis = cert.validUntilMillis
                                )
                            }
                            InfoKeyValueRow("证书主体", cert.subjectDn)
                            InfoKeyValueRow("颁发者", cert.issuerDn)
                            InfoKeyValueRow("密钥算法", "${cert.publicKeyAlgorithm} (${cert.keySizeBits} 位)")
                            InfoKeyValueRow(
                                "有效期",
                                "${UiFormatters.formatDateOnly(cert.validFromMillis)} 至 ${UiFormatters.formatDateOnly(cert.validUntilMillis)}"
                            )
                            Text(
                                text = "SHA-256 指纹",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FingerprintCopyBox(
                                fingerprint = cert.sha256Fingerprint,
                                onCopy = { onCopy("SHA-256 指纹", cert.sha256Fingerprint) }
                            )
                        }
                    }
                }
            }

            if (result.hasSigningLineage && result.lineageCertificateFingerprints.isNotEmpty()) {
                HorizontalDivider(color = tint.copy(alpha = 0.25f))
                Text(
                    text = "v3 密钥轮换链（${result.lineageCertificateFingerprints.size} 个证书）",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                result.lineageCertificateFingerprints.forEachIndexed { idx, fp ->
                    FingerprintCopyBox(
                        fingerprint = fp,
                        subject = "轮换链节点 #${idx + 1}",
                        onCopy = { onCopy("轮换链指纹 #${idx + 1}", fp) }
                    )
                }
            }

            if (result.errors.isNotEmpty()) {
                HorizontalDivider(color = tint.copy(alpha = 0.25f))
                Text(
                    text = "校验错误详情",
                    style = MaterialTheme.typography.titleSmall,
                    color = semantic.red
                )
                result.errors.forEach { err ->
                    Text(
                        text = "• $err",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (result.warnings.isNotEmpty()) {
                Text(
                    text = "警告信息",
                    style = MaterialTheme.typography.titleSmall,
                    color = semantic.amber
                )
                result.warnings.forEach { warn ->
                    Text(
                        text = "• $warn",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            OutlinedButton(
                onClick = { onCopy("验签报告", formatVerificationReport(result)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("verify_copy_report_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text("复制验签报告")
            }
        }
    }
}

private fun formatVerificationReport(result: ApkVerificationResult): String = buildString {
    appendLine(if (result.isVerified) "✅ LIGHT SIGN 验签报告（通过）" else "❌ LIGHT SIGN 验签报告（未通过）")
    appendLine("文件：${result.fileName} (${UiFormatters.formatFileSize(result.fileSizeBytes)})")
    result.packageInfo?.let { info ->
        appendLine("包名：${info.packageName ?: "未知"}")
        appendLine("版本：${info.versionName ?: "?"} (${info.versionCode ?: "?"})")
        appendLine("SDK：minSdk=${info.minSdkVersion ?: "?"} / targetSdk=${info.targetSdkVersion ?: "?"}")
        if (info.isDebuggable) appendLine("属性：debuggable=true（调试包）")
        if (!info.apkFileSha256.isNullOrBlank()) appendLine("文件 SHA-256：${info.apkFileSha256}")
    }
    if (result.schemesDetected.isNotEmpty()) {
        appendLine("校验方案：${result.schemesDetected.joinToString(", ")}")
    }
    result.certificates.forEachIndexed { idx, cert ->
        appendLine("证书 #${idx + 1}：${cert.subjectDn}")
        appendLine("  算法：${cert.publicKeyAlgorithm}-${cert.keySizeBits}")
        appendLine("  有效期：${UiFormatters.formatDateOnly(cert.validFromMillis)} ~ ${UiFormatters.formatDateOnly(cert.validUntilMillis)}")
        appendLine("  SHA-256：${cert.sha256Fingerprint}")
        appendLine("  SHA-1：${cert.sha1Fingerprint}")
    }
    if (result.hasSigningLineage && result.lineageCertificateFingerprints.isNotEmpty()) {
        appendLine("v3 轮换链节点：${result.lineageCertificateFingerprints.size}")
    }
    if (result.errors.isNotEmpty()) {
        appendLine("错误：${result.errors.joinToString("; ")}")
    }
    if (result.warnings.isNotEmpty()) {
        appendLine("警告：${result.warnings.joinToString("; ")}")
    }
}

@Composable
fun CompatibilityScreen(
    uiState: CompatibilityUiState,
    onSelectInstalledApk: (android.net.Uri) -> Unit,
    onSelectCandidateApk: (android.net.Uri) -> Unit,
    onCompareNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val installedLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onSelectInstalledApk(uri)
    }
    val candidateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onSelectCandidateApk(uri)
    }

    val isBusy = uiState.status in setOf(OperationStatus.INSPECTING, OperationStatus.VERIFYING)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                OperationStatusBanner(
                    status = uiState.status,
                    detail = uiState.statusDetail,
                    errorMessage = uiState.errorMessage
                )
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "APK 更新兼容性检测",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "对比两个 APK 的应用包名、版本号递增关系、签名证书身份、v3 密钥轮换链及最低 SDK 要求。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        ApkSlotPicker(
                            slotLabel = "1. 基准 / 当前已安装 APK",
                            apk = uiState.installedApk,
                            enabled = !isBusy,
                            testTag = "compare_select_base_button",
                            onPick = {
                                installedLauncher.launch(
                                    arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")
                                )
                            }
                        )

                        ApkSlotPicker(
                            slotLabel = "2. 待覆盖更新 APK",
                            apk = uiState.candidateApk,
                            enabled = !isBusy,
                            testTag = "compare_select_candidate_button",
                            onPick = {
                                candidateLauncher.launch(
                                    arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")
                                )
                            }
                        )

                        Button(
                            onClick = onCompareNow,
                            enabled = !isBusy && uiState.installedApk != null && uiState.candidateApk != null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("compare_run_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CompareArrows,
                                contentDescription = "对比 APK",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("开始更新兼容性检测")
                        }
                    }
                }
            }

            if (uiState.report != null) {
                item {
                    CompatibilityReportCard(report = uiState.report)
                }
            }
        }
    }
}

@Composable
private fun ApkSlotPicker(
    slotLabel: String,
    apk: ApkPackageInfo?,
    enabled: Boolean,
    testTag: String,
    onPick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = slotLabel,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (apk != null) {
                Text(
                    text = "${apk.fileName} · ${apk.packageName ?: "未知包名"} · v${apk.versionName ?: "?"} (${apk.versionCode ?: "?"})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Text(
                    text = "尚未选择 APK 文件",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = onPick,
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(testTag)
            ) {
                Icon(
                    imageVector = Icons.Filled.FileOpen,
                    contentDescription = slotLabel,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(if (apk == null) "选择 APK" else "重新选择 APK")
            }
        }
    }
}

@Composable
private fun CompatibilityReportCard(report: CompatibilityReport) {
    val context = LocalContext.current
    val semantic = LocalLightSignColors.current
    val (bg, tint, icon) = when (report.status) {
        CompatibilityStatus.COMPATIBLE_FOR_UPDATE -> Triple(semantic.emeraldBg, semantic.emerald, Icons.Filled.CheckCircle)
        CompatibilityStatus.VERSION_CONFLICT -> Triple(semantic.amberBg, semantic.amber, Icons.Filled.Warning)
        CompatibilityStatus.INCOMPATIBLE_SIGNATURE,
        CompatibilityStatus.PACKAGE_NAME_MISMATCH,
        CompatibilityStatus.UNVERIFIED -> Triple(semantic.redBg, semantic.red, Icons.Filled.Error)
    }

    val (localizedHeadline, localizedReason) = localizedCompatibilityText(report)

    Card(
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("compatibility_report_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = localizedHeadline,
                    tint = tint
                )
                Text(
                    text = localizedHeadline,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = tint
                )
            }
            Text(
                text = localizedReason,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            val baseMin = report.installedApk.minSdkVersion
            val candMin = report.candidateApk.minSdkVersion
            if (baseMin != null || candMin != null) {
                val minSdkDisplay = if (baseMin != null && candMin != null && candMin > baseMin) {
                    "注意：最低 SDK 版本从 API $baseMin 提高到了 API $candMin，旧版本 Android 设备将无法安装此更新。"
                } else {
                    "最低 SDK：基准 API ${baseMin ?: "?"} -> 新版 API ${candMin ?: "?"}"
                }
                WarningCalloutCard(
                    text = minSdkDisplay,
                    tint = MaterialTheme.colorScheme.primary,
                    background = MaterialTheme.colorScheme.surface
                )
            }

            if (report.installedApk.hasV3Lineage || report.candidateApk.hasV3Lineage) {
                Text(
                    text = "检测到 APK v3 签名密钥轮换链（Signing Certificate Lineage）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            HorizontalDivider(color = tint.copy(alpha = 0.25f))

            InfoKeyValueRow(
                "基准应用",
                "${report.installedApk.packageName ?: "?"} (版本号 ${report.installedApk.versionCode ?: "?"})"
            )
            InfoKeyValueRow(
                "更新应用",
                "${report.candidateApk.packageName ?: "?"} (版本号 ${report.candidateApk.versionCode ?: "?"})"
            )
            InfoKeyValueRow(
                "基准签名",
                report.installedApk.certificates.firstOrNull()?.sha256Fingerprint ?: "未验证",
                monospace = true
            )
            InfoKeyValueRow(
                "更新签名",
                report.candidateApk.certificates.firstOrNull()?.sha256Fingerprint ?: "未验证",
                monospace = true
            )
            OutlinedButton(
                onClick = {
                    val reportText = buildString {
                        appendLine("LIGHT SIGN 更新兼容性报告：$localizedHeadline")
                        appendLine("结论：$localizedReason")
                        appendLine("基准：${report.installedApk.packageName ?: "?"} v${report.installedApk.versionName ?: "?"} (${report.installedApk.versionCode ?: "?"})")
                        appendLine("  签名：${report.installedApk.certificates.firstOrNull()?.sha256Fingerprint ?: "未验证"}")
                        appendLine("更新：${report.candidateApk.packageName ?: "?"} v${report.candidateApk.versionName ?: "?"} (${report.candidateApk.versionCode ?: "?"})")
                        append("  签名：${report.candidateApk.certificates.firstOrNull()?.sha256Fingerprint ?: "未验证"}")
                    }
                    UiFormatters.copyToClipboard(context, "兼容性报告", reportText)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("compare_copy_report_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text("复制对比报告")
            }
        }
    }
}

private fun localizedCompatibilityText(report: CompatibilityReport): Pair<String, String> {
    val base = report.installedApk
    val cand = report.candidateApk
    return when (report.status) {
        CompatibilityStatus.COMPATIBLE_FOR_UPDATE -> {
            val fp = cand.certificates.firstOrNull()?.sha256Fingerprint ?: ""
            "兼容更新（可覆盖安装）" to
                "应用包名「${cand.packageName}」一致，签名证书校验匹配（${fp.take(23)}...），且版本号从 ${base.versionCode} 升级至 ${cand.versionCode}。"
        }
        CompatibilityStatus.INCOMPATIBLE_SIGNATURE ->
            "签名不兼容" to
                "两个 APK 的签名证书不一致，且未检测到有效的 v3 密钥轮换授权链。Android 系统将拒绝覆盖安装（INSTALL_FAILED_UPDATE_INCOMPATIBLE）。"
        CompatibilityStatus.PACKAGE_NAME_MISMATCH ->
            "包名不匹配" to
                "两个 APK 的包名不同：「${base.packageName}」无法被「${cand.packageName}」覆盖更新，系统会将其视为两个独立应用。"
        CompatibilityStatus.VERSION_CONFLICT -> {
            val baseVer = base.versionCode ?: 0L
            val candVer = cand.versionCode ?: 0L
            val msg = if (candVer < baseVer) {
                "新包版本号（$candVer）低于当前版本号（$baseVer），Android 标准安装流程会拒绝版本降级（INSTALL_FAILED_VERSION_DOWNGRADE）。"
            } else {
                "两个 APK 的版本号相同（均为 $candVer）。如需标准覆盖更新，请将新包版本号提高至高于 $baseVer。"
            }
            "版本号冲突" to msg
        }
        CompatibilityStatus.UNVERIFIED ->
            "无法验证（存在未验签或异常 APK）" to
                "其中一个或两个 APK 缺少有效的签名校验信息或包结构损坏，无法保证更新兼容性。"
    }
}
