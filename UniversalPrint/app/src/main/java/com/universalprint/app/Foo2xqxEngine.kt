package com.universalprint.app

import java.io.File

/**
 * Validates the actual document preamble emitted by OpenPrinting foo2xqx:
 * PJL UEL + ",XQX" + XQX_START_DOC chunk header.
 *
 * The PJL prefix is 9 bytes and the XQX signature is 4 bytes, so the first
 * chunk header starts at byte offset 13 (not at the beginning of the file).
 */
internal fun isValidXqxDocumentHeader(data: ByteArray): Boolean {
    val pjlAndXqx = byteArrayOf(
        0x1b, 0x25, 0x2d, 0x31, 0x32, 0x33, 0x34, 0x35, 0x58,
        0x2c, 0x58, 0x51, 0x58
    )
    val chunkOffset = pjlAndXqx.size
    if (data.size < chunkOffset + 8) return false
    if (!data.copyOfRange(0, chunkOffset).contentEquals(pjlAndXqx)) return false

    fun readBigEndianUInt32(offset: Int): Long =
        ((data[offset].toLong() and 0xff) shl 24) or
        ((data[offset + 1].toLong() and 0xff) shl 16) or
        ((data[offset + 2].toLong() and 0xff) shl 8) or
        (data[offset + 3].toLong() and 0xff)

    val chunkType = readBigEndianUInt32(chunkOffset)
    val itemCount = readBigEndianUInt32(chunkOffset + 4)

    // xqx.h: XQX_START_DOC = 1; foo2xqx start_doc() writes 7 items.
    return chunkType == 1L && itemCount == 7L
}

/** Android JNI bridge to the upstream OpenPrinting foo2xqx converter. */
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

        val header = output.inputStream().use { it.readBytes().copyOfRange(0, minOf(output.length(), 64L).toInt()) }
        check(isValidXqxDocumentHeader(header)) {
            "ساختار سرآیند XQX معتبر نیست."
        }
    }

    companion object {
        init { System.loadLibrary("foo2xqx") }
    }
}
