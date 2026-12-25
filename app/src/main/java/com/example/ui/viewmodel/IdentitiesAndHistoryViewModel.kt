package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.repository.OperationHistoryRepository
import com.example.data.repository.SigningIdentityRepository
import com.example.data.saf.SafFileGateway
import com.example.domain.model.CertificateDetails
import com.example.domain.model.KeyAlgorithmOption
import com.example.domain.model.OperationOutcome
import com.example.domain.model.OperationRecord
import com.example.domain.model.OperationStatus
import com.example.domain.model.OperationType
import com.example.domain.model.SigningIdentity
import com.example.engine.identity.CertificateFingerprintUtil
import com.example.engine.identity.KeystoreCryptoManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class IdentityManagerUiState(
    val status: OperationStatus = OperationStatus.IDLE,
    val message: String? = null,
    val errorMessage: String? = null,
    val newlyCreatedIdentity: SigningIdentity? = null
)

class IdentitiesAndHistoryViewModel(
    private val identityRepository: SigningIdentityRepository,
    private val historyRepository: OperationHistoryRepository,
    private val cryptoManager: KeystoreCryptoManager,
    private val safGateway: SafFileGateway
) : ViewModel() {

    val identities: StateFlow<List<SigningIdentity>> = identityRepository.identities
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val history: StateFlow<List<OperationRecord>> = historyRepository.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiState = MutableStateFlow(IdentityManagerUiState())
    val uiState: StateFlow<IdentityManagerUiState> = _uiState.asStateFlow()

    fun createIdentity(
        displayName: String,
        commonName: String,
        organization: String,
        country: String,
        keyAlias: String,
        password: String,
        confirmPassword: String,
        validityYears: Int,
        algorithmOption: KeyAlgorithmOption
    ) {
        if (displayName.isBlank()) {
            _uiState.update { it.copy(status = OperationStatus.FAILED, errorMessage = "请输入身份显示名称。") }
            return
        }
        if (keyAlias.isBlank()) {
            _uiState.update { it.copy(status = OperationStatus.FAILED, errorMessage = "请输入密钥别名。") }
            return
        }
        if (commonName.isBlank()) {
            _uiState.update { it.copy(status = OperationStatus.FAILED, errorMessage = "请输入证书公用名 (CN)。") }
            return
        }
        if (password.length < 6) {
            _uiState.update { it.copy(status = OperationStatus.FAILED, errorMessage = "密码长度至少需要 6 个字符。") }
            return
        }
        if (password != confirmPassword) {
            _uiState.update { it.copy(status = OperationStatus.FAILED, errorMessage = "两次输入的密码不一致。") }
            return
        }
        if (validityYears !in 1..100) {
            _uiState.update { it.copy(status = OperationStatus.FAILED, errorMessage = "证书有效期需在 1 至 100 年之间。") }
            return
        }

        val subjectParts = buildList {
            add("CN=${escapeDnValue(commonName.trim())}")
            if (organization.isNotBlank()) add("O=${escapeDnValue(organization.trim())}")
            if (country.isNotBlank()) add("C=${escapeDnValue(country.trim().uppercase().take(2))}")
        }
        val subjectDn = subjectParts.joinToString(", ")

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    status = OperationStatus.SIGNING,
                    message = "正在生成密钥对与自签名 X.509 证书...",
                    errorMessage = null,
                    newlyCreatedIdentity = null
                )
            }
            val pwdChars = password.toCharArray()
            try {
                val created = identityRepository.createIdentity(
                    displayName = displayName.trim(),
                    subjectDn = subjectDn,
                    keyAlias = keyAlias.trim(),
                    password = pwdChars,
                    validityYears = validityYears,
                    algorithmOption = algorithmOption
                )
                historyRepository.record(
                    sourceApkName = created.displayName,
                    outputApkName = null,
                    operationType = OperationType.CREATE_IDENTITY,
                    signingIdentityFingerprint = created.sha256Fingerprint,
                    result = OperationOutcome.SUCCESS,
                    detailMessage = "已创建 ${created.publicKeyAlgorithm}-${created.keySizeBits} (${created.keystoreFormat})"
                )
                _uiState.update {
                    it.copy(
                        status = OperationStatus.SUCCESS,
                        message = "已创建签名身份「${created.displayName}」。",
                        newlyCreatedIdentity = created,
                        errorMessage = null
                    )
                }
            } catch (e: Exception) {
                historyRepository.record(
                    sourceApkName = displayName.trim(),
                    outputApkName = null,
                    operationType = OperationType.CREATE_IDENTITY,
                    signingIdentityFingerprint = null,
                    result = OperationOutcome.FAILED,
                    detailMessage = e.message ?: "密钥生成失败"
                )
                _uiState.update {
                    it.copy(
                        status = OperationStatus.FAILED,
                        message = null,
                        errorMessage = e.message ?: "创建签名身份失败。"
                    )
                }
            } finally {
                pwdChars.fill('\u0000')
            }
        }
    }

    fun exportEncryptedBackup(
        identity: SigningIdentity,
        identityPassword: String,
        backupPassword: String,
        confirmBackupPassword: String,
        destinationUri: Uri
    ) {
        if (identityPassword.isEmpty()) {
            _uiState.update { it.copy(status = OperationStatus.FAILED, errorMessage = "请输入当前身份密码以解锁密钥。") }
            return
        }
        if (backupPassword.length < 6) {
            _uiState.update { it.copy(status = OperationStatus.FAILED, errorMessage = "备份密码长度至少需要 6 个字符。") }
            return
        }
        if (backupPassword != confirmBackupPassword) {
            _uiState.update { it.copy(status = OperationStatus.FAILED, errorMessage = "两次输入的备份密码不一致。") }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(status = OperationStatus.EXPORTING, message = "正在使用 AES-256-GCM 加密导出备份...", errorMessage = null)
            }
            val idPwdChars = identityPassword.toCharArray()
            val backupPwdChars = backupPassword.toCharArray()
            try {
                val encryptedBytes = identityRepository.exportEncryptedBackup(
                    identity = identity,
                    identityPassword = idPwdChars,
                    backupPassword = backupPwdChars
                )
                val destName = safGateway.writeBytesToUri(encryptedBytes, destinationUri)
                historyRepository.record(
                    sourceApkName = identity.displayName,
                    outputApkName = destName,
                    operationType = OperationType.EXPORT_BACKUP,
                    signingIdentityFingerprint = identity.sha256Fingerprint,
                    result = OperationOutcome.SUCCESS,
                    detailMessage = "已导出 AES-256-GCM 加密备份至 $destName"
                )
                _uiState.update {
                    it.copy(
                        status = OperationStatus.SUCCESS,
                        message = "加密备份已保存至 $destName。",
                        errorMessage = null
                    )
                }
            } catch (e: Exception) {
                historyRepository.record(
                    sourceApkName = identity.displayName,
                    outputApkName = null,
                    operationType = OperationType.EXPORT_BACKUP,
                    signingIdentityFingerprint = identity.sha256Fingerprint,
                    result = OperationOutcome.FAILED,
                    detailMessage = e.message ?: "导出备份失败"
                )
                _uiState.update {
                    it.copy(
                        status = OperationStatus.FAILED,
                        message = null,
                        errorMessage = "导出备份失败：${e.message ?: e::class.java.simpleName}"
                    )
                }
            } finally {
                idPwdChars.fill('\u0000')
                backupPwdChars.fill('\u0000')
            }
        }
    }

    fun restoreIdentityFromUri(
        sourceUri: Uri,
        password: String,
        overrideDisplayName: String
    ) {
        if (password.isEmpty()) {
            _uiState.update { it.copy(status = OperationStatus.FAILED, errorMessage = "请输入备份或密钥库密码。") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(status = OperationStatus.IMPORTING, message = "正在解密并校验签名身份...", errorMessage = null)
            }
            val pwdChars = password.toCharArray()
            try {
                val (fileName, bytes) = safGateway.readBytesFromUri(sourceUri)
                val restored = identityRepository.restoreIdentity(
                    rawBytes = bytes,
                    password = pwdChars,
                    overrideDisplayName = overrideDisplayName.trim().ifBlank { null }
                )
                historyRepository.record(
                    sourceApkName = fileName,
                    outputApkName = restored.displayName,
                    operationType = OperationType.RESTORE_BACKUP,
                    signingIdentityFingerprint = restored.sha256Fingerprint,
                    result = OperationOutcome.SUCCESS,
                    detailMessage = "已恢复身份「${restored.displayName}」(${restored.keystoreFormat})"
                )
                _uiState.update {
                    it.copy(
                        status = OperationStatus.SUCCESS,
                        message = "已恢复「${restored.displayName}」(${restored.sha256Fingerprint.take(23)}...)。",
                        errorMessage = null
                    )
                }
            } catch (e: Exception) {
                historyRepository.record(
                    sourceApkName = safGateway.resolveDisplayName(sourceUri) ?: "backup",
                    outputApkName = null,
                    operationType = OperationType.RESTORE_BACKUP,
                    signingIdentityFingerprint = null,
                    result = OperationOutcome.FAILED,
                    detailMessage = e.message ?: "恢复失败"
                )
                _uiState.update {
                    it.copy(
                        status = OperationStatus.FAILED,
                        message = null,
                        errorMessage = e.message ?: "恢复签名身份失败。"
                    )
                }
            } finally {
                pwdChars.fill('\u0000')
            }
        }
    }

    fun deleteIdentity(identity: SigningIdentity) {
        viewModelScope.launch {
            identityRepository.deleteIdentity(identity)
            _uiState.update {
                it.copy(
                    status = OperationStatus.IDLE,
                    message = "已删除签名身份「${identity.displayName}」。",
                    errorMessage = null
                )
            }
        }
    }

    fun getCertificateDetails(identity: SigningIdentity): CertificateDetails? {
        return cryptoManager.decodePublicCertificate(identity.publicCertDerBase64)?.let {
            CertificateFingerprintUtil.toCertificateDetails(it)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            historyRepository.clearAll()
        }
    }

    fun clearTransientMessages() {
        _uiState.update {
            it.copy(
                status = OperationStatus.IDLE,
                message = null,
                errorMessage = null,
                newlyCreatedIdentity = null
            )
        }
    }

    private fun escapeDnValue(value: String): String {
        return value.replace(",", "\\,").replace("=", "\\=")
    }

    class Factory(
        private val identityRepository: SigningIdentityRepository,
        private val historyRepository: OperationHistoryRepository,
        private val cryptoManager: KeystoreCryptoManager,
        private val safGateway: SafFileGateway
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return IdentitiesAndHistoryViewModel(
                identityRepository,
                historyRepository,
                cryptoManager,
                safGateway
            ) as T
        }
    }
}
