package com.htmltoapk.builder.apk

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Patches strings in Android Binary XML (AXML) StringPool chunk while preserving
 * all XML nodes, attributes, and resource IDs. Replaces both exact matches and
 * package-prefixed strings (such as androidx.startup.InitializationProvider authorities).
 */
object AxmlPatcher {

    private const val CHUNK_STRING_POOL = 0x0001
    private const val FLAG_UTF8 = 0x100

    fun patch(axmlBytes: ByteArray, replacements: Map<String, String>): ByteArray {
        val buf = ByteBuffer.wrap(axmlBytes).order(ByteOrder.LITTLE_ENDIAN)
        val fileType = buf.short.toInt() and 0xFFFF
        val fileHeaderSize = buf.short.toInt() and 0xFFFF
        buf.int // original file size

        if (fileType != 0x0003) return axmlBytes

        val poolStart = fileHeaderSize
        buf.position(poolStart)
        val chunkType = buf.short.toInt() and 0xFFFF
        val chunkHeaderSize = buf.short.toInt() and 0xFFFF
        val chunkSize = buf.int

        if (chunkType != CHUNK_STRING_POOL) return axmlBytes

        val stringCount = buf.int
        val styleCount = buf.int
        val flags = buf.int
        val stringsStart = buf.int
        val stylesStart = buf.int
        val isUtf8 = (flags and FLAG_UTF8) != 0

        val stringOffsets = IntArray(stringCount) { buf.int }
        val styleOffsets = IntArray(styleCount) { buf.int }

        val stringsAbsStart = poolStart + stringsStart
        val strings = ArrayList<String>(stringCount)

        for (i in 0 until stringCount) {
            val pos = stringsAbsStart + stringOffsets[i]
            strings.add(readStringAt(axmlBytes, pos, isUtf8))
        }

        for (i in strings.indices) {
            var value = strings[i]
            for ((oldStr, newStr) in replacements) {
                if (value == oldStr) {
                    value = newStr
                } else if (value.contains(oldStr)) {
                    value = value.replace(oldStr, newStr)
                }
            }
            strings[i] = value
        }

        val stylesBytes: ByteArray = if (styleCount > 0 && stylesStart > 0) {
            val stylesAbsStart = poolStart + stylesStart
            val stylesEnd = poolStart + chunkSize
            axmlBytes.copyOfRange(stylesAbsStart, stylesEnd)
        } else {
            ByteArray(0)
        }

        val encodedStrings = ByteArrayOutputStream()
        val newStringOffsets = IntArray(stringCount)
        for (i in 0 until stringCount) {
            newStringOffsets[i] = encodedStrings.size()
            writeString(encodedStrings, strings[i], isUtf8)
        }
        while (encodedStrings.size() % 4 != 0) {
            encodedStrings.write(0)
        }

        val newStringsStart = chunkHeaderSize + stringCount * 4 + styleCount * 4
        val newStylesStart = if (styleCount > 0) newStringsStart + encodedStrings.size() else 0
        val rawPoolSize = newStringsStart + encodedStrings.size() + stylesBytes.size
        val paddedPoolSize = (rawPoolSize + 3) and -4

        val newPool = ByteBuffer.allocate(paddedPoolSize).order(ByteOrder.LITTLE_ENDIAN)
        newPool.putShort(CHUNK_STRING_POOL.toShort())
        newPool.putShort(chunkHeaderSize.toShort())
        newPool.putInt(paddedPoolSize)
        newPool.putInt(stringCount)
        newPool.putInt(styleCount)
        newPool.putInt(flags)
        newPool.putInt(newStringsStart)
        newPool.putInt(newStylesStart)
        newStringOffsets.forEach { newPool.putInt(it) }
        styleOffsets.forEach { newPool.putInt(it) }
        newPool.put(encodedStrings.toByteArray())
        if (stylesBytes.isNotEmpty()) {
            newPool.put(stylesBytes)
        }

        val restStart = poolStart + chunkSize
        val restBytes = axmlBytes.copyOfRange(restStart, axmlBytes.size)
        val totalSize = fileHeaderSize + paddedPoolSize + restBytes.size

        val out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        out.put(axmlBytes, 0, fileHeaderSize)
        out.putInt(4, totalSize)
        out.position(fileHeaderSize)
        out.put(newPool.array())
        out.put(restBytes)
        return out.array()
    }

    private fun readStringAt(data: ByteArray, offset: Int, isUtf8: Boolean): String {
        var p = offset
        if (isUtf8) {
            val u16 = data[p].toInt() and 0xFF
            p += if ((u16 and 0x80) != 0) 2 else 1
            val b1 = data[p].toInt() and 0xFF
            val utf8Len = if ((b1 and 0x80) != 0) {
                val b2 = data[p + 1].toInt() and 0xFF
                p += 2
                ((b1 and 0x7F) shl 8) or b2
            } else {
                p += 1
                b1
            }
            return String(data, p, utf8Len, StandardCharsets.UTF_8)
        } else {
            val l1 = (data[p].toInt() and 0xFF) or ((data[p + 1].toInt() and 0xFF) shl 8)
            val charLen = if ((l1 and 0x8000) != 0) {
                val l2 = (data[p + 2].toInt() and 0xFF) or ((data[p + 3].toInt() and 0xFF) shl 8)
                p += 4
                ((l1 and 0x7FFF) shl 16) or l2
            } else {
                p += 2
                l1
            }
            return String(data, p, charLen * 2, StandardCharsets.UTF_16LE)
        }
    }

    private fun writeString(out: ByteArrayOutputStream, value: String, isUtf8: Boolean) {
        if (isUtf8) {
            val utf8Bytes = value.toByteArray(StandardCharsets.UTF_8)
            writeVarInt8(out, value.length)
            writeVarInt8(out, utf8Bytes.size)
            out.write(utf8Bytes)
            out.write(0)
        } else {
            val utf16Bytes = value.toByteArray(StandardCharsets.UTF_16LE)
            writeVarInt16(out, value.length)
            out.write(utf16Bytes)
            out.write(0)
            out.write(0)
        }
    }

    private fun writeVarInt8(out: ByteArrayOutputStream, len: Int) {
        if (len >= 0x80) {
            out.write(((len shr 8) and 0x7F) or 0x80)
            out.write(len and 0xFF)
        } else {
            out.write(len)
        }
    }

    private fun writeVarInt16(out: ByteArrayOutputStream, len: Int) {
        if (len >= 0x8000) {
            val high = ((len shr 16) and 0x7FFF) or 0x8000
            out.write(high and 0xFF)
            out.write((high shr 8) and 0xFF)
            out.write(len and 0xFF)
            out.write((len shr 8) and 0xFF)
        } else {
            out.write(len and 0xFF)
            out.write((len shr 8) and 0xFF)
        }
    }
}
