package com.universalprint.app

import java.io.File
import java.security.MessageDigest

/** Verified source and HPDL envelope rules for the classic HP LaserJet 1005 (03F0:1317). */
internal object Hp1005FirmwareFormat {
    const val IMAGE_BYTES = 116892L
    const val IMAGE_SHA256 = "638b9ad4a2cf6888208926ef7c7de073da8ba4cded25d31000a585c4526a9ca1"
    const val DOWNLOAD_BYTES = 116925L
    private val imageMagic = byteArrayOf(0x7f, 0x45, 0x4c, 0x46)
    private val fileMagic = byteArrayOf(0xbe.toByte(), 0xef.toByte())
    private val sectionMagic = byteArrayOf(0xc0.toByte(), 0xde.toByte())
    private val marker = "ABCDEFGH".toByteArray(Charsets.US_ASCII)

    fun isVerifiedImage(file: File): Boolean {
        if (!file.isFile || file.length() != IMAGE_BYTES) return false
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
        if (!bytes.copyOfRange(0, 4).contentEquals(imageMagic)) return false
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        return digest == IMAGE_SHA256
    }

    /** Validate the exact ARM2HPDL envelope emitted by OpenPrinting arm2hpdl. */
    fun isValidDownload(file: File): Boolean {
        if (!file.isFile || file.length() != DOWNLOAD_BYTES) return false
        val b = runCatching { file.readBytes() }.getOrNull() ?: return false
        if (b.size != DOWNLOAD_BYTES.toInt()) return false
        if (!b.copyOfRange(0, 2).contentEquals(fileMagic)) return false
        if (!b.copyOfRange(2, 10).contentEquals(marker)) return false
        if (readU32(b, 10) != IMAGE_BYTES + 16L) return false
        if (b[14] != 0.toByte() || b[15] != 0.toByte() || b[16] != 0.toByte()) return false
        if (!b.copyOfRange(17, 19).contentEquals(sectionMagic)) return false
        if (!b.copyOfRange(19, 27).contentEquals(marker)) return false
        if (b[27] != 0.toByte() || b[28] != 0.toByte()) return false
        if (!b.copyOfRange(29, 33).contentEquals(imageMagic)) return false
        val trailer = b.size - 4
        if (b[trailer] != 0xff.toByte() || b[trailer + 1] != 0xff.toByte()) return false
        var check = 0L
        var i = 17
        while (i < trailer) {
            check += (b[i].toInt() and 0xff).toLong()
            check += ((b[i + 1].toInt() and 0xff).toLong() shl 8)
            i += 2
        }
        while (check ushr 16 != 0L) check = (check and 0xffffL) + (check ushr 16)
        val expected = check.inv() and 0xffffL
        val actual = (b[trailer + 2].toInt() and 0xff).toLong() or
            (((b[trailer + 3].toInt() and 0xff).toLong()) shl 8)
        return actual == expected
    }

    private fun readU32(b: ByteArray, offset: Int): Long =
        ((b[offset].toLong() and 0xff) shl 24) or
            ((b[offset + 1].toLong() and 0xff) shl 16) or
            ((b[offset + 2].toLong() and 0xff) shl 8) or
            (b[offset + 3].toLong() and 0xff)
}

/** Converts the original HP ELF image into the .dl envelope required by the printer. */
internal object Hp1005FirmwareConverter {
    external fun nativeConvert(inputPath: String, outputPath: String): Int

    fun convert(image: File, output: File) {
        require(Hp1005FirmwareFormat.isVerifiedImage(image)) {
            "فایل اصلی HP 1005 از نظر اندازه یا SHA-256 معتبر نیست."
        }
        output.parentFile?.let { if (!it.exists() && !it.mkdirs()) error("ساخت پوشه موقت ناموفق بود.") }
        if (output.exists() && !output.delete()) error("حذف فایل موقت قبلی ناموفق بود.")
        val result = nativeConvert(image.absolutePath, output.absolutePath)
        check(result == 0 && Hp1005FirmwareFormat.isValidDownload(output)) {
            output.delete()
            "تبدیل Firmware اصلی HP 1005 به قالب HPDL ناموفق بود (کد $result)."
        }
    }

    init {
        System.loadLibrary("foo2zjs")
    }
}
