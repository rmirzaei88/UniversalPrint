package com.universalprint.app

import java.io.BufferedInputStream
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import kotlin.math.ceil

/**
 * Converts binary PBM (P4) pages to conservative PostScript Level 2 imagemask.
 * Use only when the printer explicitly reports PostScript support.
 */
class PostScriptRasterEncoder {
    data class Result(val width: Int, val height: Int, val dpi: Int, val bytesWritten: Long)

    fun convertPbm(input: File, output: File, dpi: Int = 600): Result {
        require(dpi in 75..1200) { "PostScript raster resolution is outside the supported range." }
        require(input.isFile && input.length() > 0L) { "PBM input is missing or empty." }

        BufferedInputStream(FileInputStream(input)).use { source ->
            require(readToken(source) == "P4") { "Only binary PBM (P4) is supported." }
            val width = readToken(source).toIntOrNull() ?: throw IOException("Invalid PBM width.")
            val height = readToken(source).toIntOrNull() ?: throw IOException("Invalid PBM height.")
            require(width in 1..MAX_DIMENSION && height in 1..MAX_DIMENSION) {
                "PBM dimensions are outside the supported range."
            }
            val rowBytes = (width + 7) / 8
            val rasterBytes = rowBytes.toLong() * height
            require(rasterBytes <= MAX_RASTER_BYTES) { "PBM raster is too large." }

            var written = 0L
            BufferedWriter(OutputStreamWriter(FileOutputStream(output), Charsets.US_ASCII), 16 * 1024).use { target ->
                fun line(value: String) {
                    target.write(value)
                    target.newLine()
                    written += value.toByteArray(Charsets.US_ASCII).size + 1
                }
                val pageWidth = ceil(width * 72.0 / dpi).toInt()
                val pageHeight = ceil(height * 72.0 / dpi).toInt()
                line("%!PS-Adobe-3.0")
                line("%%LanguageLevel: 2")
                line("%%Pages: 1")
                line("%%BoundingBox: 0 0 $pageWidth $pageHeight")
                line("%%Page: 1 1")
                line("gsave")
                line("0 setgray")
                line("72 $dpi div dup scale")
                line("$width $height true [$width 0 0 -$height 0 $height]")
                line("{ currentfile $rowBytes string readhexstring pop } imagemask")

                val row = ByteArray(rowBytes)
                val hex = "0123456789ABCDEF".toCharArray()
                repeat(height) {
                    var offset = 0
                    while (offset < rowBytes) {
                        val count = source.read(row, offset, rowBytes - offset)
                        if (count < 0) throw IOException("PBM raster ended before all rows were read.")
                        offset += count
                    }
                    val chars = CharArray(rowBytes * 2)
                    for (i in row.indices) {
                        val value = row[i].toInt() and 0xFF
                        chars[i * 2] = hex[value ushr 4]
                        chars[i * 2 + 1] = hex[value and 0x0F]
                    }
                    val encoded = String(chars)
                    var start = 0
                    while (start < encoded.length) {
                        val end = minOf(start + 72, encoded.length)
                        line(encoded.substring(start, end))
                        start = end
                    }
                }
                if (source.read() != -1) throw IOException("PBM contains unexpected trailing raster data.")
                line("grestore")
                line("showpage")
                line("%%EOF")
                target.flush()
            }
            require(output.length() <= MAX_POSTSCRIPT_BYTES) { "PostScript output is too large." }
            return Result(width, height, dpi, output.length())
        }
    }

    private fun readToken(input: BufferedInputStream): String {
        val token = StringBuilder()
        var value: Int
        while (true) {
            value = input.read()
            if (value < 0) throw IOException("Unexpected end of PBM header.")
            if (value == '#'.code) {
                while (true) {
                    value = input.read()
                    if (value < 0 || value == '\n'.code) break
                }
            } else if (value > 32) break
        }
        while (value > 32) {
            token.append(value.toChar())
            value = input.read()
            if (value < 0) break
        }
        if (value == '\r'.code) {
            input.mark(1)
            if (input.read() != '\n'.code) input.reset()
        }
        return token.toString()
    }

    companion object {
        private const val MAX_DIMENSION = 20_000
        private const val MAX_RASTER_BYTES = 64L * 1024L * 1024L
        private const val MAX_POSTSCRIPT_BYTES = 130L * 1024L * 1024L
    }
}
