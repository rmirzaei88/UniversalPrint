package com.universalprint.app

import java.io.File

/** Android JNI bridge for the upstream OpenPrinting foo2xqx raster-to-XQX converter. */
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

        // foo2xqx writes XQX chunks, not the ASCII string ",XQX".
        // The first 8 bytes are two big-endian DWORDs: chunk type and item count.
        val header = ByteArray(8)
        val count = output.inputStream().use { it.read(header) }
        fun readBigEndianInt(offset: Int): Long =
            ((header[offset].toLong() and 0xff) shl 24) or
            ((header[offset + 1].toLong() and 0xff) shl 16) or
            ((header[offset + 2].toLong() and 0xff) shl 8) or
            (header[offset + 3].toLong() and 0xff)

        val chunkType = if (count == 8) readBigEndianInt(0) else -1L
        val itemCount = if (count == 8) readBigEndianInt(4) else -1L
        check(chunkType == 1L && itemCount in 1L..64L) {
            "ساختار سرآیند XQX معتبر نیست."
        }
    }

    companion object {
        init { System.loadLibrary("foo2xqx") }
    }
}
