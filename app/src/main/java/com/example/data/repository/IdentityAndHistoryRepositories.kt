package com.example.data.repository

import com.example.data.local.OperationRecordDao
import com.example.data.local.OperationRecordEntity
import com.example.data.local.SigningIdentityDao
import com.example.data.local.SigningIdentityEntity
import com.example.domain.model.KeyAlgorithmOption
import com.example.domain.model.OperationOutcome
import com.example.domain.model.OperationRecord
import com.example.domain.model.OperationType
import com.example.domain.model.SigningIdentity
import com.example.engine.identity.KeystoreCryptoManager
import com.example.engine.identity.UnlockedKeyMaterial
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class SigningIdentityRepository(
    private val dao: SigningIdentityDao,
    private val cryptoManager: KeystoreCryptoManager
) {
    val identities: Flow<List<SigningIdentity>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun createIdentity(
        displayName: String,
        subjectDn: String,
        keyAlias: String,
        password: CharArray,
        validityYears: Int,
        algorithmOption: KeyAlgorithmOption
    ): SigningIdentity = withContext(Dispatchers.IO) {
        val created = cryptoManager.createIdentity(
            displayName = displayName,
            subjectDn = subjectDn,
            keyAlias = keyAlias,
            password = password,
            validityYears = validityYears,
            algorithmOption = algorithmOption
        )
        dao.insert(SigningIdentityEntity.fromDomain(created))
        created
    }

    suspend fun unlockForSigning(
        identity: SigningIdentity,
        password: CharArray
    ): UnlockedKeyMaterial = withContext(Dispatchers.IO) {
        cryptoManager.unlockKeyMaterial(identity, password)
    }

    suspend fun exportEncryptedBackup(
        identity: SigningIdentity,
        identityPassword: CharArray,
        backupPassword: CharArray
    ): ByteArray = withContext(Dispatchers.IO) {
        cryptoManager.exportEncryptedBackup(identity, identityPassword, backupPassword)
    }

    suspend fun restoreIdentity(
        rawBytes: ByteArray,
        password: CharArray,
        overrideDisplayName: String? = null,
        preferredAlias: String? = null
    ): SigningIdentity = withContext(Dispatchers.IO) {
        val restored = cryptoManager.restoreFromBackupOrKeystore(
            rawBytes = rawBytes,
            password = password,
            overrideDisplayName = overrideDisplayName,
            preferredAlias = preferredAlias
        )
        dao.insert(SigningIdentityEntity.fromDomain(restored))
        restored
    }

    suspend fun deleteIdentity(identity: SigningIdentity) = withContext(Dispatchers.IO) {
        dao.deleteById(identity.id)
        cryptoManager.deleteKeystoreFile(identity.keystoreFileName)
    }
}

class OperationHistoryRepository(
    private val dao: OperationRecordDao
) {
    val history: Flow<List<OperationRecord>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun record(
        sourceApkName: String,
        outputApkName: String?,
        operationType: OperationType,
        signingIdentityFingerprint: String?,
        result: OperationOutcome,
        detailMessage: String
    ) = withContext(Dispatchers.IO) {
        dao.insert(
            OperationRecordEntity.fromDomain(
                OperationRecord(
                    timestampMillis = System.currentTimeMillis(),
                    sourceApkName = sourceApkName,
                    outputApkName = outputApkName,
                    operationType = operationType,
                    signingIdentityFingerprint = signingIdentityFingerprint,
                    result = result,
                    detailMessage = detailMessage
                )
            )
        )
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        dao.clearAll()
    }
}
