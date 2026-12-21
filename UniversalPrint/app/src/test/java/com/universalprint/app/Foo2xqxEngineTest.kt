package com.universalprint.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Foo2xqxEngineTest {
    private fun documentAt(offset: Int, chunkType: Int = 1, itemCount: Int = 7): ByteArray {
        val bytes = ByteArray(offset + 12)
        for (i in 0 until offset) bytes[i] = 0x20
        bytes[offset] = 0x2c
        bytes[offset + 1] = 0x58
        bytes[offset + 2] = 0x51
        bytes[offset + 3] = 0x58
        fun putBigEndian(at: Int, value: Int) {
            bytes[at] = (value ushr 24).toByte()
            bytes[at + 1] = (value ushr 16).toByte()
            bytes[at + 2] = (value ushr 8).toByte()
            bytes[at + 3] = value.toByte()
        }
        putBigEndian(offset + 4, chunkType)
        putBigEndian(offset + 8, itemCount)
        return bytes
    }

    @Test fun acceptsXqxImmediatelyAfterPjlUel() {
        assertTrue(isValidXqxDocumentHeader(documentAt(9)))
    }

    @Test fun acceptsDocumentedXqxOffsetAfterPjlJobHeader() {
        assertTrue(isValidXqxDocumentHeader(documentAt(0x10c)))
    }

    @Test fun acceptsLongVariablePjlHeaderWithinScanLimit() {
        assertTrue(isValidXqxDocumentHeader(documentAt(4096)))
    }

    @Test fun rejectsXqxBeyondPreambleScanLimit() {
        assertFalse(isValidXqxDocumentHeader(documentAt(64 * 1024)))
    }

    @Test fun rejectsMissingXqxMagic() {
        assertFalse(isValidXqxDocumentHeader(ByteArray(512) { 0x20 }))
    }

    @Test fun rejectsWrongChunkType() {
        assertFalse(isValidXqxDocumentHeader(documentAt(268, chunkType = 3)))
    }

    @Test fun rejectsWrongStartDocItemCount() {
        assertFalse(isValidXqxDocumentHeader(documentAt(268, itemCount = 6)))
    }

    @Test fun rejectsTruncatedHeader() {
        assertFalse(isValidXqxDocumentHeader(byteArrayOf(0x2c, 0x58, 0x51, 0x58, 0, 0, 0, 1)))
    }
}
