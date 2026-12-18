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
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.Executors
import java.net.HttpURLConnection
import java.net.URL
import android.util.Base64
import org.json.JSONObject

class MainActivity : Activity() {
    private lateinit var usb: UsbPrinterManager
    private lateinit var status: TextView
    private var selectedPdf: Uri? = null
    private var selectedImage = false
    private var selectedFirmware: Uri? = null
    private var rasterSummary: String? = null
    private val worker = Executors.newSingleThreadExecutor()
    private var selectedDevice: UsbDevice? = null
    private var firmwareTransferredThisSession = false
    private var firmwareUploadInProgress = false
    private val savedFirmwareFile: File by lazy { File(filesDir, "firmware/sihp1020.dl") }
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
        buildModernUi()
        val filter = IntentFilter().apply {
            addAction(permissionAction)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, filter, RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(usbReceiver, filter)
        scanPrinters()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int = 18, stroke: Int? = null): android.graphics.drawable.Drawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun buildModernUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
            setBackgroundColor(android.graphics.Color.rgb(244, 247, 251))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(24), dp(22), dp(24))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(android.graphics.Color.rgb(19, 42, 77), android.graphics.Color.rgb(30, 104, 145))
            ).apply { cornerRadius = dp(24).toFloat() }
        }
        header.addView(TextView(this).apply { text = "UNIVERSAL PRINT"; textSize = 12f; letterSpacing = 0.18f; setTextColor(android.graphics.Color.rgb(175, 218, 241)) })
        header.addView(TextView(this).apply { text = "چاپ آسان، مستقیم و بی‌دردسر"; textSize = 23f; setTypeface(null, android.graphics.Typeface.BOLD); setTextColor(android.graphics.Color.WHITE); setPadding(0, dp(8), 0, dp(5)) })
        header.addView(TextView(this).apply { text = "نسخه 0.14.0  •  چاپ PDF، عکس و اسناد"; textSize = 13f; setTextColor(android.graphics.Color.rgb(221, 235, 246)) })
        page.addView(header, LinearLayout.LayoutParams(-1, -2))
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(16), dp(18), dp(16)); background = rounded(android.graphics.Color.WHITE, 20, android.graphics.Color.rgb(226, 233, 241)) }
        card.addView(TextView(this).apply { text = "وضعیت دستگاه"; textSize = 15f; setTypeface(null, android.graphics.Typeface.BOLD); setTextColor(android.graphics.Color.rgb(37, 54, 75)) })
        status = TextView(this).apply { text = "برای شروع، پرینتر را با کابل OTG وصل کنید."; textSize = 14f; setTextColor(android.graphics.Color.rgb(74, 91, 111)); setLineSpacing(dp(3).toFloat(), 1f); setPadding(0, dp(10), 0, 0) }
        card.addView(status)
        page.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        addUiSection(page, "۱. اتصال و آماده‌سازی", "پرینتر را روشن و با کابل OTG به گوشی متصل کن.")
        addUiButton(page, "جستجوی پرینتر USB", true) { scanPrinters() }
        addUiButton(page, "آزمایش دسترسی USB", false) { testUsbAccess() }
        addUiButton(page, "دریافت خودکار Firmware HP 1020", true) { downloadHp1020Firmware() }
        addUiButton(page, "واردکردن Firmware از حافظه گوشی", false) { chooseFirmware() }
        addUiButton(page, "ارسال مجدد Firmware", false) { uploadFirmware() }
        addUiSection(page, "۲. انتخاب و چاپ سند", "PDF و عکس را مستقیم انتخاب کن؛ برای Word از WPS Office خروجی PDF بگیر.")
        addUiButton(page, "انتخاب فایل PDF", true) { choosePdf() }
        addUiButton(page, "انتخاب عکس", false) { chooseImage() }
        addUiButton(page, "انتخاب فایل Word در WPS Office", false) { chooseWord() }
        addUiButton(page, "پیش‌نمایش قبل از چاپ", false) { showPdfPreview() }
        addUiButton(page, "چاپ مستقیم USB • HP LaserJet 1020", true) { printHp1020Usb() }
        addUiButton(page, "بررسی فایل PDF", false) { inspectPdf() }
        addUiButton(page, "آماده‌سازی تصویر چاپ ۶۰۰dpi", false) { preparePdfRaster() }
        addUiButton(page, "چاپ از سرویس اندروید / شبکه", false) { printPdfWithAndroidService() }
        page.addView(TextView(this).apply { text = "Universal Print • چاپگرهای USB"; textSize = 11f; gravity = Gravity.CENTER; setTextColor(android.graphics.Color.rgb(128, 143, 160)); setPadding(0, dp(22), 0, 0) })
        setContentView(ScrollView(this).apply { isFillViewport = true; clipToPadding = false; setPadding(0, 0, 0, dp(8)); addView(page) })
    }

    private fun addUiSection(parent: LinearLayout, heading: String, subtitle: String) {
        parent.addView(TextView(this).apply { text = heading; textSize = 17f; setTypeface(null, android.graphics.Typeface.BOLD); setTextColor(android.graphics.Color.rgb(34, 52, 74)); setPadding(dp(3), dp(22), dp(3), dp(4)) })
        parent.addView(TextView(this).apply { text = subtitle; textSize = 12f; setTextColor(android.graphics.Color.rgb(111, 126, 144)); setPadding(dp(3), 0, dp(3), dp(8)) })
    }

    private fun addUiButton(parent: LinearLayout, label: String, primary: Boolean, action: () -> Unit) {
        val bg = if (primary) android.graphics.Color.rgb(28, 91, 137) else android.graphics.Color.WHITE
        val fg = if (primary) android.graphics.Color.WHITE else android.graphics.Color.rgb(40, 65, 91)
        val button = Button(this).apply {
            text = label; textSize = 14f; isAllCaps = false; setTextColor(fg)
            background = rounded(bg, 15, if (primary) null else android.graphics.Color.rgb(222, 230, 239))
            stateListAnimator = null; setPadding(dp(12), dp(7), dp(12), dp(7))
            setOnClickListener { action() }
        }
        parent.addView(button, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(7) })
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
        if (hp && usb.hasPermission(device)) maybeAutoUploadFirmware(device)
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

    private fun chooseImage() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        startActivityForResult(intent, REQUEST_IMAGE)
    }

    private fun chooseWord() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                "application/msword",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            ))
        }
        startActivityForResult(intent, REQUEST_WORD)
    }

    private fun openWordInWps(uri: Uri) {
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, contentResolver.getType(uri) ?: "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(view)
            status.text = "فایل در برنامه سازگار مانند WPS Office باز شد. در WPS خروجی PDF بگیر؛ سپس PDF را در Universal Print انتخاب و چاپ کن."
        } catch (_: Exception) {
            status.text = "برنامه‌ای برای بازکردن فایل Word پیدا نشد. WPS Office را به‌روزرسانی کن یا فایل را از داخل WPS باز کن."
        }
    }

    private fun showPdfPreview() {
        val uri = selectedPdf
        if (uri == null || selectedImage) {
            status.text = "برای پیش‌نمایش PDF، ابتدا یک فایل PDF انتخاب کن."
            return
        }
        val image = android.widget.ImageView(this).apply {
            adjustViewBounds = true
            scaleType = android.widget.ImageView.ScaleType.MATRIX
            setBackgroundColor(android.graphics.Color.rgb(238, 241, 245))
        }
        val imageTransform = android.graphics.Matrix()
        var zoomScale = 1f
        var lastTouchX = 0f
        var lastTouchY = 0f
        val scaleDetector = android.view.ScaleGestureDetector(this,
            object : android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: android.view.ScaleGestureDetector): Boolean {
                    val nextScale = (zoomScale * detector.scaleFactor).coerceIn(1f, 5f)
                    val factor = nextScale / zoomScale
                    imageTransform.postScale(factor, factor, detector.focusX, detector.focusY)
                    zoomScale = nextScale
                    image.imageMatrix = imageTransform
                    return true
                }
            })
        image.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    lastTouchX = event.x
                    lastTouchY = event.y
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (!scaleDetector.isInProgress && zoomScale > 1f) {
                        imageTransform.postTranslate(event.x - lastTouchX, event.y - lastTouchY)
                        image.imageMatrix = imageTransform
                    }
                    lastTouchX = event.x
                    lastTouchY = event.y
                }
            }
            true
        }
        val pageLabel = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.DKGRAY)
        }
        val previous = Button(this).apply { text = "صفحه قبل"; isAllCaps = false }
        val next = Button(this).apply { text = "صفحه بعد"; isAllCaps = false }
        val print = Button(this).apply { text = "تأیید و چاپ"; isAllCaps = false }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(previous, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(next, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(8))
            addView(pageLabel, LinearLayout.LayoutParams(-1, dp(32)))
            addView(image, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(controls, LinearLayout.LayoutParams(-1, dp(50)))
            addView(print, LinearLayout.LayoutParams(-1, dp(50)))
        }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("پیش‌نمایش سند")
            .setView(content)
            .setNegativeButton("بستن", null)
            .create()
        var pageIndex = 0
        var pageCount = 0
        fun renderPreview() {
            pageLabel.text = "در حال آماده‌سازی پیش‌نمایش..."
            worker.execute {
                var preview: Bitmap? = null
                var count = 0
                try {
                    val fd = contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("باز کردن PDF ناموفق بود")
                    fd.use { descriptor ->
                        PdfRenderer(descriptor).use { renderer ->
                            count = renderer.pageCount
                            if (pageIndex !in 0 until count) throw IOException("شماره صفحه معتبر نیست")
                            renderer.openPage(pageIndex).use { page ->
                                val scale = minOf(900f / page.width, 1200f / page.height)
                                val w = maxOf(1, (page.width * scale).toInt())
                                val h = maxOf(1, (page.height * scale).toInt())
                                val rendered = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                rendered.eraseColor(android.graphics.Color.WHITE)
                                page.render(rendered, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                preview = rendered
                            }
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread { pageLabel.text = "پیش‌نمایش ناموفق بود: ${e.message}" }
                    return@execute
                }
                runOnUiThread {
                    if (dialog.isShowing) {
                        pageCount = count
                        image.setImageBitmap(preview)
                        imageTransform.reset()
                        zoomScale = 1f
                        image.imageMatrix = imageTransform
                        pageLabel.text = "صفحه ${pageIndex + 1} از $pageCount  •  برای زوم دو انگشت را باز کن"
                        previous.isEnabled = pageIndex > 0
                        next.isEnabled = pageIndex < pageCount - 1
                    } else preview?.recycle()
                }
            }
        }
        previous.setOnClickListener { if (pageIndex > 0) { pageIndex--; renderPreview() } }
        next.setOnClickListener { if (pageIndex < pageCount - 1) { pageIndex++; renderPreview() } }
        print.setOnClickListener { dialog.dismiss(); printHp1020Usb() }
        dialog.setOnShowListener { renderPreview() }
        dialog.show()
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(), (resources.displayMetrics.heightPixels * 0.82f).toInt())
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

    /**
     * Downloads the HP 1020 firmware through GitHub Contents API.
     * Base64 JSON avoids browser preview/MIME handling; the PJL header is validated.
     */
    private fun downloadHp1020Firmware() {
        if (savedFirmwareFile.isFile && savedFirmwareFile.length() in MIN_FIRMWARE_BYTES..MAX_FIRMWARE_BYTES) {
            status.text = "Firmware معتبر از قبل در حافظه برنامه وجود دارد؛ برای ارسال به چاپگر گزینه ارسال مجدد Firmware را بزنید."
            return
        }
        status.text = "در حال دریافت Firmware مخصوص HP LaserJet 1020؛ لطفاً اینترنت را قطع نکنید..."
        worker.execute {
            var connection: HttpURLConnection? = null
            val result = try {
                val url = URL("https://api.github.com/repos/herofence/openwrt_LEDE/contents/files/etc/sihp1020.dl")
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15000
                    readTimeout = 30000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "UniversalPrint-Android")
                    setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                }
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IOException("سرور دریافت Firmware پاسخ ${connection.responseCode} داد.")
                }
                val jsonText = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = JSONObject(jsonText)
                if (json.optString("name") != "sihp1020.dl" || json.optString("encoding") != "base64") {
                    throw IOException("پاسخ سرور فایل Firmware مورد انتظار نیست.")
                }
                val encoded = json.getString("content").filterNot { it.isWhitespace() }
                val bytes = Base64.decode(encoded, Base64.DEFAULT)
                val header = byteArrayOf(0x1b, 0x25, 0x2d, 0x31, 0x32, 0x33, 0x34, 0x35, 0x58, 0x40, 0x50, 0x4a, 0x4c)
                if (bytes.size.toLong() !in MIN_FIRMWARE_BYTES..MAX_FIRMWARE_BYTES ||
                    !bytes.copyOfRange(0, header.size).contentEquals(header)) {
                    throw IOException("فایل دریافتی از نظر اندازه یا سربرگ Firmware معتبر نیست.")
                }
                savedFirmwareFile.parentFile?.mkdirs()
                val tempFile = File(savedFirmwareFile.parentFile, "sihp1020.dl.download")
                FileOutputStream(tempFile).use { output -> output.write(bytes); output.fd.sync() }
                if (savedFirmwareFile.exists() && !savedFirmwareFile.delete()) {
                    tempFile.delete()
                    throw IOException("جایگزینی Firmware قبلی ممکن نشد.")
                }
                if (!tempFile.renameTo(savedFirmwareFile)) {
                    tempFile.delete()
                    throw IOException("ذخیره Firmware در حافظه برنامه ناموفق بود.")
                }
                firmwareTransferredThisSession = false
                "دریافت و بررسی Firmware با موفقیت انجام شد (${bytes.size} بایت). فایل در حافظه داخلی برنامه ذخیره شد."
            } catch (e: Exception) {
                "دریافت Firmware ناموفق بود: ${e.message ?: "خطای نامشخص"}"
            } finally {
                connection?.disconnect()
            }
            runOnUiThread {
                status.text = result
                if (result.startsWith("دریافت و بررسی")) {
                    selectedDevice?.let { device ->
                        if (device.vendorId == UsbPrinterManager.HP_VENDOR_ID &&
                            device.productId == UsbPrinterManager.HP_LASERJET_1020_PRODUCT_ID &&
                            usb.hasPermission(device)) maybeAutoUploadFirmware(device)
                    }
                }
            }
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
        if (device == null) { status.text = "ابتدا پرینتر را شناسایی کن."; return }
        if (!savedFirmwareFile.isFile) { status.text = "Firmware هنوز وارد برنامه نشده؛ فایل sihp1020.dl را فقط یک‌بار وارد کن."; chooseFirmware(); return }
        if (device.vendorId != UsbPrinterManager.HP_VENDOR_ID || device.productId != UsbPrinterManager.HP_LASERJET_1020_PRODUCT_ID) { status.text = "این دستگاه HP LaserJet 1020 نیست؛ ارسال متوقف شد."; return }
        if (!usb.hasPermission(device)) { status.text = "ابتدا مجوز USB را صادر کن."; return }
        transferSavedFirmware(device, false)
    }

    private fun maybeAutoUploadFirmware(device: UsbDevice) {
        if (firmwareTransferredThisSession || firmwareUploadInProgress) return
        if (!savedFirmwareFile.isFile || savedFirmwareFile.length() <= 0L) {
            status.text = status.text.toString() + "\n\nبرای ارسال خودکار، فایل sihp1020.dl را فقط یک‌بار وارد برنامه کن."
            return
        }
        transferSavedFirmware(device, true)
    }

    private fun transferSavedFirmware(device: UsbDevice, automatic: Boolean) {
        if (firmwareUploadInProgress || firmwareTransferredThisSession) return
        firmwareUploadInProgress = true
        status.text = if (automatic) "Firmware ذخیره‌شده پیدا شد؛ در حال ارسال خودکار..." else "در حال ارسال Firmware؛ پرینتر را جدا نکن."
        worker.execute {
            val result = try {
                FileInputStream(savedFirmwareFile).use { input ->
                    usb.uploadHp1020Firmware(device, "sihp1020.dl", input) { sent ->
                        runOnUiThread { status.text = "در حال ارسال Firmware: $sent بایت" }
                    }
                }
            } catch (e: Exception) { "خطا در انتقال Firmware: ${e.message ?: "نامشخص"}" }
            runOnUiThread {
                firmwareUploadInProgress = false
                if (result.contains("به پایان رسید")) firmwareTransferredThisSession = true
                status.text = (if (automatic) "ارسال خودکار Firmware\n" else "") + result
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
                val rasterizer = PdfRasterizer(contentResolver, cacheDir)
                val raster = if (selectedImage) rasterizer.rasterizeImage(uri, 600) else rasterizer.rasterize(uri, 600)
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
            (requestCode == REQUEST_PDF || requestCode == REQUEST_FIRMWARE || requestCode == REQUEST_IMAGE || requestCode == REQUEST_WORD)) {
            val uri = data.data!!
            try {
                val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                contentResolver.takePersistableUriPermission(uri, flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
                // Some document providers return a temporary, non-persistable grant.
            }
            if (requestCode == REQUEST_WORD) {
                openWordInWps(uri)
                return
            } else if (requestCode == REQUEST_PDF || requestCode == REQUEST_IMAGE) {
                selectedPdf = uri
                selectedImage = requestCode == REQUEST_IMAGE
                rasterSummary = null
                val kind = if (selectedImage) "تصویر" else "PDF"
                status.text = "$kind انتخاب شد: ${queryDisplayName(uri) ?: uri.lastPathSegment}\nصفحه روی کاغذ A4 و بدون برش تنظیم می‌شود."
            } else {
                val pickedName = queryDisplayName(uri)
                if (pickedName == null || !pickedName.equals("sihp1020.dl", ignoreCase = true)) {
                    status.text = "نام فایل باید دقیقاً sihp1020.dl باشد. فایل دیگری ذخیره نشد."
                    return
                }
                try {
                    savedFirmwareFile.parentFile?.mkdirs()
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(savedFirmwareFile).use { output -> input.copyTo(output) }
                    } ?: throw IOException("خواندن فایل انتخاب‌شده ناموفق بود")
                    if (savedFirmwareFile.length() <= 0L || savedFirmwareFile.length() > MAX_FIRMWARE_BYTES) {
                        savedFirmwareFile.delete()
                        throw IOException("حجم Firmware معتبر نیست")
                    }
                    firmwareTransferredThisSession = false
                    status.text = "Firmware یک‌بار وارد و در حافظه داخلی ذخیره شد؛ پس از اتصال پرینتر، ارسال خودکار انجام می‌شود."
                    selectedDevice?.let { if (usb.hasPermission(it)) maybeAutoUploadFirmware(it) }
                } catch (e: Exception) {
                    status.text = "ذخیره Firmware ناموفق بود: ${e.message ?: "خطای نامشخص"}"
                }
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
        private const val REQUEST_IMAGE = 2003
        private const val REQUEST_WORD = 2004
        private const val MIN_FIRMWARE_BYTES = 100L * 1024L
        private const val MAX_FIRMWARE_BYTES = 256L * 1024L
    }
}
