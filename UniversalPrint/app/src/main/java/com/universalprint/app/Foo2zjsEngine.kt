package com.universalprint.app

import java.io.File
import java.io.FileInputStream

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
        check(result == 0 && output.isFile && output.length() >= ZJ_HEADER.size) {
            "تبدیل PBM به ZjStream ناموفق بود (کد $result)."
        }
        // HP 1020 streams begin with a PJL job preamble. foo2zjs writes
        // the four-byte ZjStream magic only after that preamble, not at byte 0.
        // Match zjsdecode behavior: skip the PJL prefix and locate JZJZ near start.
        val prefix = ByteArray(4096)
        val prefixLength = FileInputStream(output).use { stream ->
            var offset = 0
            while (offset < prefix.size) {
                val count = stream.read(prefix, offset, prefix.size - offset)
                if (count < 0) break
                offset += count
            }
            offset
        }
        val magicOffset = (0..(prefixLength - ZJ_HEADER.size).coerceAtLeast(-1))
            .firstOrNull { offset ->
                prefix[offset] == ZJ_HEADER[0] &&
                    prefix[offset + 1] == ZJ_HEADER[1] &&
                    prefix[offset + 2] == ZJ_HEADER[2] &&
                    prefix[offset + 3] == ZJ_HEADER[3]
            }
        check(magicOffset != null) {
            val sample = prefix.take(minOf(prefixLength, 24)).joinToString(" ") { "%02X".format(it) }
            "امضای ZjStream در ابتدای خروجی پیدا نشد؛ کد موتور: $result، بایت‌های اول: $sample"
        }
    }

    companion object {
        private val ZJ_HEADER = byteArrayOf('J'.code.toByte(), 'Z'.code.toByte(), 'J'.code.toByte(), 'Z'.code.toByte())
        init {
            System.loadLibrary("foo2zjs")
        }
    }
}
