package com.universalprint.app

import java.io.File

internal fun isSupportedFoo2zjsModelOption(value: String): Boolean =
    value in setOf("-z0", "-z1", "-z2", "-z3")

/**
 * JNI bridge to the OpenPrinting foo2zjs converter.
 * Uses only validated model options supplied by the remote printer profile. HP 1020 keeps -z1.
 */
class Foo2zjsEngine {
    external fun nativeConvert(inputPath: String, outputPath: String, width: Int, height: Int, modelOption: String): Int

    fun convertPbmToZj(input: File, output: File, width: Int, height: Int, modelOption: String = "-z1") {
        require(isSupportedFoo2zjsModelOption(modelOption)) { "تنظیم موتور چاپ مجاز نیست." }
        check(input.isFile && input.length() > 0L) { "فایل PBM معتبر نیست." }
        check(width > 0 && height > 0) { "ابعاد صفحه معتبر نیست." }
        output.parentFile?.mkdirs()
        val result = nativeConvert(input.absolutePath, output.absolutePath, width, height, modelOption)
        check(result == 0 && output.isFile && output.length() >= 20L) {
            "تبدیل PBM به ZjStream ناموفق بود (کد $result)."
        }
        check(ZjStreamValidator.validate(output)) {
            "ساختار خروجی ZjStream ناقص یا ناسازگار است؛ برای جلوگیری از ارسال دادهٔ خراب به چاپگر، چاپ متوقف شد."
        }
    }

    companion object {
        init {
            System.loadLibrary("foo2zjs")
        }
    }
}
