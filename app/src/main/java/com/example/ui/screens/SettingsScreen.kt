package com.example.ui.screens

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import com.example.R
import com.example.data.local.AppThemeMode
import com.example.domain.model.SignatureSchemeSelection
import com.example.ui.components.InfoKeyValueRow
import com.example.ui.components.UiFormatters
import com.example.ui.theme.LocalLightSignColors
import com.example.util.ApkInstallerHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

object SettingsLinks {
    const val UPDATE_CHECK_URL = "https://api.github.com/repos/YOUR_USERNAME/YOUR_REPO/releases/latest"
    const val DEVELOPER_NAME = "King.J.Elizabeth"
    const val TELEGRAM_URL = "https://t.me/YOUR_TELEGRAM_USERNAME"
    const val GITHUB_URL = "https://github.com/YOUR_USERNAME/YOUR_REPO"
}

private data class AppVersionInfo(
    val versionName: String,
    val versionCode: Long
)

private sealed class UpdateCheckDialogState {
    data object Hidden : UpdateCheckDialogState()
    data class UpToDate(val currentVersion: String, val note: String) : UpdateCheckDialogState()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    themeMode: AppThemeMode = AppThemeMode.FOLLOW_SYSTEM,
    defaultSchemes: SignatureSchemeSelection = SignatureSchemeSelection(),
    onSelectThemeMode: (AppThemeMode) -> Unit = {},
    onUpdateDefaultSchemes: (SignatureSchemeSelection) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val semantic = LocalLightSignColors.current

    val versionInfo = remember(context) { readAppVersionInfo(context) }
    val packageName = context.packageName
    val appName = stringResource(R.string.app_name)

    var canInstallUnknown by remember { mutableStateOf(ApkInstallerHelper.canRequestPackageInstalls(context)) }
    var cacheBytes by remember { mutableLongStateOf(calculateDirectorySize(context.cacheDir)) }
    var isClearingCache by remember { mutableStateOf(false) }

    var checkingUpdate by remember { mutableStateOf(false) }
    var updateDialogState by remember { mutableStateOf<UpdateCheckDialogState>(UpdateCheckDialogState.Hidden) }
    var showShareDialog by remember { mutableStateOf(false) }
    var showChangelogDialog by remember { mutableStateOf(false) }
    var showPrivacyLicenseDialog by remember { mutableStateOf(false) }

    // Refresh install permission & cache size when returning from system Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canInstallUnknown = ApkInstallerHelper.canRequestPackageInstalls(context)
                cacheBytes = calculateDirectorySize(context.cacheDir)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val shareText = remember(appName, versionInfo) {
        "推荐 $appName v${versionInfo.versionName}：离线本地、零上传的 Android APK / APKS / XAPK 签名与验签工具。\n发布渠道：${SettingsLinks.GITHUB_URL}"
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
            // 1. 顶部品牌名片区（信任锚点）
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_brand_card")
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Shield,
                                    contentDescription = appName,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .padding(11.dp)
                                        .size(28.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = appName,
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = MaterialTheme.shapes.small
                                    ) {
                                        SelectionContainer {
                                            Text(
                                                text = "v${versionInfo.versionName}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "离线本地 · 零上传的 APK 签名与验签工具",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Max 2 restrained small tags
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RestrainedTagPill(label = "Offline", accent = semantic.emerald, bg = semantic.emeraldBg)
                            RestrainedTagPill(
                                label = "Local Keys",
                                accent = MaterialTheme.colorScheme.primary,
                                bg = MaterialTheme.colorScheme.primaryContainer
                            )
                        }

                        // Dual quick actions
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    if (!checkingUpdate) {
                                        checkingUpdate = true
                                        scope.launch {
                                            delay(400)
                                            checkingUpdate = false
                                            updateDialogState = UpdateCheckDialogState.UpToDate(
                                                currentVersion = "v${versionInfo.versionName} (${versionInfo.versionCode})",
                                                note = "已预留 GitHub Releases 检测接口（当前应用保持 100% 离线、未申请 INTERNET 权限）：\n${SettingsLinks.UPDATE_CHECK_URL}"
                                            )
                                        }
                                    }
                                },
                                enabled = !checkingUpdate,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_check_update_button")
                            ) {
                                if (checkingUpdate) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text("检查中...")
                                } else {
                                    Icon(Icons.Filled.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text("检查更新")
                                }
                            }
                            OutlinedButton(
                                onClick = { showShareDialog = true },
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_share_app_button")
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("分享应用")
                            }
                        }
                    }
                }
            }

            // 2. 核心常规配置（仅保留代码真实可运行的配置项）
            item {
                SettingsGroupCard(title = "核心常规配置", icon = Icons.Filled.Tune) {
                    // 2.1 安装未知应用权限状态
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                runCatching {
                                    context.startActivity(ApkInstallerHelper.createManageUnknownSourcesIntent(context))
                                }.onFailure {
                                    Toast.makeText(context, "无法打开系统授权页，请手动前往系统设置。", Toast.LENGTH_LONG).show()
                                }
                            }
                            .padding(vertical = 4.dp)
                            .testTag("settings_install_permission_row"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.InstallMobile,
                                contentDescription = "安装未知应用权限",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = "安装未知应用权限",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "点击跳转系统设置管理签后直接安装能力",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.size(8.dp))
                        RestrainedTagPill(
                            label = if (canInstallUnknown) "已授权" else "未授权",
                            accent = if (canInstallUnknown) semantic.emerald else semantic.amber,
                            bg = if (canInstallUnknown) semantic.emeraldBg else semantic.amberBg
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // 2.2 默认签名方案（真实 DataStore 持久化）
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.VerifiedUser,
                                contentDescription = "默认签名方案",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "默认签名方案",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val toggle: (SignatureSchemeSelection) -> Unit = { next ->
                                if (next.hasAnyEnabled()) {
                                    onUpdateDefaultSchemes(next)
                                } else {
                                    Toast.makeText(context, "至少保留一种默认签名方案", Toast.LENGTH_SHORT).show()
                                }
                            }
                            FilterChip(
                                selected = defaultSchemes.v1Enabled,
                                onClick = { toggle(defaultSchemes.copy(v1Enabled = !defaultSchemes.v1Enabled)) },
                                label = { Text("v1 (JAR)") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                modifier = Modifier.testTag("settings_scheme_v1_chip")
                            )
                            FilterChip(
                                selected = defaultSchemes.v2Enabled,
                                onClick = { toggle(defaultSchemes.copy(v2Enabled = !defaultSchemes.v2Enabled)) },
                                label = { Text("v2") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                modifier = Modifier.testTag("settings_scheme_v2_chip")
                            )
                            FilterChip(
                                selected = defaultSchemes.v3Enabled,
                                onClick = { toggle(defaultSchemes.copy(v3Enabled = !defaultSchemes.v3Enabled)) },
                                label = { Text("v3") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                modifier = Modifier.testTag("settings_scheme_v3_chip")
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // 2.3 外观模式（真实 DataStore 持久化）
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Palette,
                                contentDescription = "外观模式",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "外观模式",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                AppThemeMode.FOLLOW_SYSTEM to "跟随系统",
                                AppThemeMode.LIGHT to "浅色",
                                AppThemeMode.DARK to "深色"
                            ).forEach { (mode, label) ->
                                FilterChip(
                                    selected = themeMode == mode,
                                    onClick = { onSelectThemeMode(mode) },
                                    label = { Text(label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    modifier = Modifier.testTag("settings_theme_${mode.name.lowercase()}")
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // 2.4 临时缓存清理（真实目录大小与删除）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_clear_cache_row"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CleaningServices,
                                contentDescription = "临时缓存清理",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = "临时缓存清理",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "当前占用 ${UiFormatters.formatFileSize(cacheBytes)}（不影响密钥库）",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                if (!isClearingCache) {
                                    isClearingCache = true
                                    scope.launch {
                                        val freed = withContext(Dispatchers.IO) {
                                            val before = calculateDirectorySize(context.cacheDir)
                                            clearTempCache(context.cacheDir)
                                            val after = calculateDirectorySize(context.cacheDir)
                                            (before - after).coerceAtLeast(0L) to after
                                        }
                                        cacheBytes = freed.second
                                        isClearingCache = false
                                        Toast.makeText(
                                            context,
                                            "已清理 ${UiFormatters.formatFileSize(freed.first)}",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            },
                            enabled = !isClearingCache,
                            modifier = Modifier.testTag("settings_clear_cache_button")
                        ) {
                            Text(if (isClearingCache) "清理中..." else "清理")
                        }
                    }
                }
            }

            // 3. 官方渠道与分发矩阵（推广展示窗口）
            item {
                SettingsGroupCard(title = "官方渠道与分发", icon = Icons.Filled.Code) {
                    ExternalLinkRow(
                        icon = Icons.AutoMirrored.Filled.Send,
                        label = "Telegram",
                        subtitle = "版本推送与交流",
                        url = SettingsLinks.TELEGRAM_URL,
                        testTag = "settings_telegram_row",
                        onOpen = {
                            val err = ApkInstallerHelper.openExternalUrl(context, SettingsLinks.TELEGRAM_URL)
                            if (err != null) Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                        },
                        onCopy = {
                            UiFormatters.copyValueWithHaptic(context, haptic, "Telegram 链接", SettingsLinks.TELEGRAM_URL)
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ExternalLinkRow(
                        icon = Icons.Filled.Code,
                        label = "GitHub",
                        subtitle = "源码 / Release / 反馈",
                        url = SettingsLinks.GITHUB_URL,
                        testTag = "settings_github_row",
                        onOpen = {
                            val err = ApkInstallerHelper.openExternalUrl(context, SettingsLinks.GITHUB_URL)
                            if (err != null) Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                        },
                        onCopy = {
                            UiFormatters.copyValueWithHaptic(context, haptic, "GitHub 链接", SettingsLinks.GITHUB_URL)
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SimpleActionRow(
                        icon = Icons.Filled.History,
                        title = "更新日志",
                        subtitle = "查看 v${versionInfo.versionName} 近期变更记录",
                        testTag = "settings_changelog_row",
                        onClick = { showChangelogDialog = true }
                    )
                }
            }

            // 4. 关于与合规底栏（收口信息）
            item {
                SettingsGroupCard(title = "关于与合规", icon = Icons.Filled.Info) {
                    InfoKeyValueRow(
                        label = "关于",
                        value = "$appName · 离线本地 APK / 拆分包签名工具"
                    )
                    InfoKeyValueRow(
                        label = "版本构建",
                        value = "v${versionInfo.versionName} (Build ${versionInfo.versionCode})"
                    )
                    InfoKeyValueRow(
                        label = "开发者",
                        value = SettingsLinks.DEVELOPER_NAME
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // 包名行（点击一键复制 + 原生局部长按选词）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_package_name_row"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    UiFormatters.copyValueWithHaptic(context, haptic, "应用包名", packageName)
                                }
                        ) {
                            Text(
                                text = "包名 (Package Name)",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            SelectionContainer {
                                Text(
                                    text = packageName,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                UiFormatters.copyValueWithHaptic(context, haptic, "应用包名", packageName)
                            },
                            modifier = Modifier.testTag("settings_copy_package_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = "复制包名",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    SimpleActionRow(
                        icon = Icons.Filled.BugReport,
                        title = "复制诊断信息",
                        subtitle = "自动汇总版本、Android API、机型与安装权限状态",
                        testTag = "settings_copy_diagnostics_row",
                        onClick = {
                            val diag = buildString {
                                appendLine("应用：$appName v${versionInfo.versionName} (${versionInfo.versionCode})")
                                appendLine("包名：$packageName")
                                appendLine("系统：Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                                appendLine("设备：${Build.MANUFACTURER} ${Build.MODEL}")
                                append("未知来源安装权限：${if (canInstallUnknown) "已授权" else "未授权"}")
                            }
                            UiFormatters.copyValueWithHaptic(context, haptic, "诊断信息", diag)
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SimpleActionRow(
                        icon = Icons.Filled.Policy,
                        title = "隐私说明与开源许可",
                        subtitle = "零联网声明与核心开源组件清单",
                        testTag = "settings_privacy_license_row",
                        onClick = { showPrivacyLicenseDialog = true }
                    )
                }
            }
        }
    }

    // 更新检测结果弹窗
    when (val dialog = updateDialogState) {
        is UpdateCheckDialogState.Hidden -> Unit
        is UpdateCheckDialogState.UpToDate -> {
            AlertDialog(
                onDismissRequest = { updateDialogState = UpdateCheckDialogState.Hidden },
                containerColor = MaterialTheme.colorScheme.surface,
                icon = {
                    Icon(
                        imageVector = Icons.Filled.SystemUpdate,
                        contentDescription = "版本更新",
                        tint = semantic.emerald
                    )
                },
                title = { Text("当前已是最新版本") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "本地版本：${dialog.currentVersion}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        SelectionContainer {
                            Text(
                                text = dialog.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { updateDialogState = UpdateCheckDialogState.Hidden },
                        modifier = Modifier.testTag("update_dialog_close_button")
                    ) {
                        Text("知道了")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            UiFormatters.copyValueWithHaptic(
                                context,
                                haptic,
                                "更新接口 URL",
                                SettingsLinks.UPDATE_CHECK_URL
                            )
                        }
                    ) {
                        Text("复制接口地址")
                    }
                }
            )
        }
    }

    // 分享应用弹窗
    if (showShareDialog) {
        AlertDialog(
            onDismissRequest = { showShareDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = { Icon(Icons.Filled.Share, contentDescription = "分享应用", tint = MaterialTheme.colorScheme.primary) },
            title = { Text("分享 $appName") },
            text = {
                SelectionContainer {
                    Text(
                        text = shareText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showShareDialog = false
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(sendIntent, "分享 $appName"))
                        }.onFailure {
                            UiFormatters.copyValueWithHaptic(context, haptic, "分享文案", shareText)
                        }
                    }
                ) {
                    Text("系统分享")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        UiFormatters.copyValueWithHaptic(context, haptic, "推荐文案", shareText)
                        showShareDialog = false
                    }
                ) {
                    Text("仅复制文案")
                }
            }
        )
    }

    // 更新日志弹窗
    if (showChangelogDialog) {
        AlertDialog(
            onDismissRequest = { showChangelogDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = { Icon(Icons.Filled.History, contentDescription = "更新日志", tint = MaterialTheme.colorScheme.primary) },
            title = { Text("更新日志") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SelectionContainer {
                        Text(
                            text = buildString {
                                appendLine("v${versionInfo.versionName} (Build ${versionInfo.versionCode})")
                                appendLine("• 支持 APK 单文件、APKS / XAPK 拆分包统一重签与元数据保留")
                                appendLine("• 支持 TXT / MD / JSON / XML / ZIP 分离式 .sig 签名与验签")
                                appendLine("• 支持经典 ASCII xref PDF 原生 adbe.pkcs7.detached 签章评估与签名")
                                appendLine("• 新增 A/B 双通道输出管理、签名完成弹窗「立即安装」与权限闭环")
                                append("• 全站支持局部触摸长按选词复制、短按一键复制与快捷粘贴图标")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showChangelogDialog = false }) { Text("关闭") }
            }
        )
    }

    // 隐私说明与开源许可弹窗
    if (showPrivacyLicenseDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyLicenseDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = { Icon(Icons.Filled.Policy, contentDescription = "隐私与开源许可", tint = MaterialTheme.colorScheme.primary) },
            title = { Text("隐私说明与开源许可") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SelectionContainer {
                        Text(
                            text = "隐私保护：\n• 零联网架构：Manifest 显式移除 INTERNET 权限，绝不上传任何 APK、密钥或密码。\n• 密钥存储：PKCS#12 身份仅保存在本机应用私有目录，密码仅在内存中短暂解锁并立即清零。\n\n核心开源组件：\n• Google Android apksig（Apache-2.0）\n• BouncyCastle Cryptography（MIT-like）\n• Jetpack Compose / Room / DataStore（Apache-2.0）\n• kotlinx.serialization（Apache-2.0）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyLicenseDialog = false }) { Text("关闭") }
            }
        )
    }
}

@Composable
private fun RestrainedTagPill(
    label: String,
    accent: androidx.compose.ui.graphics.Color,
    bg: androidx.compose.ui.graphics.Color
) {
    Surface(
        color = bg,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    icon: ImageVector,
    content: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            content()
        }
    }
}

@Composable
private fun ExternalLinkRow(
    icon: ImageVector,
    label: String,
    subtitle: String,
    url: String,
    testTag: String,
    onOpen: () -> Unit,
    onCopy: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.size(12.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onOpen)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SelectionContainer {
                Text(
                    text = url,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = onCopy) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = "复制 $label 链接",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        IconButton(onClick = onOpen) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = "打开 $label",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun SimpleActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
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

private fun calculateDirectorySize(dir: File?): Long {
    if (dir == null || !dir.exists()) return 0L
    var total = 0L
    dir.walkTopDown().forEach { file ->
        if (file.isFile) total += file.length()
    }
    return total
}

private fun clearTempCache(cacheDir: File?) {
    if (cacheDir == null || !cacheDir.exists()) return
    cacheDir.listFiles()?.forEach { child ->
        runCatching { child.deleteRecursively() }
    }
}

private fun readAppVersionInfo(context: android.content.Context): AppVersionInfo {
    return runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, 0)
        }
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        AppVersionInfo(
            versionName = info.versionName ?: BuildConfig.VERSION_NAME,
            versionCode = code
        )
    }.getOrElse {
        AppVersionInfo(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE.toLong()
        )
    }
}
