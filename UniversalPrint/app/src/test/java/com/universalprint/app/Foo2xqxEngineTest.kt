package com.universalprint.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Foo2xqxEngineTest {
    private val prefix = byteArrayOf(
        0x1b, 0x25, 0x2d, 0x31, 0x32, 0x33, 0x34, 0x35, 0x58,
        0x2c, 0x58, 0x51, 0x58
    )

    private fun documentHeader(chunkType: Int = 1, itemCount: Int = 7): ByteArray {
        val bytes = prefix + ByteArray(8)
        fun putBigEndian(offset: Int, value: Int) {
            bytes[offset] = (value ushr 24).toByte()
            bytes[offset + 1] = (value ushr 16).toByte()
            bytes[offset + 2] = (value ushr 8).toByte()
            bytes[offset + 3] = value.toByte()
        }
        putBigEndian(prefix.size, chunkType)
        putBigEndian(prefix.size + 4, itemCount)
        return bytes
    }

    @Test fun acceptsRealFoo2xqxPjlAndStartDocHeader() {
        assertTrue(isValidXqxDocumentHeader(documentHeader()))
    }

    @Test fun rejectsOldAssumptionThatXqxStartsAtByteZero() {
        val oldStyle = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x07)
        assertFalse(isValidXqxDocumentHeader(oldStyle))
    }

    @Test fun rejectsWrongChunkType() {
        assertFalse(isValidXqxDocumentHeader(documentHeader(chunkType = 3)))
    }

    @Test fun rejectsWrongStartDocItemCount() {
        assertFalse(isValidXqxDocumentHeader(documentHeader(itemCount = 6)))
    }

    @Test fun rejectsTruncatedHeader() {
        assertFalse(isValidXqxDocumentHeader(prefix + byteArrayOf(0, 0, 0, 1)))
    }

    @Test fun rejectsWrongPjlOrXqxSignature() {
        val invalid = documentHeader()
        invalid[9] = 0x00
        assertFalse(isValidXqxDocumentHeader(invalid))
    }
}
