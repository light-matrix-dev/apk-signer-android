package com.example.di

import android.content.Context
import androidx.room.Room
import com.example.data.local.AppPreferencesRepository
import com.example.data.local.LightSignDatabase
import com.example.data.repository.OperationHistoryRepository
import com.example.data.repository.SigningIdentityRepository
import com.example.data.saf.DualOutputManager
import com.example.data.saf.SafFileGateway
import com.example.domain.usecase.ApkWorkflowCoordinator
import com.example.engine.bundle.SplitBundleSigningEngine
import com.example.engine.detached.DetachedFileSigningEngine
import com.example.engine.identity.KeystoreCryptoManager
import com.example.engine.inspector.ApkInspector
import com.example.engine.pdf.PdfNativeSignatureEngine
import com.example.engine.signing.ApkSigningEngine
import com.example.engine.signing.ApksigApkSigningEngine
import java.io.File

class LightSignContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: LightSignDatabase by lazy {
        Room.databaseBuilder(
            appContext,
            LightSignDatabase::class.java,
            "light_sign.db"
        ).build()
    }

    val cryptoManager: KeystoreCryptoManager by lazy {
        KeystoreCryptoManager(File(appContext.filesDir, "identities"))
    }

    val signingEngine: ApkSigningEngine by lazy {
        ApksigApkSigningEngine()
    }

    val apkInspector: ApkInspector by lazy {
        ApkInspector(appContext, signingEngine)
    }

    val splitBundleEngine: SplitBundleSigningEngine by lazy {
        SplitBundleSigningEngine(
            signingEngine = signingEngine,
            apkInspector = apkInspector,
            workRootDir = File(appContext.cacheDir, "bundle_work")
        )
    }

    val detachedFileEngine: DetachedFileSigningEngine by lazy {
        DetachedFileSigningEngine()
    }

    val pdfEngine: PdfNativeSignatureEngine by lazy {
        PdfNativeSignatureEngine()
    }

    val safGateway: SafFileGateway by lazy {
        SafFileGateway(appContext)
    }

    val dualOutputManager: DualOutputManager by lazy {
        DualOutputManager(appContext)
    }

    val identityRepository: SigningIdentityRepository by lazy {
        SigningIdentityRepository(database.signingIdentityDao(), cryptoManager)
    }

    val historyRepository: OperationHistoryRepository by lazy {
        OperationHistoryRepository(database.operationRecordDao())
    }

    val preferencesRepository: AppPreferencesRepository by lazy {
        AppPreferencesRepository(appContext)
    }

    val workflowCoordinator: ApkWorkflowCoordinator by lazy {
        ApkWorkflowCoordinator(
            signingEngine = signingEngine,
            apkInspector = apkInspector,
            identityRepository = identityRepository,
            historyRepository = historyRepository
        )
    }
}
