package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.saf.ChannelWriteResult
import com.example.domain.model.OperationStatus
import com.example.domain.model.SignatureSchemeSelection
import com.example.domain.model.SigningIdentity
import com.example.engine.bundle.BundleFormat
import com.example.engine.bundle.BundleInspectionReport
import com.example.engine.pdf.PdfCapabilityStatus
import com.example.ui.components.InfoKeyValueRow
import com.example.ui.components.OperationStatusBanner
import com.example.ui.components.PasswordInputField
import com.example.ui.components.UiFormatters
import com.example.ui.components.WarningCalloutCard
import com.example.ui.theme.LocalLightSignColors
import com.example.ui.viewmodel.DualOutputConfigState
import com.example.ui.viewmodel.MultiFormatDialogResult
import com.example.ui.viewmodel.MultiFormatTab
import com.example.ui.viewmodel.MultiFormatUiState

@Composable
fun MultiFormatSigningScreen(
    uiState: MultiFormatUiState,
    identities: List<SigningIdentity>,
    onSelectTab: (MultiFormatTab) -> Unit,
    onSelectIdentity: (String) -> Unit,
    onUpdateSchemes: (SignatureSchemeSelection) -> Unit,
    onSetOutputATree: (Uri?) -> Unit,
    onSetBackupBTree: (Uri?) -> Unit,
    onSetBackupBEnabled: (Boolean) -> Unit,
    onPreparePendingPassword: (String) -> Unit,
    onClearPendingPassword: () -> Unit,
    onImportBundle: (Uri, BundleFormat) -> Unit,
    suggestedBundleOutputName: (BundleFormat) -> String,
    onSignBundle: (BundleFormat, String, Uri?) -> Unit,
    onImportDetachedSource: (Uri) -> Unit,
    onImportDetachedSig: (Uri) -> Unit,
    suggestedDetachedSigName: () -> String,
    onSignDetached: (String, Uri?) -> Unit,
    onVerifyDetached: () -> Unit,
    onImportPdf: (Uri) -> Unit,
    suggestedPdfOutputName: () -> String,
    onSignPdf: (String, Uri?) -> Unit,
    onVerifyPdf: () -> Unit,
    onDismissResultDialog: () -> Unit,
    onNavigateCreateIdentity: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var password by remember { mutableStateOf("") }
    var pendingFallbackAction by remember { mutableStateOf<MultiFormatTab?>(null) }

    val openTreeALauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            onSetOutputATree(uri)
        }
    }

    val openTreeBLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            onSetBackupBTree(uri)
        }
    }

    val openBundleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val fmt = if (uiState.activeTab == MultiFormatTab.XAPK) BundleFormat.XAPK else BundleFormat.APKS
            onImportBundle(uri, fmt)
        }
    }

    val openDetachedSourceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onImportDetachedSource(uri) }

    val openDetachedSigLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onImportDetachedSig(uri) }

    val openPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onImportPdf(uri) }

    val createFallbackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val action = pendingFallbackAction
        pendingFallbackAction = null
        if (uri != null && action != null) {
            val pwdCopy = password
            password = ""
            when (action) {
                MultiFormatTab.APKS -> onSignBundle(BundleFormat.APKS, pwdCopy, uri)
                MultiFormatTab.XAPK -> onSignBundle(BundleFormat.XAPK, pwdCopy, uri)
                MultiFormatTab.DETACHED -> onSignDetached(pwdCopy, uri)
                MultiFormatTab.PDF -> onSignPdf(pwdCopy, uri)
            }
        } else {
            onClearPendingPassword()
        }
    }

    val isBusy = uiState.status in setOf(
        OperationStatus.IMPORTING,
        OperationStatus.INSPECTING,
        OperationStatus.SIGNING,
        OperationStatus.VERIFYING,
        OperationStatus.EXPORTING
    )

    Column(modifier = modifier.fillMaxSize()) {
        PrimaryScrollableTabRow(
            selectedTabIndex = uiState.activeTab.ordinal,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
            edgePadding = 12.dp
        ) {
            MultiFormatTab.entries.forEach { tab ->
                Tab(
                    selected = uiState.activeTab == tab,
                    onClick = { onSelectTab(tab) },
                    text = {
                        Text(
                            text = tab.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier.testTag("multiformat_tab_${tab.name.lowercase()}")
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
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

                // Dual Output A/B Config Card
                item {
                    DualOutputSettingsCard(
                        config = uiState.outputConfig,
                        enabled = !isBusy,
                        onPickTreeA = { openTreeALauncher.launch(null) },
                        onClearTreeA = { onSetOutputATree(null) },
                        onToggleBackupB = onSetBackupBEnabled,
                        onPickTreeB = { openTreeBLauncher.launch(null) },
                        onResetTreeBPrivate = { onSetBackupBTree(null) }
                    )
                }

                // Format-specific workflow section
                when (uiState.activeTab) {
                    MultiFormatTab.APKS, MultiFormatTab.XAPK -> {
                        val fmt = if (uiState.activeTab == MultiFormatTab.XAPK) BundleFormat.XAPK else BundleFormat.APKS
                        item {
                            BundleWorkflowCard(
                                format = fmt,
                                report = uiState.bundleInspection?.takeIf { it.format == fmt },
                                isBusy = isBusy,
                                onImportClick = { openBundleLauncher.launch(arrayOf("*/*")) }
                            )
                        }
                    }

                    MultiFormatTab.DETACHED -> {
                        item {
                            DetachedFileWorkflowCard(
                                uiState = uiState,
                                isBusy = isBusy,
                                onPickSource = { openDetachedSourceLauncher.launch(arrayOf("*/*")) },
                                onPickSig = { openDetachedSigLauncher.launch(arrayOf("*/*")) },
                                onVerifyClick = onVerifyDetached
                            )
                        }
                    }

                    MultiFormatTab.PDF -> {
                        item {
                            PdfWorkflowCard(
                                uiState = uiState,
                                isBusy = isBusy,
                                onPickPdf = {
                                    openPdfLauncher.launch(arrayOf("application/pdf", "application/octet-stream", "*/*"))
                                },
                                onVerifyPdf = onVerifyPdf
                            )
                        }
                    }
                }

                // Shared Identity & Password Card
                item {
                    SharedIdentityAndPasswordCard(
                        identities = identities,
                        selectedIdentityId = uiState.selectedIdentityId,
                        password = password,
                        onPasswordChange = { password = it },
                        showSchemes = uiState.activeTab == MultiFormatTab.APKS || uiState.activeTab == MultiFormatTab.XAPK,
                        schemes = uiState.schemes,
                        onUpdateSchemes = onUpdateSchemes,
                        onSelectIdentity = onSelectIdentity,
                        onNavigateCreateIdentity = onNavigateCreateIdentity,
                        isBusy = isBusy
                    )
                }

                // Primary Action Button
                item {
                    val hasTreeA = !uiState.outputConfig.outputATreeUri.isNullOrBlank()
                    val selectedIdentity = identities.firstOrNull { it.id == uiState.selectedIdentityId }
                    val canExecute = !isBusy && selectedIdentity != null && password.isNotEmpty() && when (uiState.activeTab) {
                        MultiFormatTab.APKS -> uiState.bundleInspection?.let { it.format == BundleFormat.APKS && it.isValidArchive } == true
                        MultiFormatTab.XAPK -> uiState.bundleInspection?.let { it.format == BundleFormat.XAPK && it.isValidArchive } == true
                        MultiFormatTab.DETACHED -> !uiState.detachedSourceName.isNullOrBlank()
                        MultiFormatTab.PDF -> uiState.pdfInspection?.capability == PdfCapabilityStatus.CLASSIC_XREF_SUPPORTED
                    }
                    val buttonLabel = when (uiState.activeTab) {
                        MultiFormatTab.APKS -> if (hasTreeA) "统一签名 APKS 并输出 A/B 通道" else "选择保存位置并签名 APKS"
                        MultiFormatTab.XAPK -> if (hasTreeA) "统一签名 XAPK 并输出 A/B 通道" else "选择保存位置并签名 XAPK"
                        MultiFormatTab.DETACHED -> if (hasTreeA) "生成分离式 .sig 并输出 A/B 通道" else "选择保存位置并生成 .sig"
                        MultiFormatTab.PDF -> if (hasTreeA) "写入 PDF 原生签章并输出 A/B 通道" else "选择保存位置并签章 PDF"
                    }

                    Button(
                        onClick = {
                            if (hasTreeA) {
                                val pwdCopy = password
                                password = ""
                                when (uiState.activeTab) {
                                    MultiFormatTab.APKS -> onSignBundle(BundleFormat.APKS, pwdCopy, null)
                                    MultiFormatTab.XAPK -> onSignBundle(BundleFormat.XAPK, pwdCopy, null)
                                    MultiFormatTab.DETACHED -> onSignDetached(pwdCopy, null)
                                    MultiFormatTab.PDF -> onSignPdf(pwdCopy, null)
                                }
                            } else {
                                onPreparePendingPassword(password)
                                pendingFallbackAction = uiState.activeTab
                                val suggested = when (uiState.activeTab) {
                                    MultiFormatTab.APKS -> suggestedBundleOutputName(BundleFormat.APKS)
                                    MultiFormatTab.XAPK -> suggestedBundleOutputName(BundleFormat.XAPK)
                                    MultiFormatTab.DETACHED -> suggestedDetachedSigName()
                                    MultiFormatTab.PDF -> suggestedPdfOutputName()
                                }
                                createFallbackLauncher.launch(suggested)
                            }
                        },
                        enabled = canExecute,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("multiformat_execute_button")
                    ) {
                        Icon(imageVector = Icons.Filled.Create, contentDescription = buttonLabel, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(buttonLabel)
                    }
                }
            }
        }
    }

    val dialog = uiState.resultDialog
    if (dialog != null) {
        MultiFormatResultDialog(
            result = dialog,
            onCopyError = {
                val report = buildString {
                    appendLine(dialog.title)
                    if (!dialog.failureStep.isNullOrBlank()) appendLine("失败步骤：${dialog.failureStep}")
                    if (!dialog.failureExceptionType.isNullOrBlank()) appendLine("异常类型：${dialog.failureExceptionType}")
                    append("详细信息：${dialog.failureDetail ?: "未知错误"}")
                }
                UiFormatters.copyToClipboard(context, "签名报错", report)
            },
            onDismiss = onDismissResultDialog
        )
    }
}

@Composable
private fun DualOutputSettingsCard(
    config: DualOutputConfigState,
    enabled: Boolean,
    onPickTreeA: () -> Unit,
    onClearTreeA: () -> Unit,
    onToggleBackupB: (Boolean) -> Unit,
    onPickTreeB: () -> Unit,
    onResetTreeBPrivate: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "A / B 双通道输出管理",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "A 通道为正式输出目录（SAF 持久化授权）；B 通道为独立备份目录（互不干扰，同名自动追加 _1、_2，绝不覆盖原文件）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("A 通道（正式输出）", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        text = config.outputALabel ?: "未绑定目录（点击执行时弹出保存位置）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (config.outputATreeUri != null) {
                    IconButton(onClick = onClearTreeA, enabled = enabled) {
                        Icon(Icons.Filled.Delete, contentDescription = "清除 A 通道目录", tint = MaterialTheme.colorScheme.error)
                    }
                }
                OutlinedButton(
                    onClick = onPickTreeA,
                    enabled = enabled,
                    modifier = Modifier.testTag("output_a_pick_button")
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("选择")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("B 通道（独立备份 .bak）", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        text = if (!config.backupBEnabled) {
                            "已关闭"
                        } else {
                            config.backupBLabel ?: "应用私有备份目录 (lightsign_backups)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = config.backupBEnabled,
                    onCheckedChange = onToggleBackupB,
                    enabled = enabled,
                    modifier = Modifier.testTag("output_b_toggle")
                )
            }
            if (config.backupBEnabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickTreeB, enabled = enabled) {
                        Text("指定外部目录")
                    }
                    if (config.backupBTreeUri != null) {
                        TextButton(onClick = onResetTreeBPrivate, enabled = enabled) {
                            Text("改回私有目录")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BundleWorkflowCard(
    format: BundleFormat,
    report: BundleInspectionReport?,
    isBusy: Boolean,
    onImportClick: () -> Unit
) {
    val semantic = LocalLightSignColors.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "1. 导入 ${format.displayLabel}（.${format.extension}）",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (format == BundleFormat.APKS) {
                    "逐一识别并统一重签 base、config、feature 等全部内部 APK，完整保留目录层级与 toc.pb 等元数据；绝不覆盖原文件。"
                } else {
                    "独立识别 XAPK（绝不改名为 APK），解析 manifest.json，统一重签全部内部 APK，并按原始字节保留 OBB 与全部附属资源。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = onImportClick,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("multiformat_import_bundle_button")
            ) {
                Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(8.dp))
                Text(if (report == null) "选择 .${format.extension} 文件" else "更换 .${format.extension} 文件")
            }

            if (report != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                InfoKeyValueRow("文件名", report.fileName)
                InfoKeyValueRow("大小", UiFormatters.formatFileSize(report.fileSizeBytes))
                InfoKeyValueRow("内部 APK 数", "${report.apkComponents.size} 个")
                InfoKeyValueRow("保留非 APK 资源", "${report.preservedEntries.size} 项（含 OBB/元数据）")
                report.xapkManifest?.let { xm ->
                    if (xm.packageName.isNotBlank()) {
                        InfoKeyValueRow("XAPK 包名", xm.packageName, monospace = true)
                    }
                    if (xm.expansions.isNotEmpty()) {
                        InfoKeyValueRow("声明 OBB 扩展", "${xm.expansions.size} 项")
                    }
                }
                if (report.apkComponents.isNotEmpty()) {
                    Text(
                        text = "组件明细",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    report.apkComponents.forEach { comp ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${comp.role.label} · ${comp.entryPath}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "包名：${comp.packageName ?: "未知"} · v${comp.versionCode ?: "?"} · ${UiFormatters.formatFileSize(comp.sizeBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (comp.isSignatureValid) "原签名有效 (${comp.schemesDetected.joinToString("/")})" else if (comp.isSigned) "原签名无效" else "未签名",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (comp.isSignatureValid) semantic.emerald else semantic.amber
                                )
                            }
                        }
                    }
                }
                report.warnings.forEach { WarningCalloutCard(text = it) }
                report.issues.forEach { WarningCalloutCard(text = it, tint = semantic.red, background = semantic.redBg) }
            }
        }
    }
}

@Composable
private fun DetachedFileWorkflowCard(
    uiState: MultiFormatUiState,
    isBusy: Boolean,
    onPickSource: () -> Unit,
    onPickSig: () -> Unit,
    onVerifyClick: () -> Unit
) {
    val semantic = LocalLightSignColors.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("1. 普通文件分离式签名（.sig）", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            }
            Text(
                text = "支持 .txt、.md、.json、.xml、.zip。使用私钥对原始文件完整字节签名并输出「原文件名.sig」，修改任意 1 字节后验签必然失败。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = onPickSource,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth().testTag("detached_pick_source_button")
            ) {
                Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(8.dp))
                Text(uiState.detachedSourceName ?: "选择源文件（TXT/MD/JSON/XML/ZIP）")
            }
            if (uiState.detachedSourceName != null) {
                InfoKeyValueRow("已选源文件", uiState.detachedSourceName)
                InfoKeyValueRow("文件大小", UiFormatters.formatFileSize(uiState.detachedSourceSizeBytes))
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("验签模式（可选）：导入对应 .sig 校验原文件", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            OutlinedButton(
                onClick = onPickSig,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth().testTag("detached_pick_sig_button")
            ) {
                Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(8.dp))
                Text(uiState.detachedVerifySigName ?: "选择 .sig 签名文件")
            }
            Button(
                onClick = onVerifyClick,
                enabled = !isBusy && uiState.detachedSourceName != null && uiState.detachedVerifySigName != null,
                modifier = Modifier.fillMaxWidth().testTag("detached_verify_button")
            ) {
                Text("立即校验分离式签名")
            }
            uiState.detachedVerifyResult?.let { res ->
                val tint = if (res.isValid) semantic.emerald else semantic.red
                val bg = if (res.isValid) semantic.emeraldBg else semantic.redBg
                Surface(color = bg, shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, tint.copy(alpha = 0.4f)), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (res.isValid) "✅ 分离式验签通过" else "❌ 分离式验签失败", style = MaterialTheme.typography.titleSmall, color = tint)
                        Text(res.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        res.computedSha256Hex?.let { Text("实测 SHA-256：${it.take(32)}...", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfWorkflowCard(
    uiState: MultiFormatUiState,
    isBusy: Boolean,
    onPickPdf: () -> Unit,
    onVerifyPdf: () -> Unit
) {
    val semantic = LocalLightSignColors.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("1. PDF 原生数字签名评估与签章", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            }
            Text(
                text = "采用 ISO 32000-1 原生 /SubFilter /adbe.pkcs7.detached 增量更新标准。绝不使用 .sig 伪装 PDF 内嵌签名；对加密或 PDF 1.5+ 压缩交叉引用流会明确说明原因并拒绝盲改。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = onPickPdf,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth().testTag("pdf_pick_button")
            ) {
                Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(8.dp))
                Text(uiState.pdfInspection?.fileName ?: "选择 PDF 文档")
            }

            uiState.pdfInspection?.let { report ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                InfoKeyValueRow("PDF 版本", report.pdfVersion ?: "未知")
                InfoKeyValueRow("文件大小", UiFormatters.formatFileSize(report.fileSizeBytes))
                InfoKeyValueRow("已有签名域", "${report.existingSignatureCount} 个")
                InfoKeyValueRow("原生签章评估", report.capability.label)
                val supported = report.capability == PdfCapabilityStatus.CLASSIC_XREF_SUPPORTED
                WarningCalloutCard(
                    text = report.assessmentMessage,
                    tint = if (supported) semantic.emerald else semantic.amber,
                    background = if (supported) semantic.emeraldBg else semantic.amberBg
                )
                OutlinedButton(
                    onClick = onVerifyPdf,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth().testTag("pdf_verify_button")
                ) {
                    Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("校验当前 PDF 原生签名")
                }
            }

            uiState.pdfVerifyResult?.let { vr ->
                val tint = if (vr.isValid) semantic.emerald else semantic.red
                val bg = if (vr.isValid) semantic.emeraldBg else semantic.redBg
                Surface(color = bg, shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, tint.copy(alpha = 0.4f)), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (vr.isValid) "✅ 原生 PDF 签名有效" else "❌ 未通过原生 PDF 验签", style = MaterialTheme.typography.titleSmall, color = tint)
                        Text(vr.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        vr.signerSubjectDn?.let { Text("签章者：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SharedIdentityAndPasswordCard(
    identities: List<SigningIdentity>,
    selectedIdentityId: String?,
    password: String,
    onPasswordChange: (String) -> Unit,
    showSchemes: Boolean,
    schemes: SignatureSchemeSelection,
    onUpdateSchemes: (SignatureSchemeSelection) -> Unit,
    onSelectIdentity: (String) -> Unit,
    onNavigateCreateIdentity: () -> Unit,
    isBusy: Boolean
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("2. 签名身份与私钥解锁", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                TextButton(onClick = onNavigateCreateIdentity) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("新建")
                }
            }
            if (identities.isEmpty()) {
                WarningCalloutCard(text = "暂无本地签名身份，请先创建或导入 PKCS#12 身份。")
            } else {
                identities.forEach { identity ->
                    val selected = identity.id == selectedIdentityId
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f) else MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().clickable(enabled = !isBusy) { onSelectIdentity(identity.id) }
                    ) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RadioButton(selected = selected, onClick = { if (!isBusy) onSelectIdentity(identity.id) })
                            Column(modifier = Modifier.weight(1f)) {
                                Text(identity.displayName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                Text("别名：${identity.keyAlias} · ${identity.publicKeyAlgorithm}-${identity.keySizeBits}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            PasswordInputField(
                value = password,
                onValueChange = onPasswordChange,
                label = "签名身份密码",
                testTag = "multiformat_password_input",
                supportingText = "仅用于本次临时解锁 PKCS#12 私钥，绝不保存。"
            )

            if (showSchemes) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("内部 APK 签名方案", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    CompactSchemeCheckbox("v1", schemes.v1Enabled, !isBusy) { onUpdateSchemes(schemes.copy(v1Enabled = it)) }
                    CompactSchemeCheckbox("v2", schemes.v2Enabled, !isBusy) { onUpdateSchemes(schemes.copy(v2Enabled = it)) }
                    CompactSchemeCheckbox("v3", schemes.v3Enabled, !isBusy) { onUpdateSchemes(schemes.copy(v3Enabled = it)) }
                }
            }
        }
    }
}

@Composable
private fun CompactSchemeCheckbox(label: String, checked: Boolean, enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(enabled = enabled) { onCheckedChange(!checked) }) {
        Checkbox(checked = checked, onCheckedChange = if (enabled) onCheckedChange else null)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun MultiFormatResultDialog(
    result: MultiFormatDialogResult,
    onCopyError: () -> Unit,
    onDismiss: () -> Unit
) {
    val semantic = LocalLightSignColors.current
    val accent = if (result.isSuccess) semantic.emerald else semantic.red
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = accent,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag("multiformat_result_dialog"),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(if (result.isSuccess) Icons.Filled.CheckCircle else Icons.Filled.Error, contentDescription = null, tint = accent)
                Text(result.title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = accent)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (result.isSuccess) {
                    InfoKeyValueRow("输出文件名", result.outputFileName ?: "未知")
                    InfoKeyValueRow("文件大小", UiFormatters.formatFileSize(result.outputSizeBytes))
                    result.signerAlias?.let { InfoKeyValueRow("签名别名", it, monospace = true) }
                    result.signerCommonName?.let { InfoKeyValueRow("证书 CN", it) }
                    result.details.forEach { (k, v) -> InfoKeyValueRow(k, v) }
                    result.dualOutputResult?.let { dual ->
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        ChannelStatusBox(dual.channelA)
                        dual.channelB?.let { ChannelStatusBox(it) }
                    }
                } else {
                    result.failureStep?.let { InfoKeyValueRow("失败步骤", it) }
                    result.failureExceptionType?.let { InfoKeyValueRow("异常类型", it, monospace = true) }
                    Surface(color = semantic.redBg, shape = MaterialTheme.shapes.small, border = BorderStroke(1.dp, semantic.red.copy(alpha = 0.35f)), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = result.failureDetail ?: "未知错误",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (!result.isSuccess) {
                Button(
                    onClick = onCopyError,
                    colors = ButtonDefaults.buttonColors(containerColor = semantic.red, contentColor = MaterialTheme.colorScheme.onError)
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("复制报错")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("确定") }
            }
        },
        dismissButton = {
            if (!result.isSuccess) {
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        }
    )
}

@Composable
private fun ChannelStatusBox(ch: ChannelWriteResult) {
    val semantic = LocalLightSignColors.current
    val tint = if (ch.success) semantic.emerald else semantic.red
    Surface(
        color = if (ch.success) semantic.emeraldBg else semantic.redBg,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "${ch.channel.label}：${if (ch.success) "成功" else "失败"}",
                style = MaterialTheme.typography.labelMedium,
                color = tint
            )
            if (ch.success) {
                Text(
                    text = "${ch.locationLabel ?: ch.fileName} (${UiFormatters.formatFileSize(ch.sizeBytes)})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            } else {
                Text(
                    text = ch.errorMessage ?: "写入失败",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
