package com.universalprint.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PostScriptRasterEncoderTest {
    @Test
    fun emitsPostScriptLevel2ImagemaskAndPreservesRasterBits() {
        val input = File.createTempFile("ps-input", ".pbm")
        val output = File.createTempFile("ps-output", ".ps")
        try {
            input.writeBytes("P4\n8 2\n".toByteArray(Charsets.US_ASCII) +
                byteArrayOf(0x80.toByte(), 0x40))
            val result = PostScriptRasterEncoder().convertPbm(input, output, 600)
            val text = output.readText(Charsets.US_ASCII)
            assertEquals(8, result.width)
            assertEquals(2, result.height)
            assertEquals(600, result.dpi)
            assertTrue(text.startsWith("%!PS-Adobe-3.0\n"))
            assertTrue(text.contains("%%LanguageLevel: 2"))
            assertTrue(text.contains("8 2 true [8 0 0 -2 0 2]"))
            assertTrue(text.contains("80\n40\n"))
            assertTrue(text.endsWith("grestore\nshowpage\n%%EOF\n"))
            assertEquals(output.length(), result.bytesWritten)
        } finally {
            input.delete()
            output.delete()
        }
    }

    @Test
    fun acceptsCommentedCrLfPbmHeader() {
        val input = File.createTempFile("ps-comment", ".pbm")
        val output = File.createTempFile("ps-comment-out", ".ps")
        try {
            input.writeBytes("P4\r\n# test page\r\n8 1\r\n".toByteArray(Charsets.US_ASCII) +
                byteArrayOf(0xA5.toByte()))
            val result = PostScriptRasterEncoder().convertPbm(input, output, 300)
            assertEquals(8, result.width)
            assertEquals(1, result.height)
        } finally {
            input.delete()
            output.delete()
        }
    }
}
