package com.example.engine.inspector

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

data class ParsedManifestInfo(
    val packageName: String? = null,
    val versionCode: Long? = null,
    val versionName: String? = null,
    val minSdkVersion: Int? = null,
    val targetSdkVersion: Int? = null,
    val splitName: String? = null,
    val isFeatureSplit: Boolean = false,
    val isDebuggable: Boolean = false
)

/**
 * Pure Kotlin Android Binary XML (AXML) parser for AndroidManifest.xml inside APK files.
 * Works identically on Android Runtime and JVM unit tests without loading full APKs.
 */
object BinaryManifestParser {

    private const val CHUNK_AXML_FILE = 0x0003
    private const val CHUNK_STRING_POOL = 0x0001
    private const val CHUNK_XML_START_ELEMENT = 0x0102
    private const val FLAG_UTF8 = 0x00000100

    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11

    fun parse(manifestBytes: ByteArray): ParsedManifestInfo {
        if (manifestBytes.size < 8) {
            throw IllegalArgumentException("AndroidManifest.xml is truncated or empty.")
        }
        val buf = ByteBuffer.wrap(manifestBytes).order(ByteOrder.LITTLE_ENDIAN)
        val fileType = buf.short.toInt() and 0xFFFF
        val fileHeaderSize = buf.short.toInt() and 0xFFFF
        val fileSize = buf.int

        if (fileType != CHUNK_AXML_FILE || fileHeaderSize < 8 || fileSize <= 8) {
            throw IllegalArgumentException("AndroidManifest.xml is not valid Android binary XML.")
        }

        buf.position(fileHeaderSize)
        var strings: List<String> = emptyList()

        var packageName: String? = null
        var versionCodeLow: Int? = null
        var versionCodeMajor: Int? = null
        var versionName: String? = null
        var minSdk: Int? = null
        var targetSdk: Int? = null
        var splitName: String? = null
        var isFeatureSplit = false
        var isDebuggable = false

        while (buf.remaining() >= 8) {
            val chunkStart = buf.position()
            val chunkType = buf.short.toInt() and 0xFFFF
            val chunkHeaderSize = buf.short.toInt() and 0xFFFF
            val chunkSize = buf.int

            if (chunkSize < 8 || chunkStart + chunkSize > manifestBytes.size) {
                break
            }

            when (chunkType) {
                CHUNK_STRING_POOL -> {
                    strings = parseStringPool(manifestBytes, chunkStart, chunkHeaderSize, chunkSize)
                }

                CHUNK_XML_START_ELEMENT -> {
                    if (chunkStart + 36 <= manifestBytes.size) {
                        buf.position(chunkStart + 16) // skip lineNumber(4), comment(4) after header(8)
                        val _ns = buf.int
                        val nameIdx = buf.int
                        val attrStart = buf.short.toInt() and 0xFFFF
                        val attrSize = buf.short.toInt() and 0xFFFF
                        val attrCount = buf.short.toInt() and 0xFFFF

                        val tagName = strings.getOrNull(nameIdx)
                        val attrsBase = chunkStart + 16 + attrStart // after ResXMLTree_node (16 bytes)
                        // Standard ResXMLTree_node header is 16 bytes; attrStart is relative to Ext (chunkStart + 16)
                        val actualAttrsOffset = if (attrStart > 0) chunkStart + 16 + attrStart else chunkStart + 36

                        if (tagName == "manifest" || tagName == "uses-sdk" || tagName == "application") {
                            for (i in 0 until attrCount) {
                                val entryPos = actualAttrsOffset + i * attrSize
                                if (entryPos + 20 > chunkStart + chunkSize) break
                                buf.position(entryPos)
                                val _attrNs = buf.int
                                val attrNameIdx = buf.int
                                val rawValIdx = buf.int
                                val _valSize = buf.short.toInt() and 0xFFFF
                                val _res0 = buf.get()
                                val dataType = buf.get().toInt() and 0xFF
                                val data = buf.int

                                val attrName = strings.getOrNull(attrNameIdx) ?: continue
                                when (tagName) {
                                    "manifest" -> when (attrName) {
                                        "package" -> packageName = readStringAttr(strings, rawValIdx, dataType, data)
                                        "versionCode" -> versionCodeLow = readIntAttr(strings, rawValIdx, dataType, data)
                                        "versionCodeMajor" -> versionCodeMajor = readIntAttr(strings, rawValIdx, dataType, data)
                                        "versionName" -> versionName = readStringAttr(strings, rawValIdx, dataType, data)
                                        "split" -> splitName = readStringAttr(strings, rawValIdx, dataType, data)
                                        "isFeatureSplit" -> isFeatureSplit = (dataType == 0x12 && data != 0) ||
                                            readStringAttr(strings, rawValIdx, dataType, data).equals("true", ignoreCase = true)
                                    }
                                    "uses-sdk" -> when (attrName) {
                                        "minSdkVersion" -> minSdk = readIntAttr(strings, rawValIdx, dataType, data)
                                        "targetSdkVersion" -> targetSdk = readIntAttr(strings, rawValIdx, dataType, data)
                                    }
                                    "application" -> when (attrName) {
                                        "debuggable" -> isDebuggable = (dataType == 0x12 && data != 0) ||
                                            readStringAttr(strings, rawValIdx, dataType, data).equals("true", ignoreCase = true)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            buf.position(chunkStart + chunkSize)
        }

        val combinedVersionCode: Long? = when {
            versionCodeLow != null && versionCodeMajor != null ->
                ((versionCodeMajor.toLong() shl 32) or (versionCodeLow.toLong() and 0xFFFFFFFFL))
            versionCodeLow != null -> versionCodeLow.toLong() and 0xFFFFFFFFL
            else -> null
        }

        return ParsedManifestInfo(
            packageName = packageName,
            versionCode = combinedVersionCode,
            versionName = versionName,
            minSdkVersion = minSdk,
            targetSdkVersion = targetSdk,
            splitName = splitName?.takeIf { it.isNotBlank() },
            isFeatureSplit = isFeatureSplit,
            isDebuggable = isDebuggable
        )
    }

    private fun readStringAttr(
        strings: List<String>,
        rawValIdx: Int,
        dataType: Int,
        data: Int
    ): String? {
        if (dataType == TYPE_STRING && data in strings.indices) {
            return strings[data]
        }
        if (rawValIdx in strings.indices) {
            return strings[rawValIdx]
        }
        if (dataType == TYPE_INT_DEC || dataType == TYPE_INT_HEX) {
            return data.toString()
        }
        return null
    }

    private fun readIntAttr(
        strings: List<String>,
        rawValIdx: Int,
        dataType: Int,
        data: Int
    ): Int? {
        if (dataType == TYPE_INT_DEC || dataType == TYPE_INT_HEX) {
            return data
        }
        if (dataType == TYPE_STRING && data in strings.indices) {
            return strings[data].toIntOrNull()
        }
        if (rawValIdx in strings.indices) {
            return strings[rawValIdx].toIntOrNull()
        }
        return null
    }

    private fun parseStringPool(
        bytes: ByteArray,
        chunkStart: Int,
        headerSize: Int,
        chunkSize: Int
    ): List<String> {
        val buf = ByteBuffer.wrap(bytes, chunkStart, chunkSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(chunkStart + 8)
        val stringCount = buf.int
        val _styleCount = buf.int
        val flags = buf.int
        val stringsStart = buf.int
        val _stylesStart = buf.int

        val isUtf8 = (flags and FLAG_UTF8) != 0
        val offsetsStart = chunkStart + headerSize
        val poolDataStart = chunkStart + stringsStart
        val result = ArrayList<String>(stringCount.coerceAtLeast(0))

        for (i in 0 until stringCount) {
            val offsetPos = offsetsStart + i * 4
            if (offsetPos + 4 > chunkStart + chunkSize) break
            buf.position(offsetPos)
            val strOffset = buf.int
            val pos = poolDataStart + strOffset
            if (pos < poolDataStart || pos >= chunkStart + chunkSize) {
                result.add("")
                continue
            }
            val parsed = if (isUtf8) readUtf8String(bytes, pos, chunkStart + chunkSize)
            else readUtf16String(bytes, pos, chunkStart + chunkSize)
            result.add(parsed)
        }
        return result
    }

    private fun readUtf8String(bytes: ByteArray, start: Int, limit: Int): String {
        var idx = start
        // skip char length (1 or 2 bytes)
        if (idx >= limit) return ""
        val charLenFirst = bytes[idx++].toInt() and 0xFF
        if ((charLenFirst and 0x80) != 0 && idx < limit) idx++

        // read byte length (1 or 2 bytes)
        if (idx >= limit) return ""
        var byteLen = bytes[idx++].toInt() and 0xFF
        if ((byteLen and 0x80) != 0 && idx < limit) {
            val low = bytes[idx++].toInt() and 0xFF
            byteLen = ((byteLen and 0x7F) shl 8) or low
        }
        val safeLen = byteLen.coerceAtMost((limit - idx).coerceAtLeast(0))
        return String(bytes, idx, safeLen, StandardCharsets.UTF_8)
    }

    private fun readUtf16String(bytes: ByteArray, start: Int, limit: Int): String {
        if (start + 2 > limit) return ""
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(start)
        var charLen = buf.short.toInt() and 0xFFFF
        var strPos = start + 2
        if ((charLen and 0x8000) != 0 && strPos + 2 <= limit) {
            val low = buf.short.toInt() and 0xFFFF
            charLen = ((charLen and 0x7FFF) shl 16) or low
            strPos += 2
        }
        val byteLen = (charLen * 2).coerceAtMost((limit - strPos).coerceAtLeast(0))
        return String(bytes, strPos, byteLen, StandardCharsets.UTF_16LE)
    }
}
