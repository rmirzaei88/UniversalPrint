package com.universalprint.app

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

private const val XQX_PREAMBLE_SCAN_LIMIT = 64 * 1024

/**
 * foo2xqx-wrapper writes a variable-length PJL preamble before the XQX stream.
 * xqxdecode scans past those PJL records and then reads the ,XQX magic.
 * Therefore the magic is NOT required to be at byte zero or byte 9/13.
 */
internal fun isValidXqxDocumentHeader(data: ByteArray): Boolean {
    val magic = byteArrayOf(0x2c, 0x58, 0x51, 0x58) // ",XQX"
    if (data.size < magic.size + 8) return false

    fun readBigEndianUInt32(offset: Int): Long =
        ((data[offset].toLong() and 0xff) shl 24) or
        ((data[offset + 1].toLong() and 0xff) shl 16) or
        ((data[offset + 2].toLong() and 0xff) shl 8) or
        (data[offset + 3].toLong() and 0xff)

    val lastOffset = minOf(data.size - magic.size - 8, XQX_PREAMBLE_SCAN_LIMIT - magic.size - 8)
    for (offset in 0..lastOffset) {
        var matches = true
        for (i in magic.indices) {
            if (data[offset + i] != magic[i]) {
                matches = false
                break
            }
        }
        if (!matches) continue

        val chunkOffset = offset + magic.size
        val chunkType = readBigEndianUInt32(chunkOffset)
        val itemCount = readBigEndianUInt32(chunkOffset + 4)
        if (chunkType == 1L && itemCount == 7L) return true
    }
    return false
}

/** Android JNI bridge to the upstream OpenPrinting foo2xqx raster-to-XQX converter. */
class Foo2xqxEngine {
    external fun nativeConvert(inputPath: String, outputPath: String, width: Int, height: Int): Int

    fun convertPbmToXqx(input: File, output: File, width: Int, height: Int) {
        check(input.isFile && input.length() > 0L) { "فایل PBM معتبر نیست." }
        require(width > 0 && height > 0) { "ابعاد صفحه معتبر نیست." }
        output.parentFile?.mkdirs()
        val result = nativeConvert(input.absolutePath, output.absolutePath, width, height)
        check(result == 0 && output.isFile && output.length() > 32L) {
            "تبدیل PBM به XQX ناموفق بود (کد $result)."
        }

        // Inspect only the preamble; do not load a potentially huge raster job into RAM.
        val scanLength = minOf(output.length(), XQX_PREAMBLE_SCAN_LIMIT.toLong()).toInt()
        val header = ByteArray(scanLength)
        RandomAccessFile(output, "r").use { it.readFully(header) }
        if (!isValidXqxDocumentHeader(header)) {
            val magic = byteArrayOf(0x2c, 0x58, 0x51, 0x58)
            val offsets = mutableListOf<Int>()
            for (i in 0..(header.size - magic.size).coerceAtLeast(-1)) {
                if (i < 0) break
                if (header[i] == magic[0] && header[i + 1] == magic[1] &&
                    header[i + 2] == magic[2] && header[i + 3] == magic[3]) {
                    offsets += i
                }
            }
            fun u32(at: Int): Long =
                ((header[at].toLong() and 0xff) shl 24) or
                ((header[at + 1].toLong() and 0xff) shl 16) or
                ((header[at + 2].toLong() and 0xff) shl 8) or
                (header[at + 3].toLong() and 0xff)
            val parsed = offsets.map { at ->
                if (at + 12 <= header.size) {
                    "offset=$at,type=${u32(at + 4)},items=${u32(at + 8)}"
                } else "offset=$at,truncated"
            }
            val prefix = header.take(32).joinToString(" ") { "%02X".format(it.toInt() and 0xff) }
            throw IOException(
                "XQX خروجی نامعتبر: size=${output.length()}B; " +
                    "magic=${if (offsets.isEmpty()) "missing" else parsed.joinToString("|")}; " +
                    "prefix32=$prefix"
            )
        }
    }

    companion object {
        init { System.loadLibrary("foo2xqx") }
    }
}
