package com.example.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

sealed class ApkInstallResult {
    data object Launched : ApkInstallResult()
    data object PermissionRequired : ApkInstallResult()
    data class Error(val message: String) : ApkInstallResult()
}

object ApkInstallerHelper {

    const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    fun fileProviderAuthority(context: Context): String = "${context.packageName}.fileprovider"

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun createManageUnknownSourcesIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            )
        }
    }

    /**
     * Resolves a safe `content://` URI using FileProvider (never exposes `file://`).
     * Falls back to staging a readable copy inside `cacheDir/install_apks` if the source file
     * lives outside configured FileProvider roots, or uses a SAF `content://` URI directly.
     */
    fun resolveInstallUri(
        context: Context,
        apkFile: File?,
        fallbackContentUri: Uri? = null
    ): Result<Uri> {
        if (apkFile != null) {
            if (!apkFile.exists() || !apkFile.isFile || apkFile.length() <= 0L) {
                if (fallbackContentUri != null && fallbackContentUri.scheme == "content") {
                    return Result.success(fallbackContentUri)
                }
                return Result.failure(IllegalStateException("目标 APK 文件不存在或为空，无法安装。"))
            }
            if (!apkFile.canRead()) {
                if (fallbackContentUri != null && fallbackContentUri.scheme == "content") {
                    return Result.success(fallbackContentUri)
                }
                return Result.failure(SecurityException("目标 APK 文件不可读，请检查存储权限。"))
            }

            val directUri = runCatching {
                FileProvider.getUriForFile(context, fileProviderAuthority(context), apkFile)
            }.getOrNull()
            if (directUri != null) {
                return Result.success(directUri)
            }

            // Copy into app cacheDir/install_apks so FileProvider can safely serve it on Android 11+
            val staged = runCatching {
                val installDir = File(context.cacheDir, "install_apks").apply { mkdirs() }
                val safeName = apkFile.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
                val target = File(installDir, safeName)
                apkFile.copyTo(target, overwrite = true)
                FileProvider.getUriForFile(context, fileProviderAuthority(context), target)
            }
            if (staged.isSuccess) {
                return staged
            }
        }

        if (fallbackContentUri != null && fallbackContentUri.scheme == "content") {
            return Result.success(fallbackContentUri)
        }

        return Result.failure(IllegalStateException("目标 APK 文件不存在或无法生成安全的 content:// 安装地址。"))
    }

    /**
     * Checks unknown-app install permission and launches the system package installer.
     */
    fun tryInstallApk(
        context: Context,
        apkFile: File?,
        fallbackContentUri: Uri? = null
    ): ApkInstallResult {
        val uriResult = resolveInstallUri(context, apkFile, fallbackContentUri)
        val contentUri = uriResult.getOrElse { err ->
            return ApkInstallResult.Error(err.message ?: "无法读取待安装 APK 文件。")
        }

        // Enforce content:// scheme strictly (never file://)
        if (contentUri.scheme != "content") {
            return ApkInstallResult.Error("安全拦截：安装路径必须使用 content:// URI。")
        }

        if (!canRequestPackageInstalls(context)) {
            return ApkInstallResult.PermissionRequired
        }

        return try {
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            ApkInstallResult.Launched
        } catch (_: ActivityNotFoundException) {
            ApkInstallResult.Error("未找到可用的系统应用安装器，请检查设备设置。")
        } catch (e: SecurityException) {
            ApkInstallResult.Error("因系统分区存储或权限限制，无法拉起安装器：${e.message ?: "SecurityException"}")
        } catch (e: Exception) {
            ApkInstallResult.Error("拉起安装器失败：${e.message ?: e::class.java.simpleName}")
        }
    }

    /**
     * Safely opens an external web URL in the system browser.
     */
    fun openExternalUrl(context: Context, url: String): String? {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            null
        } catch (_: ActivityNotFoundException) {
            "未找到可用的浏览器应用，链接已可长按复制。"
        } catch (e: Exception) {
            "无法打开链接：${e.message ?: e::class.java.simpleName}"
        }
    }
}
