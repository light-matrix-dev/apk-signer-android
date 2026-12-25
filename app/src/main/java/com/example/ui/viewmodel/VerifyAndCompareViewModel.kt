package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.saf.ImportedTempFile
import com.example.data.saf.SafFileGateway
import com.example.domain.model.ApkPackageInfo
import com.example.domain.model.ApkVerificationResult
import com.example.domain.model.CompatibilityReport
import com.example.domain.model.OperationStatus
import com.example.domain.usecase.ApkWorkflowCoordinator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VerifyApkUiState(
    val status: OperationStatus = OperationStatus.IDLE,
    val statusDetail: String? = null,
    val verificationResult: ApkVerificationResult? = null,
    val errorMessage: String? = null
)

data class CompatibilityUiState(
    val status: OperationStatus = OperationStatus.IDLE,
    val statusDetail: String? = null,
    val installedApk: ApkPackageInfo? = null,
    val candidateApk: ApkPackageInfo? = null,
    val report: CompatibilityReport? = null,
    val errorMessage: String? = null
)

class VerifyAndCompareViewModel(
    private val safGateway: SafFileGateway,
    private val workflowCoordinator: ApkWorkflowCoordinator
) : ViewModel() {

    private val _verifyState = MutableStateFlow(VerifyApkUiState())
    val verifyState: StateFlow<VerifyApkUiState> = _verifyState.asStateFlow()

    private val _compareState = MutableStateFlow(CompatibilityUiState())
    val compareState: StateFlow<CompatibilityUiState> = _compareState.asStateFlow()

    private var verifyTemp: ImportedTempFile? = null
    private var installedTemp: ImportedTempFile? = null
    private var candidateTemp: ImportedTempFile? = null

    fun verifyApkFromUriOrFallback(
        uri: Uri?,
        fallbackFile: java.io.File?,
        displayName: String?
    ) {
        viewModelScope.launch {
            _verifyState.update {
                it.copy(
                    status = OperationStatus.IMPORTING,
                    statusDetail = "正在加载刚签名的 APK...",
                    verificationResult = null,
                    errorMessage = null
                )
            }
            try {
                safGateway.deleteTempFileQuietly(verifyTemp?.tempFile)
                val imported = if (uri != null) {
                    runCatching { safGateway.importUriToTempFile(uri, "verify") }.getOrNull()
                } else {
                    null
                }
                val fileToVerify: java.io.File
                val resolvedName: String
                if (imported != null) {
                    verifyTemp = imported
                    fileToVerify = imported.tempFile
                    resolvedName = displayName ?: imported.displayName
                } else if (fallbackFile != null && fallbackFile.exists() && fallbackFile.length() > 0L) {
                    fileToVerify = fallbackFile
                    resolvedName = displayName ?: fallbackFile.name
                } else {
                    throw IllegalStateException("无法读取刚签名的 APK 文件，请手动选择文件验签。")
                }

                _verifyState.update {
                    it.copy(
                        status = OperationStatus.VERIFYING,
                        statusDetail = "正在校验 APK 签名并提取证书..."
                    )
                }

                val result = workflowCoordinator.verifyApkAndRecord(fileToVerify, resolvedName)
                _verifyState.update {
                    it.copy(
                        status = if (result.isVerified) OperationStatus.SUCCESS else OperationStatus.FAILED,
                        statusDetail = if (result.isVerified) "签名校验通过（${result.schemesDetected.joinToString(", ")}）。" else null,
                        verificationResult = result,
                        errorMessage = if (result.isVerified) null else result.errors.firstOrNull() ?: "APK 签名无效或未签名。"
                    )
                }
            } catch (e: Exception) {
                _verifyState.update {
                    it.copy(
                        status = OperationStatus.FAILED,
                        statusDetail = null,
                        errorMessage = "校验失败：${e.message ?: e::class.java.simpleName}"
                    )
                }
            }
        }
    }

    fun verifyApkFromUri(uri: Uri) {
        viewModelScope.launch {
            _verifyState.update {
                it.copy(
                    status = OperationStatus.IMPORTING,
                    statusDetail = "正在通过系统文件选择器导入 APK...",
                    verificationResult = null,
                    errorMessage = null
                )
            }
            try {
                safGateway.deleteTempFileQuietly(verifyTemp?.tempFile)
                val imported = safGateway.importUriToTempFile(uri, "verify")
                verifyTemp = imported

                _verifyState.update {
                    it.copy(
                        status = OperationStatus.VERIFYING,
                        statusDetail = "正在校验 APK 签名并提取证书..."
                    )
                }

                val result = workflowCoordinator.verifyApkAndRecord(imported.tempFile, imported.displayName)
                _verifyState.update {
                    it.copy(
                        status = if (result.isVerified) OperationStatus.SUCCESS else OperationStatus.FAILED,
                        statusDetail = if (result.isVerified) "签名校验通过（${result.schemesDetected.joinToString(", ")}）。" else null,
                        verificationResult = result,
                        errorMessage = if (result.isVerified) null else result.errors.firstOrNull() ?: "APK 签名无效或未签名。"
                    )
                }
            } catch (e: Exception) {
                _verifyState.update {
                    it.copy(
                        status = OperationStatus.FAILED,
                        statusDetail = null,
                        errorMessage = "校验失败：${e.message ?: e::class.java.simpleName}"
                    )
                }
            }
        }
    }

    fun importInstalledApk(uri: Uri) {
        importCompareSlot(uri, isInstalled = true)
    }

    fun importCandidateApk(uri: Uri) {
        importCompareSlot(uri, isInstalled = false)
    }

    private fun importCompareSlot(uri: Uri, isInstalled: Boolean) {
        viewModelScope.launch {
            _compareState.update {
                it.copy(
                    status = OperationStatus.INSPECTING,
                    statusDetail = if (isInstalled) "正在解析基准 / 已安装 APK..." else "正在解析待更新 APK...",
                    report = null,
                    errorMessage = null
                )
            }
            try {
                val imported = safGateway.importUriToTempFile(uri, if (isInstalled) "base" else "update")
                if (isInstalled) {
                    safGateway.deleteTempFileQuietly(installedTemp?.tempFile)
                    installedTemp = imported
                } else {
                    safGateway.deleteTempFileQuietly(candidateTemp?.tempFile)
                    candidateTemp = imported
                }

                val info = workflowCoordinator.inspectApk(imported.tempFile, imported.displayName)
                _compareState.update { state ->
                    state.copy(
                        status = OperationStatus.IDLE,
                        statusDetail = null,
                        installedApk = if (isInstalled) info else state.installedApk,
                        candidateApk = if (!isInstalled) info else state.candidateApk
                    )
                }

                // Automatically run comparison if both APKs are selected
                val base = installedTemp
                val cand = candidateTemp
                if (base != null && cand != null) {
                    runCompatibilityCheck()
                }
            } catch (e: Exception) {
                _compareState.update {
                    it.copy(
                        status = OperationStatus.FAILED,
                        statusDetail = null,
                        errorMessage = "解析 APK 失败：${e.message ?: e::class.java.simpleName}"
                    )
                }
            }
        }
    }

    fun runCompatibilityCheck() {
        val base = installedTemp ?: return
        val cand = candidateTemp ?: return
        viewModelScope.launch {
            _compareState.update {
                it.copy(
                    status = OperationStatus.VERIFYING,
                    statusDetail = "正在对比包名、签名证书、密钥轮换链与版本号...",
                    errorMessage = null
                )
            }
            try {
                val report = workflowCoordinator.compareApksAndRecord(
                    installedFile = base.tempFile,
                    installedName = base.displayName,
                    candidateFile = cand.tempFile,
                    candidateName = cand.displayName
                )
                _compareState.update {
                    it.copy(
                        status = OperationStatus.SUCCESS,
                        statusDetail = "更新兼容性分析完成。",
                        installedApk = report.installedApk,
                        candidateApk = report.candidateApk,
                        report = report,
                        errorMessage = null
                    )
                }
            } catch (e: Exception) {
                _compareState.update {
                    it.copy(
                        status = OperationStatus.FAILED,
                        statusDetail = null,
                        errorMessage = "兼容性检测失败：${e.message ?: e::class.java.simpleName}"
                    )
                }
            }
        }
    }

    override fun onCleared() {
        safGateway.deleteTempFileQuietly(verifyTemp?.tempFile)
        safGateway.deleteTempFileQuietly(installedTemp?.tempFile)
        safGateway.deleteTempFileQuietly(candidateTemp?.tempFile)
        super.onCleared()
    }

    class Factory(
        private val safGateway: SafFileGateway,
        private val workflowCoordinator: ApkWorkflowCoordinator
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return VerifyAndCompareViewModel(safGateway, workflowCoordinator) as T
        }
    }
}
