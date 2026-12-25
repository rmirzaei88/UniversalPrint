package com.universalprint.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Hp1005FirmwareFormatTest {
    @Test
    fun acceptsCorrectArm2HpdlEnvelopeAndRejectsChecksumDamage() {
        val bytes = makeValidDownload()
        val file = File.createTempFile("hp1005-valid-", ".dl")
        try {
            file.writeBytes(bytes)
            assertTrue(Hp1005FirmwareFormat.isValidDownload(file))
            bytes[bytes.lastIndex - 1] = (bytes[bytes.lastIndex - 1].toInt() xor 0x01).toByte()
            file.writeBytes(bytes)
            assertFalse(Hp1005FirmwareFormat.isValidDownload(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejectsWrongEnvelopeAndWrongSize() {
        val file = File.createTempFile("hp1005-invalid-", ".dl")
        try {
            file.writeBytes(ByteArray(Hp1005FirmwareFormat.DOWNLOAD_BYTES.toInt()))
            assertFalse(Hp1005FirmwareFormat.isValidDownload(file))
            file.writeBytes(makeValidDownload().copyOf(Hp1005FirmwareFormat.DOWNLOAD_BYTES.toInt() - 1))
            assertFalse(Hp1005FirmwareFormat.isValidDownload(file))
        } finally {
            file.delete()
        }
    }

    private fun makeValidDownload(): ByteArray {
        val image = ByteArray(Hp1005FirmwareFormat.IMAGE_BYTES.toInt())
        image[0] = 0x7f
        image[1] = 'E'.code.toByte()
        image[2] = 'L'.code.toByte()
        image[3] = 'F'.code.toByte()
        val out = ByteArray(Hp1005FirmwareFormat.DOWNLOAD_BYTES.toInt())
        out[0] = 0xbe.toByte(); out[1] = 0xef.toByte()
        "ABCDEFGH".toByteArray().copyInto(out, 2)
        putU32(out, 10, Hp1005FirmwareFormat.IMAGE_BYTES + 16)
        out[17] = 0xc0.toByte(); out[18] = 0xde.toByte()
        "ABCDEFGH".toByteArray().copyInto(out, 19)
        image.copyInto(out, 29)
        val trailer = out.size - 4
        out[trailer] = 0xff.toByte(); out[trailer + 1] = 0xff.toByte()
        var sum = 0L
        var i = 17
        while (i < trailer) {
            sum += (out[i].toInt() and 0xff).toLong()
            sum += ((out[i + 1].toInt() and 0xff).toLong() shl 8)
            i += 2
        }
        while (sum ushr 16 != 0L) sum = (sum and 0xffffL) + (sum ushr 16)
        val check = sum.inv() and 0xffffL
        out[trailer + 2] = check.toByte()
        out[trailer + 3] = (check ushr 8).toByte()
        return out
    }

    private fun putU32(out: ByteArray, offset: Int, value: Long) {
        out[offset] = (value ushr 24).toByte()
        out[offset + 1] = (value ushr 16).toByte()
        out[offset + 2] = (value ushr 8).toByte()
        out[offset + 3] = value.toByte()
    }
}
