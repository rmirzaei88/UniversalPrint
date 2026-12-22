package com.universalprint.app

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.exifinterface.media.ExifInterface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min
import kotlin.math.roundToInt

/** Renders documents and photos onto a clean, centered A4 page as 1-bit PBM (P4). */
class PdfRasterizer(private val resolver: ContentResolver, private val cacheDir: File) {
    data class PageRaster(val file: File, val width: Int, val height: Int, val bytes: Long)
    data class Result(val pages: List<PageRaster>, val dpi: Int)

    fun rasterize(uri: Uri, dpi: Int = 600, firstPage: Int = 1, lastPage: Int = Int.MAX_VALUE, forceLandscape: Boolean? = null, portraitFeedLandscape: Boolean = false): Result {
        require(dpi in 150..600) { "DPI پشتیبانی نمی‌شود." }
        val descriptor = resolver.openFileDescriptor(uri, "r")
            ?: throw IllegalArgumentException("باز کردن PDF ناموفق بود.")
        try {
            PdfRenderer(descriptor).use { renderer ->
                require(firstPage >= 1 && firstPage <= renderer.pageCount) { "صفحه شروع خارج از محدوده است." }
                val endPage = minOf(lastPage, renderer.pageCount)
                require(endPage >= firstPage) { "بازه صفحات معتبر نیست." }
                val outputDir = prepareOutputDir()
                val results = mutableListOf<PageRaster>()
                for (pageNumber in firstPage..endPage) {
                    renderer.openPage(pageNumber - 1).use { page ->
                        val landscape = forceLandscape ?: (page.width > page.height)
                        val width = if (portraitFeedLandscape) A4_SHORT(dpi) else if (landscape) A4_LONG(dpi) else A4_SHORT(dpi)
                        val height = if (portraitFeedLandscape) A4_LONG(dpi) else if (landscape) A4_SHORT(dpi) else A4_LONG(dpi)
                        val file = File(outputDir, "page-$pageNumber.pbm")
                        // Match source content orientation to the selected paper orientation.
                        // Keep the HP 1020's legacy feed-rotation rule unchanged.
                        val rotateContent = if (portraitFeedLandscape) landscape
                            else ((page.width > page.height) != landscape)
                        renderPageToPbm(page, file, width, height, rotateContent)
                        results += PageRaster(file, width, height, file.length())
                    }
                }
                return Result(results, dpi)
            }
        } finally {
            descriptor.close()
        }
    }

    /** Decodes a photo safely and places it, without cropping, on a white A4 page. */
    fun rasterizeImage(uri: Uri, dpi: Int = 600, forceLandscape: Boolean? = null, crop: RectF? = null, portraitFeedLandscape: Boolean = false): Result {
        require(dpi in 150..600) { "DPI پشتیبانی نمی‌شود." }
        val sourceFile = File(cacheDir, "universal-print-image-${System.nanoTime()}.tmp")
        var decodedImage: Bitmap? = null
        var image: Bitmap? = null
        var croppedImage: Bitmap? = null
        var printImage: Bitmap? = null
        try {
            val input = resolver.openInputStream(uri)
                ?: throw IllegalArgumentException("ارائه‌دهنده فایل، جریان خواندن عکس را باز نکرد.")
            input.use { source -> FileOutputStream(sourceFile).use { target -> source.copyTo(target) } }
            require(sourceFile.isFile && sourceFile.length() > 0L) { "فایل عکس خالی یا غیرقابل‌خواندن است." }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourceFile.absolutePath, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "فرمت یا محتوای فایل عکس معتبر نیست." }

            var sample = 1
            while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > MAX_IMAGE_SIDE) sample *= 2
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            decodedImage = BitmapFactory.decodeFile(sourceFile.absolutePath, options)
                ?: throw IllegalArgumentException("رمزگشایی تصویر از حافظه موقت ناموفق بود.")

            val orientation = ExifInterface(sourceFile).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )
            val orientationMatrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> orientationMatrix.setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> orientationMatrix.setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> orientationMatrix.setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    orientationMatrix.setRotate(90f)
                    orientationMatrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_90 -> orientationMatrix.setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    orientationMatrix.setRotate(-90f)
                    orientationMatrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> orientationMatrix.setRotate(-90f)
            }

            val decoded = decodedImage
                ?: throw IllegalStateException("تصویر رمزگشایی نشده است.")
            image = if (orientation == ExifInterface.ORIENTATION_NORMAL ||
                orientation == ExifInterface.ORIENTATION_UNDEFINED) {
                decoded
            } else {
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, orientationMatrix, true)
                    .also { decoded.recycle() }
            }

            val oriented = image ?: throw IllegalStateException("تصویر آماده‌سازی نشده است.")
            croppedImage = if (crop != null) {
                val left = (crop.left.coerceIn(0f, 1f) * oriented.width).toInt().coerceIn(0, oriented.width - 1)
                val top = (crop.top.coerceIn(0f, 1f) * oriented.height).toInt().coerceIn(0, oriented.height - 1)
                val right = (crop.right.coerceIn(0f, 1f) * oriented.width).toInt().coerceIn(left + 1, oriented.width)
                val bottom = (crop.bottom.coerceIn(0f, 1f) * oriented.height).toInt().coerceIn(top + 1, oriented.height)
                Bitmap.createBitmap(oriented, left, top, right - left, bottom - top)
            } else {
                oriented
            }

            val cropped = croppedImage ?: throw IllegalStateException("برش تصویر ناموفق بود.")
            val landscape = forceLandscape ?: (cropped.width > cropped.height)
            val width = if (portraitFeedLandscape) A4_SHORT(dpi) else if (landscape) A4_LONG(dpi) else A4_SHORT(dpi)
            val height = if (portraitFeedLandscape) A4_LONG(dpi) else if (landscape) A4_SHORT(dpi) else A4_LONG(dpi)

            // Keep the established HP 1020 feed path byte-for-byte in behavior.
            // For other engines, map the original cropped bitmap directly to the
            // selected A4 page using the same 90-degree coordinate transform as PDF.
            val pageMatrix = Matrix()
            if (portraitFeedLandscape) {
                val rotateContent = landscape
                printImage = if (rotateContent) {
                    Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height,
                        Matrix().apply { setRotate(90f) }, true)
                } else {
                    cropped
                }
            } else {
                val rotateContent = (cropped.width > cropped.height) != landscape
                val scale: Float
                val left: Float
                val top: Float
                if (rotateContent) {
                    scale = min(width / cropped.height.toFloat(), height / cropped.width.toFloat()) * PHOTO_CONTENT_SCALE
                    val drawW = cropped.height * scale
                    val drawH = cropped.width * scale
                    left = (width - drawW) / 2f
                    top = (height - drawH) / 2f
                    pageMatrix.setValues(floatArrayOf(
                        0f, -scale, left + cropped.height * scale,
                        scale, 0f, top,
                        0f, 0f, 1f
                    ))
                } else {
                    scale = min(width / cropped.width.toFloat(), height / cropped.height.toFloat()) * PHOTO_CONTENT_SCALE
                    val drawW = cropped.width * scale
                    val drawH = cropped.height * scale
                    left = (width - drawW) / 2f
                    top = (height - drawH) / 2f
                    pageMatrix.setScale(scale, scale)
                    pageMatrix.postTranslate(left, top)
                }
                printImage = cropped
            }

            val printable = printImage ?: throw IllegalStateException("تصویر آماده چاپ نیست.")
            require(width.toLong() * height.toLong() <= MAX_PIXELS) { "ابعاد صفحه بیش از حد بزرگ است." }
            val scale = min(width / printable.width.toFloat(), height / printable.height.toFloat()) * PHOTO_CONTENT_SCALE
            val drawW = printable.width * scale
            val drawH = printable.height * scale
            val left = (width - drawW) / 2f
            val top = (height - drawH) / 2f
            val outputDir = prepareOutputDir()
            val file = File(outputDir, "image-1.pbm")
            FileOutputStream(file).buffered().use { out ->
                out.write("P4\n$width $height\n".toByteArray(Charsets.US_ASCII))
                var y = 0
                while (y < height) {
                    val bandHeight = minOf(BAND_HEIGHT, height - y)
                    val band = Bitmap.createBitmap(width, bandHeight, Bitmap.Config.ARGB_8888)
                    try {
                        band.eraseColor(Color.WHITE)
                        val canvas = Canvas(band)
                        canvas.translate(0f, -y.toFloat())
                        if (portraitFeedLandscape) {
                            canvas.drawBitmap(printable, null, RectF(left, top, left + drawW, top + drawH),
                                Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                        } else {
                            canvas.drawBitmap(cropped, pageMatrix,
                                Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                        }
                        writeBand(out, band)
                    } finally {
                        band.recycle()
                    }
                    y += bandHeight
                }
            }
            return Result(listOf(PageRaster(file, width, height, file.length())), dpi)
        } finally {
            listOfNotNull(printImage, croppedImage, image, decodedImage)
                .distinct()
                .forEach { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
            sourceFile.delete()
        }
    }

    private fun renderPageToPbm(page: PdfRenderer.Page, file: File, width: Int, height: Int, rotateLandscape: Boolean) {
        require(width.toLong() * height.toLong() <= MAX_PIXELS) { "صفحه در وضوح انتخاب‌شده بیش از حد بزرگ است." }
        val sourceWidth = if (rotateLandscape) page.height else page.width
        val sourceHeight = if (rotateLandscape) page.width else page.height
        val scale = min(width / sourceWidth.toFloat(), height / sourceHeight.toFloat()) * PAGE_CONTENT_SCALE
        val contentW = sourceWidth * scale
        val contentH = sourceHeight * scale
        val offsetX = (width - contentW) / 2f
        val offsetY = (height - contentH) / 2f
        FileOutputStream(file).buffered().use { out ->
            out.write("P4\n$width $height\n".toByteArray(Charsets.US_ASCII))
            var top = 0
            while (top < height) {
                val bandHeight = minOf(BAND_HEIGHT, height - top)
                val bitmap = Bitmap.createBitmap(width, bandHeight, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(Color.WHITE)
                    val matrix = if (rotateLandscape) {
                        Matrix().apply {
                            setValues(floatArrayOf(
                                0f, -scale, offsetX + page.height * scale,
                                scale, 0f, offsetY - top,
                                0f, 0f, 1f
                            ))
                        }
                    } else {
                        Matrix().apply {
                            setScale(scale, scale)
                            postTranslate(offsetX, offsetY - top)
                        }
                    }
                    page.render(bitmap, Rect(0, 0, width, bandHeight), matrix,
                        PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    writeBand(out, bitmap)
                } finally { bitmap.recycle() }
                top += bandHeight
            }
        }
    }

    private fun writeBand(out: java.io.OutputStream, bitmap: Bitmap) {
        val width = bitmap.width
        val row = IntArray(width)
        val packed = ByteArray((width + 7) / 8)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1)
            java.util.Arrays.fill(packed, 0.toByte())
            for (x in 0 until width) {
                val color = row[x]
                val red = (color shr 16) and 0xff
                val green = (color shr 8) and 0xff
                val blue = color and 0xff
                val luminance = (299 * red + 587 * green + 114 * blue) / 1000
                if (luminance < BLACK_THRESHOLD) {
                    val byteIndex = x / 8
                    packed[byteIndex] = (packed[byteIndex].toInt() or (0x80 shr (x % 8))).toByte()
                }
            }
            out.write(packed)
        }
    }

    private fun prepareOutputDir(): File = File(cacheDir, "pdf-raster").apply {
        if (exists()) deleteRecursively()
        mkdirs()
    }

    private fun A4_SHORT(dpi: Int) = (210.0 / 25.4 * dpi).roundToInt()
    private fun A4_LONG(dpi: Int) = (297.0 / 25.4 * dpi).roundToInt()

    companion object {
        private const val BLACK_THRESHOLD = 165
        private const val BAND_HEIGHT = 384
        private const val MAX_PIXELS = 40_000_000L
        private const val MAX_IMAGE_SIDE = 3200
        // Slightly enlarge page content to compensate for conservative printer-side scaling.
        private const val PAGE_CONTENT_SCALE = 0.985f
        private const val PHOTO_CONTENT_SCALE = 0.96f
    }
}
