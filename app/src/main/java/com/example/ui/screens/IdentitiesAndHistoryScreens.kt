package com.example.ui.screens

import android.net.Uri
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.model.CertificateDetails
import com.example.domain.model.KeyAlgorithmOption
import com.example.domain.model.OperationRecord
import com.example.domain.model.OperationStatus
import com.example.domain.model.SigningIdentity
import com.example.ui.components.CertificateDetailsDialog
import com.example.ui.components.CertificateValidityBadge
import com.example.ui.components.FingerprintCopyBox
import com.example.ui.components.InfoKeyValueRow
import com.example.ui.components.OperationStatusBanner
import com.example.ui.components.PasswordInputField
import com.example.ui.components.PasteTrailingIconButton
import com.example.ui.components.UiFormatters
import com.example.ui.components.WarningCalloutCard
import com.example.ui.theme.LocalLightSignColors
import com.example.ui.viewmodel.IdentityManagerUiState

@Composable
fun IdentitiesScreen(
    identities: List<SigningIdentity>,
    uiState: IdentityManagerUiState,
    getCertificateDetails: (SigningIdentity) -> CertificateDetails?,
    onNavigateCreateIdentity: () -> Unit,
    onExportEncryptedBackup: (
        identity: SigningIdentity,
        identityPassword: String,
        backupPassword: String,
        confirmBackupPassword: String,
        destinationUri: Uri
    ) -> Unit,
    onRestoreFromUri: (sourceUri: Uri, password: String, overrideName: String) -> Unit,
    onDeleteIdentity: (SigningIdentity) -> Unit,
    onClearMessages: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var certPreviewPair by remember { mutableStateOf<Pair<SigningIdentity, CertificateDetails>?>(null) }
    var deleteCandidate by remember { mutableStateOf<SigningIdentity?>(null) }
    var exportCandidate by remember { mutableStateOf<SigningIdentity?>(null) }
    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }

    var exportIdentityPassword by remember { mutableStateOf("") }
    var exportBackupPassword by remember { mutableStateOf("") }
    var exportConfirmBackupPassword by remember { mutableStateOf("") }
    var pendingExportParams by remember {
        mutableStateOf<Triple<SigningIdentity, String, Pair<String, String>>?>(null)
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val params = pendingExportParams
        pendingExportParams = null
        if (uri != null && params != null) {
            onExportEncryptedBackup(
                params.first,
                params.second,
                params.third.first,
                params.third.second,
                uri
            )
        }
    }

    val importIdentityLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingRestoreUri = uri
        }
    }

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
                    detail = uiState.message,
                    errorMessage = uiState.errorMessage
                )
            }

            item {
                WarningCalloutCard(
                    text = "请妥善备份您的签名身份。一旦丢失私钥或忘记备份密码，您将永久无法为使用该密钥签名的应用发布覆盖更新。"
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            onClearMessages()
                            onNavigateCreateIdentity()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("identities_create_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("创建身份")
                    }
                    OutlinedButton(
                        onClick = {
                            onClearMessages()
                            importIdentityLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("identities_import_button")
                    ) {
                        Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("恢复 / 导入")
                    }
                }
            }

            if (identities.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Key,
                                contentDescription = "暂无签名身份",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = "本地暂无签名身份",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "创建一个本地 PKCS#12 签名身份，或导入已有的加密备份文件 (.lsbackup) / 密钥库 (.p12)。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(identities, key = { it.id }) { identity ->
                    IdentityCard(
                        identity = identity,
                        onViewCertificate = {
                            val details = getCertificateDetails(identity)
                            if (details != null) {
                                certPreviewPair = identity to details
                            }
                        },
                        onExportBackup = {
                            exportIdentityPassword = ""
                            exportBackupPassword = ""
                            exportConfirmBackupPassword = ""
                            exportCandidate = identity
                        },
                        onDelete = { deleteCandidate = identity },
                        onCopyFingerprint = {
                            UiFormatters.copyToClipboard(
                                context,
                                "SHA-256 指纹",
                                identity.sha256Fingerprint
                            )
                        }
                    )
                }
            }
        }
    }

    // 查看证书详情弹窗
    certPreviewPair?.let { (id, details) ->
        CertificateDetailsDialog(
            title = id.displayName,
            certificate = details,
            keystoreFormat = id.keystoreFormat,
            keyAlias = id.keyAlias,
            onDismiss = { certPreviewPair = null }
        )
    }

    // 删除确认弹窗
    deleteCandidate?.let { identity ->
        val semantic = LocalLightSignColors.current
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = {
                Icon(Icons.Filled.Delete, contentDescription = "删除身份", tint = semantic.red)
            },
            title = { Text("确认删除「${identity.displayName}」？") },
            text = {
                Text(
                    "此操作将永久从本设备移除私钥与 PKCS#12 密钥库文件。" +
                        "若您没有保留加密备份，后续将无法继续为指纹为 ${identity.sha256Fingerprint.take(23)}... 的应用签名更新。"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteIdentity(identity)
                        deleteCandidate = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = semantic.red,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_delete_identity_button")
                ) {
                    Text("永久删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) {
                    Text("取消")
                }
            }
        )
    }

    // 导出加密备份弹窗
    exportCandidate?.let { identity ->
        val passwordsValid = exportIdentityPassword.isNotEmpty() &&
            exportBackupPassword.length >= 6 &&
            exportBackupPassword == exportConfirmBackupPassword

        AlertDialog(
            onDismissRequest = { exportCandidate = null },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = {
                Icon(Icons.Filled.Backup, contentDescription = "导出加密备份", tint = MaterialTheme.colorScheme.primary)
            },
            title = { Text("导出加密备份") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "备份文件离线采用 PBKDF2-SHA256 + AES-256-GCM 认证加密。请妥善保存备份文件与密码；丢失后将无法恢复更新签名能力。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    PasswordInputField(
                        value = exportIdentityPassword,
                        onValueChange = { exportIdentityPassword = it },
                        label = "当前身份密码",
                        testTag = "export_identity_password_input"
                    )
                    PasswordInputField(
                        value = exportBackupPassword,
                        onValueChange = { exportBackupPassword = it },
                        label = "备份加密密码（至少 6 位）",
                        testTag = "export_backup_password_input"
                    )
                    PasswordInputField(
                        value = exportConfirmBackupPassword,
                        onValueChange = { exportConfirmBackupPassword = it },
                        label = "确认备份密码",
                        testTag = "export_backup_confirm_input"
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingExportParams = Triple(
                            identity,
                            exportIdentityPassword,
                            exportBackupPassword to exportConfirmBackupPassword
                        )
                        exportIdentityPassword = ""
                        exportBackupPassword = ""
                        exportConfirmBackupPassword = ""
                        exportCandidate = null
                        val safeAlias = identity.keyAlias.replace(Regex("[^A-Za-z0-9._-]"), "_")
                        exportBackupLauncher.launch("$safeAlias-backup.lsbackup")
                    },
                    enabled = passwordsValid,
                    modifier = Modifier.testTag("confirm_export_backup_button")
                ) {
                    Text("保存备份")
                }
            },
            dismissButton = {
                TextButton(onClick = { exportCandidate = null }) {
                    Text("取消")
                }
            }
        )
    }

    // 解密并恢复身份弹窗
    pendingRestoreUri?.let { uri ->
        var restorePassword by remember { mutableStateOf("") }
        var overrideName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingRestoreUri = null },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = {
                Icon(Icons.Filled.FileUpload, contentDescription = "恢复身份", tint = MaterialTheme.colorScheme.primary)
            },
            title = { Text("解密并恢复签名身份") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "请输入保护该加密备份 (.lsbackup) 或密钥库 (.p12 / .pfx) 的密码。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    PasswordInputField(
                        value = restorePassword,
                        onValueChange = { restorePassword = it },
                        label = "备份 / 密钥库密码",
                        testTag = "restore_password_input"
                    )
                    OutlinedTextField(
                        value = overrideName,
                        onValueChange = { overrideName = it },
                        label = { Text("显示名称（可选）") },
                        singleLine = true,
                        trailingIcon = {
                            PasteTrailingIconButton(
                                onPaste = { pasted -> overrideName = pasted.replace(Regex("[\\r\\n]+"), " ").trim() },
                                contentDescription = "粘贴显示名称"
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val pwd = restorePassword
                        val name = overrideName
                        restorePassword = ""
                        pendingRestoreUri = null
                        onRestoreFromUri(uri, pwd, name)
                    },
                    enabled = restorePassword.isNotEmpty(),
                    modifier = Modifier.testTag("confirm_restore_button")
                ) {
                    Text("立即恢复")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreUri = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun IdentityCard(
    identity: SigningIdentity,
    onViewCertificate: () -> Unit,
    onExportBackup: () -> Unit,
    onDelete: () -> Unit,
    onCopyFingerprint: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("identity_card_${identity.keyAlias}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = identity.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    CertificateValidityBadge(
                        validFromMillis = identity.validFromMillis,
                        validUntilMillis = identity.validUntilMillis
                    )
                }
                Text(
                    text = "${identity.keystoreFormat} · 别名：${identity.keyAlias} · ${identity.publicKeyAlgorithm}-${identity.keySizeBits}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            InfoKeyValueRow("证书主体", identity.subjectDn)
            InfoKeyValueRow(
                "有效期",
                "${UiFormatters.formatDateOnly(identity.validFromMillis)} 至 ${UiFormatters.formatDateOnly(identity.validUntilMillis)}"
            )

            FingerprintCopyBox(
                fingerprint = identity.sha256Fingerprint,
                onCopy = onCopyFingerprint
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onViewCertificate,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("证书")
                }
                OutlinedButton(
                    onClick = onExportBackup,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("备份")
                }
                OutlinedButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = LocalLightSignColors.current.red),
                    border = BorderStroke(1.dp, LocalLightSignColors.current.red.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = "删除身份", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateIdentityScreen(
    uiState: IdentityManagerUiState,
    onCreateIdentity: (
        displayName: String,
        commonName: String,
        organization: String,
        country: String,
        keyAlias: String,
        password: String,
        confirmPassword: String,
        validityYears: Int,
        algorithm: KeyAlgorithmOption
    ) -> Unit,
    onDoneNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var displayName by remember { mutableStateOf("") }
    var commonName by remember { mutableStateOf("") }
    var organization by remember { mutableStateOf("") }
    var country by remember { mutableStateOf("") }
    var keyAlias by remember { mutableStateOf("release") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var validityYears by remember { mutableIntStateOf(25) }
    var selectedAlgo by remember { mutableStateOf(KeyAlgorithmOption.RSA_2048) }

    val isBusy = uiState.status == OperationStatus.SIGNING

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
                    detail = uiState.message,
                    errorMessage = uiState.errorMessage
                )
            }

            uiState.newlyCreatedIdentity?.let { created ->
                item {
                    val semantic = LocalLightSignColors.current
                    Card(
                        colors = CardDefaults.cardColors(containerColor = semantic.emeraldBg),
                        border = BorderStroke(1.dp, semantic.emerald.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("created_identity_result_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = "已生成", tint = semantic.emerald)
                                Text(
                                    text = "已生成并保存签名身份",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = semantic.emerald
                                )
                            }
                            InfoKeyValueRow("身份名称", created.displayName)
                            InfoKeyValueRow("密钥别名", created.keyAlias, monospace = true)
                            InfoKeyValueRow("证书主体", created.subjectDn)
                            Text(
                                text = "SHA-256 证书指纹",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = created.sha256Fingerprint,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Button(
                                onClick = onDoneNavigateBack,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("返回签名身份列表")
                            }
                        }
                    }
                }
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
                            text = "生成 PKCS#12 签名身份",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        OutlinedTextField(
                            value = displayName,
                            onValueChange = { displayName = it },
                            label = { Text("身份显示名称") },
                            placeholder = { Text("例如：正式发布密钥") },
                            singleLine = true,
                            trailingIcon = {
                                PasteTrailingIconButton(
                                    onPaste = { pasted -> displayName = pasted.replace(Regex("[\\r\\n]+"), " ").trim() },
                                    contentDescription = "粘贴身份显示名称"
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_display_name_input")
                        )

                        OutlinedTextField(
                            value = keyAlias,
                            onValueChange = { keyAlias = it },
                            label = { Text("密钥别名 (Alias)") },
                            singleLine = true,
                            trailingIcon = {
                                PasteTrailingIconButton(
                                    onPaste = { pasted -> keyAlias = pasted.replace(Regex("[\\r\\n]+"), "").trim() },
                                    contentDescription = "粘贴密钥别名"
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_key_alias_input")
                        )

                        OutlinedTextField(
                            value = commonName,
                            onValueChange = { commonName = it },
                            label = { Text("证书公用名 (CN)") },
                            placeholder = { Text("例如：My App Release") },
                            singleLine = true,
                            trailingIcon = {
                                PasteTrailingIconButton(
                                    onPaste = { pasted -> commonName = pasted.replace(Regex("[\\r\\n]+"), " ").trim() },
                                    contentDescription = "粘贴证书公用名"
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_cn_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = organization,
                                onValueChange = { organization = it },
                                label = { Text("组织 (O)") },
                                singleLine = true,
                                trailingIcon = {
                                    PasteTrailingIconButton(
                                        onPaste = { pasted -> organization = pasted.replace(Regex("[\\r\\n]+"), " ").trim() },
                                        contentDescription = "粘贴组织名称"
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = country,
                                onValueChange = { country = it.take(2) },
                                label = { Text("国家代码 (C)") },
                                placeholder = { Text("CN") },
                                singleLine = true,
                                trailingIcon = {
                                    PasteTrailingIconButton(
                                        onPaste = { pasted -> country = pasted.trim().take(2) },
                                        contentDescription = "粘贴国家代码"
                                    )
                                },
                                modifier = Modifier.weight(0.6f)
                            )
                        }

                        Text(
                            text = "密钥算法",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            KeyAlgorithmOption.entries.forEach { option ->
                                FilterChip(
                                    selected = selectedAlgo == option,
                                    onClick = { selectedAlgo = option },
                                    label = { Text(UiFormatters.localizedAlgorithm(option)) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                )
                            }
                        }

                        Text(
                            text = "证书有效期",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(10, 25, 30, 50).forEach { years ->
                                FilterChip(
                                    selected = validityYears == years,
                                    onClick = { validityYears = years },
                                    label = { Text("$years 年") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                )
                            }
                        }

                        PasswordInputField(
                            value = password,
                            onValueChange = { password = it },
                            label = "密钥库密码（至少 6 个字符）",
                            testTag = "create_password_input"
                        )

                        PasswordInputField(
                            value = confirmPassword,
                            onValueChange = { confirmPassword = it },
                            label = "确认密码",
                            testTag = "create_confirm_password_input"
                        )

                        Button(
                            onClick = {
                                val p1 = password
                                val p2 = confirmPassword
                                onCreateIdentity(
                                    displayName,
                                    commonName,
                                    organization,
                                    country,
                                    keyAlias,
                                    p1,
                                    p2,
                                    validityYears,
                                    selectedAlgo
                                )
                            },
                            enabled = !isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("create_identity_submit_button")
                        ) {
                            Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("生成密钥对与 X.509 证书")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HistoryScreen(
    records: List<OperationRecord>,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showClearConfirm by remember { mutableStateOf(false) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "共 ${records.size} 条操作记录",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (records.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { showClearConfirm = true },
                            modifier = Modifier.testTag("clear_history_button")
                        ) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("清空")
                        }
                    }
                }
            }

            if (records.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.History,
                                contentDescription = "暂无操作记录",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = "操作记录为空",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "签名、验签、身份管理与兼容性检测的本地日志将显示在此处，绝不会记录密码或私钥。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(records, key = { it.id }) { record ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        RecentOperationRow(record = record)
                        if (!record.signingIdentityFingerprint.isNullOrBlank()) {
                            Text(
                                text = "证书指纹：${record.signingIdentityFingerprint}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("清空操作记录？") },
            text = { Text("仅清除本地操作日志，不会删除任何签名身份或 APK 文件。") },
            confirmButton = {
                val semantic = LocalLightSignColors.current
                Button(
                    onClick = {
                        onClearHistory()
                        showClearConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = semantic.red,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("确认清空")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("取消")
                }
            }
        )
    }
}
