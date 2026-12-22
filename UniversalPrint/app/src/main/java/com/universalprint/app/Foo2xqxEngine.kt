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
        // P1006's standard foo2xqx mode is 1200x600 dpi. Build branch verification. The app raster is
        // generated at 600x600, so expand each source pixel horizontally once
        // before encoding. This preserves physical page size and avoids telling
        // the encoder that a 600-dpi row is a 1200-dpi row.
        val encoderInput = File(output.parentFile ?: input.parentFile, "${output.nameWithoutExtension}-1200x600.pbm")
        try {
            expandPbmHorizontally(input, encoderInput, width, height)
            val result = nativeConvert(encoderInput.absolutePath, output.absolutePath, width * 2, height)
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
        } finally {
            encoderInput.delete()
        }
    }

    private fun expandPbmHorizontally(input: File, output: File, width: Int, height: Int) {
        input.inputStream().buffered().use { source ->
            fun readHeaderLine(): String {
                val line = StringBuilder()
                while (true) {
                    val value = source.read()
                    if (value < 0) throw IOException("سرآیند PBM ناقص است.")
                    if (value == 10) break
                    if (value != 13) line.append(value.toChar())
                }
                return line.toString()
            }
            if (readHeaderLine() != "P4") throw IOException("فرمت ورودی PBM از نوع P4 نیست.")
            val dimensions = readHeaderLine().trim().split(Regex("\\s+"))
            if (dimensions.size != 2 || dimensions[0].toIntOrNull() != width ||
                dimensions[1].toIntOrNull() != height) {
                throw IOException("ابعاد سرآیند PBM با ابعاد صفحه مطابقت ندارد.")
            }
            val sourceStride = (width + 7) / 8
            val targetWidth = width * 2
            val targetStride = (targetWidth + 7) / 8
            val sourceRow = ByteArray(sourceStride)
            val targetRow = ByteArray(targetStride)
            output.outputStream().buffered().use { target ->
                target.write("P4\n$targetWidth $height\n".toByteArray(Charsets.US_ASCII))
                repeat(height) {
                    var offset = 0
                    while (offset < sourceStride) {
                        val count = source.read(sourceRow, offset, sourceStride - offset)
                        if (count < 0) throw IOException("داده تصویری PBM ناقص است.")
                        offset += count
                    }
                    java.util.Arrays.fill(targetRow, 0)
                    for (x in 0 until width) {
                        if ((sourceRow[x / 8].toInt() and (0x80 shr (x % 8))) != 0) {
                            val first = x * 2
                            targetRow[first / 8] =
                                (targetRow[first / 8].toInt() or (0x80 shr (first % 8))).toByte()
                            val second = first + 1
                            targetRow[second / 8] =
                                (targetRow[second / 8].toInt() or (0x80 shr (second % 8))).toByte()
                        }
                    }
                    target.write(targetRow)
                }
            }
        }
    }

    companion object {
        init { System.loadLibrary("foo2xqx") }
    }
}
