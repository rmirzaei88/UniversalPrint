package com.universalprint.app

import android.app.Activity
import android.app.PendingIntent
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.os.CancellationSignal
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var usb: UsbPrinterManager
    private lateinit var status: TextView
    private var selectedPdf: Uri? = null
    private var selectedFirmware: Uri? = null
    private var rasterSummary: String? = null
    private val worker = Executors.newSingleThreadExecutor()
    private var selectedDevice: UsbDevice? = null
    private var firmwareTransferredThisSession = false
    private val permissionAction by lazy { "$packageName.USB_PERMISSION" }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                permissionAction -> {
                    val device = intent.usbDeviceExtra()
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    if (granted && device != null) showDevice(device)
                    else status.text = "مجوز اتصال USB داده نشد."
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED, UsbManager.ACTION_USB_DEVICE_DETACHED -> scanPrinters()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usb = UsbPrinterManager(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 40, 32, 32)
            gravity = Gravity.TOP
        }
        val title = TextView(this).apply { text = "Universal Print 0.11.0"; textSize = 25f }
        status = TextView(this).apply {
            text = "پرینتر را با کابل OTG وصل کنید."
            textSize = 16f
            setPadding(0, 24, 0, 24)
        }
        layout.addView(title)
        layout.addView(status)
        layout.addView(Button(this).apply { text = "جستجوی پرینتر USB"; setOnClickListener { scanPrinters() } })
        layout.addView(Button(this).apply { text = "آزمایش دسترسی USB"; setOnClickListener { testUsbAccess() } })
        layout.addView(Button(this).apply { text = "انتخاب فایل PDF"; setOnClickListener { choosePdf() } })
        layout.addView(Button(this).apply {
            text = "چاپ PDF با سرویس چاپ اندروید (Wi-Fi / شبکه)"
            setOnClickListener { printPdfWithAndroidService() }
        })
        layout.addView(Button(this).apply { text = "انتخاب Firmware مخصوص HP 1020 (.dl)"; setOnClickListener { chooseFirmware() } })
        layout.addView(Button(this).apply { text = "ارسال Firmware به پرینتر"; setOnClickListener { uploadFirmware() } })
        layout.addView(Button(this).apply {
            text = "بررسی فایل PDF"
            setOnClickListener { inspectPdf() }
        })
        layout.addView(Button(this).apply {
            text = "تبدیل PDF به رستر سیاه‌وسفید ۶۰۰dpi"
            setOnClickListener { preparePdfRaster() }
        })
        layout.addView(Button(this).apply {
            text = "چاپ مستقیم USB (HP LaserJet 1020)"
            setOnClickListener { printHp1020Usb() }
        })
        val scroll = ScrollView(this).apply { addView(layout) }
        setContentView(scroll)

        val filter = IntentFilter().apply {
            addAction(permissionAction)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, filter, RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(usbReceiver, filter)
        scanPrinters()
    }

    private fun scanPrinters() {
        val printers = usb.findPrinters()
        if (printers.isEmpty()) {
            selectedDevice = null
            firmwareTransferredThisSession = false
            status.text = "دستگاه USB دارای رابط Bulk OUT پیدا نشد. کابل OTG، برق پرینتر و اتصال را بررسی کنید."
            return
        }
        val p = printers.firstOrNull { it.isHpLaserJet1020 } ?: printers.first()
        if (selectedDevice?.deviceId != p.device.deviceId) firmwareTransferredThisSession = false
        selectedDevice = p.device
        if (!usb.hasPermission(p.device)) {
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            val pending = PendingIntent.getBroadcast(this, 0, Intent(permissionAction).setPackage(packageName), flags)
            (getSystemService(Context.USB_SERVICE) as UsbManager).requestPermission(p.device, pending)
        } else showDevice(p.device)
    }

    private fun showDevice(device: UsbDevice) {
        if (selectedDevice?.deviceId != device.deviceId) firmwareTransferredThisSession = false
        selectedDevice = device
        val hp = device.vendorId == UsbPrinterManager.HP_VENDOR_ID &&
            device.productId == UsbPrinterManager.HP_LASERJET_1020_PRODUCT_ID
        val endpoints = usb.inspect(device)
        status.text = buildString {
            append("دستگاه شناسایی شد: ${device.productName ?: "USB Printer"}\n")
            append("USB ID: %04X:%04X\n".format(device.vendorId, device.productId))
            append(if (hp) "مدل هدف: HP LaserJet 1020\n" else "مدل درایور هنوز مشخص نیست\n")
            append("تعداد رابط‌ها: ${device.interfaceCount}\nنقاط اتصال (Endpoint): ${endpoints.size}\n")
            append(endpoints.joinToString("\n") { "IF ${it.interfaceId} / ${it.direction} / ${it.type} / آدرس ${it.endpointAddress}" })
        }
    }

    private fun testUsbAccess() {
        val device = selectedDevice
        if (device == null) {
            status.text = "ابتدا پرینتر را جستجو و شناسایی کنید."
            return
        }
        if (!usb.hasPermission(device)) {
            status.text = "ابتدا مجوز USB را صادر کنید."
            return
        }
        status.text = "نتیجه آزمایش دسترسی رابط‌ها:\n${usb.testInterfaceAccess(device)}\n\nاین آزمایش فقط دسترسی را می‌سنجد و چیزی چاپ نمی‌کند."
    }

    private fun choosePdf() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/pdf"
        }
        startActivityForResult(intent, REQUEST_PDF)
    }

    /**
     * Uses Android's native print framework for printers exposed by an installed
     * Android Print Service (for example Mopria or a vendor Wi-Fi print service).
     * This is a real PDF print path, separate from the unfinished HP 1020 USB driver.
     */
    private fun printPdfWithAndroidService() {
        val uri = selectedPdf
        if (uri == null) {
            status.text = "ابتدا فایل PDF را انتخاب کنید."
            return
        }
        val printManager = getSystemService(Context.PRINT_SERVICE) as PrintManager
        val jobName = "Universal Print - ${queryDisplayName(uri) ?: "document.pdf"}"
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes,
                cancellationSignal: CancellationSignal,
                callback: LayoutResultCallback,
                extras: android.os.Bundle?
            ) {
                worker.execute {
                    try {
                        if (cancellationSignal.isCanceled) {
                            callback.onLayoutCancelled()
                            return@execute
                        }
                        val descriptor = contentResolver.openFileDescriptor(uri, "r")
                            ?: throw IOException("باز کردن PDF ناموفق بود")
                        val pageCount = descriptor.use { fd -> PdfRenderer(fd).use { it.pageCount } }
                        if (cancellationSignal.isCanceled) {
                            callback.onLayoutCancelled()
                            return@execute
                        }
                        val info = PrintDocumentInfo.Builder(jobName)
                            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                            .setPageCount(pageCount)
                            .build()
                        callback.onLayoutFinished(info, true)
                    } catch (e: Exception) {
                        if (cancellationSignal.isCanceled) callback.onLayoutCancelled()
                        else callback.onLayoutFailed(e.message ?: "خواندن تعداد صفحات PDF ناموفق بود")
                    }
                }
            }

            override fun onWrite(
                pages: Array<out android.print.PageRange>,
                destination: ParcelFileDescriptor,
                cancellationSignal: CancellationSignal,
                callback: WriteResultCallback
            ) {
                // PrintDocumentAdapter callbacks run on the main thread. Render and
                // write on the worker so large PDFs do not freeze the interface.
                worker.execute {
                    var outputDocument: PdfDocument? = null
                    try {
                        val sourceFd = contentResolver.openFileDescriptor(uri, "r")
                            ?: throw IOException("باز کردن PDF ناموفق بود")
                        sourceFd.use { descriptor ->
                            PdfRenderer(descriptor).use { renderer ->
                                val selectedPages = buildList {
                                    for (range in pages) {
                                        val first = maxOf(0, range.start)
                                        val last = minOf(renderer.pageCount - 1, range.end)
                                        if (first <= last) addAll(first..last)
                                    }
                                }.distinct()

                                outputDocument = PdfDocument()
                                val document = outputDocument!!
                                val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                                selectedPages.forEachIndexed { outputIndex, sourceIndex ->
                                    if (cancellationSignal.isCanceled) {
                                        callback.onWriteCancelled()
                                        return@execute
                                    }
                                    renderer.openPage(sourceIndex).use { sourcePage ->
                                        val width = sourcePage.width.coerceAtLeast(1)
                                        val height = sourcePage.height.coerceAtLeast(1)
                                        val pageInfo = PdfDocument.PageInfo.Builder(width, height, outputIndex + 1).create()
                                        val outputPage = document.startPage(pageInfo)
                                        val scale = maxOf(1.0, minOf(2.0, kotlin.math.sqrt(24_000_000.0 / (width.toDouble() * height))))
                                        val bitmapWidth = (width * scale).toInt().coerceAtLeast(1)
                                        val bitmapHeight = (height * scale).toInt().coerceAtLeast(1)
                                        val bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
                                        try {
                                            sourcePage.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                            outputPage.canvas.drawBitmap(bitmap, null, Rect(0, 0, width, height), paint)
                                        } finally {
                                            bitmap.recycle()
                                        }
                                        document.finishPage(outputPage)
                                    }
                                }
                            }
                        }
                        if (cancellationSignal.isCanceled) {
                            callback.onWriteCancelled()
                            return@execute
                        }
                        ParcelFileDescriptor.AutoCloseOutputStream(destination).use { output ->
                            outputDocument?.writeTo(output)
                            output.flush()
                        }
                        val writtenRanges = if (pages.isEmpty()) emptyArray() else pages
                        callback.onWriteFinished(writtenRanges)
                    } catch (e: Exception) {
                        try { destination.close() } catch (_: Exception) { }
                        if (cancellationSignal.isCanceled) callback.onWriteCancelled()
                        else callback.onWriteFailed(e.message ?: "خطا هنگام آماده‌سازی صفحات PDF برای چاپ")
                    } finally {
                        outputDocument?.close()
                    }
                }
            }
        }
        try {
            printManager.print(jobName, adapter, PrintAttributes.Builder().build())
            status.text = "پنجره چاپ اندروید باز شد. چاپگر شبکه‌ای را از فهرست انتخاب کنید. برای HP LaserJet 1020 از دکمه چاپ مستقیم USB استفاده کنید."
        } catch (e: Exception) {
            status.text = "بازکردن سرویس چاپ اندروید ناموفق بود: ${e.message ?: "خطای نامشخص"}"
        }
    }

    private fun chooseFirmware() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, REQUEST_FIRMWARE)
    }

    private fun uploadFirmware() {
        val device = selectedDevice
        val uri = selectedFirmware
        if (device == null || uri == null) {
            status.text = "ابتدا HP LaserJet 1020 را شناسایی و فایل Firmware با پسوند .dl را انتخاب کنید."
            return
        }
        if (device.vendorId != UsbPrinterManager.HP_VENDOR_ID || device.productId != UsbPrinterManager.HP_LASERJET_1020_PRODUCT_ID) {
            status.text = "دستگاه متصل HP LaserJet 1020 نیست؛ ارسال متوقف شد."
            return
        }
        val fileName = queryDisplayName(uri)
        if (fileName == null || !fileName.equals("sihp1020.dl", ignoreCase = true)) {
            status.text = "فقط فایل Firmware رسمی HP LaserJet 1020 با نام دقیق sihp1020.dl پذیرفته می‌شود؛ فایل‌های IMG یا Firmware مدل‌های دیگر ارسال نمی‌شوند."
            return
        }
        val fileSize = try {
            contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
        } catch (_: Exception) { null }
        if (fileSize == 0L || (fileSize != null && fileSize > MAX_FIRMWARE_BYTES)) {
            status.text = "اندازه فایل Firmware معتبر نیست یا بیش از حد مجاز است."
            return
        }
        status.text = "در حال بررسی و آماده‌سازی انتقال $fileName${fileSize?.let { " (${it} بایت)" } ?: ""} ... پرینتر را جدا نکنید."
        worker.execute {
            val result = try {
                contentResolver.openInputStream(uri)?.use { stream ->
                    usb.uploadHp1020Firmware(device, fileName, stream) { sent ->
                        runOnUiThread { status.text = "در حال ارسال Firmware: $sent بایت" }
                    }
                } ?: "باز کردن فایل Firmware ناموفق بود."
            } catch (e: Exception) {
                "خطا در انتقال Firmware: ${e.message ?: "نامشخص"}"
            }
            runOnUiThread {
                if (result.contains("به پایان رسید")) firmwareTransferredThisSession = true
                status.text = result
            }
        }
    }

    private fun printHp1020Usb() {
        val device = selectedDevice
        val uri = selectedPdf
        if (device == null || uri == null) {
            status.text = "ابتدا HP LaserJet 1020 را وصل و فایل PDF را انتخاب کنید."
            return
        }
        if (device.vendorId != UsbPrinterManager.HP_VENDOR_ID ||
            device.productId != UsbPrinterManager.HP_LASERJET_1020_PRODUCT_ID) {
            status.text = "این مسیر فقط برای HP LaserJet 1020 است."
            return
        }
        if (!usb.hasPermission(device)) {
            status.text = "مجوز USB برای چاپگر صادر نشده است."
            return
        }
        if (!firmwareTransferredThisSession) {
            status.text = "ابتدا Firmware رسمی sihp1020.dl را پس از روشن‌کردن چاپگر ارسال کنید. انتقال Firmware هنوز به معنی تأیید پذیرش آن نیست."
            return
        }

        status.text = "در حال رندر PDF با وضوح ۶۰۰dpi و ساخت ZjStream؛ لطفاً کابل را جدا نکنید."
        worker.execute {
            val result = try {
                val raster = PdfRasterizer(contentResolver, cacheDir).rasterize(uri, 600)
                val engine = Foo2zjsEngine()
                val jobDir = File(cacheDir, "foo2zjs-jobs").apply { mkdirs() }
                val report = StringBuilder("تعداد صفحات: ${raster.pages.size}\n")
                for ((index, page) in raster.pages.withIndex()) {
                    val zjs = File(jobDir, "page-${index + 1}.zjs")
                    engine.convertPbmToZj(page.file, zjs, page.width, page.height)
                    runOnUiThread { status.text = "صفحه ${index + 1} از ${raster.pages.size}: در حال ارسال ZjStream..." }
                    val sent = usb.sendZjStream(device, zjs) { bytes ->
                        runOnUiThread { status.text = "صفحه ${index + 1}: ${bytes} بایت ارسال شد..." }
                    }
                    report.append("صفحه ${index + 1}: $sent\n")
                    if (!sent.startsWith("جریان ZjStream")) break
                }
                report.toString()
            } catch (e: Exception) {
                "چاپ USB ناموفق بود: ${e.message ?: "خطای نامشخص"}"
            }
            runOnUiThread { status.text = result }
        }
    }

    private fun preparePdfRaster() {
        val uri = selectedPdf
        if (uri == null) {
            status.text = "ابتدا یک فایل PDF انتخاب کنید."
            return
        }
        status.text = "در حال تبدیل صفحات PDF به رستر تک‌رنگ ۶۰۰dpi ..."
        worker.execute {
            val resultText = try {
                val result = PdfRasterizer(contentResolver, cacheDir).rasterize(uri, 600)
                val totalBytes = result.pages.sumOf { it.bytes }
                buildString {
                    append("تبدیل PDF با موفقیت انجام شد\n")
                    append("وضوح: ${result.dpi}dpi\nتعداد صفحات: ${result.pages.size}\n")
                    result.pages.forEachIndexed { index, page ->
                        append("صفحه ${index + 1}: ${page.width}×${page.height} پیکسل، ${page.bytes} بایت\n")
                    }
                    append("حجم کل رسترها: $totalBytes بایت\n")
                    append("این فایل‌ها داده میانی PBM هستند؛ هنگام چاپ مستقیم USB با موتور foo2zjs به ZjStream تبدیل می‌شوند.")
                }.also { rasterSummary = it }
            } catch (e: Exception) {
                "تبدیل PDF ناموفق بود: ${e.message ?: "خطای نامشخص"}"
            }
            runOnUiThread { status.text = resultText }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index)
            }
        }
        return null
    }

    private fun inspectPdf() {
        val uri = selectedPdf
        if (uri == null) {
            status.text = "ابتدا یک فایل PDF انتخاب کنید."
            return
        }
        var descriptor: ParcelFileDescriptor? = null
        try {
            descriptor = contentResolver.openFileDescriptor(uri, "r")
                ?: throw IOException("باز کردن فایل ممکن نشد")
            PdfRenderer(descriptor).use { renderer ->
                status.text = "فایل PDF سالم باز شد.\nتعداد صفحات: ${renderer.pageCount}\nآماده اتصال به مرحله تبدیل صفحه به تصویر برای چاپ."
            }
        } catch (e: Exception) {
            status.text = "خواندن PDF ناموفق بود: ${e.message ?: "خطای نامشخص"}"
        } finally {
            descriptor?.close()
        }
    }

    @Deprecated("Legacy callback kept for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK && data?.data != null &&
            (requestCode == REQUEST_PDF || requestCode == REQUEST_FIRMWARE)) {
            val uri = data.data!!
            try {
                val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                contentResolver.takePersistableUriPermission(uri, flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
                // Some document providers return a temporary, non-persistable grant.
            }
            if (requestCode == REQUEST_PDF) {
                selectedPdf = uri
                rasterSummary = null
                status.text = "PDF انتخاب شد: ${queryDisplayName(uri) ?: uri.lastPathSegment}\nبرای بررسی تعداد صفحات، دکمه بررسی PDF را بزنید."
            } else {
                selectedFirmware = uri
                status.text = "فایل Firmware انتخاب شد: ${queryDisplayName(uri) ?: uri.lastPathSegment}\nفقط فایل .dl معتبر و مخصوص HP LaserJet 1020 را ارسال کنید."
            }
        }
    }

    override fun onDestroy() {
        unregisterReceiver(usbReceiver)
        worker.shutdownNow()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun Intent.usbDeviceExtra(): UsbDevice? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        else getParcelableExtra(UsbManager.EXTRA_DEVICE)

    companion object {
        private const val REQUEST_PDF = 2001
        private const val REQUEST_FIRMWARE = 2002
        private const val MAX_FIRMWARE_BYTES = 8L * 1024L * 1024L
    }
}
