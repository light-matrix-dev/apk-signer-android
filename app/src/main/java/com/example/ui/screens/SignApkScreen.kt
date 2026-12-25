package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.ApkSigningResult
import com.example.domain.model.CertificateValidityState
import com.example.domain.model.OperationStatus
import com.example.domain.model.SignatureSchemeSelection
import com.example.domain.model.SigningIdentity
import com.example.ui.components.ApkInfoSummaryCard
import com.example.ui.components.CertificateValidityBadge
import com.example.ui.components.InfoKeyValueRow
import com.example.ui.components.OperationStatusBanner
import com.example.ui.components.PasswordInputField
import com.example.ui.components.UiFormatters
import com.example.ui.components.WarningCalloutCard
import com.example.ui.theme.LocalLightSignColors
import com.example.ui.viewmodel.SignApkUiState

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.util.ApkInstallResult
import com.example.util.ApkInstallerHelper
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SignApkScreen(
    uiState: SignApkUiState,
    identities: List<SigningIdentity>,
    onImportApk: (android.net.Uri) -> Unit,
    onSelectIdentity: (String) -> Unit,
    onUpdateSchemes: (SignatureSchemeSelection) -> Unit,
    suggestedOutputFileName: () -> String,
    onPrepareSigningPassword: (String) -> Unit,
    onCancelSigningPassword: () -> Unit,
    onExecuteSigning: (destinationUri: android.net.Uri, password: String) -> Unit,
    onDismissResultDialog: () -> Unit,
    onVerifySignedApk: (ApkSigningResult) -> Unit,
    onNavigateCreateIdentity: () -> Unit,
    getInstallableApk: (ApkSigningResult) -> Pair<File?, Uri?> = { result ->
        null to result.outputDestinationUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
    },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var keyPassword by remember { mutableStateOf("") }
    var showInstallPermissionDialog by remember { mutableStateOf(false) }
    var pendingInstallResult by remember { mutableStateOf<ApkSigningResult?>(null) }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        val target = pendingInstallResult
        pendingInstallResult = null
        if (target == null) return@rememberLauncherForActivityResult
        if (ApkInstallerHelper.canRequestPackageInstalls(context)) {
            val (file, fallbackUri) = getInstallableApk(target)
            when (val res = ApkInstallerHelper.tryInstallApk(context, file, fallbackUri)) {
                is ApkInstallResult.Launched -> Unit
                is ApkInstallResult.PermissionRequired ->
                    Toast.makeText(context, "未授予安装权限，已取消安装", Toast.LENGTH_SHORT).show()
                is ApkInstallResult.Error ->
                    Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
            }
        } else {
            Toast.makeText(context, "未授予安装权限，已取消安装", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestInstall(result: ApkSigningResult) {
        val (file, fallbackUri) = getInstallableApk(result)
        when (val outcome = ApkInstallerHelper.tryInstallApk(context, file, fallbackUri)) {
            is ApkInstallResult.Launched -> Unit
            is ApkInstallResult.PermissionRequired -> {
                pendingInstallResult = result
                showInstallPermissionDialog = true
            }
            is ApkInstallResult.Error -> {
                Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    val openApkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportApk(uri)
        }
    }

    val createSignedApkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        if (uri != null) {
            val pwdCopy = keyPassword
            keyPassword = ""
            onExecuteSigning(uri, pwdCopy)
        } else {
            onCancelSigningPassword()
        }
    }

    val isBusy = uiState.status in setOf(
        OperationStatus.IMPORTING,
        OperationStatus.INSPECTING,
        OperationStatus.SIGNING,
        OperationStatus.VERIFYING,
        OperationStatus.EXPORTING
    )

    val selectedIdentity = identities.firstOrNull { it.id == uiState.selectedIdentityId }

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

            // 步骤 1：选择源 APK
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
                            text = "1. 源 APK 文件（只读保护）",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "原始 APK 绝不会被修改或覆盖，LIGHT SIGN 始终生成独立的已签名输出文件。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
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
                                .testTag("sign_select_apk_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.FileOpen,
                                contentDescription = "选择 APK",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = if (uiState.importedApk == null) "选择 APK 文件" else "更换源 APK 文件"
                            )
                        }
                    }
                }
            }

            if (uiState.importedApk != null) {
                item {
                    ApkInfoSummaryCard(
                        apkInfo = uiState.importedApk,
                        title = "源 APK 元数据"
                    )
                }
            }

            // 步骤 2：选择签名身份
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "2. 选择签名身份",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            TextButton(
                                onClick = onNavigateCreateIdentity,
                                modifier = Modifier.testTag("sign_create_identity_link")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(4.dp))
                                Text("新建")
                            }
                        }

                        if (identities.isEmpty()) {
                            WarningCalloutCard(
                                text = "当前暂无签名身份，请先创建一个签名身份或导入加密备份。"
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                val sourceFingerprints = uiState.importedApk?.certificates
                                    ?.map { it.sha256Fingerprint.uppercase() }
                                    ?.toSet()
                                    .orEmpty()
                                identities.forEach { identity ->
                                    val isSelected = identity.id == uiState.selectedIdentityId
                                    val matchesSource = sourceFingerprints.isNotEmpty() &&
                                        identity.sha256Fingerprint.uppercase() in sourceFingerprints
                                    Surface(
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        },
                                        shape = MaterialTheme.shapes.medium,
                                        border = BorderStroke(
                                            1.dp,
                                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("sign_identity_option_${identity.keyAlias}")
                                            .clickable(enabled = !isBusy) { onSelectIdentity(identity.id) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            RadioButton(
                                                selected = isSelected,
                                                onClick = { if (!isBusy) onSelectIdentity(identity.id) }
                                            )
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = identity.displayName,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f, fill = false)
                                                    )
                                                    if (matchesSource) {
                                                        Surface(
                                                            color = LocalLightSignColors.current.emeraldBg,
                                                            shape = MaterialTheme.shapes.small,
                                                            border = BorderStroke(
                                                                1.dp,
                                                                LocalLightSignColors.current.emerald.copy(alpha = 0.45f)
                                                            )
                                                        ) {
                                                            Text(
                                                                text = "匹配源包",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = LocalLightSignColors.current.emerald,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                    }
                                                    CertificateValidityBadge(
                                                        validFromMillis = identity.validFromMillis,
                                                        validUntilMillis = identity.validUntilMillis,
                                                        onlyWarn = true
                                                    )
                                                }
                                                Text(
                                                    text = "别名：${identity.keyAlias} · ${identity.publicKeyAlgorithm}-${identity.keySizeBits}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Text(
                                                    text = identity.sha256Fingerprint,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 步骤 3：输入密钥密码与选择签名方案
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
                            text = "3. 密钥解锁与签名方案",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        PasswordInputField(
                            value = keyPassword,
                            onValueChange = { keyPassword = it },
                            label = "签名身份密码",
                            testTag = "sign_password_input",
                            supportingText = "仅用于临时解锁 PKCS#12 私钥，绝不保存或记录。"
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Text(
                            text = "APK 签名方案（Google apksig）",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val presets = listOf(
                                Triple("全兼容", SignatureSchemeSelection(true, true, true), "sign_preset_full"),
                                Triple("现代推荐", SignatureSchemeSelection(false, true, true), "sign_preset_modern"),
                                Triple("仅 v2", SignatureSchemeSelection(false, true, false), "sign_preset_v2_only")
                            )
                            presets.forEach { (label, preset, tag) ->
                                FilterChip(
                                    selected = uiState.schemes == preset,
                                    onClick = { if (!isBusy) onUpdateSchemes(preset) },
                                    enabled = !isBusy,
                                    label = { Text(label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    modifier = Modifier.testTag(tag)
                                )
                            }
                        }

                        SchemeToggleRow(
                            title = "v1（JAR 签名）",
                            subtitle = "兼容 Android 6.0 (API 23) 及更早版本",
                            checked = uiState.schemes.v1Enabled,
                            enabled = !isBusy,
                            testTag = "scheme_v1_checkbox",
                            onCheckedChange = { onUpdateSchemes(uiState.schemes.copy(v1Enabled = it)) }
                        )
                        SchemeToggleRow(
                            title = "v2（APK 签名方案 v2）",
                            subtitle = "全文件完整性保护（Android 7.0+）",
                            checked = uiState.schemes.v2Enabled,
                            enabled = !isBusy,
                            testTag = "scheme_v2_checkbox",
                            onCheckedChange = { onUpdateSchemes(uiState.schemes.copy(v2Enabled = it)) }
                        )
                        SchemeToggleRow(
                            title = "v3（APK 签名方案 v3）",
                            subtitle = "支持密钥轮换链（Android 9.0+）",
                            checked = uiState.schemes.v3Enabled,
                            enabled = !isBusy,
                            testTag = "scheme_v3_checkbox",
                            onCheckedChange = { onUpdateSchemes(uiState.schemes.copy(v3Enabled = it)) }
                        )

                        val minSdk = uiState.importedApk?.minSdkVersion
                        if (minSdk != null && minSdk < 24 && !uiState.schemes.v1Enabled) {
                            WarningCalloutCard(
                                text = "当前 APK 最低支持 API $minSdk（低于 24）。Android 7.0 以下设备必须启用 v1 (JAR) 签名才能安装。"
                            )
                        }
                    }
                }
            }

            // 步骤 4：选择输出位置并执行签名
            item {
                val canSign = !isBusy &&
                    uiState.importedApk != null &&
                    uiState.importedApk.parseError == null &&
                    selectedIdentity != null &&
                    keyPassword.isNotEmpty() &&
                    uiState.schemes.hasAnyEnabled()

                val disabledReason = when {
                    isBusy -> null
                    uiState.importedApk == null -> "提示：请先在第 1 步导入有效的源 APK 文件。"
                    uiState.importedApk.parseError != null -> "提示：当前 APK 解析失败，请更换有效的 APK 文件。"
                    selectedIdentity == null -> "提示：请先在第 2 步选择一个签名身份。"
                    keyPassword.isEmpty() -> "提示：请先在第 3 步输入签名身份密码。"
                    !uiState.schemes.hasAnyEnabled() -> "提示：请至少启用一种签名方案（v1 / v2 / v3）。"
                    else -> null
                }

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
                            text = "4. 选择输出路径并签名",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = buildString {
                                append("已选 APK：${uiState.importedApk?.fileName ?: "未选择"}\n")
                                append("签名身份：${selectedIdentity?.displayName ?: "未选择"}\n")
                                append("签名方案：${UiFormatters.localizedSchemesSummary(uiState.schemes)}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        // Pre-flight cryptographic consistency guard
                        val imported = uiState.importedApk
                        if (imported != null && imported.parseError == null && selectedIdentity != null) {
                            val sourceFps = imported.certificates.map { it.sha256Fingerprint.uppercase() }.toSet()
                            val semantic = LocalLightSignColors.current
                            when {
                                sourceFps.isEmpty() -> WarningCalloutCard(
                                    text = "预检：源 APK 未包含签名，可直接执行首次签名。",
                                    tint = semantic.emerald,
                                    background = semantic.emeraldBg
                                )
                                selectedIdentity.sha256Fingerprint.uppercase() in sourceFps -> WarningCalloutCard(
                                    text = "预检：所选身份与源 APK 指纹一致，签后可覆盖原包更新。",
                                    tint = semantic.emerald,
                                    background = semantic.emeraldBg
                                )
                                else -> WarningCalloutCard(
                                    text = "预检预警：所选身份与源 APK 签名指纹不一致，重签后将无法直接覆盖原包安装（需卸载旧版）。"
                                )
                            }
                            val validity = CertificateValidityState.evaluate(
                                selectedIdentity.validFromMillis,
                                selectedIdentity.validUntilMillis
                            )
                            if (validity == CertificateValidityState.EXPIRED) {
                                WarningCalloutCard(
                                    text = "预检预警：当前所选证书已过期，建议确认是否需要更换身份或仅作兼容维护。",
                                    tint = semantic.red,
                                    background = semantic.redBg
                                )
                            } else if (validity == CertificateValidityState.EXPIRING_SOON) {
                                WarningCalloutCard(
                                    text = "预检提醒：当前所选证书将在 30 天内到期。"
                                )
                            }
                            if (imported.isDebuggable) {
                                WarningCalloutCard(
                                    text = "预检提醒：源 APK 为调试包（debuggable=\"true\"），不建议作为正式版对外分发。"
                                )
                            }
                        }

                        if (disabledReason != null) {
                            Text(
                                text = disabledReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalLightSignColors.current.amber,
                                modifier = Modifier.testTag("sign_disabled_reason_text")
                            )
                        }
                        Button(
                            onClick = {
                                onPrepareSigningPassword(keyPassword)
                                createSignedApkLauncher.launch(suggestedOutputFileName())
                            },
                            enabled = canSign,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("sign_execute_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Create,
                                contentDescription = "选择输出位置并签名",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("选择输出路径并开始签名")
                        }
                    }
                }
            }

            if (uiState.signingResult != null) {
                item {
                    SigningResultCard(
                        result = uiState.signingResult,
                        onInstallNow = { requestInstall(uiState.signingResult) },
                        onVerifyNow = { onVerifySignedApk(uiState.signingResult) },
                        onCopyError = {
                            UiFormatters.copyToClipboard(
                                context,
                                "签名报错",
                                formatFailureReport(uiState.signingResult)
                            )
                        }
                    )
                }
            }
        }
    }

    if (uiState.showResultDialog && uiState.signingResult != null) {
        SigningResultDialog(
            result = uiState.signingResult,
            onInstallNow = { requestInstall(uiState.signingResult) },
            onVerifyNow = {
                onDismissResultDialog()
                onVerifySignedApk(uiState.signingResult)
            },
            onCopyError = {
                UiFormatters.copyToClipboard(
                    context,
                    "签名报错",
                    formatFailureReport(uiState.signingResult)
                )
            },
            onDismiss = onDismissResultDialog
        )
    }

    if (showInstallPermissionDialog) {
        AlertDialog(
            onDismissRequest = {
                showInstallPermissionDialog = false
                pendingInstallResult = null
            },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = {
                Icon(
                    imageVector = Icons.Filled.InstallMobile,
                    contentDescription = "安装未知应用权限",
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("需要“安装未知应用”权限") },
            text = {
                Text("为直接安装刚刚签名的 APK，请在系统设置中允许 LIGHT SIGN 安装未知应用。授权返回后将自动继续唤起系统安装器。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showInstallPermissionDialog = false
                        runCatching {
                            unknownSourcesLauncher.launch(
                                ApkInstallerHelper.createManageUnknownSourcesIntent(context)
                            )
                        }.onFailure {
                            pendingInstallResult = null
                            Toast.makeText(
                                context,
                                "无法打开系统授权页面，请手动在系统设置中开启安装权限。",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    },
                    modifier = Modifier.testTag("install_permission_confirm_button")
                ) {
                    Text("前往授权")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showInstallPermissionDialog = false
                        pendingInstallResult = null
                        Toast.makeText(context, "未授予安装权限，已取消安装", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun SchemeToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = if (enabled) onCheckedChange else null,
            modifier = Modifier.testTag(testTag)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatFailureReport(result: ApkSigningResult): String = buildString {
    appendLine("❌ 签名失败")
    appendLine("失败步骤：${result.failureStep?.label ?: "未知步骤"}")
    appendLine("异常类型：${result.failureExceptionType ?: "UnknownException"}")
    append("错误信息：${result.failureDetail ?: result.signingError ?: result.verificationError ?: "未知错误"}")
}

@Composable
private fun SigningResultDialog(
    result: ApkSigningResult,
    onInstallNow: () -> Unit,
    onVerifyNow: () -> Unit,
    onCopyError: () -> Unit,
    onDismiss: () -> Unit
) {
    val semantic = LocalLightSignColors.current
    val allOk = result.isCompleteSuccess
    val titleText = if (allOk) "✅ 签名完成" else "❌ 签名失败"
    val accent = if (allOk) semantic.emerald else semantic.red

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .widthIn(max = 520.dp)
                .testTag("signing_result_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header: Title left, X close icon top-right
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = accent,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("signing_dialog_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "关闭",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Body (all values support native SelectionContainer + quick tap copy with haptic feedback)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (allOk) {
                        InfoKeyValueRow("输出文件名", result.outputFileName ?: "未知")
                        InfoKeyValueRow("文件大小", UiFormatters.formatFileSize(result.outputFileSizeBytes))
                        InfoKeyValueRow("保存位置", result.outputDestinationLabel ?: "未知")
                        InfoKeyValueRow("签名别名", result.signerAlias ?: "未知", monospace = true)
                        InfoKeyValueRow("证书 CN", result.signerCommonName ?: "未知")
                        if (result.schemesApplied.isNotEmpty()) {
                            InfoKeyValueRow("已校验方案", result.schemesApplied.joinToString(", "))
                        }
                        if (!result.outputFileSha256.isNullOrBlank()) {
                            InfoKeyValueRow("输出 SHA-256", result.outputFileSha256, monospace = true)
                        }
                        if (!result.signerFingerprint.isNullOrBlank()) {
                            InfoKeyValueRow("证书 SHA-256", result.signerFingerprint, monospace = true)
                        }
                    } else {
                        InfoKeyValueRow("失败步骤", result.failureStep?.label ?: "未知步骤")
                        InfoKeyValueRow(
                            "异常类型",
                            result.failureExceptionType ?: "UnknownException",
                            monospace = true
                        )
                        Text(
                            text = "完整错误信息",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Surface(
                            color = semantic.redBg,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, semantic.red.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            SelectionContainer {
                                Text(
                                    text = result.failureDetail
                                        ?: result.signingError
                                        ?: result.verificationError
                                        ?: "未知错误",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }

                // Bottom symmetrical actions
                if (allOk) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp, top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onInstallNow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("signing_dialog_install_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.InstallMobile,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("立即安装", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = onVerifyNow,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("signing_dialog_verify_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.VerifiedUser,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("立即验签", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else {
                    Button(
                        onClick = onCopyError,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = semantic.red,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp, top = 4.dp)
                            .height(48.dp)
                            .testTag("signing_dialog_copy_error_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("复制报错")
                    }
                }
            }
        }
    }
}

@Composable
private fun SigningResultCard(
    result: ApkSigningResult,
    onInstallNow: () -> Unit,
    onVerifyNow: () -> Unit,
    onCopyError: () -> Unit
) {
    val semantic = LocalLightSignColors.current
    val allOk = result.isCompleteSuccess
    val title = if (allOk) "✅ 签名完成" else "❌ 签名失败"
    val tint = if (allOk) semantic.emerald else semantic.red
    val bg = if (allOk) semantic.emeraldBg else semantic.redBg

    Card(
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("signing_result_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (allOk) Icons.Filled.CheckCircle else Icons.Filled.Error,
                    contentDescription = title,
                    tint = tint
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = tint
                )
            }
            if (allOk) {
                InfoKeyValueRow("输出文件名", result.outputFileName ?: "未知")
                InfoKeyValueRow("文件大小", UiFormatters.formatFileSize(result.outputFileSizeBytes))
                InfoKeyValueRow("保存位置", result.outputDestinationLabel ?: "未知")
                InfoKeyValueRow("签名别名", result.signerAlias ?: "未知", monospace = true)
                InfoKeyValueRow("证书 CN", result.signerCommonName ?: "未知")
                if (result.schemesApplied.isNotEmpty()) {
                    InfoKeyValueRow("已校验方案", result.schemesApplied.joinToString(", "))
                }
                if (!result.outputFileSha256.isNullOrBlank()) {
                    InfoKeyValueRow("输出 SHA-256", result.outputFileSha256, monospace = true)
                }
                if (!result.signerFingerprint.isNullOrBlank()) {
                    InfoKeyValueRow("签名 SHA-256", result.signerFingerprint, monospace = true)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onInstallNow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("signing_card_install_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.InstallMobile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("立即安装", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = onVerifyNow,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("signing_card_verify_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("立即验签", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else {
                InfoKeyValueRow("失败步骤", result.failureStep?.label ?: "未知步骤")
                InfoKeyValueRow(
                    "异常类型",
                    result.failureExceptionType ?: "UnknownException",
                    monospace = true
                )
                SelectionContainer {
                    Text(
                        text = "错误信息：${result.failureDetail ?: result.signingError ?: result.verificationError ?: "未知错误"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                OutlinedButton(
                    onClick = onCopyError,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = semantic.red),
                    border = BorderStroke(1.dp, semantic.red.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("signing_card_copy_error_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("复制报错")
                }
            }
        }
    }
}
