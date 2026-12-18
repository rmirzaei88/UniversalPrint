package com.universalprint.app

import java.io.File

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
        check(result == 0 && output.isFile && output.length() > 0L) {
            "تبدیل PBM به ZjStream ناموفق بود (کد $result)."
        }
    }

    companion object {
        init {
            System.loadLibrary("foo2zjs")
        }
    }
}
