package com.universalprint.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class ZjStreamValidatorTest {
    @Test
    fun acceptsCompleteMonochromeDocumentWithPjlPrefix() {
        assertTrue(ZjStreamValidator.validateBytes(validStream()))
    }

    @Test
    fun rejectsMissingMagic() {
        val bytes = validStream()
        bytes[bytes.indexOf('J'.code.toByte())] = 0
        assertFalse(ZjStreamValidator.validateBytes(bytes))
    }

    @Test
    fun rejectsTruncatedRecord() {
        val bytes = validStream().copyOf(validStream().size - 3)
        assertFalse(ZjStreamValidator.validateBytes(bytes))
    }

    @Test
    fun rejectsBidWithoutBih() {
        val stream = ByteArrayOutputStream()
        stream.write("JZJZ".toByteArray(Charsets.US_ASCII))
        stream.write(record(0, 0, byteArrayOf()))
        stream.write(record(2, 0, byteArrayOf()))
        stream.write(record(5, 0, byteArrayOf(1, 2, 3, 4)))
        assertFalse(ZjStreamValidator.validateBytes(stream.toByteArray()))
    }

    private fun validStream(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("%!PS-Adobe-3.0\n".toByteArray(Charsets.US_ASCII))
        out.write("JZJZ".toByteArray(Charsets.US_ASCII))
        out.write(record(0, 0, byteArrayOf()))
        out.write(record(2, 0, byteArrayOf()))
        val bih = ByteArray(20)
        putU32(bih, 4, 5100)
        putU32(bih, 8, 6600)
        out.write(record(4, 0, bih))
        out.write(record(5, 0, byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)))
        out.write(record(6, 0, byteArrayOf()))
        out.write(record(3, 0, byteArrayOf()))
        out.write(record(1, 0, byteArrayOf()))
        return out.toByteArray()
    }

    private fun record(type: Int, items: Int, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        writeU32(out, 16 + payload.size)
        writeU32(out, type)
        writeU32(out, items)
        out.write(byteArrayOf(0, 0, 0x5a, 0x5a))
        out.write(payload)
        return out.toByteArray()
    }

    private fun writeU32(out: ByteArrayOutputStream, value: Int) {
        out.write(byteArrayOf(
            (value ushr 24).toByte(), (value ushr 16).toByte(),
            (value ushr 8).toByte(), value.toByte()
        ))
    }

    private fun putU32(data: ByteArray, offset: Int, value: Int) {
        data[offset] = (value ushr 24).toByte()
        data[offset + 1] = (value ushr 16).toByte()
        data[offset + 2] = (value ushr 8).toByte()
        data[offset + 3] = value.toByte()
    }
}
