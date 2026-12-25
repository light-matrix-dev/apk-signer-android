package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppPreferencesRepository
import com.example.data.repository.OperationHistoryRepository
import com.example.data.repository.SigningIdentityRepository
import com.example.data.saf.DualOutputManager
import com.example.data.saf.DualOutputResult
import com.example.data.saf.ImportedTempFile
import com.example.data.saf.OutputNamingSpec
import com.example.data.saf.SafFileGateway
import com.example.domain.model.OperationOutcome
import com.example.domain.model.OperationStatus
import com.example.domain.model.OperationType
import com.example.domain.model.SignatureSchemeSelection
import com.example.engine.bundle.BundleFormat
import com.example.engine.bundle.BundleInspectionReport
import com.example.engine.bundle.BundleSigningReport
import com.example.engine.bundle.SplitBundleSigningEngine
import com.example.engine.detached.DetachedFileSigningEngine
import com.example.engine.detached.DetachedVerifyOutcome
import com.example.engine.pdf.PdfInspectionReport
import com.example.engine.pdf.PdfNativeSignatureEngine
import com.example.engine.pdf.PdfVerifyOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Arrays
import java.util.UUID

enum class MultiFormatTab(val label: String) {
    APKS("APKS 拆分包"),
    XAPK("XAPK 扩展包"),
    DETACHED("普通文件 .sig"),
    PDF("PDF 原生签章")
}

data class MultiFormatDialogResult(
    val isSuccess: Boolean,
    val title: String,
    val outputFileName: String? = null,
    val outputSizeBytes: Long = 0L,
    val signerAlias: String? = null,
    val signerCommonName: String? = null,
    val details: List<Pair<String, String>> = emptyList(),
    val dualOutputResult: DualOutputResult? = null,
    val failureStep: String? = null,
    val failureExceptionType: String? = null,
    val failureDetail: String? = null
)

data class DualOutputConfigState(
    val outputATreeUri: String? = null,
    val outputALabel: String? = null,
    val backupBTreeUri: String? = null,
    val backupBLabel: String? = null,
    val backupBEnabled: Boolean = true
)

data class MultiFormatUiState(
    val activeTab: MultiFormatTab = MultiFormatTab.APKS,
    val status: OperationStatus = OperationStatus.IDLE,
    val statusDetail: String? = null,
    val errorMessage: String? = null,
    val selectedIdentityId: String? = null,
    val schemes: SignatureSchemeSelection = SignatureSchemeSelection(),
    val outputConfig: DualOutputConfigState = DualOutputConfigState(),
    // APKS / XAPK
    val bundleInspection: BundleInspectionReport? = null,
    val lastBundleReport: BundleSigningReport? = null,
    // Detached file (.txt/.md/.json/.xml/.zip)
    val detachedSourceName: String? = null,
    val detachedSourceSizeBytes: Long = 0L,
    val detachedVerifySigName: String? = null,
    val detachedVerifyResult: DetachedVerifyOutcome? = null,
    // PDF native signature
    val pdfInspection: PdfInspectionReport? = null,
    val pdfVerifyResult: PdfVerifyOutcome? = null,
    // Explicit modal result
    val resultDialog: MultiFormatDialogResult? = null
)

class MultiFormatViewModel(
    private val safGateway: SafFileGateway,
    private val dualOutputManager: DualOutputManager,
    private val splitBundleEngine: SplitBundleSigningEngine,
    private val detachedFileEngine: DetachedFileSigningEngine,
    private val pdfEngine: PdfNativeSignatureEngine,
    private val identityRepository: SigningIdentityRepository,
    private val historyRepository: OperationHistoryRepository,
    private val preferencesRepository: AppPreferencesRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(MultiFormatUiState())
    val uiState: StateFlow<MultiFormatUiState> = _uiState.asStateFlow()

    private var currentBundleTemp: ImportedTempFile? = null
    private var currentDetachedSourceTemp: ImportedTempFile? = null
    private var currentDetachedSigTemp: ImportedTempFile? = null
    private var currentPdfTemp: ImportedTempFile? = null

    private var pendingPassword: CharArray? = null

    init {
        viewModelScope.launch {
            val defaultSchemes = preferencesRepository.defaultSchemes.first()
            _uiState.update { it.copy(schemes = defaultSchemes) }
        }
        viewModelScope.launch {
            combine(
                preferencesRepository.outputATreeUri,
                preferencesRepository.outputALabel,
                preferencesRepository.backupBTreeUri,
                preferencesRepository.backupBLabel,
                preferencesRepository.backupBEnabled
            ) { aUri, aLabel, bUri, bLabel, bEnabled ->
                DualOutputConfigState(
                    outputATreeUri = aUri,
                    outputALabel = aLabel,
                    backupBTreeUri = bUri,
                    backupBLabel = bLabel,
                    backupBEnabled = bEnabled
                )
            }.collect { cfg ->
                _uiState.update { it.copy(outputConfig = cfg) }
            }
        }
        viewModelScope.launch {
            identityRepository.identities.collect { list ->
                _uiState.update { current ->
                    val valid = when {
                        current.selectedIdentityId != null && list.any { it.id == current.selectedIdentityId } ->
                            current.selectedIdentityId
                        list.size == 1 -> list.first().id
                        else -> null
                    }
                    if (valid == current.selectedIdentityId) current
                    else current.copy(selectedIdentityId = valid)
                }
            }
        }
    }

    fun selectTab(tab: MultiFormatTab) {
        _uiState.update { it.copy(activeTab = tab, errorMessage = null, status = OperationStatus.IDLE, statusDetail = null) }
    }

    fun selectIdentity(identityId: String) {
        _uiState.update { it.copy(selectedIdentityId = identityId, errorMessage = null) }
    }

    fun updateSchemes(schemes: SignatureSchemeSelection) {
        _uiState.update { it.copy(schemes = schemes, errorMessage = null) }
        viewModelScope.launch { preferencesRepository.updateDefaultSchemes(schemes) }
    }

    fun setOutputATree(uri: Uri?) {
        viewModelScope.launch {
            if (uri == null) {
                preferencesRepository.updateOutputATree(null, null)
            } else {
                val label = dualOutputManager.formatTreeLabel(uri)
                preferencesRepository.updateOutputATree(uri.toString(), label)
            }
        }
    }

    fun setBackupBTree(uri: Uri?) {
        viewModelScope.launch {
            if (uri == null) {
                preferencesRepository.updateBackupBTree(null, null)
            } else {
                val label = dualOutputManager.formatTreeLabel(uri)
                preferencesRepository.updateBackupBTree(uri.toString(), label)
            }
        }
    }

    fun setBackupBEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.updateBackupBEnabled(enabled) }
    }

    fun preparePendingPassword(password: String) {
        clearPendingPassword()
        if (password.isNotEmpty()) pendingPassword = password.toCharArray()
    }

    fun clearPendingPassword() {
        pendingPassword?.fill('\u0000')
        pendingPassword = null
    }

    fun dismissResultDialog() {
        _uiState.update { it.copy(resultDialog = null) }
    }

    // ---- Phase 2 & Phase 3: APKS / XAPK ----

    fun importBundle(uri: Uri, expectedFormat: BundleFormat) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    status = OperationStatus.IMPORTING,
                    statusDetail = "正在导入 ${expectedFormat.displayLabel}...",
                    bundleInspection = null,
                    lastBundleReport = null,
                    errorMessage = null
                )
            }
            try {
                safGateway.deleteTempFileQuietly(currentBundleTemp?.tempFile)
                val imported = safGateway.importUriToTempFile(uri, expectedFormat.extension)
                currentBundleTemp = imported

                _uiState.update {
                    it.copy(
                        status = OperationStatus.INSPECTING,
                        statusDetail = "正在解析归档结构与内部 APK 组件..."
                    )
                }

                val report = withContext(Dispatchers.IO) {
                    splitBundleEngine.inspectBundle(
                        bundleFile = imported.tempFile,
                        displayName = imported.displayName,
                        forcedFormat = expectedFormat
                    )
                }

                _uiState.update {
                    it.copy(
                        status = if (report.issues.any { s -> s.startsWith("归档损坏") || s.startsWith("安全拒绝") }) {
                            OperationStatus.FAILED
                        } else OperationStatus.IDLE,
                        statusDetail = null,
                        bundleInspection = report,
                        errorMessage = report.issues.firstOrNull()
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        status = OperationStatus.FAILED,
                        statusDetail = null,
                        errorMessage = "导入失败：${e.message ?: e::class.java.simpleName}"
                    )
                }
            }
        }
    }

    fun suggestedBundleOutputName(format: BundleFormat): String {
        val name = _uiState.value.bundleInspection?.fileName ?: "bundle.${format.extension}"
        return if (format == BundleFormat.APKS) {
            DualOutputManager.buildApksSpec(name).formalFileName
        } else {
            DualOutputManager.buildXapkSpec(name).formalFileName
        }
    }

    fun signBundle(format: BundleFormat, passwordInput: String, fallbackDestUriA: Uri?) {
        val temp = currentBundleTemp
        val inspection = _uiState.value.bundleInspection
        val selectedId = _uiState.value.selectedIdentityId
        val schemes = _uiState.value.schemes
        val pwdChars = consumePassword(passwordInput)

        if (temp == null || inspection == null || !inspection.isValidArchive) {
            Arrays.fill(pwdChars, '\u0000')
            showFailureDialog("读取源包", "IllegalStateException", "请先导入有效的 ${format.displayLabel}。")
            return
        }
        if (selectedId == null) {
            Arrays.fill(pwdChars, '\u0000')
            showFailureDialog("加载身份", "IllegalStateException", "请选择一个签名身份。")
            return
        }
        if (pwdChars.isEmpty()) {
            showFailureDialog("解锁密钥", "IllegalArgumentException", "请输入签名身份密码。")
            return
        }
        val treeUriA = _uiState.value.outputConfig.outputATreeUri?.let { Uri.parse(it) }
        if (treeUriA == null && fallbackDestUriA == null) {
            Arrays.fill(pwdChars, '\u0000')
            showFailureDialog("选择输出路径", "IllegalStateException", "请先配置 A 通道输出目录或选择输出文件位置。")
            return
        }

        viewModelScope.launch {
            var workingOut: File? = null
            try {
                val identity = identityRepository.identities.first().firstOrNull { it.id == selectedId }
                    ?: run {
                        showFailureDialog("加载身份", "IllegalStateException", "所选签名身份不存在。")
                        return@launch
                    }

                val unlocked = try {
                    identityRepository.unlockForSigning(identity, pwdChars)
                } catch (e: Exception) {
                    showFailureDialog("加载 PKCS#12", e::class.java.simpleName, e.message ?: "密码错误或密钥库损坏。")
                    return@launch
                } finally {
                    Arrays.fill(pwdChars, '\u0000')
                }

                val spec = if (format == BundleFormat.APKS) {
                    DualOutputManager.buildApksSpec(inspection.fileName)
                } else {
                    DualOutputManager.buildXapkSpec(inspection.fileName)
                }

                workingOut = File(temp.tempFile.parentFile, "out_${UUID.randomUUID()}_${spec.formalFileName}")
                _uiState.update {
                    it.copy(
                        status = OperationStatus.SIGNING,
                        statusDetail = "正在对 ${inspection.apkComponents.size} 个内部 APK 统一签名并保留全部资源..."
                    )
                }

                val report = withContext(Dispatchers.IO) {
                    splitBundleEngine.signAndVerifyBundle(
                        sourceBundleFile = temp.tempFile,
                        sourceDisplayName = inspection.fileName,
                        outputBundleFile = workingOut,
                        outputDisplayName = spec.formalFileName,
                        format = format,
                        keyAlias = identity.keyAlias,
                        subjectDn = identity.subjectDn,
                        expectedSha256Fingerprint = identity.sha256Fingerprint,
                        privateKey = unlocked.privateKey,
                        certificateChain = unlocked.certificateChain,
                        schemes = schemes
                    )
                }

                if (!report.isCompleteSuccess) {
                    recordOp(
                        inspection.fileName,
                        null,
                        if (format == BundleFormat.APKS) OperationType.SIGN_APKS else OperationType.SIGN_XAPK,
                        identity.sha256Fingerprint,
                        OperationOutcome.FAILED,
                        report.failureDetail ?: "拆分包签名失败"
                    )
                    _uiState.update {
                        it.copy(
                            status = OperationStatus.FAILED,
                            statusDetail = null,
                            lastBundleReport = report,
                            errorMessage = report.failureDetail,
                            resultDialog = MultiFormatDialogResult(
                                isSuccess = false,
                                title = "❌ ${format.displayLabel}签名失败",
                                failureStep = report.failureStep,
                                failureExceptionType = report.failureExceptionType,
                                failureDetail = report.failureDetail ?: "未知错误"
                            )
                        )
                    }
                    return@launch
                }

                val dualResult = writeDualOutput(workingOut, spec, treeUriA, fallbackDestUriA)
                val ok = dualResult.channelA.success
                recordOp(
                    inspection.fileName,
                    dualResult.channelA.fileName,
                    if (format == BundleFormat.APKS) OperationType.SIGN_APKS else OperationType.SIGN_XAPK,
                    identity.sha256Fingerprint,
                    if (ok) OperationOutcome.SUCCESS else OperationOutcome.FAILED,
                    if (ok) {
                        "已签名 ${report.componentOutcomes.size} 个组件并保留 ${report.preservedEntryCount} 个资源"
                    } else {
                        "A 通道写入失败：${dualResult.channelA.errorMessage}"
                    }
                )

                _uiState.update {
                    it.copy(
                        status = if (ok) OperationStatus.SUCCESS else OperationStatus.FAILED,
                        statusDetail = if (ok) "${format.displayLabel}签名与校验完成。" else null,
                        lastBundleReport = report,
                        errorMessage = if (ok) null else dualResult.channelA.errorMessage,
                        resultDialog = MultiFormatDialogResult(
                            isSuccess = ok,
                            title = if (ok) "✅ ${format.displayLabel}签名完成" else "❌ 输出写入失败",
                            outputFileName = dualResult.channelA.fileName ?: spec.formalFileName,
                            outputSizeBytes = dualResult.channelA.sizeBytes,
                            signerAlias = report.signerAlias,
                            signerCommonName = report.signerCommonName,
                            details = listOf(
                                "签名组件数" to "${report.componentOutcomes.count { c -> c.verifiedOk }} / ${report.componentOutcomes.size} 全部验签通过",
                                "签名指纹一致性" to if (report.allFingerprintsConsistent) "完全一致" else "不一致",
                                "保留元数据/资源" to "${report.preservedEntryCount} 项（SHA-256 完整）",
                                "原始文件保护" to if (report.originalSourceUnchanged) "未修改" else "异常"
                            ),
                            dualOutputResult = dualResult,
                            failureStep = if (ok) null else "A 通道写入输出流",
                            failureExceptionType = if (ok) null else "IOException",
                            failureDetail = if (ok) null else dualResult.channelA.errorMessage
                        )
                    )
                }
            } catch (e: Throwable) {
                showFailureDialog("执行拆分包签名", e::class.java.simpleName, e.message ?: e.toString())
            } finally {
                Arrays.fill(pwdChars, '\u0000')
                safGateway.deleteTempFileQuietly(workingOut)
            }
        }
    }

    // ---- Phase 4: Detached .sig File ----

    fun importDetachedSource(uri: Uri) {
        viewModelScope.launch {
            try {
                safGateway.deleteTempFileQuietly(currentDetachedSourceTemp?.tempFile)
                val imported = safGateway.importUriToTempFile(uri, "file")
                currentDetachedSourceTemp = imported
                _uiState.update {
                    it.copy(
                        detachedSourceName = imported.displayName,
                        detachedSourceSizeBytes = imported.sizeBytes,
                        detachedVerifyResult = null,
                        errorMessage = if (!detachedFileEngine.isSupportedExtension(imported.displayName)) {
                            "提示：当前仅支持 .txt / .md / .json / .xml / .zip（PDF 请切换至「PDF 原生签章」）。"
                        } else null
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "导入文件失败：${e.message ?: e::class.java.simpleName}") }
            }
        }
    }

    fun importDetachedSigForVerify(uri: Uri) {
        viewModelScope.launch {
            try {
                safGateway.deleteTempFileQuietly(currentDetachedSigTemp?.tempFile)
                val imported = safGateway.importUriToTempFile(uri, "sig")
                currentDetachedSigTemp = imported
                _uiState.update {
                    it.copy(
                        detachedVerifySigName = imported.displayName,
                        detachedVerifyResult = null,
                        errorMessage = null
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "导入 .sig 失败：${e.message ?: e::class.java.simpleName}") }
            }
        }
    }

    fun suggestedDetachedSigName(): String {
        val name = _uiState.value.detachedSourceName ?: "document.txt"
        return DualOutputManager.buildDetachedSigSpec(name).formalFileName
    }

    fun signDetachedFile(passwordInput: String, fallbackDestUriA: Uri?) {
        val src = currentDetachedSourceTemp
        val selectedId = _uiState.value.selectedIdentityId
        val pwdChars = consumePassword(passwordInput)
        if (src == null) {
            Arrays.fill(pwdChars, '\u0000')
            showFailureDialog("读取源文件", "IllegalStateException", "请先选择待签名的普通文件。")
            return
        }
        if (selectedId == null) {
            Arrays.fill(pwdChars, '\u0000')
            showFailureDialog("加载身份", "IllegalStateException", "请选择一个签名身份。")
            return
        }
        if (pwdChars.isEmpty()) {
            showFailureDialog("解锁密钥", "IllegalArgumentException", "请输入签名身份密码。")
            return
        }
        val treeUriA = _uiState.value.outputConfig.outputATreeUri?.let { Uri.parse(it) }
        if (treeUriA == null && fallbackDestUriA == null) {
            Arrays.fill(pwdChars, '\u0000')
            showFailureDialog("选择输出路径", "IllegalStateException", "请先配置 A 通道输出目录或选择保存位置。")
            return
        }

        viewModelScope.launch {
            var workingSig: File? = null
            try {
                val identity = identityRepository.identities.first().firstOrNull { it.id == selectedId }
                    ?: run {
                        showFailureDialog("加载身份", "IllegalStateException", "所选签名身份不存在。")
                        return@launch
                    }
                val unlocked = try {
                    identityRepository.unlockForSigning(identity, pwdChars)
                } catch (e: Exception) {
                    showFailureDialog("加载 PKCS#12", e::class.java.simpleName, e.message ?: "密码错误。")
                    return@launch
                } finally {
                    Arrays.fill(pwdChars, '\u0000')
                }

                val spec = DualOutputManager.buildDetachedSigSpec(src.displayName)
                workingSig = File(src.tempFile.parentFile, "sig_${UUID.randomUUID()}.sig")

                _uiState.update { it.copy(status = OperationStatus.SIGNING, statusDetail = "正在对完整字节计算哈希并生成 .sig...") }
                val outcome = withContext(Dispatchers.IO) {
                    detachedFileEngine.signFile(
                        inputFile = src.tempFile,
                        displayName = src.displayName,
                        keyAlias = identity.keyAlias,
                        privateKey = unlocked.privateKey,
                        certificate = unlocked.certificateChain.first(),
                        outputSigFile = workingSig
                    )
                }

                if (!outcome.success) {
                    recordOp(src.displayName, null, OperationType.SIGN_DETACHED_FILE, identity.sha256Fingerprint, OperationOutcome.FAILED, outcome.errorMessage ?: "失败")
                    showFailureDialog("生成分离式签名", outcome.exceptionType ?: "SigningException", outcome.errorMessage ?: "未知错误")
                    return@launch
                }

                val dualResult = writeDualOutput(workingSig, spec, treeUriA, fallbackDestUriA)
                val ok = dualResult.channelA.success
                recordOp(
                    src.displayName,
                    dualResult.channelA.fileName,
                    OperationType.SIGN_DETACHED_FILE,
                    identity.sha256Fingerprint,
                    if (ok) OperationOutcome.SUCCESS else OperationOutcome.FAILED,
                    if (ok) "算法 ${outcome.signatureAlgorithm}，SHA-256 ${outcome.originalSha256Hex?.take(16)}..." else "A 通道写入失败"
                )

                _uiState.update {
                    it.copy(
                        status = if (ok) OperationStatus.SUCCESS else OperationStatus.FAILED,
                        statusDetail = if (ok) "分离式 .sig 签名已完成。" else null,
                        resultDialog = MultiFormatDialogResult(
                            isSuccess = ok,
                            title = if (ok) "✅ 分离式签名完成" else "❌ 输出写入失败",
                            outputFileName = dualResult.channelA.fileName ?: spec.formalFileName,
                            outputSizeBytes = dualResult.channelA.sizeBytes,
                            signerAlias = outcome.signerAlias,
                            signerCommonName = outcome.signerCommonName,
                            details = listOf(
                                "签名算法" to (outcome.signatureAlgorithm ?: "未知"),
                                "原文件 SHA-256" to (outcome.originalSha256Hex?.take(24) + "..."),
                                "覆盖范围" to "原文件完整原始字节"
                            ),
                            dualOutputResult = dualResult,
                            failureStep = if (ok) null else "A 通道写入输出流",
                            failureDetail = if (ok) null else dualResult.channelA.errorMessage
                        )
                    )
                }
            } catch (e: Throwable) {
                showFailureDialog("生成 .sig", e::class.java.simpleName, e.message ?: e.toString())
            } finally {
                Arrays.fill(pwdChars, '\u0000')
                safGateway.deleteTempFileQuietly(workingSig)
            }
        }
    }

    fun verifyDetachedFile() {
        val src = currentDetachedSourceTemp
        val sig = currentDetachedSigTemp
        if (src == null || sig == null) {
            _uiState.update { it.copy(errorMessage = "请同时选择原始文件和对应的 .sig 签名文件。") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(status = OperationStatus.VERIFYING, statusDetail = "正在校验完整字节 SHA-256 与公钥签名...") }
            val result = withContext(Dispatchers.IO) {
                detachedFileEngine.verifyDetachedSignature(src.tempFile, sig.tempFile, src.displayName)
            }
            recordOp(
                src.displayName,
                sig.displayName,
                OperationType.VERIFY_DETACHED_FILE,
                result.signerSha256Fingerprint,
                if (result.isValid) OperationOutcome.SUCCESS else OperationOutcome.FAILED,
                result.message
            )
            _uiState.update {
                it.copy(
                    status = if (result.isValid) OperationStatus.SUCCESS else OperationStatus.FAILED,
                    statusDetail = null,
                    detachedVerifyResult = result,
                    errorMessage = if (result.isValid) null else result.message
                )
            }
        }
    }

    // ---- Phase 5: Native PDF Signature ----

    fun importPdf(uri: Uri) {
        viewModelScope.launch {
            try {
                safGateway.deleteTempFileQuietly(currentPdfTemp?.tempFile)
                val imported = safGateway.importUriToTempFile(uri, "pdf")
                currentPdfTemp = imported
                _uiState.update { it.copy(status = OperationStatus.INSPECTING, statusDetail = "正在评估 PDF 交叉引用结构与签章兼容性...", pdfVerifyResult = null) }
                val report = withContext(Dispatchers.IO) {
                    pdfEngine.inspectPdf(imported.tempFile, imported.displayName)
                }
                _uiState.update {
                    it.copy(
                        status = OperationStatus.IDLE,
                        statusDetail = null,
                        pdfInspection = report,
                        errorMessage = null
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(status = OperationStatus.FAILED, statusDetail = null, errorMessage = "导入 PDF 失败：${e.message}") }
            }
        }
    }

    fun suggestedPdfOutputName(): String {
        val name = _uiState.value.pdfInspection?.fileName ?: "document.pdf"
        return DualOutputManager.buildPdfSpec(name).formalFileName
    }

    fun signPdf(passwordInput: String, fallbackDestUriA: Uri?) {
        val src = currentPdfTemp
        val selectedId = _uiState.value.selectedIdentityId
        val pwdChars = consumePassword(passwordInput)
        if (src == null) {
            Arrays.fill(pwdChars, '\u0000')
            showFailureDialog("读取 PDF", "IllegalStateException", "请先选择 PDF 文件。")
            return
        }
        if (selectedId == null) {
            Arrays.fill(pwdChars, '\u0000')
            showFailureDialog("加载身份", "IllegalStateException", "请选择一个签名身份。")
            return
        }
        if (pwdChars.isEmpty()) {
            showFailureDialog("解锁密钥", "IllegalArgumentException", "请输入签名身份密码。")
            return
        }
        val treeUriA = _uiState.value.outputConfig.outputATreeUri?.let { Uri.parse(it) }
        if (treeUriA == null && fallbackDestUriA == null) {
            Arrays.fill(pwdChars, '\u0000')
            showFailureDialog("选择输出路径", "IllegalStateException", "请先配置 A 通道输出目录或选择输出位置。")
            return
        }

        viewModelScope.launch {
            var workingPdf: File? = null
            try {
                val identity = identityRepository.identities.first().firstOrNull { it.id == selectedId }
                    ?: run {
                        showFailureDialog("加载身份", "IllegalStateException", "所选签名身份不存在。")
                        return@launch
                    }
                val unlocked = try {
                    identityRepository.unlockForSigning(identity, pwdChars)
                } catch (e: Exception) {
                    showFailureDialog("加载 PKCS#12", e::class.java.simpleName, e.message ?: "密码错误。")
                    return@launch
                } finally {
                    Arrays.fill(pwdChars, '\u0000')
                }

                val spec = DualOutputManager.buildPdfSpec(src.displayName)
                workingPdf = File(src.tempFile.parentFile, "signed_${UUID.randomUUID()}.pdf")
                _uiState.update { it.copy(status = OperationStatus.SIGNING, statusDetail = "正在写入 ISO 32000-1 原生 PDF CMS 签章...") }

                val outcome = withContext(Dispatchers.IO) {
                    pdfEngine.signClassicPdf(
                        inputPdf = src.tempFile,
                        outputPdf = workingPdf,
                        outputDisplayName = spec.formalFileName,
                        keyAlias = identity.keyAlias,
                        privateKey = unlocked.privateKey,
                        certificateChain = unlocked.certificateChain
                    )
                }

                if (!outcome.success) {
                    recordOp(src.displayName, null, OperationType.SIGN_PDF, identity.sha256Fingerprint, OperationOutcome.FAILED, outcome.errorMessage ?: "不支持或失败")
                    showFailureDialog(
                        step = if (outcome.isUnsupportedFormat) "PDF 结构兼容性检查" else "写入原生 CMS 签章",
                        exceptionType = outcome.exceptionType ?: "PdfSignatureException",
                        detail = outcome.errorMessage ?: "未知错误"
                    )
                    return@launch
                }

                val verifyBack = withContext(Dispatchers.IO) { pdfEngine.verifyPdfSignature(workingPdf) }
                if (!verifyBack.isValid) {
                    recordOp(src.displayName, null, OperationType.SIGN_PDF, identity.sha256Fingerprint, OperationOutcome.FAILED, verifyBack.message)
                    showFailureDialog("PDF 签后自验签", "CmsVerificationException", verifyBack.message)
                    return@launch
                }

                val dualResult = writeDualOutput(workingPdf, spec, treeUriA, fallbackDestUriA)
                val ok = dualResult.channelA.success
                recordOp(
                    src.displayName,
                    dualResult.channelA.fileName,
                    OperationType.SIGN_PDF,
                    identity.sha256Fingerprint,
                    if (ok) OperationOutcome.SUCCESS else OperationOutcome.FAILED,
                    if (ok) "ISO 32000-1 / adbe.pkcs7.detached 已通过自验签" else "A 通道写入失败"
                )

                _uiState.update {
                    it.copy(
                        status = if (ok) OperationStatus.SUCCESS else OperationStatus.FAILED,
                        statusDetail = if (ok) "PDF 原生数字签名写入并自验签通过。" else null,
                        pdfVerifyResult = verifyBack,
                        resultDialog = MultiFormatDialogResult(
                            isSuccess = ok,
                            title = if (ok) "✅ PDF 原生签章完成" else "❌ 输出写入失败",
                            outputFileName = dualResult.channelA.fileName ?: spec.formalFileName,
                            outputSizeBytes = dualResult.channelA.sizeBytes,
                            signerAlias = outcome.signerAlias,
                            signerCommonName = outcome.signerCommonName,
                            details = listOf(
                                "标准" to outcome.standard,
                                "ByteRange 覆盖" to if (verifyBack.byteRangeCoverAll) "完整覆盖" else "不完整",
                                "CMS 验签" to if (verifyBack.isValid) "通过" else "未通过"
                            ),
                            dualOutputResult = dualResult,
                            failureStep = if (ok) null else "A 通道写入输出流",
                            failureDetail = if (ok) null else dualResult.channelA.errorMessage
                        )
                    )
                }
            } catch (e: Throwable) {
                showFailureDialog("PDF 签章", e::class.java.simpleName, e.message ?: e.toString())
            } finally {
                Arrays.fill(pwdChars, '\u0000')
                safGateway.deleteTempFileQuietly(workingPdf)
            }
        }
    }

    fun verifyCurrentPdf() {
        val src = currentPdfTemp ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(status = OperationStatus.VERIFYING, statusDetail = "正在解析 PDF /ByteRange 与 CMS 签名...") }
            val res = withContext(Dispatchers.IO) { pdfEngine.verifyPdfSignature(src.tempFile) }
            _uiState.update {
                it.copy(
                    status = if (res.isValid) OperationStatus.SUCCESS else OperationStatus.FAILED,
                    statusDetail = null,
                    pdfVerifyResult = res,
                    errorMessage = if (res.isValid) null else res.message
                )
            }
        }
    }

    // ---- Shared Helpers ----

    private suspend fun writeDualOutput(
        workingFile: File,
        spec: OutputNamingSpec,
        treeUriA: Uri?,
        fallbackDestUriA: Uri?
    ): DualOutputResult {
        val cfg = _uiState.value.outputConfig
        val treeUriB = cfg.backupBTreeUri?.let { Uri.parse(it) }
        return if (treeUriA != null) {
            dualOutputManager.writeDualOutputToTrees(
                sourceFile = workingFile,
                spec = spec,
                treeUriA = treeUriA,
                treeUriB = treeUriB,
                backupEnabled = cfg.backupBEnabled
            )
        } else {
            dualOutputManager.writeChannelASingleUriAndChannelB(
                sourceFile = workingFile,
                spec = spec,
                destinationUriA = requireNotNull(fallbackDestUriA),
                safGateway = safGateway,
                treeUriB = treeUriB,
                backupEnabled = cfg.backupBEnabled
            )
        }
    }

    private fun consumePassword(input: String): CharArray {
        return when {
            input.isNotEmpty() -> {
                clearPendingPassword()
                input.toCharArray()
            }
            pendingPassword != null -> {
                val copy = pendingPassword!!.copyOf()
                clearPendingPassword()
                copy
            }
            else -> CharArray(0)
        }
    }

    private fun showFailureDialog(step: String, exceptionType: String, detail: String) {
        _uiState.update {
            it.copy(
                status = OperationStatus.FAILED,
                statusDetail = null,
                errorMessage = "[$step] $exceptionType: $detail",
                resultDialog = MultiFormatDialogResult(
                    isSuccess = false,
                    title = "❌ 操作失败",
                    failureStep = step,
                    failureExceptionType = exceptionType,
                    failureDetail = detail
                )
            )
        }
    }

    private suspend fun recordOp(
        source: String,
        output: String?,
        type: OperationType,
        fp: String?,
        outcome: OperationOutcome,
        detail: String
    ) {
        historyRepository.record(
            sourceApkName = source,
            outputApkName = output,
            operationType = type,
            signingIdentityFingerprint = fp,
            result = outcome,
            detailMessage = detail
        )
    }

    override fun onCleared() {
        clearPendingPassword()
        safGateway.deleteTempFileQuietly(currentBundleTemp?.tempFile)
        safGateway.deleteTempFileQuietly(currentDetachedSourceTemp?.tempFile)
        safGateway.deleteTempFileQuietly(currentDetachedSigTemp?.tempFile)
        safGateway.deleteTempFileQuietly(currentPdfTemp?.tempFile)
        super.onCleared()
    }

    class Factory(
        private val safGateway: SafFileGateway,
        private val dualOutputManager: DualOutputManager,
        private val splitBundleEngine: SplitBundleSigningEngine,
        private val detachedFileEngine: DetachedFileSigningEngine,
        private val pdfEngine: PdfNativeSignatureEngine,
        private val identityRepository: SigningIdentityRepository,
        private val historyRepository: OperationHistoryRepository,
        private val preferencesRepository: AppPreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MultiFormatViewModel(
                safGateway = safGateway,
                dualOutputManager = dualOutputManager,
                splitBundleEngine = splitBundleEngine,
                detachedFileEngine = detachedFileEngine,
                pdfEngine = pdfEngine,
                identityRepository = identityRepository,
                historyRepository = historyRepository,
                preferencesRepository = preferencesRepository
            ) as T
        }
    }
}
