package com.example.data.saf

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

data class ImportedTempFile(
    val sourceUri: Uri,
    val displayName: String,
    val tempFile: File,
    val sizeBytes: Long
)

data class ExportedFileInfo(
    val displayName: String,
    val locationLabel: String,
    val exists: Boolean,
    val sizeBytes: Long
)

class SafFileGateway(
    private val context: Context
) {
    private val workDir: File by lazy {
        File(context.cacheDir, "saf_work").apply { mkdirs() }
    }

    suspend fun importUriToTempFile(uri: Uri, prefix: String = "apk"): ImportedTempFile =
        withContext(Dispatchers.IO) {
            val displayName = resolveDisplayName(uri) ?: "$prefix-${UUID.randomUUID()}.apk"
            val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val destFile = File(workDir, "${UUID.randomUUID()}_$safeName")

            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Unable to open selected file stream via Storage Access Framework.")

            var totalBytes = 0L
            input.use { inStream ->
                FileOutputStream(destFile).use { outStream ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = inStream.read(buffer)
                        if (read <= 0) break
                        outStream.write(buffer, 0, read)
                        totalBytes += read
                    }
                    outStream.flush()
                }
            }

            if (totalBytes <= 0L) {
                deleteTempFileQuietly(destFile)
                throw IllegalStateException("所选文件为空（0 字节），无法导入。")
            }

            ImportedTempFile(
                sourceUri = uri,
                displayName = displayName,
                tempFile = destFile,
                sizeBytes = totalBytes
            )
        }

    suspend fun exportFileToUri(sourceFile: File, destinationUri: Uri): String =
        exportFileToUriWithInfo(sourceFile, destinationUri).displayName

    suspend fun exportFileToUriWithInfo(sourceFile: File, destinationUri: Uri): ExportedFileInfo =
        withContext(Dispatchers.IO) {
            require(sourceFile.exists() && sourceFile.isFile && sourceFile.length() > 0L) {
                "生成的签名 APK 文件不存在或为空。"
            }
            val output = openOutputStreamCompat(destinationUri)
                ?: throw IllegalStateException("无法打开目标输出位置进行写入。")

            var bytesWritten = 0L
            output.use { outStream ->
                FileInputStream(sourceFile).use { inStream ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = inStream.read(buffer)
                        if (read <= 0) break
                        outStream.write(buffer, 0, read)
                        bytesWritten += read
                    }
                    outStream.flush()
                }
            }

            if (bytesWritten <= 0L) {
                throw IllegalStateException("写入目标文件后字节数为 0，可能存储空间不足或权限受限。")
            }

            val displayName = resolveDisplayName(destinationUri) ?: destinationUri.lastPathSegment ?: "signed.apk"
            val locationLabel = resolveLocationLabel(destinationUri, displayName)
            val (destExists, destSize) = inspectDestinationFile(destinationUri, bytesWritten)

            ExportedFileInfo(
                displayName = displayName,
                locationLabel = locationLabel,
                exists = destExists,
                sizeBytes = destSize
            )
        }

    suspend fun readBytesFromUri(uri: Uri, maxBytes: Int = 10 * 1024 * 1024): Pair<String, ByteArray> =
        withContext(Dispatchers.IO) {
            val displayName = resolveDisplayName(uri) ?: "identity_backup"
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Unable to read selected backup file.")

            val bytes = input.use { stream ->
                val baos = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        throw IllegalArgumentException("Backup file exceeds maximum supported size.")
                    }
                    baos.write(buffer, 0, read)
                }
                baos.toByteArray()
            }
            displayName to bytes
        }

    suspend fun writeBytesToUri(bytes: ByteArray, destinationUri: Uri): String =
        withContext(Dispatchers.IO) {
            val output = openOutputStreamCompat(destinationUri)
                ?: throw IllegalStateException("无法打开备份目标输出位置。")

            output.use { outStream ->
                outStream.write(bytes)
                outStream.flush()
            }
            resolveDisplayName(destinationUri) ?: destinationUri.lastPathSegment ?: "backup.lsbackup"
        }

    private fun openOutputStreamCompat(destinationUri: Uri) =
        listOf("wt", "w", null).firstNotNullOfOrNull { mode ->
            runCatching {
                if (mode != null) context.contentResolver.openOutputStream(destinationUri, mode)
                else context.contentResolver.openOutputStream(destinationUri)
            }.getOrNull()
        }

    fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).name }
        }
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                }
        }.getOrNull()
    }

    fun createWorkingOutputFile(baseInputName: String): File {
        val stem = baseInputName.substringBeforeLast('.', baseInputName)
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "app" }
        return File(workDir, "${stem}-signed-${UUID.randomUUID()}.apk")
    }

    fun resolveLocationLabel(uri: Uri, displayName: String): String {
        if (uri.scheme == "file") {
            return uri.path ?: displayName
        }
        val docId = runCatching {
            android.provider.DocumentsContract.getDocumentId(uri)
        }.getOrNull()
        val authority = uri.authority.orEmpty()
        return when {
            !docId.isNullOrBlank() && docId.contains(":") -> {
                val root = docId.substringBefore(":")
                val rel = docId.substringAfter(":")
                when {
                    root.equals("primary", ignoreCase = true) -> "内部存储/$rel"
                    root.equals("raw", ignoreCase = true) -> rel
                    else -> "$authority ($docId)"
                }
            }
            !docId.isNullOrBlank() -> "$authority/$docId"
            else -> uri.toString()
        }
    }

    private fun inspectDestinationFile(uri: Uri, fallbackWrittenBytes: Long): Pair<Boolean, Long> {
        if (uri.scheme == "file") {
            val file = uri.path?.let { File(it) } ?: return false to 0L
            return if (file.exists() && file.isFile) true to file.length() else false to 0L
        }
        // Check size reported by SAF provider
        val queriedSize = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else null
                    } else null
                }
        }.getOrNull()
        if (queriedSize != null) {
            return (queriedSize > 0L) to queriedSize
        }
        val afdSize = runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
        }.getOrNull()
        if (afdSize != null && afdSize > 0L) {
            return true to afdSize
        }
        // Fallback: verify stream opens and contains at least 1 byte
        val canReadNonEmpty = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.read() >= 0 } ?: false
        }.getOrDefault(false)
        return if (canReadNonEmpty) true to fallbackWrittenBytes else false to 0L
    }

    suspend fun copyFileToVerifyCache(sourceFile: File, displayName: String): File =
        withContext(Dispatchers.IO) {
            val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "signed.apk" }
            val dest = File(workDir, "last_signed_${UUID.randomUUID()}_$safeName")
            sourceFile.copyTo(dest, overwrite = true)
            dest
        }

    fun deleteTempFileQuietly(file: File?) {
        if (file != null && file.exists()) {
            runCatching { file.delete() }
        }
    }

    fun clearStaleTempFiles() {
        runCatching {
            workDir.listFiles()?.forEach { it.delete() }
        }
    }
}
