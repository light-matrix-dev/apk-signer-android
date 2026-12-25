package com.example.data.saf

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

enum class OutputChannel(val label: String) {
    CHANNEL_A_FORMAL("A 通道（正式输出）"),
    CHANNEL_B_BACKUP("B 通道（独立备份）")
}

data class ChannelWriteResult(
    val channel: OutputChannel,
    val success: Boolean,
    val fileName: String? = null,
    val locationLabel: String? = null,
    val sizeBytes: Long = 0L,
    val exists: Boolean = false,
    val uriString: String? = null,
    val errorMessage: String? = null
)

data class DualOutputResult(
    val channelA: ChannelWriteResult,
    val channelB: ChannelWriteResult?
)

data class OutputNamingSpec(
    val formalFileName: String,
    val backupFileName: String,
    val mimeType: String
)

class DualOutputManager(
    private val context: Context
) {
    val defaultPrivateBackupDir: File
        get() = File(context.filesDir, "lightsign_backups").apply { mkdirs() }

    fun writeToChannelATree(
        sourceFile: File,
        desiredFileName: String,
        mimeType: String,
        treeUri: Uri
    ): ChannelWriteResult = try {
        require(sourceFile.exists() && sourceFile.length() > 0L) {
            "待写入的源文件不存在或为空。"
        }
        val written = writeFileToSafTree(treeUri, desiredFileName, mimeType, sourceFile)
        ChannelWriteResult(
            channel = OutputChannel.CHANNEL_A_FORMAL,
            success = written.exists && written.sizeBytes > 0L,
            fileName = written.displayName,
            locationLabel = written.locationLabel,
            sizeBytes = written.sizeBytes,
            exists = written.exists,
            uriString = written.uriString,
            errorMessage = if (!written.exists || written.sizeBytes <= 0L) {
                "A 通道写入校验失败（exists=${written.exists}, size=${written.sizeBytes}）。"
            } else null
        )
    } catch (e: Exception) {
        ChannelWriteResult(
            channel = OutputChannel.CHANNEL_A_FORMAL,
            success = false,
            errorMessage = e.message ?: e::class.java.simpleName
        )
    }

    fun writeToChannelBBackup(
        sourceFile: File,
        desiredBackupFileName: String,
        mimeType: String,
        externalTreeUri: Uri?
    ): ChannelWriteResult = try {
        require(sourceFile.exists() && sourceFile.length() > 0L) {
            "待备份的源文件不存在或为空。"
        }
        if (externalTreeUri != null) {
            val written = writeFileToSafTree(externalTreeUri, desiredBackupFileName, mimeType, sourceFile)
            ChannelWriteResult(
                channel = OutputChannel.CHANNEL_B_BACKUP,
                success = written.exists && written.sizeBytes > 0L,
                fileName = written.displayName,
                locationLabel = written.locationLabel,
                sizeBytes = written.sizeBytes,
                exists = written.exists,
                uriString = written.uriString,
                errorMessage = if (!written.exists || written.sizeBytes <= 0L) {
                    "B 通道外部备份校验失败（exists=${written.exists}, size=${written.sizeBytes}）。"
                } else null
            )
        } else {
            val dir = defaultPrivateBackupDir
            val existingNames = dir.list()?.toSet().orEmpty()
            val resolvedName = resolveNonCollidingFileName(desiredBackupFileName, existingNames)
            val dest = File(dir, resolvedName)
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output, 64 * 1024)
                    output.flush()
                }
            }
            val ok = dest.exists() && dest.length() > 0L
            ChannelWriteResult(
                channel = OutputChannel.CHANNEL_B_BACKUP,
                success = ok,
                fileName = resolvedName,
                locationLabel = "应用私有备份目录/${resolvedName}",
                sizeBytes = if (ok) dest.length() else 0L,
                exists = ok,
                uriString = Uri.fromFile(dest).toString(),
                errorMessage = if (!ok) "B 通道私有备份写入失败。" else null
            )
        }
    } catch (e: Exception) {
        ChannelWriteResult(
            channel = OutputChannel.CHANNEL_B_BACKUP,
            success = false,
            errorMessage = e.message ?: e::class.java.simpleName
        )
    }

    suspend fun writeDualOutputToTrees(
        sourceFile: File,
        spec: OutputNamingSpec,
        treeUriA: Uri,
        treeUriB: Uri?,
        backupEnabled: Boolean
    ): DualOutputResult = withContext(Dispatchers.IO) {
        val resultA = writeToChannelATree(
            sourceFile = sourceFile,
            desiredFileName = spec.formalFileName,
            mimeType = spec.mimeType,
            treeUri = treeUriA
        )
        val resultB = if (backupEnabled) {
            writeToChannelBBackup(
                sourceFile = sourceFile,
                desiredBackupFileName = spec.backupFileName,
                mimeType = "application/octet-stream",
                externalTreeUri = treeUriB
            )
        } else {
            null
        }
        DualOutputResult(channelA = resultA, channelB = resultB)
    }

    suspend fun writeChannelASingleUriAndChannelB(
        sourceFile: File,
        spec: OutputNamingSpec,
        destinationUriA: Uri,
        safGateway: SafFileGateway,
        treeUriB: Uri?,
        backupEnabled: Boolean
    ): DualOutputResult = withContext(Dispatchers.IO) {
        val resultA = try {
            val exported = safGateway.exportFileToUriWithInfo(sourceFile, destinationUriA)
            ChannelWriteResult(
                channel = OutputChannel.CHANNEL_A_FORMAL,
                success = exported.exists && exported.sizeBytes > 0L,
                fileName = exported.displayName,
                locationLabel = exported.locationLabel,
                sizeBytes = exported.sizeBytes,
                exists = exported.exists,
                uriString = destinationUriA.toString(),
                errorMessage = if (!exported.exists || exported.sizeBytes <= 0L) {
                    "A 通道写入校验失败（exists=${exported.exists}, size=${exported.sizeBytes}）。"
                } else null
            )
        } catch (e: Exception) {
            ChannelWriteResult(
                channel = OutputChannel.CHANNEL_A_FORMAL,
                success = false,
                errorMessage = e.message ?: e::class.java.simpleName
            )
        }

        val resultB = if (backupEnabled) {
            writeToChannelBBackup(
                sourceFile = sourceFile,
                desiredBackupFileName = spec.backupFileName,
                mimeType = "application/octet-stream",
                externalTreeUri = treeUriB
            )
        } else {
            null
        }
        DualOutputResult(channelA = resultA, channelB = resultB)
    }

    fun formatTreeLabel(treeUri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        return when {
            !docId.isNullOrBlank() && docId.contains(":") -> {
                val root = docId.substringBefore(":")
                val rel = docId.substringAfter(":")
                if (root.equals("primary", ignoreCase = true)) {
                    if (rel.isBlank()) "内部存储" else "内部存储/$rel"
                } else {
                    "$root/$rel"
                }
            }
            !docId.isNullOrBlank() -> docId
            else -> treeUri.lastPathSegment ?: treeUri.toString()
        }
    }

    private data class TreeWriteInfo(
        val displayName: String,
        val locationLabel: String,
        val sizeBytes: Long,
        val exists: Boolean,
        val uriString: String
    )

    private fun writeFileToSafTree(
        treeUri: Uri,
        desiredFileName: String,
        mimeType: String,
        sourceFile: File
    ): TreeWriteInfo {
        val resolver = context.contentResolver
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)

        val existingNames = mutableSetOf<String>()
        runCatching {
            resolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        existingNames.add(cursor.getString(idx))
                    }
                }
            }
        }

        val resolvedName = resolveNonCollidingFileName(desiredFileName, existingNames)
        val createdDocUri = DocumentsContract.createDocument(
            resolver,
            parentDocUri,
            mimeType,
            resolvedName
        ) ?: throw IllegalStateException("SAF 目录拒绝创建文件 \"$resolvedName\"（请重新授权目录）。")

        val outStream = listOf("wt", "w", null).firstNotNullOfOrNull { mode ->
            runCatching {
                if (mode != null) resolver.openOutputStream(createdDocUri, mode)
                else resolver.openOutputStream(createdDocUri)
            }.getOrNull()
        } ?: throw IllegalStateException("无法打开 A/B 目标输出流。")

        var bytesWritten = 0L
        outStream.use { out ->
            FileInputStream(sourceFile).use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    bytesWritten += read
                }
                out.flush()
            }
        }

        val folderLabel = formatTreeLabel(treeUri)
        return TreeWriteInfo(
            displayName = resolvedName,
            locationLabel = "$folderLabel/$resolvedName",
            sizeBytes = bytesWritten,
            exists = bytesWritten > 0L,
            uriString = createdDocUri.toString()
        )
    }

    companion object {
        fun buildApkSpec(sourceFileName: String): OutputNamingSpec {
            val stem = sourceFileName.substringBeforeLast('.', sourceFileName).ifBlank { "app" }
            val formal = "${stem}_signed.apk"
            return OutputNamingSpec(
                formalFileName = formal,
                backupFileName = "$formal.bak",
                mimeType = "application/vnd.android.package-archive"
            )
        }

        fun buildApksSpec(sourceFileName: String): OutputNamingSpec {
            val stem = sourceFileName.substringBeforeLast('.', sourceFileName).ifBlank { "bundle" }
            val formal = "${stem}_signed.apks"
            return OutputNamingSpec(
                formalFileName = formal,
                backupFileName = "$formal.bak",
                mimeType = "application/octet-stream"
            )
        }

        fun buildXapkSpec(sourceFileName: String): OutputNamingSpec {
            val stem = sourceFileName.substringBeforeLast('.', sourceFileName).ifBlank { "bundle" }
            val formal = "${stem}_signed.xapk"
            return OutputNamingSpec(
                formalFileName = formal,
                backupFileName = "$formal.bak",
                mimeType = "application/octet-stream"
            )
        }

        fun buildDetachedSigSpec(sourceFileName: String): OutputNamingSpec {
            val safeName = sourceFileName.ifBlank { "file" }
            val formal = "$safeName.sig"
            return OutputNamingSpec(
                formalFileName = formal,
                backupFileName = "$formal.bak",
                mimeType = "application/octet-stream"
            )
        }

        fun buildPdfSpec(sourceFileName: String): OutputNamingSpec {
            val stem = sourceFileName.substringBeforeLast('.', sourceFileName).ifBlank { "document" }
            val formal = "${stem}_signed.pdf"
            return OutputNamingSpec(
                formalFileName = formal,
                backupFileName = "$formal.bak",
                mimeType = "application/pdf"
            )
        }

        /**
         * Resolves filename collisions by appending `_1`, `_2`, ... before the appropriate extension
         * (preserving compound `.apk.bak`, `.sig.bak`, `.apks.bak`, `.xapk.bak`, `.pdf.bak`).
         */
        fun resolveNonCollidingFileName(desiredName: String, existingNames: Set<String>): String {
            if (desiredName !in existingNames) return desiredName
            val isBak = desiredName.endsWith(".bak", ignoreCase = true)
            val withoutBak = if (isBak) desiredName.dropLast(4) else desiredName
            val bakSuffix = if (isBak) desiredName.takeLast(4) else ""

            val dotIdx = withoutBak.lastIndexOf('.')
            val stem = if (dotIdx > 0) withoutBak.substring(0, dotIdx) else withoutBak
            val ext = if (dotIdx > 0) withoutBak.substring(dotIdx) else ""

            var counter = 1
            while (counter < 10_000) {
                val candidate = "${stem}_${counter}${ext}${bakSuffix}"
                if (candidate !in existingNames) return candidate
                counter++
            }
            return "${stem}_${System.currentTimeMillis()}${ext}${bakSuffix}"
        }
    }
}
