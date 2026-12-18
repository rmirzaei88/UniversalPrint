package com.universalprint.app

import java.io.File
import java.io.FileInputStream

/**
 * JNI bridge to the OpenPrinting foo2zjs converter.
 * HP LaserJet 1020 parameters are fixed here: -P -z1 -L0, 600 dpi.
 */
class Foo2zjsEngine {
    external fun nativeConvert(inputPath: String, outputPath: String, width: Int, height: Int): Int

    fun convertPbmToZj(input: File, output: File, width: Int, height: Int) {
        check(input.isFile && input.length() > 0L) { "فایل PBM معتبر نیست." }
        check(width > 0 && height > 0) { "ابعاد صفحه معتبر نیست." }
        output.parentFile?.mkdirs()
        val result = nativeConvert(input.absolutePath, output.absolutePath, width, height)
        check(result == 0 && output.isFile && output.length() >= ZJ_HEADER.size) {
            "تبدیل PBM به ZjStream ناموفق بود (کد $result)."
        }
        val header = ByteArray(ZJ_HEADER.size)
        FileInputStream(output).use { stream ->
            var offset = 0
            while (offset < header.size) {
                val count = stream.read(header, offset, header.size - offset)
                check(count > 0) { "سرآیند خروجی ZjStream ناقص است." }
                offset += count
            }
        }
        check(header.contentEquals(ZJ_HEADER)) {
            "خروجی موتور سرآیند معتبر ZjStream (JZJZ) ندارد."
        }
    }

    companion object {
        private val ZJ_HEADER = byteArrayOf('J'.code.toByte(), 'Z'.code.toByte(), 'J'.code.toByte(), 'Z'.code.toByte())
        init {
            System.loadLibrary("foo2zjs")
        }
    }
}
