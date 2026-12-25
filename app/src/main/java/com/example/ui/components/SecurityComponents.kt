package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import com.example.R
import com.example.domain.model.ApkPackageInfo
import com.example.domain.model.CertificateDetails
import com.example.domain.model.CertificateValidityState
import com.example.domain.model.KeyAlgorithmOption
import com.example.domain.model.OperationOutcome
import com.example.domain.model.OperationStatus
import com.example.domain.model.OperationType
import com.example.domain.model.SignatureSchemeSelection
import com.example.ui.theme.LocalLightSignColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object UiFormatters {
    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0.00 KB"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.2f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.2f MB", mb)
    }

    fun formatDateTime(millis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        return sdf.format(Date(millis))
    }

    fun formatDateOnly(millis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return sdf.format(Date(millis))
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, context.getString(R.string.toast_copied, label), Toast.LENGTH_SHORT).show()
    }

    fun copyValueWithHaptic(
        context: Context,
        haptic: HapticFeedback,
        label: String,
        value: String
    ) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val preview = value.replace('\n', ' ').trim().let {
            if (it.length > 36) "${it.take(36)}..." else it
        }
        Toast.makeText(context, "已复制：$preview", Toast.LENGTH_SHORT).show()
    }

    fun readClipboardPlainText(context: Context): String? {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        if (!clipboard.hasPrimaryClip()) return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount <= 0) return null
        return clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotEmpty() }
    }

    fun localizedOperationType(type: OperationType): String = when (type) {
        OperationType.SIGN_APK -> "签名 APK"
        OperationType.VERIFY_APK -> "验证 APK"
        OperationType.CREATE_IDENTITY -> "创建身份"
        OperationType.EXPORT_BACKUP -> "导出备份"
        OperationType.RESTORE_BACKUP -> "恢复身份"
        OperationType.COMPATIBILITY_CHECK -> "兼容性检测"
        OperationType.SIGN_APKS -> "签名 APKS 拆分包"
        OperationType.SIGN_XAPK -> "签名 XAPK 扩展包"
        OperationType.SIGN_DETACHED_FILE -> "文件分离签名 (.sig)"
        OperationType.VERIFY_DETACHED_FILE -> "验证分离签名 (.sig)"
        OperationType.SIGN_PDF -> "PDF 原生签章"
    }

    fun localizedOutcome(outcome: OperationOutcome): String = when (outcome) {
        OperationOutcome.SUCCESS -> "成功"
        OperationOutcome.FAILED -> "失败"
    }

    fun localizedAlgorithm(option: KeyAlgorithmOption): String = when (option) {
        KeyAlgorithmOption.RSA_2048 -> "RSA 2048 位（推荐）"
        KeyAlgorithmOption.RSA_3072 -> "RSA 3072 位"
        KeyAlgorithmOption.RSA_4096 -> "RSA 4096 位"
        KeyAlgorithmOption.EC_P256 -> "ECDSA P-256"
    }

    fun localizedSchemesSummary(selection: SignatureSchemeSelection): String {
        val enabled = buildList {
            if (selection.v1Enabled) add("v1 (JAR)")
            if (selection.v2Enabled) add("v2")
            if (selection.v3Enabled) add("v3")
        }
        return if (enabled.isEmpty()) "未选择" else enabled.joinToString(" + ")
    }

    fun localizedDetailMessage(raw: String): String {
        return when {
            raw.startsWith("Signed & verified (") ->
                "已完成签名与校验（${raw.removePrefix("Signed & verified (").removeSuffix(")")}）"
            raw.startsWith("Verified (") ->
                "签名校验通过（${raw.removePrefix("Verified (").removeSuffix(")")}）"
            raw.startsWith("Key unlock failed: ") ->
                "密钥解锁失败：${raw.removePrefix("Key unlock failed: ")}"
            raw.startsWith("Signing failed: ") ->
                "签名失败：${raw.removePrefix("Signing failed: ")}"
            raw.startsWith("Signed but verification failed: ") ->
                "已签名但校验失败：${raw.removePrefix("Signed but verification failed: ")}"
            raw.startsWith("COMPATIBLE FOR UPDATE:") ->
                "兼容更新：${raw.removePrefix("COMPATIBLE FOR UPDATE:").trim()}"
            raw.startsWith("INCOMPATIBLE SIGNATURE:") ->
                "签名不兼容：${raw.removePrefix("INCOMPATIBLE SIGNATURE:").trim()}"
            raw.startsWith("PACKAGE NAME MISMATCH:") ->
                "包名不匹配：${raw.removePrefix("PACKAGE NAME MISMATCH:").trim()}"
            raw.startsWith("VERSION CONFLICT:") ->
                "版本号冲突：${raw.removePrefix("VERSION CONFLICT:").trim()}"
            raw.startsWith("UNVERIFIED:") ->
                "无法验证：${raw.removePrefix("UNVERIFIED:").trim()}"
            raw == "Verification failed" -> "签名校验失败"
            else -> raw
        }
    }
}

@Composable
fun OperationStatusBanner(
    status: OperationStatus,
    detail: String?,
    errorMessage: String?,
    modifier: Modifier = Modifier
) {
    val isInProgress = status in setOf(
        OperationStatus.IMPORTING,
        OperationStatus.INSPECTING,
        OperationStatus.SIGNING,
        OperationStatus.VERIFYING,
        OperationStatus.EXPORTING
    )

    AnimatedVisibility(
        visible = isInProgress || status == OperationStatus.SUCCESS || status == OperationStatus.FAILED,
        modifier = modifier
    ) {
        val semantic = LocalLightSignColors.current
        val (bgColor, accentColor, title) = when (status) {
            OperationStatus.IMPORTING -> Triple(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.primary,
                "正在导入"
            )
            OperationStatus.INSPECTING -> Triple(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.primary,
                "正在解析"
            )
            OperationStatus.SIGNING -> Triple(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.primary,
                "正在签名"
            )
            OperationStatus.VERIFYING -> Triple(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.primary,
                "正在验签"
            )
            OperationStatus.EXPORTING -> Triple(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.primary,
                "正在导出"
            )
            OperationStatus.SUCCESS -> Triple(semantic.emeraldBg, semantic.emerald, "操作成功")
            OperationStatus.FAILED -> Triple(semantic.redBg, semantic.red, "操作失败")
            OperationStatus.IDLE -> Triple(
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.onSurfaceVariant,
                "空闲"
            )
        }

        Surface(
            color = bgColor,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("operation_status_banner")
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = when (status) {
                            OperationStatus.SUCCESS -> Icons.Filled.CheckCircle
                            OperationStatus.FAILED -> Icons.Filled.Error
                            else -> Icons.Filled.Shield
                        },
                        contentDescription = title,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        color = accentColor
                    )
                }
                val body = if (status == OperationStatus.FAILED) {
                    errorMessage ?: detail ?: "操作执行失败。"
                } else {
                    detail ?: ""
                }
                if (body.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (isInProgress) {
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = accentColor,
                        trackColor = accentColor.copy(alpha = 0.2f)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApkInfoSummaryCard(
    apkInfo: ApkPackageInfo,
    title: String = "已导入 APK 信息",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
            .fillMaxWidth()
            .testTag("apk_info_summary_card")
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                SignatureStatusPill(
                    isSigned = apkInfo.isSigned,
                    isValid = apkInfo.isSignatureValid,
                    hasParseError = apkInfo.parseError != null
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            InfoKeyValueRow("文件名", apkInfo.fileName)
            InfoKeyValueRow("文件大小", UiFormatters.formatFileSize(apkInfo.fileSizeBytes))
            InfoKeyValueRow(
                "应用包名",
                apkInfo.packageName ?: "无法读取",
                monospace = true
            )
            InfoKeyValueRow(
                "版本信息",
                buildString {
                    append(apkInfo.versionName ?: "?")
                    append(" (版本号 ")
                    append(apkInfo.versionCode?.toString() ?: "?")
                    append(")")
                }
            )
            InfoKeyValueRow(
                "SDK 兼容性",
                "最低 API ${apkInfo.minSdkVersion ?: "未知"}  ·  目标 API ${apkInfo.targetSdkVersion ?: "未知"}"
            )
            if (!apkInfo.apkFileSha256.isNullOrBlank()) {
                InfoKeyValueRow("文件 SHA-256", apkInfo.apkFileSha256, monospace = true)
            }
            if (apkInfo.isDebuggable) {
                WarningCalloutCard(
                    text = "检测到 debuggable=\"true\"（调试包属性），正式对外发布前建议关闭调试开关。"
                )
            }

            if (apkInfo.signatureSchemes.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    apkInfo.signatureSchemes.forEach { scheme ->
                        AssistChip(
                            onClick = {},
                            label = { Text(scheme, style = MaterialTheme.typography.labelMedium) },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.VerifiedUser,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                leadingIconContentColor = MaterialTheme.colorScheme.primary
                            )
                        )
                    }
                }
            }

            if (apkInfo.certificates.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = "现有签名证书指纹 (SHA-256)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                apkInfo.certificates.forEach { cert ->
                    FingerprintCopyBox(
                        fingerprint = cert.sha256Fingerprint,
                        subject = cert.subjectDn,
                        onCopy = {
                            UiFormatters.copyToClipboard(context, "SHA-256 指纹", cert.sha256Fingerprint)
                        }
                    )
                }
            }

            if (apkInfo.parseError != null) {
                Text(
                    text = apkInfo.parseError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalLightSignColors.current.red
                )
            }
        }
    }
}

@Composable
fun SignatureStatusPill(
    isSigned: Boolean,
    isValid: Boolean,
    hasParseError: Boolean
) {
    val semantic = LocalLightSignColors.current
    val (bg, fg, label) = when {
        hasParseError -> Triple(semantic.redBg, semantic.red, "APK 无效")
        isValid -> Triple(semantic.emeraldBg, semantic.emerald, "签名有效")
        isSigned -> Triple(semantic.redBg, semantic.red, "签名无效")
        else -> Triple(semantic.amberBg, semantic.amber, "未签名")
    }
    Surface(
        color = bg,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.45f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun CertificateValidityBadge(
    validFromMillis: Long,
    validUntilMillis: Long,
    onlyWarn: Boolean = false
) {
    val state = CertificateValidityState.evaluate(validFromMillis, validUntilMillis)
    if (onlyWarn && state == CertificateValidityState.VALID) return
    val semantic = LocalLightSignColors.current
    val (bg, fg, label) = when (state) {
        CertificateValidityState.VALID -> Triple(semantic.emeraldBg, semantic.emerald, "证书有效")
        CertificateValidityState.EXPIRING_SOON -> Triple(semantic.amberBg, semantic.amber, "即将过期")
        CertificateValidityState.EXPIRED -> Triple(semantic.redBg, semantic.red, "已过期")
        CertificateValidityState.NOT_YET_VALID -> Triple(semantic.amberBg, semantic.amber, "未生效")
    }
    Surface(
        color = bg,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.4f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun InfoKeyValueRow(
    label: String,
    value: String,
    monospace: Boolean = false,
    enableCopy: Boolean = true
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(108.dp)
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .then(
                    if (enableCopy && value.isNotBlank()) {
                        // Listen strictly for quick tap releases without consuming down/long-press
                        // so SelectionContainer drag-selection continues working with zero conflict.
                        Modifier.pointerInput(label, value) {
                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    requireUnconsumed = false,
                                    pass = PointerEventPass.Final
                                )
                                val downTime = down.uptimeMillis
                                val downPos = down.position
                                var moved = false
                                var upTime = downTime
                                while (true) {
                                    val event = awaitPointerEvent(pass = PointerEventPass.Final)
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    val dist = hypot(
                                        change.position.x - downPos.x,
                                        change.position.y - downPos.y
                                    )
                                    if (dist > viewConfiguration.touchSlop) {
                                        moved = true
                                    }
                                    if (!change.pressed) {
                                        upTime = change.uptimeMillis
                                        break
                                    }
                                }
                                val isQuickTap = !moved && (upTime - downTime) < viewConfiguration.longPressTimeoutMillis
                                if (isQuickTap) {
                                    UiFormatters.copyValueWithHaptic(context, haptic, label, value)
                                }
                            }
                        }
                    } else {
                        Modifier
                    }
                )
        ) {
            SelectionContainer {
                Text(
                    text = value,
                    style = if (monospace) {
                        MaterialTheme.typography.labelSmall.copy(
                            fontSize = MaterialTheme.typography.bodyMedium.fontSize,
                            fontFamily = FontFamily.Monospace
                        )
                    } else {
                        MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                    },
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun FingerprintCopyBox(
    fingerprint: String,
    subject: String? = null,
    onCopy: () -> Unit
) {
    val copyDesc = stringResource(R.string.cd_copy_sha256)
    val haptic = LocalHapticFeedback.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SelectionContainer(modifier = Modifier.weight(1f)) {
                Column {
                    if (!subject.isNullOrBlank()) {
                        Text(
                            text = subject,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                    }
                    Text(
                        text = fingerprint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCopy()
                }
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = copyDesc,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun PasteTrailingIconButton(
    onPaste: (String) -> Unit,
    testTag: String? = null,
    contentDescription: String = "粘贴剪贴板内容"
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    IconButton(
        onClick = {
            val clipText = UiFormatters.readClipboardPlainText(context)
            if (clipText.isNullOrEmpty()) {
                Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
            } else {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onPaste(clipText)
                Toast.makeText(context, "已粘贴", Toast.LENGTH_SHORT).show()
            }
        },
        modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
    ) {
        Icon(
            imageVector = Icons.Filled.ContentPaste,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
fun PasswordInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    testTag: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PasteTrailingIconButton(
                    onPaste = { pasted -> onValueChange(pasted.replace(Regex("[\\r\\n]+"), "")) },
                    testTag = "${testTag}_paste_button",
                    contentDescription = "粘贴密码"
                )
                IconButton(onClick = { visible = !visible }) {
                    Icon(
                        imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (visible) "隐藏密码" else "显示密码"
                    )
                }
            }
        },
        supportingText = supportingText?.let { msg -> { Text(msg) } },
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag)
    )
}

@Composable
fun CertificateDetailsDialog(
    title: String,
    certificate: CertificateDetails,
    keystoreFormat: String? = null,
    keyAlias: String? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        icon = {
            Icon(
                imageVector = Icons.Filled.Key,
                contentDescription = "X.509 证书",
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (keystoreFormat != null) InfoKeyValueRow("密钥库格式", keystoreFormat)
                if (keyAlias != null) InfoKeyValueRow("密钥别名", keyAlias, monospace = true)
                InfoKeyValueRow("证书主体", certificate.subjectDn)
                InfoKeyValueRow("颁发者", certificate.issuerDn)
                InfoKeyValueRow("密钥算法", "${certificate.publicKeyAlgorithm} (${certificate.keySizeBits} 位)")
                InfoKeyValueRow("签名算法", certificate.sigAlgName)
                InfoKeyValueRow("序列号 (Hex)", certificate.serialNumberHex, monospace = true)
                InfoKeyValueRow("生效日期", UiFormatters.formatDateOnly(certificate.validFromMillis))
                InfoKeyValueRow("到期日期", UiFormatters.formatDateOnly(certificate.validUntilMillis))
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "SHA-256 指纹",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FingerprintCopyBox(
                    fingerprint = certificate.sha256Fingerprint,
                    onCopy = {
                        UiFormatters.copyToClipboard(context, "SHA-256 指纹", certificate.sha256Fingerprint)
                    }
                )
                Text(
                    text = "SHA-1 指纹",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FingerprintCopyBox(
                    fingerprint = certificate.sha1Fingerprint,
                    onCopy = {
                        UiFormatters.copyToClipboard(context, "SHA-1 指纹", certificate.sha1Fingerprint)
                    }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        }
    )
}

@Composable
fun WarningCalloutCard(
    text: String,
    tint: Color = LocalLightSignColors.current.amber,
    background: Color = LocalLightSignColors.current.amberBg
) {
    Surface(
        color = background,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = "提示",
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
