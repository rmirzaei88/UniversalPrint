package com.universalprint.app

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * Converts a binary PBM (P4) page into uncompressed HP PCL5e raster graphics.
 *
 * This encoder is deliberately independent of printer manufacturers. A device may
 * use it only after its IEEE-1284 identity or a verified catalog profile confirms
 * PCL5/PCL5e support. PCL6/XL and host-based languages are not compatible.
 */
class Pcl5eRasterEncoder {
    data class Result(val width: Int, val height: Int, val dpi: Int, val bytesWritten: Long)

    fun convertPbm(input: File, output: File, dpi: Int = 600): Result {
        require(dpi in 75..1200) { "PCL raster resolution is outside the supported range." }
        require(input.isFile && input.length() > 0L) { "PBM input is missing or empty." }

        BufferedInputStream(FileInputStream(input)).use { source ->
            val magic = readToken(source)
            require(magic == "P4") { "Only binary PBM (P4) is supported." }
            val width = readToken(source).toIntOrNull()
                ?: throw IOException("Invalid PBM width.")
            val height = readToken(source).toIntOrNull()
                ?: throw IOException("Invalid PBM height.")
            require(width in 1..MAX_DIMENSION && height in 1..MAX_DIMENSION) {
                "PBM dimensions are outside the supported range."
            }
            val rowBytes = (width + 7) / 8
            val expected = rowBytes.toLong() * height
            require(expected <= MAX_RASTER_BYTES) { "PBM raster is too large." }

            BufferedOutputStream(FileOutputStream(output)).use { target ->
                var written = 0L
                fun command(value: String) {
                    val bytes = value.toByteArray(Charsets.US_ASCII)
                    target.write(bytes)
                    written += bytes.size
                }

                command("\u001BE")
                command("\u001B&l26A") // A4 paper
                command("\u001B*t${dpi}R")
                command("\u001B*r${width}S")
                command("\u001B*r${height}T")
                command("\u001B*r1A")

                val row = ByteArray(rowBytes)
                repeat(height) {
                    var offset = 0
                    while (offset < rowBytes) {
                        val count = source.read(row, offset, rowBytes - offset)
                        if (count < 0) throw IOException("PBM raster ended before all rows were read.")
                        offset += count
                    }
                    command("\u001B*b${rowBytes}W")
                    target.write(row)
                    written += rowBytes
                }
                if (source.read() != -1) throw IOException("PBM contains unexpected trailing raster data.")
                command("\u001B*rC")
                command("\u000C")
                command("\u001BE")
                target.flush()
                return Result(width, height, dpi, written)
            }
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
        // Treat CRLF as one header delimiter; do not consume a possible raster byte.
        if (value == '\r'.code) {
            input.mark(1)
            if (input.read() != '\n'.code) input.reset()
        }
        return token.toString()
    }

    companion object {
        private const val MAX_DIMENSION = 20_000
        private const val MAX_RASTER_BYTES = 64L * 1024L * 1024L
    }
}
