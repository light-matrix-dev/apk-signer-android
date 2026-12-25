package com.example.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import com.example.domain.model.OperationOutcome
import com.example.domain.model.OperationRecord
import com.example.domain.model.OperationType
import com.example.domain.model.SigningIdentity
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "signing_identities")
data class SigningIdentityEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val keystoreFormat: String,
    val keyAlias: String,
    val subjectDn: String,
    val validFromMillis: Long,
    val validUntilMillis: Long,
    val sha256Fingerprint: String,
    val sha1Fingerprint: String,
    val publicKeyAlgorithm: String,
    val keySizeBits: Int,
    val createdAtMillis: Long,
    val keystoreFileName: String,
    val publicCertDerBase64: String
) {
    fun toDomain(): SigningIdentity = SigningIdentity(
        id = id,
        displayName = displayName,
        keystoreFormat = keystoreFormat,
        keyAlias = keyAlias,
        subjectDn = subjectDn,
        validFromMillis = validFromMillis,
        validUntilMillis = validUntilMillis,
        sha256Fingerprint = sha256Fingerprint,
        sha1Fingerprint = sha1Fingerprint,
        publicKeyAlgorithm = publicKeyAlgorithm,
        keySizeBits = keySizeBits,
        createdAtMillis = createdAtMillis,
        keystoreFileName = keystoreFileName,
        publicCertDerBase64 = publicCertDerBase64
    )

    companion object {
        fun fromDomain(model: SigningIdentity): SigningIdentityEntity = SigningIdentityEntity(
            id = model.id,
            displayName = model.displayName,
            keystoreFormat = model.keystoreFormat,
            keyAlias = model.keyAlias,
            subjectDn = model.subjectDn,
            validFromMillis = model.validFromMillis,
            validUntilMillis = model.validUntilMillis,
            sha256Fingerprint = model.sha256Fingerprint,
            sha1Fingerprint = model.sha1Fingerprint,
            publicKeyAlgorithm = model.publicKeyAlgorithm,
            keySizeBits = model.keySizeBits,
            createdAtMillis = model.createdAtMillis,
            keystoreFileName = model.keystoreFileName,
            publicCertDerBase64 = model.publicCertDerBase64
        )
    }
}

@Entity(tableName = "operation_history")
data class OperationRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMillis: Long,
    val sourceApkName: String,
    val outputApkName: String?,
    val operationType: String,
    val signingIdentityFingerprint: String?,
    val result: String,
    val detailMessage: String
) {
    fun toDomain(): OperationRecord = OperationRecord(
        id = id,
        timestampMillis = timestampMillis,
        sourceApkName = sourceApkName,
        outputApkName = outputApkName,
        operationType = runCatching { OperationType.valueOf(operationType) }
            .getOrDefault(OperationType.VERIFY_APK),
        signingIdentityFingerprint = signingIdentityFingerprint,
        result = runCatching { OperationOutcome.valueOf(result) }
            .getOrDefault(OperationOutcome.FAILED),
        detailMessage = detailMessage
    )

    companion object {
        fun fromDomain(record: OperationRecord): OperationRecordEntity = OperationRecordEntity(
            id = record.id,
            timestampMillis = record.timestampMillis,
            sourceApkName = record.sourceApkName,
            outputApkName = record.outputApkName,
            operationType = record.operationType.name,
            signingIdentityFingerprint = record.signingIdentityFingerprint,
            result = record.result.name,
            detailMessage = record.detailMessage
        )
    }
}

@Dao
interface SigningIdentityDao {
    @Query("SELECT * FROM signing_identities ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<SigningIdentityEntity>>

    @Query("SELECT * FROM signing_identities WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): SigningIdentityEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SigningIdentityEntity)

    @Query("DELETE FROM signing_identities WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface OperationRecordDao {
    @Query("SELECT * FROM operation_history ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<OperationRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: OperationRecordEntity)

    @Query("DELETE FROM operation_history")
    suspend fun clearAll()
}

@Database(
    entities = [SigningIdentityEntity::class, OperationRecordEntity::class],
    version = 1,
    exportSchema = false
)
abstract class LightSignDatabase : RoomDatabase() {
    abstract fun signingIdentityDao(): SigningIdentityDao
    abstract fun operationRecordDao(): OperationRecordDao
}
