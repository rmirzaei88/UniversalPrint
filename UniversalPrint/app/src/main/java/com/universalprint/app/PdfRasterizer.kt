package com.universalprint.app

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Converts PDF pages to 1-bit PBM (P4) rasters as an intermediate print-engine input. */
class PdfRasterizer(private val resolver: ContentResolver, private val cacheDir: File) {
    data class PageRaster(val file: File, val width: Int, val height: Int, val bytes: Long)
    data class Result(val pages: List<PageRaster>, val dpi: Int)

    fun rasterize(uri: android.net.Uri, dpi: Int = 300): Result {
        require(dpi in 150..600) { "DPI پشتیبانی نمی‌شود." }
        val descriptor: ParcelFileDescriptor = resolver.openFileDescriptor(uri, "r")
            ?: throw IllegalArgumentException("باز کردن PDF ناموفق بود.")
        val outputDir = File(cacheDir, "pdf-raster").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        val results = mutableListOf<PageRaster>()
        try {
            PdfRenderer(descriptor).use { renderer ->
                for (index in 0 until renderer.pageCount) {
                    renderer.openPage(index).use { page ->
                        val scale = dpi / 72f
                        val width = max(1, (page.width * scale).roundToInt())
                        val height = max(1, (page.height * scale).roundToInt())
                        require(width.toLong() * height.toLong() <= MAX_PIXELS) {
                            "صفحه ${index + 1} در وضوح ${dpi}dpi بیش از حد بزرگ است."
                        }
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        try {
                            val matrix = Matrix().apply { setScale(width / page.width.toFloat(), height / page.height.toFloat()) }
                            page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            val file = File(outputDir, "page-${index + 1}.pbm")
                            FileOutputStream(file).buffered().use { out ->
                                out.write("P4\n$width $height\n".toByteArray(Charsets.US_ASCII))
                                val row = IntArray(width)
                                val packed = ByteArray((width + 7) / 8)
                                for (y in 0 until height) {
                                    bitmap.getPixels(row, 0, width, 0, y, width, 1)
                                    java.util.Arrays.fill(packed, 0.toByte())
                                    for (x in 0 until width) {
                                        val color = row[x]
                                        val r = (color shr 16) and 0xff
                                        val g = (color shr 8) and 0xff
                                        val b = color and 0xff
                                        val luminance = (299 * r + 587 * g + 114 * b) / 1000
                                        if (luminance < BLACK_THRESHOLD) {
                                            val byteIndex = x / 8
                                            packed[byteIndex] = (packed[byteIndex].toInt() or (0x80 shr (x % 8))).toByte()
                                        }
                                    }
                                    out.write(packed)
                                }
                            }
                            results += PageRaster(file, width, height, file.length())
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
            }
        } finally {
            descriptor.close()
        }
        return Result(results, dpi)
    }

    companion object {
        private const val BLACK_THRESHOLD = 180
        private const val MAX_PIXELS = 24_000_000L
    }
}
