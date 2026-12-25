package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppPreferencesRepository
import com.example.data.repository.SigningIdentityRepository
import com.example.data.saf.ImportedTempFile
import com.example.data.saf.SafFileGateway
import com.example.domain.model.ApkPackageInfo
import com.example.domain.model.ApkSigningResult
import com.example.domain.model.OperationStatus
import com.example.domain.model.SignatureSchemeSelection
import com.example.domain.model.SigningIdentity
import com.example.domain.usecase.ApkWorkflowCoordinator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class SignApkUiState(
    val status: OperationStatus = OperationStatus.IDLE,
    val statusDetail: String? = null,
    val importedApk: ApkPackageInfo? = null,
    val selectedIdentityId: String? = null,
    val schemes: SignatureSchemeSelection = SignatureSchemeSelection(),
    val signingResult: ApkSigningResult? = null,
    val showResultDialog: Boolean = false,
    val errorMessage: String? = null
)

class SignApkViewModel(
    private val safGateway: SafFileGateway,
    private val workflowCoordinator: ApkWorkflowCoordinator,
    private val identityRepository: SigningIdentityRepository,
    private val preferencesRepository: AppPreferencesRepository
) : ViewModel() {

    val identities: StateFlow<List<SigningIdentity>> = identityRepository.identities
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiState = MutableStateFlow(SignApkUiState())
    val uiState: StateFlow<SignApkUiState> = _uiState.asStateFlow()

    private var currentInputTemp: ImportedTempFile? = null
    private var lastSignedVerifyFile: File? = null
    private var lastSignedVerifyName: String? = null
    // In-memory only: survives Activity recreation during SAF CreateDocument picker; never persisted or logged.
    private var pendingSigningPassword: CharArray? = null

    init {
        viewModelScope.launch {
            val defaultSchemes = preferencesRepository.defaultSchemes.first()
            _uiState.update { it.copy(schemes = defaultSchemes) }
        }
        viewModelScope.launch {
            identityRepository.identities.collect { list ->
                _uiState.update { current ->
                    val validSelection = when {
                        current.selectedIdentityId != null && list.any { it.id == current.selectedIdentityId } ->
                            current.selectedIdentityId
                        list.size == 1 -> list.first().id
                        else -> null
                    }
                    if (validSelection == current.selectedIdentityId) current
                    else current.copy(selectedIdentityId = validSelection)
                }
            }
        }
    }

    fun importApk(uri: Uri) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    status = OperationStatus.IMPORTING,
                    statusDetail = "正在将 APK 复制到隔离工作区...",
                    signingResult = null,
                    errorMessage = null
                )
            }
            try {
                safGateway.deleteTempFileQuietly(currentInputTemp?.tempFile)
                val imported = safGateway.importUriToTempFile(uri, "input")
                currentInputTemp = imported

                _uiState.update {
                    it.copy(
                        status = OperationStatus.INSPECTING,
                        statusDetail = "正在解析 AndroidManifest.xml 与现有签名..."
                    )
                }

                val inspected = workflowCoordinator.inspectApk(imported.tempFile, imported.displayName)
                val minSdk = inspected.minSdkVersion
                val adjustedSchemes = if (minSdk != null && minSdk < 24 && !_uiState.value.schemes.v1Enabled) {
                    _uiState.value.schemes.copy(v1Enabled = true)
                } else {
                    _uiState.value.schemes
                }

                _uiState.update {
                    it.copy(
                        status = if (inspected.parseError != null) OperationStatus.FAILED else OperationStatus.IDLE,
                        statusDetail = null,
                        importedApk = inspected,
                        schemes = adjustedSchemes,
                        errorMessage = inspected.parseError
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        status = OperationStatus.FAILED,
                        statusDetail = null,
                        errorMessage = "导入 APK 失败：${e.message ?: e::class.java.simpleName}"
                    )
                }
            }
        }
    }

    fun selectIdentity(identityId: String) {
        _uiState.update { it.copy(selectedIdentityId = identityId, errorMessage = null) }
    }

    fun updateSchemes(schemes: SignatureSchemeSelection) {
        _uiState.update { it.copy(schemes = schemes, errorMessage = null) }
        viewModelScope.launch {
            preferencesRepository.updateDefaultSchemes(schemes)
        }
    }

    fun suggestedOutputFileName(): String {
        val src = _uiState.value.importedApk?.fileName ?: "app.apk"
        val stem = src.substringBeforeLast('.', src).ifBlank { "app" }
        return "${stem}_signed.apk"
    }

    fun preparePendingPassword(password: String) {
        clearPendingPassword()
        if (password.isNotEmpty()) {
            pendingSigningPassword = password.toCharArray()
        }
    }

    fun clearPendingPassword() {
        pendingSigningPassword?.fill('\u0000')
        pendingSigningPassword = null
    }

    fun executeSigningToDestination(
        destinationUri: Uri,
        passwordInput: String = ""
    ) {
        val inputTemp = currentInputTemp
        val importedInfo = _uiState.value.importedApk
        val selectedId = _uiState.value.selectedIdentityId
        val schemes = _uiState.value.schemes

        val passwordChars = when {
            passwordInput.isNotEmpty() -> {
                clearPendingPassword()
                passwordInput.toCharArray()
            }
            pendingSigningPassword != null -> {
                val copy = pendingSigningPassword!!.copyOf()
                clearPendingPassword()
                copy
            }
            else -> CharArray(0)
        }

        if (inputTemp == null || importedInfo == null || importedInfo.parseError != null) {
            passwordChars.fill('\u0000')
            val msg = importedInfo?.parseError ?: "请先导入有效的源 APK 文件。"
            _uiState.update {
                it.copy(
                    status = OperationStatus.FAILED,
                    statusDetail = null,
                    signingResult = ApkSigningResult(
                        signedSuccessfully = false,
                        verifiedSuccessfully = false,
                        signingError = msg,
                        failureStep = com.example.domain.model.SigningFailureStep.READ_SOURCE,
                        failureExceptionType = "IllegalStateException",
                        failureDetail = msg
                    ),
                    showResultDialog = true,
                    errorMessage = msg
                )
            }
            return
        }
        if (selectedId == null) {
            passwordChars.fill('\u0000')
            val msg = "请选择一个签名身份。"
            _uiState.update {
                it.copy(
                    status = OperationStatus.FAILED,
                    statusDetail = null,
                    signingResult = ApkSigningResult(
                        signedSuccessfully = false,
                        verifiedSuccessfully = false,
                        signingError = msg,
                        failureStep = com.example.domain.model.SigningFailureStep.LOAD_KEYSTORE,
                        failureExceptionType = "IllegalStateException",
                        failureDetail = msg
                    ),
                    showResultDialog = true,
                    errorMessage = msg
                )
            }
            return
        }
        if (passwordChars.isEmpty()) {
            val msg = "请输入签名身份密码（若刚从系统文件选择器返回导致密码丢失，请重新输入后重试）。"
            _uiState.update {
                it.copy(
                    status = OperationStatus.FAILED,
                    statusDetail = null,
                    signingResult = ApkSigningResult(
                        signedSuccessfully = false,
                        verifiedSuccessfully = false,
                        signingError = msg,
                        failureStep = com.example.domain.model.SigningFailureStep.LOAD_KEYSTORE,
                        failureExceptionType = "IllegalArgumentException",
                        failureDetail = msg
                    ),
                    showResultDialog = true,
                    errorMessage = msg
                )
            }
            return
        }
        if (!schemes.hasAnyEnabled()) {
            passwordChars.fill('\u0000')
            val msg = "至少启用一种 APK 签名方案（v1、v2 或 v3）。"
            _uiState.update {
                it.copy(
                    status = OperationStatus.FAILED,
                    statusDetail = null,
                    signingResult = ApkSigningResult(
                        signedSuccessfully = false,
                        verifiedSuccessfully = false,
                        signingError = msg,
                        failureStep = com.example.domain.model.SigningFailureStep.EXECUTE_APKSIG,
                        failureExceptionType = "IllegalArgumentException",
                        failureDetail = msg
                    ),
                    showResultDialog = true,
                    errorMessage = msg
                )
            }
            return
        }

        viewModelScope.launch {
            var workingOutput: File? = null
            var currentStep = com.example.domain.model.SigningFailureStep.LOAD_KEYSTORE
            var selectedAlias: String? = null
            var selectedCn: String? = null
            try {
                // Always query the repository directly instead of reading an uncollected StateFlow.value
                val identity = identityRepository.identities.first().firstOrNull { it.id == selectedId }
                if (identity == null) {
                    val msg = "所选签名身份不存在或已被删除，请重新选择。"
                    _uiState.update {
                        it.copy(
                            status = OperationStatus.FAILED,
                            statusDetail = null,
                            signingResult = ApkSigningResult(
                                signedSuccessfully = false,
                                verifiedSuccessfully = false,
                                signingError = msg,
                                failureStep = com.example.domain.model.SigningFailureStep.LOAD_KEYSTORE,
                                failureExceptionType = "IllegalStateException",
                                failureDetail = msg
                            ),
                            showResultDialog = true,
                            errorMessage = msg
                        )
                    }
                    return@launch
                }
                selectedAlias = identity.keyAlias
                selectedCn = ApkSigningResult.extractCommonName(identity.subjectDn)

                val destName = safGateway.resolveDisplayName(destinationUri) ?: suggestedOutputFileName()
                currentStep = com.example.domain.model.SigningFailureStep.READ_SOURCE
                if (!inputTemp.tempFile.exists() || inputTemp.tempFile.length() <= 0L) {
                    val msg = "隔离工作区中的源 APK 文件已失效或为空，请重新导入。"
                    _uiState.update {
                        it.copy(
                            status = OperationStatus.FAILED,
                            statusDetail = null,
                            signingResult = ApkSigningResult(
                                signedSuccessfully = false,
                                verifiedSuccessfully = false,
                                signingError = msg,
                                signerAlias = selectedAlias,
                                signerCommonName = selectedCn,
                                failureStep = com.example.domain.model.SigningFailureStep.READ_SOURCE,
                                failureExceptionType = "FileNotFoundException",
                                failureDetail = msg
                            ),
                            showResultDialog = true,
                            errorMessage = msg
                        )
                    }
                    return@launch
                }

                workingOutput = safGateway.createWorkingOutputFile(importedInfo.fileName)
                currentStep = com.example.domain.model.SigningFailureStep.EXECUTE_APKSIG

                _uiState.update {
                    it.copy(
                        status = OperationStatus.SIGNING,
                        statusDetail = "正在使用「${identity.displayName}」签名 APK...",
                        signingResult = null,
                        showResultDialog = false,
                        errorMessage = null
                    )
                }

                val result = workflowCoordinator.signAndVerifyToFile(
                    inputApk = inputTemp.tempFile,
                    inputDisplayName = importedInfo.fileName,
                    outputApk = workingOutput,
                    outputDisplayName = destName,
                    identity = identity,
                    password = passwordChars,
                    schemes = schemes,
                    minSdkOverride = importedInfo.minSdkVersion
                )

                if (!result.signedSuccessfully) {
                    _uiState.update {
                        it.copy(
                            status = OperationStatus.FAILED,
                            statusDetail = null,
                            signingResult = result,
                            showResultDialog = true,
                            errorMessage = result.failureDetail ?: result.signingError ?: "APK 签名失败。"
                        )
                    }
                    return@launch
                }

                if (!result.verifiedSuccessfully) {
                    _uiState.update {
                        it.copy(
                            status = OperationStatus.FAILED,
                            statusDetail = null,
                            signingResult = result,
                            showResultDialog = true,
                            errorMessage = result.failureDetail ?: result.verificationError ?: "签后校验失败。"
                        )
                    }
                    return@launch
                }

                currentStep = com.example.domain.model.SigningFailureStep.WRITE_OUTPUT
                _uiState.update {
                    it.copy(
                        status = OperationStatus.EXPORTING,
                        statusDetail = "正在导出已校验的签名 APK 至 $destName..."
                    )
                }

                val exportedInfo = safGateway.exportFileToUriWithInfo(workingOutput, destinationUri)
                if (!exportedInfo.exists || exportedInfo.sizeBytes <= 0L) {
                    val msg = "目标输出文件校验失败（exists=${exportedInfo.exists}, length=${exportedInfo.sizeBytes}），请更换保存目录重试。"
                    _uiState.update {
                        it.copy(
                            status = OperationStatus.FAILED,
                            statusDetail = null,
                            signingResult = result.copy(
                                signedSuccessfully = true,
                                verifiedSuccessfully = false,
                                outputFileName = exportedInfo.displayName,
                                outputDestinationLabel = exportedInfo.locationLabel,
                                outputDestinationUri = destinationUri.toString(),
                                outputFileExists = exportedInfo.exists,
                                outputFileSizeBytes = exportedInfo.sizeBytes,
                                failureStep = com.example.domain.model.SigningFailureStep.WRITE_OUTPUT,
                                failureExceptionType = "IOException",
                                failureDetail = msg
                            ),
                            showResultDialog = true,
                            errorMessage = msg
                        )
                    }
                    return@launch
                }

                // Cache a temporary readable copy so 「立即验签」 works even on write-only OEM SAF providers
                safGateway.deleteTempFileQuietly(lastSignedVerifyFile)
                lastSignedVerifyFile = runCatching {
                    safGateway.copyFileToVerifyCache(workingOutput, exportedInfo.displayName)
                }.getOrNull()
                lastSignedVerifyName = exportedInfo.displayName

                val finalResult = result.copy(
                    outputFileName = exportedInfo.displayName,
                    outputDestinationLabel = exportedInfo.locationLabel,
                    outputDestinationUri = destinationUri.toString(),
                    outputFileExists = exportedInfo.exists,
                    outputFileSizeBytes = exportedInfo.sizeBytes,
                    signerAlias = identity.keyAlias,
                    signerCommonName = ApkSigningResult.extractCommonName(identity.subjectDn)
                )

                _uiState.update {
                    it.copy(
                        status = OperationStatus.SUCCESS,
                        statusDetail = "签名完成并已导出至 ${exportedInfo.locationLabel}。",
                        signingResult = finalResult,
                        showResultDialog = true,
                        errorMessage = null
                    )
                }
            } catch (e: Throwable) {
                val excType = e::class.java.simpleName
                val detail = e.message?.takeIf { it.isNotBlank() } ?: e.toString()
                _uiState.update {
                    it.copy(
                        status = OperationStatus.FAILED,
                        statusDetail = null,
                        signingResult = ApkSigningResult(
                            signedSuccessfully = false,
                            verifiedSuccessfully = false,
                            signingError = detail,
                            signerAlias = selectedAlias,
                            signerCommonName = selectedCn,
                            failureStep = currentStep,
                            failureExceptionType = excType,
                            failureDetail = detail
                        ),
                        showResultDialog = true,
                        errorMessage = "[${currentStep.label}] $excType: $detail"
                    )
                }
            } finally {
                passwordChars.fill('\u0000')
                safGateway.deleteTempFileQuietly(workingOutput)
            }
        }
    }

    fun dismissResultDialog() {
        _uiState.update { it.copy(showResultDialog = false) }
    }

    fun getLastSignedApkForVerification(): Pair<File?, String?> =
        lastSignedVerifyFile to lastSignedVerifyName

    fun resetResult() {
        _uiState.update {
            it.copy(
                status = OperationStatus.IDLE,
                statusDetail = null,
                signingResult = null,
                showResultDialog = false,
                errorMessage = null
            )
        }
    }

    override fun onCleared() {
        clearPendingPassword()
        safGateway.deleteTempFileQuietly(currentInputTemp?.tempFile)
        safGateway.deleteTempFileQuietly(lastSignedVerifyFile)
        currentInputTemp = null
        lastSignedVerifyFile = null
        super.onCleared()
    }

    class Factory(
        private val safGateway: SafFileGateway,
        private val workflowCoordinator: ApkWorkflowCoordinator,
        private val identityRepository: SigningIdentityRepository,
        private val preferencesRepository: AppPreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SignApkViewModel(
                safGateway,
                workflowCoordinator,
                identityRepository,
                preferencesRepository
            ) as T
        }
    }
}
