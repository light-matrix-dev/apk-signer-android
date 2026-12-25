package com.example

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Builds valid minimal Android APK files with authentic binary XML (AXML) AndroidManifest.xml
 * for deterministic automated signing, verification, and compatibility tests.
 */
object TestApkFactory {

    fun createUnsignedApk(
        targetFile: File,
        packageName: String = "com.test.lightsign.sample",
        versionCode: Int = 1,
        versionName: String = "1.0.0",
        minSdkVersion: Int = 24,
        targetSdkVersion: Int = 35
    ): File {
        val manifestBytes = buildBinaryManifest(
            packageName = packageName,
            versionCode = versionCode,
            versionName = versionName,
            minSdkVersion = minSdkVersion,
            targetSdkVersion = targetSdkVersion
        )
        // Minimal valid DEX header ("dex\n035\u0000" + padded bytes)
        val dexBytes = ByteArray(112).apply {
            "dex\n035\u0000".toByteArray(StandardCharsets.US_ASCII).copyInto(this, 0)
        }
        targetFile.parentFile?.mkdirs()
        ZipOutputStream(targetFile.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(manifestBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(dexBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("assets/info.txt"))
            zos.write("LIGHT_SIGN_TEST_PAYLOAD_$packageName:$versionCode".toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
        }
        return targetFile
    }

    /**
     * Generates a compliant Android Binary XML (AXML) AndroidManifest.xml chunk sequence.
     */
    fun buildBinaryManifest(
        packageName: String,
        versionCode: Int,
        versionName: String,
        minSdkVersion: Int,
        targetSdkVersion: Int
    ): ByteArray {
        val strings = listOf(
            "manifest",          // 0
            "uses-sdk",          // 1
            "application",       // 2
            "package",           // 3
            "versionCode",       // 4
            "versionName",       // 5
            "minSdkVersion",     // 6
            "targetSdkVersion",  // 7
            "http://schemas.android.com/apk/res/android", // 8
            packageName,         // 9
            versionName          // 10
        )

        val stringPoolChunk = buildUtf16StringPool(strings)
        val manifestStart = buildStartElement(
            tagNameIdx = 0,
            attributes = listOf(
                AttrSpec(nsIdx = -1, nameIdx = 3, rawValIdx = 9, dataType = 0x03, data = 9),
                AttrSpec(nsIdx = 8, nameIdx = 4, rawValIdx = -1, dataType = 0x10, data = versionCode),
                AttrSpec(nsIdx = 8, nameIdx = 5, rawValIdx = 10, dataType = 0x03, data = 10)
            )
        )
        val usesSdkStart = buildStartElement(
            tagNameIdx = 1,
            attributes = listOf(
                AttrSpec(nsIdx = 8, nameIdx = 6, rawValIdx = -1, dataType = 0x10, data = minSdkVersion),
                AttrSpec(nsIdx = 8, nameIdx = 7, rawValIdx = -1, dataType = 0x10, data = targetSdkVersion)
            )
        )
        val usesSdkEnd = buildEndElement(tagNameIdx = 1)
        val appStart = buildStartElement(tagNameIdx = 2, attributes = emptyList())
        val appEnd = buildEndElement(tagNameIdx = 2)
        val manifestEnd = buildEndElement(tagNameIdx = 0)

        val bodySize = stringPoolChunk.size +
            manifestStart.size + usesSdkStart.size + usesSdkEnd.size +
            appStart.size + appEnd.size + manifestEnd.size
        val totalSize = 8 + bodySize

        val out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        out.putShort(0x0003.toShort()) // CHUNK_AXML_FILE
        out.putShort(8.toShort())
        out.putInt(totalSize)
        out.put(stringPoolChunk)
        out.put(manifestStart)
        out.put(usesSdkStart)
        out.put(usesSdkEnd)
        out.put(appStart)
        out.put(appEnd)
        out.put(manifestEnd)
        return out.array()
    }

    private data class AttrSpec(
        val nsIdx: Int,
        val nameIdx: Int,
        val rawValIdx: Int,
        val dataType: Int,
        val data: Int
    )

    private fun buildUtf16StringPool(strings: List<String>): ByteArray {
        val headerSize = 28
        val offsetsSize = strings.size * 4
        val dataStream = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)

        strings.forEachIndexed { idx, s ->
            offsets[idx] = dataStream.size()
            val lenBuf = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN)
            lenBuf.putShort(s.length.toShort())
            dataStream.write(lenBuf.array())
            dataStream.write(s.toByteArray(StandardCharsets.UTF_16LE))
            dataStream.write(byteArrayOf(0, 0))
        }
        while (dataStream.size() % 4 != 0) {
            dataStream.write(0)
        }
        val stringsBytes = dataStream.toByteArray()
        val stringsStart = headerSize + offsetsSize
        val chunkSize = stringsStart + stringsBytes.size

        val buf = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(0x0001.toShort()) // CHUNK_STRING_POOL
        buf.putShort(headerSize.toShort())
        buf.putInt(chunkSize)
        buf.putInt(strings.size)
        buf.putInt(0) // styleCount
        buf.putInt(0) // UTF-16 flags
        buf.putInt(stringsStart)
        buf.putInt(0) // stylesStart
        offsets.forEach { buf.putInt(it) }
        buf.put(stringsBytes)
        return buf.array()
    }

    private fun buildStartElement(tagNameIdx: Int, attributes: List<AttrSpec>): ByteArray {
        val attrSize = 20
        val chunkSize = 36 + attributes.size * attrSize
        val buf = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(0x0102.toShort()) // CHUNK_XML_START_ELEMENT
        buf.putShort(16.toShort())
        buf.putInt(chunkSize)
        buf.putInt(1) // lineNumber
        buf.putInt(-1) // comment
        buf.putInt(-1) // ns
        buf.putInt(tagNameIdx)
        buf.putShort(20.toShort()) // attributeStart relative to Ext (+16 -> 36)
        buf.putShort(attrSize.toShort())
        buf.putShort(attributes.size.toShort())
        buf.putShort(0.toShort()) // idIndex
        buf.putShort(0.toShort()) // classIndex
        buf.putShort(0.toShort()) // styleIndex

        for (attr in attributes) {
            buf.putInt(attr.nsIdx)
            buf.putInt(attr.nameIdx)
            buf.putInt(attr.rawValIdx)
            buf.putShort(8.toShort())
            buf.put(0.toByte())
            buf.put(attr.dataType.toByte())
            buf.putInt(attr.data)
        }
        return buf.array()
    }

    private fun buildEndElement(tagNameIdx: Int): ByteArray {
        val chunkSize = 24
        val buf = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(0x0103.toShort())
        buf.putShort(16.toShort())
        buf.putInt(chunkSize)
        buf.putInt(1)
        buf.putInt(-1)
        buf.putInt(-1)
        buf.putInt(tagNameIdx)
        return buf.array()
    }
}
