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
        val header = ByteArray(4)
        val count = output.inputStream().use { it.read(header) }
        check(count == 4 && header.contentEquals(byteArrayOf(0x2c, 0x58, 0x51, 0x58))) {
            "سرآیند XQX معتبر نیست."
        }
    }

    companion object {
        init { System.loadLibrary("foo2xqx") }
    }
}
