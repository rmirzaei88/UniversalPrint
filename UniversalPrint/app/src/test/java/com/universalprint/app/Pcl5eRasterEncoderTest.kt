package com.universalprint.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Pcl5eRasterEncoderTest {
    @Test
    fun emitsA4Pcl5eRasterCommandsAndPreservesPbmRows() {
        val input = File.createTempFile("pcl-input", ".pbm")
        val output = File.createTempFile("pcl-output", ".prn")
        try {
            val raster = byteArrayOf(0x80.toByte(), 0x40)
            input.writeBytes("P4\n8 2\n".toByteArray(Charsets.US_ASCII) + raster)

            val result = Pcl5eRasterEncoder().convertPbm(input, output, 600)
            val bytes = output.readBytes()
            val stream = bytes.toString(Charsets.ISO_8859_1)

            assertEquals(8, result.width)
            assertEquals(2, result.height)
            assertEquals(600, result.dpi)
            assertTrue(stream.startsWith("\u001BE\u001B&l26A\u001B*t600R\u001B*r8S\u001B*r2T\u001B*r1A"))
            assertTrue(stream.contains("\u001B*b1W"))
            assertTrue(stream.endsWith("\u001B*rC\u000C\u001BE"))
            val firstRow = stream.indexOf("\u001B*b1W") + "\u001B*b1W".length
            assertEquals(0x80, bytes[firstRow].toInt() and 0xFF)
            val secondRow = stream.indexOf("\u001B*b1W", firstRow + 1) + "\u001B*b1W".length
            assertEquals(0x40, bytes[secondRow].toInt() and 0xFF)
            assertEquals(bytes.size.toLong(), result.bytesWritten)
        } finally {
            input.delete()
            output.delete()
        }
    }

    @Test
    fun acceptsCommentsAndCrLfInPbmHeader() {
        val input = File.createTempFile("pcl-comment", ".pbm")
        val output = File.createTempFile("pcl-comment-out", ".prn")
        try {
            input.writeBytes("P4\r\n# generated test\r\n8 1\r\n".toByteArray(Charsets.US_ASCII) + byteArrayOf(0xA5.toByte()))
            val result = Pcl5eRasterEncoder().convertPbm(input, output, 300)
            assertEquals(8, result.width)
            assertEquals(1, result.height)
        } finally {
            input.delete()
            output.delete()
        }
    }
}
