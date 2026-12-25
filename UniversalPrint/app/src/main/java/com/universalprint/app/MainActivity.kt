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
import android.graphics.BitmapFactory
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
import androidx.exifinterface.media.ExifInterface
import android.graphics.Matrix
import android.graphics.RectF

class MainActivity : Activity() {
    private lateinit var usb: UsbPrinterManager
    private lateinit var status: TextView
    private var selectedPdf: Uri? = null
    private var selectedImage = false
    private var selectedImageCrop: RectF? = null
    private var selectedFirmware: Uri? = null
    private var firmwarePickerProfile: PrinterProfileCatalog.Profile? = null
    private var firmwareImportOffline = false
    private var rasterSummary: String? = null
    private val worker = Executors.newSingleThreadExecutor()
    private var selectedDevice: UsbDevice? = null
    private var selectedDeviceId: UsbPrinterDeviceIdReader.DeviceId? = null
    private var firmwareTransferredThisSession = false
    private var firmwareUploadInProgress = false
    private val catalogLookupInProgress = mutableSetOf<Int>()
    private val firmwareDownloadInProgress = mutableSetOf<String>()
    private val firmwareDownloaded = mutableSetOf<String>()
    private val firmwareTransferredProfiles = mutableSetOf<String>()
    private val savedFirmwareFile: File by lazy { File(filesDir, "firmware/sihp1020.dl") }
    private val savedHp1005FirmwareFile: File by lazy { File(filesDir, "firmware/03F0_1317/sihp1005.dl") }
    private var hp1005FirmwareTransferredThisSession = false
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
                UsbManager.ACTION_USB_DEVICE_ATTACHED, UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    // Firmware is volatile in these printer families. A detach/reattach
                    // or power cycle must never inherit the previous transfer marker.
                    firmwareTransferredThisSession = false
                    hp1005FirmwareTransferredThisSession = false
                    firmwareTransferredProfiles.clear()
                    scanPrinters()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usb = UsbPrinterManager(this)
        PrinterProfileCatalog.loadCached(this)
        buildModernUi()
        val filter = IntentFilter().apply {
            addAction(permissionAction)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, filter, RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(usbReceiver, filter)
        // Start immediately from the bundled/cached catalog. Refresh in the background;
        // a missing network must never delay USB discovery or offline printing.
        scanPrinters()
        worker.execute {
            val count = PrinterProfileCatalog.refreshFromNetwork(this)
            runOnUiThread {
                if (!isFinishing && count > 0) {
                    scanPrinters()
                    status.text = status.text.toString() + "\nکاتالوگ آنلاین بررسی شد؛ پروفایل‌های آفلاین همچنان در دسترس هستند."
                }
            }
        }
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
            setPadding(dp(16), dp(16), dp(16), dp(24))
            setBackgroundColor(android.graphics.Color.rgb(244, 247, 251))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(18), dp(18), dp(20))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(android.graphics.Color.rgb(19, 42, 77), android.graphics.Color.rgb(30, 104, 145))
            ).apply { cornerRadius = dp(24).toFloat() }
        }
        header.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.universal_print_logo)
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            contentDescription = "نشان گوشی متصل به چاپگر"
        }, LinearLayout.LayoutParams(-1, dp(50)))
        header.addView(TextView(this).apply { text = "UNIVERSAL PRINT"; textSize = 13f; letterSpacing = 0.18f; gravity = Gravity.CENTER; setTextColor(android.graphics.Color.rgb(175, 218, 241)) })
        header.addView(TextView(this).apply { text = "چاپ مستقیم از گوشی"; textSize = 22f; gravity = Gravity.CENTER; setTypeface(null, android.graphics.Typeface.BOLD); setTextColor(android.graphics.Color.WHITE); setPadding(0, dp(7), 0, dp(4)) })
        header.addView(TextView(this).apply { text = "نسخه 0.18.3  •  چاپ PDF و عکس"; textSize = 12f; gravity = Gravity.CENTER; setTextColor(android.graphics.Color.rgb(221, 235, 246)) })
        page.addView(header, LinearLayout.LayoutParams(-1, -2))
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14)); background = rounded(android.graphics.Color.WHITE, 20, android.graphics.Color.rgb(226, 233, 241)) }
        card.addView(TextView(this).apply { text = "وضعیت دستگاه"; textSize = 15f; setTypeface(null, android.graphics.Typeface.BOLD); setTextColor(android.graphics.Color.rgb(37, 54, 75)) })
        status = TextView(this).apply { text = "برای شروع، پرینتر را با کابل OTG وصل کنید."; textSize = 14f; setTextColor(android.graphics.Color.rgb(74, 91, 111)); setLineSpacing(dp(3).toFloat(), 1f); setPadding(0, dp(8), 0, 0) }
        card.addView(status)
        page.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        addUiSection(page, "انتخاب فایل", "فقط PDF و عکس مستقیماً داخل برنامه باز می‌شوند.")
        val fileRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; weightSum = 3f }
        addCompactButton(fileRow, "PDF", true, 1f) { choosePdf() }
        addCompactButton(fileRow, "عکس JPG", false, 1f) { chooseImage() }
        addCompactButton(fileRow, "Word", false, 1f) {
            status.text = "پشتیبانی مستقیم از Word در نسخه آینده اضافه می‌شود. فعلاً PDF یا عکس را انتخاب کنید."
        }
        page.addView(fileRow, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(4) })
        addUiButton(page, "پیش‌نمایش و چاپ USB", true) { showPdfPreview() }
        addUiButton(page, "چاپ بی‌سیم / Mopria", false) { printPdfWithAndroidService() }
        addUiButton(page, "جستجوی پرینتر USB", false) { scanPrinters() }
        addUiButton(page, "تنظیمات بیشتر  ⚙", false) { showMoreSettings() }
        page.addView(TextView(this).apply { text = "Universal Print • اتصال USB با کابل OTG"; textSize = 11f; gravity = Gravity.CENTER; setTextColor(android.graphics.Color.rgb(128, 143, 160)); setPadding(0, dp(20), 0, 0) })
        setContentView(ScrollView(this).apply { isFillViewport = true; clipToPadding = false; setPadding(0, 0, 0, dp(8)); addView(page) })
    }

    private fun addCompactButton(parent: LinearLayout, label: String, primary: Boolean, weight: Float, action: () -> Unit) {
        val bg = if (primary) android.graphics.Color.rgb(28, 91, 137) else android.graphics.Color.WHITE
        val fg = if (primary) android.graphics.Color.WHITE else android.graphics.Color.rgb(40, 65, 91)
        val button = Button(this).apply {
            text = label; textSize = 12f; isAllCaps = false; setTextColor(fg)
            background = rounded(bg, 12, if (primary) null else android.graphics.Color.rgb(222, 230, 239))
            stateListAnimator = null; minHeight = 0; minimumHeight = 0
            setPadding(dp(3), 0, dp(3), 0); setOnClickListener { action() }
        }
        parent.addView(button, LinearLayout.LayoutParams(0, dp(44), weight).apply {
            marginStart = dp(3); marginEnd = dp(3)
        })
    }

    private fun showMoreSettings() {
        val items = arrayOf(
            "آزمایش دستی USB",
            "دریافت Firmware پرینتر متصل",
            "واردکردن Firmware از حافظه گوشی",
            "افزودن آفلاین Firmware برای مدل دلخواه",
            "ارسال مجدد Firmware",
            "بررسی فایل PDF",
            "آماده‌سازی تصویر ۶۰۰dpi",
            "چاپ از سرویس اندروید / شبکه"
        )
        android.app.AlertDialog.Builder(this)
            .setTitle("تنظیمات بیشتر")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> testUsbAccess()
                    1 -> downloadSelectedPrinterFirmware()
                    2 -> chooseFirmware()
                    3 -> chooseFirmwareOffline()
                    4 -> uploadFirmware()
                    5 -> inspectPdf()
                    6 -> preparePdfRaster()
                    7 -> printPdfWithAndroidService()
                }
            }
            .setNegativeButton("بستن", null)
            .show()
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
            firmwareTransferredProfiles.clear()
            status.text = "دستگاه USB دارای رابط Bulk OUT پیدا نشد. کابل OTG، برق پرینتر و اتصال را بررسی کنید."
            return
        }
        val p = printers.firstOrNull { it.device.deviceId == selectedDevice?.deviceId } ?: printers.first()
        if (selectedDevice?.deviceId != p.device.deviceId) {
            firmwareTransferredThisSession = false
            firmwareTransferredProfiles.clear()
        }
        selectedDevice = p.device
        if (!usb.hasPermission(p.device)) {
            // Android 12+ requires a mutable PendingIntent because UsbManager fills
            // the permission result extras. Android 11 and earlier must not receive
            // FLAG_MUTABLE, which was introduced in API 31.
            val flags = UsbPermissionPendingIntentFlags.forSdk(Build.VERSION.SDK_INT)
            val pending = PendingIntent.getBroadcast(this, 0, Intent(permissionAction).setPackage(packageName), flags)
            (getSystemService(Context.USB_SERVICE) as UsbManager).requestPermission(p.device, pending)
        } else showDevice(p.device)
    }

    private fun showDevice(device: UsbDevice) {
        if (selectedDevice?.deviceId != device.deviceId) {
            firmwareTransferredThisSession = false
            hp1005FirmwareTransferredThisSession = false
            firmwareTransferredProfiles.clear()
        }
        selectedDevice = device
        selectedDeviceId = null
        val profile = PrinterProfileCatalog.find(device)
        val hp = profile?.engine == PrinterProfileCatalog.Engine.FOO2ZJS_HP1020
        val printerClass = PrinterProfileCatalog.hasPrinterClass(device)
        val potentialPrinter = usb.isPotentialPrinter(device)
        val endpoints = usb.inspect(device)
        status.text = buildString {
            append("دستگاه شناسایی شد: ${device.productName ?: "USB Printer"}\n")
            append("USB ID: %04X:%04X\n".format(device.vendorId, device.productId))
            if (profile != null) {
                append("مدل: ${profile.model}\n")
                append("پروفایل: ${PrinterProfileCatalog.engineLabel(profile.engine)}\n")
                if (profile.engineOption.isNotBlank()) append("تنظیم موتور: ${profile.engineOption}\n")
                if (profile.firmware != null) append("Firmware اختصاصی: قابل دریافت آنلاین یا واردکردن آفلاین از حافظه گوشی\n")
                else if (profile.requiresFirmware) append("Firmware این مدل لازم است، اما بسته معتبر آن هنوز در کاتالوگ موجود نیست.\n")
                if (device.vendorId == 0x04A9 && device.productId == 0x18C3) append("این مدل از چاپ بی‌سیم Mopria/IPP پشتیبانی می‌کند؛ گوشی و چاپگر را به یک Wi‑Fi وصل کن و از دکمه چاپ بی‌سیم استفاده کن. مسیر USB مستقیم درایور جداگانه می‌خواهد.\n")
                append(when (profile.engine) {
                    PrinterProfileCatalog.Engine.FOO2ZJS_HP1020 -> "درایور مستقیم USB آماده است.\n"
                    PrinterProfileCatalog.Engine.FOO2ZJS -> "موتور foo2zjs آماده است؛ مسیر و خروجی این مدل باید روی دستگاه واقعی آزمایش شود.\n"
                    PrinterProfileCatalog.Engine.FOO2XQX -> "موتور foo2xqx برای تبدیل صفحه فعال است؛ Firmware پرینتر باید پیش از چاپ ارسال شود.\n"
                    PrinterProfileCatalog.Engine.PCL5E -> "موتور عمومی PCL5e آماده چاپ است.\n"
                    PrinterProfileCatalog.Engine.POSTSCRIPT -> "موتور عمومی PostScript آماده چاپ است.\n"
                    else -> "برای این مدل موتور چاپ آماده نیست.\n"
                })
            } else {
                append(if (printerClass) "چاپگر USB شناسایی شد؛ درایور مدل هنوز در کاتالوگ تأیید نشده است.\n"
                    else "مدل چاپگر در کاتالوگ شناسایی نشد.\n")
            }
            append("تعداد رابط‌ها: ${device.interfaceCount}\nنقاط اتصال (Endpoint): ${endpoints.size}\n")
            append(endpoints.joinToString("\n") { "IF ${it.interfaceId} / کلاس ${it.interfaceClass} / ${it.direction} / ${it.type} / آدرس ${it.endpointAddress}" })
            if (!printerClass && profile?.allowVendorSpecificBulkOut == true) append("\n\nاین مدل از پروفایل USB اختصاصی تأییدشده استفاده می‌کند؛ فقط در صورت وجود یک Bulk OUT یکتا روی رابط Vendor Specific، مسیر چاپ فعال می‌شود.")
            else if (!printerClass) append("\n\nاین دستگاه رابط استاندارد Printer Class (کلاس ۷) ندارد. شناسایی انجام شده، اما مسیر ارسال تأییدشده‌ای برای این مدل وجود ندارد.")
        }
        if (usb.hasPermission(device)) {
            if (hp) maybeAutoUploadFirmware(device)
            else if (device.vendorId == 0x03F0 && device.productId == 0x1317) maybeAutoUploadHp1005Firmware(device)
            else if (profile?.firmware != null) maybeAutoUploadProfileFirmware(device, profile)
        }
        // Read the standards-based IEEE-1284 identity in the background. This is
        // passive identification only; it never sends a print job or guesses a driver.
        if (usb.hasPermission(device)) {
            worker.execute {
                val deviceId = runCatching { UsbPrinterDeviceIdReader.read(device, usb) }.getOrNull()
                if (deviceId != null) runOnUiThread {
                    if (selectedDevice?.deviceId == device.deviceId) {
                        val details = buildList {
                            deviceId.manufacturer?.let { add("سازنده IEEE-1284: $it") }
                            deviceId.model?.let { add("مدل IEEE-1284: $it") }
                            if (deviceId.commandSets.isNotEmpty())
                                add("زبان‌های اعلام‌شده: ${deviceId.commandSets.joinToString(", ")}")
                            deviceId.description?.let { add("توضیحات دستگاه: $it") }
                        }
                        selectedDeviceId = deviceId
                        if (details.isNotEmpty())
                            status.text = status.text.toString() + "\n\n" + details.joinToString("\n")
                        val catalogProfile = PrinterProfileCatalog.find(device)
                        val detectedFormats = PrinterCapabilityDetector.formatsFromCommandSets(deviceId.commandSets)
                        if (detectedFormats.isNotEmpty() &&
                            (catalogProfile == null || !PrintEngineRegistry.canPrint(catalogProfile))) {
                            val languages = detectedFormats.joinToString("، ") {
                                when (it) {
                                    PrintDataFormat.PCL5E -> "PCL5e"
                                    PrintDataFormat.POSTSCRIPT -> "PostScript"
                                    PrintDataFormat.PWG_RASTER -> "PWG Raster"
                                    PrintDataFormat.APPLE_RASTER -> "Apple Raster"
                                    else -> it.name
                                }
                            }
                            status.text = status.text.toString() +
                                "\n\nزبان چاپ اعلام‌شده توسط پرینتر: $languages"
                        }
                    }
                }
            }
        }
        if (profile == null && potentialPrinter && device.deviceId !in catalogLookupInProgress) {
            catalogLookupInProgress.add(device.deviceId)
            status.text = status.text.toString() + "\nدر حال بررسی کاتالوگ آنلاین مدل و درایور..."
            worker.execute {
                PrinterProfileCatalog.refreshFromNetwork(this)
                runOnUiThread {
                    catalogLookupInProgress.remove(device.deviceId)
                    if (selectedDevice?.deviceId == device.deviceId) {
                        val refreshed = PrinterProfileCatalog.find(device)
                        if (refreshed != null) showDevice(device)
                        else status.text = status.text.toString() +
                            "\nبرای این شناسه هنوز پروفایل و موتور چاپ تأییدشده‌ای در کاتالوگ موجود نیست."
                    }
                }
            }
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

    private fun decodeOrientedImage(uri: Uri, sampleSize: Int = 1): Bitmap {
        val decoded = contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        } ?: throw IOException("خواندن عکس ناموفق بود")
        val orientation = contentResolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(
            ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
        ) } ?: ExifInterface.ORIENTATION_NORMAL
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        }
        return if (orientation == ExifInterface.ORIENTATION_NORMAL || orientation == ExifInterface.ORIENTATION_UNDEFINED) decoded
            else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also { decoded.recycle() }
    }

    private fun showImageCropEditor(uri: Uri, onConfirmed: (RectF) -> Unit) {
        worker.execute {
            val bitmap = try { decodeOrientedImage(uri, 2) } catch (e: Exception) {
                runOnUiThread { status.text = "بازکردن ابزار برش ناموفق بود: ${e.message ?: "خطای نامشخص"}" }
                return@execute
            }
            runOnUiThread {
                val cropView = CropSelectionView(this, bitmap)
                cropView.minimumHeight = dp(380)
                cropView.minimumWidth = dp(260)
                val dialog = android.app.AlertDialog.Builder(this)
                    .setTitle("ناحیه دلخواه عکس را انتخاب کنید")
                    .setView(cropView)
                    .setNegativeButton("انصراف", null)
                    .setPositiveButton("تأیید برش") { _, _ ->
                        // Do not recycle while the dialog's CropSelectionView may still
                        // be drawing during its dismissal transition. Release the bitmap
                        // only from onDismiss, after the view is detached from the window.
                        onConfirmed(cropView.getNormalizedCrop())
                    }
                    .create()
                dialog.setOnDismissListener {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
                dialog.show()
                dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.94f).toInt(),
                    (resources.displayMetrics.heightPixels * 0.78f).toInt())
            }
        }
    }

    private fun detectInitialLandscape(uri: Uri): Boolean {
        return try {
            if (selectedImage) {
                val bitmap = decodeOrientedImage(uri, 8)
                val landscape = bitmap.width > bitmap.height
                bitmap.recycle()
                landscape
            } else {
                contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        if (renderer.pageCount > 0) renderer.openPage(0).use { it.width > it.height } else false
                    }
                } ?: false
            }
        } catch (_: Exception) { false }
    }

    private fun showPdfPreview() {
        val uri = selectedPdf
        if (uri == null) {
            status.text = "ابتدا یک فایل PDF یا عکس انتخاب کنید."
            return
        }
        val pageCount = if (selectedImage) 1 else try {
            contentResolver.openFileDescriptor(uri, "r")?.use { fd -> PdfRenderer(fd).use { it.pageCount } } ?: 0
        } catch (_: Exception) { 0 }
        if (pageCount < 1) {
            status.text = "خواندن فایل انتخاب‌شده ناموفق بود. لطفاً دوباره فایل را انتخاب کنید."
            return
        }

        val image = android.widget.ImageView(this).apply {
            adjustViewBounds = true
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(android.graphics.Color.rgb(238, 241, 245))
        }
        val pageLabel = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.DKGRAY)
        }
        val selectionLabel = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.rgb(35, 75, 105))
        }
        val selectedPages = linkedSetOf<Int>()
        var selectedLandscape = false
        val orientationChoice = android.widget.RadioGroup(this).apply {
            orientation = android.widget.RadioGroup.HORIZONTAL
            gravity = Gravity.CENTER
            addView(android.widget.RadioButton(this@MainActivity).apply {
                id = 1
                text = "افقی  Landscape"
                textSize = 13f
                buttonTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(28, 91, 137))
            })
            addView(android.widget.RadioButton(this@MainActivity).apply {
                id = 2
                text = "عمودی  Portrait"
                textSize = 13f
                buttonTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(28, 91, 137))
            })
            check(2)
            setOnCheckedChangeListener { _, checkedId -> selectedLandscape = checkedId == 1 }
        }
        var currentPage = 1
        var renderRequest = 0
        lateinit var renderPage: (Int) -> Unit
        val previous = Button(this).apply {
            text = "صفحه قبل"
            isAllCaps = false
            setOnClickListener {
                if (currentPage > 1) {
                    currentPage--
                    renderPage(currentPage)
                }
            }
        }
        val next = Button(this).apply {
            text = "صفحه بعد"
            isAllCaps = false
            setOnClickListener {
                if (currentPage < pageCount) {
                    currentPage++
                    renderPage(currentPage)
                }
            }
        }
        val resetCrop = Button(this).apply {
            text = "بازگشت به عکس اصلی"
            textSize = 12f
            isAllCaps = false
            setTextColor(android.graphics.Color.rgb(75, 58, 28))
            background = rounded(android.graphics.Color.rgb(255, 224, 164), 12, android.graphics.Color.rgb(225, 177, 91))
            visibility = if (selectedImage && selectedImageCrop != null) android.view.View.VISIBLE else android.view.View.GONE
            setOnClickListener {
                selectedImageCrop = null
                visibility = android.view.View.GONE
                renderPage(currentPage)
            }
        }
        val cropPhoto = Button(this).apply {
            text = "✂  برش عکس / انتخاب محدوده چاپ"
            textSize = 13f
            isAllCaps = false
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(android.graphics.Color.WHITE)
            background = rounded(android.graphics.Color.rgb(28, 105, 158), 12, android.graphics.Color.rgb(18, 78, 124))
            elevation = dp(3).toFloat()
            setPadding(dp(10), dp(4), dp(10), dp(4))
            visibility = if (selectedImage) android.view.View.VISIBLE else android.view.View.GONE
            setOnClickListener {
                showImageCropEditor(uri) { crop ->
                    selectedImageCrop = crop
                    resetCrop.visibility = android.view.View.VISIBLE
                    renderPage(currentPage)
                }
            }
        }
        val cropActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = if (selectedImage) android.view.View.VISIBLE else android.view.View.GONE
            addView(cropPhoto, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(5) })
            addView(resetCrop, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginStart = dp(5) })
        }
        val pageNavigation = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(previous, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6) })
            addView(next, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(6) })
        }
        val selectCurrent = android.widget.CheckBox(this).apply {
            text = "انتخاب این صفحه برای چاپ"
            textSize = 13f
            buttonTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(28, 91, 137))
            setOnCheckedChangeListener { _, checked ->
                if (checked) selectedPages.add(currentPage) else selectedPages.remove(currentPage)
                selectionLabel.text = "صفحات انتخاب‌شده: ${selectedPages.sorted().joinToString(", ").ifEmpty { "هیچ‌کدام" }}"
            }
        }
        val selectionActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(Button(this@MainActivity).apply {
                text = "انتخاب همه"
                isAllCaps = false
                setOnClickListener {
                    selectedPages.clear()
                    selectedPages.addAll(1..pageCount)
                    selectCurrent.isChecked = true
                    selectionLabel.text = "انتخاب شد: همه صفحات (1 تا $pageCount)"
                }
            }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(5) })
            addView(Button(this@MainActivity).apply {
                text = "لغو انتخاب"
                isAllCaps = false
                setOnClickListener {
                    selectedPages.clear()
                    selectCurrent.isChecked = false
                    selectionLabel.text = "صفحات انتخاب‌شده: هیچ‌کدام"
                }
            }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginStart = dp(5) })
        }
        val print = Button(this).apply {
            text = "چاپ صفحات انتخاب‌شده"
            textSize = 15f
            isAllCaps = false
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(android.graphics.Color.WHITE)
            background = rounded(android.graphics.Color.rgb(13, 132, 91), 14)
            stateListAnimator = null
            setPadding(dp(12), dp(7), dp(12), dp(7))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(8))
            addView(pageLabel, LinearLayout.LayoutParams(-1, dp(30)))
            addView(orientationChoice, LinearLayout.LayoutParams(-1, dp(44)))
            // A weighted zero-height child inside a WRAP_CONTENT AlertDialog can
            // measure to zero on real devices. Give the preview a real viewport.
            addView(image, LinearLayout.LayoutParams(-1, dp(240)))
            addView(cropActions, LinearLayout.LayoutParams(-1, dp(48)))
            addView(pageNavigation, LinearLayout.LayoutParams(-1, dp(48)))
            addView(selectCurrent, LinearLayout.LayoutParams(-1, dp(42)))
            addView(selectionActions, LinearLayout.LayoutParams(-1, dp(46)))
            addView(selectionLabel, LinearLayout.LayoutParams(-1, dp(30)))
            addView(print, LinearLayout.LayoutParams(-1, dp(50)))
        }
        // Keep the preview and all controls reachable on shorter phone screens.
        val previewScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle(if (selectedImage) "پیش‌نمایش عکس" else "پیش‌نمایش PDF")
            .setView(previewScroll)
            .setNegativeButton("بستن", null)
            .create()

        fun updateNavigation() {
            pageLabel.text = if (selectedImage) "پیش‌نمایش عکس • صفحه ۱ از ۱"
                else "پیش‌نمایش صفحه $currentPage از $pageCount"
            previous.isEnabled = currentPage > 1
            next.isEnabled = currentPage < pageCount
            selectCurrent.setOnCheckedChangeListener(null)
            selectCurrent.isChecked = selectedPages.contains(currentPage)
            selectCurrent.setOnCheckedChangeListener { _, checked ->
                if (checked) selectedPages.add(currentPage) else selectedPages.remove(currentPage)
                selectionLabel.text = "صفحات انتخاب‌شده: ${selectedPages.sorted().joinToString(", ").ifEmpty { "هیچ‌کدام" }}"
            }
            selectionLabel.text = "صفحات انتخاب‌شده: ${selectedPages.sorted().joinToString(", ").ifEmpty { "هیچ‌کدام" }}"
        }

        renderPage = { pageNumber ->
            currentPage = pageNumber.coerceIn(1, pageCount)
            updateNavigation()
            val pageToRender = currentPage
            val request = ++renderRequest
            pageLabel.text = "در حال آماده‌سازی پیش‌نمایش صفحه $currentPage ..."
            worker.execute {
                var bitmap: Bitmap? = null
                try {
                    if (selectedImage) {
                        val source = decodeOrientedImage(uri, 2)
                        val crop = selectedImageCrop
                        bitmap = if (crop != null) {
                            val left = (crop.left.coerceIn(0f, 1f) * source.width).toInt().coerceIn(0, source.width - 1)
                            val top = (crop.top.coerceIn(0f, 1f) * source.height).toInt().coerceIn(0, source.height - 1)
                            val right = (crop.right.coerceIn(0f, 1f) * source.width).toInt().coerceIn(left + 1, source.width)
                            val bottom = (crop.bottom.coerceIn(0f, 1f) * source.height).toInt().coerceIn(top + 1, source.height)
                            Bitmap.createBitmap(source, left, top, right - left, bottom - top).also {
                                // Android may return the original Bitmap when the crop covers
                                // the full image. Recycle only when a distinct cropped Bitmap
                                // was actually allocated, otherwise the preview gets a recycled
                                // Bitmap and can crash while drawing.
                                if (it !== source && !source.isRecycled) source.recycle()
                            }
                        } else source
                    } else {
                        val fd = contentResolver.openFileDescriptor(uri, "r")
                            ?: throw IOException("باز کردن PDF ناموفق بود")
                        fd.use { descriptor ->
                            PdfRenderer(descriptor).use { renderer ->
                                renderer.openPage(pageToRender - 1).use { sourcePage ->
                                    val scale = minOf(900f / sourcePage.width, 1200f / sourcePage.height)
                                    val w = maxOf(1, (sourcePage.width * scale).toInt())
                                    val h = maxOf(1, (sourcePage.height * scale).toInt())
                                    bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                    bitmap!!.eraseColor(android.graphics.Color.WHITE)
                                    sourcePage.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        if (dialog.isShowing && request == renderRequest) {
                            pageLabel.text = "پیش‌نمایش ناموفق: ${e.message ?: "خطای نامشخص"}"
                        }
                    }
                    return@execute
                }
                runOnUiThread {
                    if (dialog.isShowing && request == renderRequest) {
                        image.setImageBitmap(bitmap)
                    } else bitmap?.recycle()
                }
            }
        }

        print.setOnClickListener {
            val pages = selectedPages.sorted()
            if (pages.isEmpty()) {
                android.widget.Toast.makeText(this, "ابتدا صفحه یا صفحات موردنظر را انتخاب کنید.", android.widget.Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            dialog.dismiss()
            printUsbPages(pages, selectedLandscape)
        }
        dialog.setOnShowListener { renderPage(1) }
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (resources.displayMetrics.heightPixels * 0.88f).toInt()
        )
    }

    /**
     * Uses Android's native print framework for printers exposed by an installed
     * Android Print Service (for example Mopria or a vendor Wi-Fi print service).
     * This is a real PDF print path, separate from the unfinished HP 1020 USB driver.
     */
    private fun printPdfWithAndroidService() {
        val uri = selectedPdf
        if (uri == null) {
            status.text = "ابتدا فایل PDF یا عکس را انتخاب کنید."
            return
        }
        val jobName = "Universal Print - ${queryDisplayName(uri) ?: if (selectedImage) "image" else "document.pdf"}"
        if (selectedImage) {
            try {
                androidx.print.PrintHelper(this).apply {
                    scaleMode = androidx.print.PrintHelper.SCALE_MODE_FIT
                    colorMode = androidx.print.PrintHelper.COLOR_MODE_COLOR
                }.printBitmap(jobName, uri)
                status.text = "تصویر به سرویس چاپ اندروید تحویل شد. برای Canon G3060 چاپگر را از Mopria انتخاب کن."
            } catch (e: Exception) {
                status.text = "ارسال تصویر به سرویس چاپ اندروید ناموفق بود: ${e.message ?: "خطای نامشخص"}"
            }
            return
        }
        val printManager = getSystemService(Context.PRINT_SERVICE) as PrintManager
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
    /** Firmware action is selected from the currently attached printer profile. */
    private fun downloadSelectedPrinterFirmware() {
        val device = selectedDevice
        if (device == null) { status.text = "ابتدا پرینتر را با USB وصل و شناسایی کن."; return }
        val profile = PrinterProfileCatalog.find(device)
        if (profile == null) { status.text = "مدل هنوز در کاتالوگ نیست؛ اتصال اینترنت را بررسی و دوباره اسکن کن."; return }
        if (profile.engine == PrinterProfileCatalog.Engine.FOO2ZJS_HP1020) { downloadHp1020Firmware(); return }
        if (profile.firmware == null) {
            status.text = if (profile.requiresFirmware)
                "مدل ${profile.model} به Firmware نیاز دارد، اما فایل معتبر و دارای SHA-256 هنوز در کاتالوگ نیست؛ Firmware مدل دیگری را ارسال نکن."
            else "مدل ${profile.model} شناسایی شد. در کاتالوگ فعلی برای این مدل Firmware جداگانه تعریف نشده است؛ فایل مدل دیگری را جایگزین نکن."
            return
        }
        val key = "%04X_%04X".format(device.vendorId, device.productId)
        if (key in firmwareDownloadInProgress) { status.text = "دریافت Firmware همین مدل در حال انجام است."; return }
        firmwareDownloadInProgress.add(key)
        status.text = "در حال دریافت Firmware مخصوص ${profile.model}..."
        worker.execute {
            val result = runCatching {
                val firmwareFile = PrinterProfileCatalog.downloadFirmware(profile, File(filesDir, "firmware/$key"))
                val transfer = if (selectedDevice?.deviceId == device.deviceId && usb.hasPermission(device)) {
                    usb.uploadProfileFirmware(device, profile, firmwareFile) { sent ->
                        runOnUiThread { status.text = "در حال ارسال بسته داده مخصوص ${profile.model}: $sent بایت" }
                    }
                } else "بسته Firmware دانلود و SHA-256 آن تأیید شد؛ برای ارسال، مجوز USB لازم است."
                firmwareFile to transfer
            }
            runOnUiThread {
                firmwareDownloadInProgress.remove(key)
                if (result.isSuccess) {
                    firmwareDownloaded.add(key)
                    val transfer = result.getOrNull()!!.second
                    if (transfer.startsWith("ارسال Firmware تأییدشده به پایان رسید:")) {
                        firmwareTransferredProfiles.add(key)
                    }
                    status.text = "بسته مخصوص ${profile.model} دریافت و اعتبارسنجی شد.\n$transfer"
                } else {
                    status.text = "دریافت Firmware ناموفق بود: ${result.exceptionOrNull()?.message ?: "خطای نامشخص"}"
                }
            }
        }
    }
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
        val device = selectedDevice
        if (device == null) {
            status.text = "ابتدا پرینتر را متصل و شناسایی کن؛ فایل باید به مدل مشخصی نسبت داده شود."
            return
        }
        val profile = PrinterProfileCatalog.find(device)
        if (profile == null) {
            status.text = "برای این پرینتر پروفایل معتبر وجود ندارد؛ واردکردن Firmware متوقف شد."
            return
        }
        val isHp1005 = profile.vendorId == 0x03F0 && profile.productId == 0x1317
        if (profile.engine != PrinterProfileCatalog.Engine.FOO2ZJS_HP1020 && profile.firmware == null && !isHp1005) {
            status.text = "برای ${profile.model} هنوز نام، اندازه و SHA-256 فایل معتبر در کاتالوگ تعریف نشده؛ فایل ناشناس پذیرفته نمی‌شود."
            return
        }
        launchFirmwarePicker(profile, offline = false)
    }

    /** Preload a verified model-specific package without attaching that printer. */
    private fun chooseFirmwareOffline() {
        val profiles = PrinterProfileCatalog.firmwareImportProfiles()
        if (profiles.isEmpty()) {
            status.text = "در کاتالوگ فعلی Firmware قابل ورود وجود ندارد."
            return
        }
        val labels = profiles.map { profile ->
            val file = firmwareStorageFile(profile)
            val state = if (file?.isFile == true) "ذخیره‌شده آفلاین" else "نیازمند ورود فایل"
            "${profile.model} — $state"
        }.toTypedArray()
        android.app.AlertDialog.Builder(this)
            .setTitle("انتخاب مدل برای افزودن Firmware آفلاین")
            .setItems(labels) { _, index -> launchFirmwarePicker(profiles[index], offline = true) }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun firmwareStorageFile(profile: PrinterProfileCatalog.Profile): File? {
        return when {
            profile.engine == PrinterProfileCatalog.Engine.FOO2ZJS_HP1020 -> savedFirmwareFile
            profile.vendorId == 0x03F0 && profile.productId == 0x1317 -> savedHp1005FirmwareFile
            profile.firmware != null -> File(
                filesDir,
                "firmware/%04X_%04X/%s".format(profile.vendorId, profile.productId, profile.firmware.fileName)
            )
            else -> null
        }
    }

    private fun launchFirmwarePicker(profile: PrinterProfileCatalog.Profile, offline: Boolean) {
        firmwarePickerProfile = profile
        firmwareImportOffline = offline
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, REQUEST_FIRMWARE)
    }

    private fun uploadFirmware() {
        val device = selectedDevice
        if (device == null) { status.text = "ابتدا پرینتر را شناسایی کن."; return }
        if (!usb.hasPermission(device)) { status.text = "ابتدا مجوز USB را صادر کن."; return }
        val profile = PrinterProfileCatalog.find(device)
        if (profile == null) { status.text = "برای این پرینتر پروفایل معتبر وجود ندارد؛ ارسال بسته متوقف شد."; return }
        if (profile.engine == PrinterProfileCatalog.Engine.FOO2ZJS_HP1020) {
            if (!savedFirmwareFile.isFile) { status.text = "Firmware مخصوص HP LaserJet 1020 هنوز وارد برنامه نشده؛ فایل sihp1020.dl را انتخاب کن."; chooseFirmware(); return }
            transferSavedFirmware(device, false)
            return
        }
        if (device.vendorId == 0x03F0 && device.productId == 0x1317) {
            if (!savedHp1005FirmwareFile.isFile) { status.text = "فایل اصلی HP با نام sihp1005.img را وارد کن؛ برنامه اندازه و SHA-256 آن را بررسی و به sihp1005.dl تبدیل می‌کند."; chooseFirmware(); return }
            confirmHp1005FirmwareAndUpload(device, false)
            return
        }
        val asset = profile.firmware
        if (asset == null) { status.text = "برای ${profile.model} بسته Firmware در کاتالوگ معتبر تعریف نشده است؛ فایل مدل دیگری را ارسال نکن."; return }
        val key = "%04X_%04X".format(device.vendorId, device.productId)
        val packageFile = File(filesDir, "firmware/$key/${asset.fileName}")
        if (!packageFile.isFile) { status.text = "بسته این مدل هنوز دریافت نشده است؛ ابتدا گزینه دریافت Firmware پرینتر متصل را اجرا کن."; return }
        status.text = "در حال ارسال بسته تأییدشده ${profile.model}..."
        worker.execute {
            val result = runCatching {
                usb.uploadProfileFirmware(device, profile, packageFile) { sent ->
                    runOnUiThread { status.text = "در حال ارسال بسته: $sent بایت" }
                }
            }
            runOnUiThread {
                if (result.isSuccess && result.getOrNull()!!.startsWith("ارسال Firmware تأییدشده به پایان رسید:")) {
                    firmwareTransferredProfiles.add(key)
                }
                status.text = result.getOrNull() ?: "ارسال بسته ناموفق بود: ${result.exceptionOrNull()?.message ?: "خطای نامشخص"}"
            }
        }
    }

    private fun maybeAutoUploadHp1005Firmware(device: UsbDevice) {
        if (hp1005FirmwareTransferredThisSession || firmwareUploadInProgress) return
        if (!savedHp1005FirmwareFile.isFile) {
            status.text = status.text.toString() + "\n\nبرای HP LaserJet 1005، فایل اصلی HP با نام sihp1005.img را وارد کن؛ برنامه آن را با SHA-256 بررسی و به sihp1005.dl تبدیل می‌کند. پس از آن در اتصال‌های بعدی خودکار ارسال می‌شود."
            return
        }
        confirmHp1005FirmwareAndUpload(device, true)
    }

    private fun confirmHp1005FirmwareAndUpload(device: UsbDevice, automatic: Boolean) {
        val prefs = getSharedPreferences("firmware_import", Context.MODE_PRIVATE)
        if (prefs.getBoolean("hp1005_03f0_1317_confirmed", false)) {
            transferHp1005Firmware(device, automatic)
            return
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("تأیید Firmware مدل HP 1005")
            .setMessage("فایل sihp1005.img اصلی با اندازه و SHA-256 رسمی بررسی و به قالب HPDL تبدیل می‌شود. اگر فایل .dl را مستقیماً وارد کرده‌ای، ساختار و checksum آن بررسی شده اما منشأ آن از روی فایل .dl به‌تنهایی قابل اثبات نیست. P1005 و HP 1005 کلاسیک دو مدل متفاوت‌اند. پس از تأیید، برنامه آن را در اتصال‌های بعدی خودکار ارسال می‌کند.")
            .setNegativeButton("لغو", null)
            .setPositiveButton("تأیید و ارسال") { _, _ ->
                prefs.edit().putBoolean("hp1005_03f0_1317_confirmed", true).apply()
                transferHp1005Firmware(device, automatic)
            }
            .show()
    }

    private fun transferHp1005Firmware(device: UsbDevice, automatic: Boolean) {
        if (firmwareUploadInProgress || hp1005FirmwareTransferredThisSession) return
        firmwareUploadInProgress = true
        status.text = if (automatic) "Firmware مخصوص HP 1005 پیدا شد؛ در حال ارسال..." else "در حال ارسال Firmware مخصوص HP 1005؛ کابل را جدا نکن."
        worker.execute {
            val result = try {
                usb.uploadHp1005Firmware(device, savedHp1005FirmwareFile) { sent ->
                    runOnUiThread { status.text = "ارسال Firmware HP 1005: $sent بایت" }
                }
            } catch (e: Exception) { "ارسال Firmware ناموفق بود: ${e.message ?: "خطای نامشخص"}" }
            runOnUiThread {
                firmwareUploadInProgress = false
                if (result.startsWith("ارسال Firmware HP 1005 با موفقیت")) {
                    hp1005FirmwareTransferredThisSession = true
                    firmwareTransferredProfiles.add("03F0_1317")
                }
                status.text = (if (automatic) "ارسال خودکار HP 1005\n" else "") + result
            }
        }
    }

    private fun maybeAutoUploadFirmware(device: UsbDevice) {
        if (firmwareTransferredThisSession || firmwareUploadInProgress) return
        if (!savedFirmwareFile.isFile || savedFirmwareFile.length() <= 0L) {
            status.text = status.text.toString() + "\n\nبرای ارسال خودکار، فایل sihp1020.dl را فقط یک‌بار وارد برنامه کن."
            return
        }
        transferSavedFirmware(device, true)
    }

    /**
     * Reloads a previously verified catalog firmware package after USB reconnect
     * or printer power cycle. The package is re-verified immediately before send.
     */
    private fun maybeAutoUploadProfileFirmware(
        device: UsbDevice,
        profile: PrinterProfileCatalog.Profile
    ) {
        val key = "%04X_%04X".format(device.vendorId, device.productId)
        if (key in firmwareTransferredProfiles || firmwareUploadInProgress) return
        val asset = profile.firmware ?: return
        val packageFile = File(filesDir, "firmware/$key/${asset.fileName}")
        if (!packageFile.isFile || packageFile.length() !in asset.minBytes..asset.maxBytes) {
            status.text = status.text.toString() +
                "\n\nبرای ارسال خودکار ${profile.model}، ابتدا Firmware همین مدل را از تنظیمات دریافت کنید."
            return
        }
        firmwareUploadInProgress = true
        status.text = status.text.toString() + "\nدر حال ارسال خودکار Firmware مخصوص ${profile.model}..."
        worker.execute {
            val result = runCatching {
                usb.uploadProfileFirmware(device, profile, packageFile) { sent ->
                    runOnUiThread {
                        if (selectedDevice?.deviceId == device.deviceId)
                            status.text = "در حال ارسال Firmware مخصوص ${profile.model}: $sent بایت"
                    }
                }
            }
            runOnUiThread {
                firmwareUploadInProgress = false
                val message = result.getOrNull()
                    ?: "ارسال خودکار Firmware ناموفق بود: ${result.exceptionOrNull()?.message ?: "خطای نامشخص"}"
                if (selectedDevice?.deviceId == device.deviceId) {
                    if (message.startsWith("ارسال Firmware تأییدشده به پایان رسید:"))
                        firmwareTransferredProfiles.add(key)
                    status.text = "Firmware خودکار ${profile.model}\n$message"
                }
            }
        }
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

    private fun printHp1020Usb(firstPage: Int = 1, lastPage: Int = Int.MAX_VALUE) {
        val uri = selectedPdf
        if (uri == null) {
            status.text = "ابتدا فایل PDF یا عکس را انتخاب کنید."
            return
        }
        val pageCount = if (selectedImage) 1 else try {
            contentResolver.openFileDescriptor(uri, "r")?.use { fd -> PdfRenderer(fd).use { it.pageCount } } ?: 0
        } catch (_: Exception) { 0 }
        if (pageCount < 1 || firstPage < 1 || lastPage < firstPage || firstPage > pageCount) {
            status.text = "بازه صفحات معتبر نیست."
            return
        }
        printUsbPages((firstPage..minOf(lastPage, pageCount)).toList())
    }

    private fun printUsbPages(pages: List<Int>, forceLandscape: Boolean? = null) {
        val device = selectedDevice
        val uri = selectedPdf
        if (device == null || uri == null) {
            status.text = "ابتدا پرینتر را وصل و فایل PDF یا عکس را انتخاب کنید."
            return
        }
        val catalogProfile = PrinterProfileCatalog.find(device)
        val profile = catalogProfile?.takeIf { PrintEngineRegistry.canPrint(it) }
            ?: selectedDeviceId?.takeIf { selectedDevice?.deviceId == device.deviceId }
                ?.let { PrinterProfileCatalog.fromDeviceId(device, it) }
        if (profile == null || !PrintEngineRegistry.canPrint(profile)) {
            status.text = "موتور چاپ تأییدشده برای این مدل موجود نیست؛ زبان چاپ سازگار از طریق IEEE-1284 اعلام نشده است."
            return
        }
        val descriptor = PrintEngineRegistry.find(profile.engine)
        if (descriptor == null) {
            status.text = "موتور انتخاب‌شده در این نسخه از برنامه نصب نشده است."
            return
        }
        val hasBulkOut = usb.hasCompatibleBulkOut(device, profile)
        val route = PrintRouteResolver.resolve(
            PrintRouteRequest(
                identity = PrinterIdentity(device.vendorId, device.productId, device.manufacturerName, device.productName),
                capabilities = PrinterCapabilities(
                    acceptedFormats = descriptor.requiredPrinterFormats,
                    usbBulkOut = hasBulkOut,
                    evidence = "پروفایل تأییدشده USB برای ${profile.model}"
                ),
                inputFormat = if (selectedImage) PrintDataFormat.IMAGE else PrintDataFormat.PDF
            ),
            preferredEngine = profile.engine
        )
        if (route == null || route.engine != profile.engine || route.outputFormat != descriptor.emittedFormat) {
            status.text = "با اطلاعات و قابلیت‌های تأییدشده این پرینتر مسیر چاپ امنی پیدا نشد."
            return
        }
        if (!usb.hasPermission(device)) {
            status.text = "مجوز USB برای چاپگر صادر نشده است."
            return
        }
        val profileKey = "%04X_%04X".format(device.vendorId, device.productId)
        val requiresProfileFirmware = profile.requiresFirmware ||
            profile.engine == PrinterProfileCatalog.Engine.FOO2XQX || profile.firmware != null
        if ((profile.engine == PrinterProfileCatalog.Engine.FOO2ZJS_HP1020 && !firmwareTransferredThisSession) ||
            (requiresProfileFirmware && profileKey !in firmwareTransferredProfiles)) {
            status.text = if (profile.engine == PrinterProfileCatalog.Engine.FOO2ZJS_HP1020)
                "ابتدا Firmware رسمی این HP 1020 را پس از روشن‌کردن چاپگر ارسال کنید."
            else if (requiresProfileFirmware && profile.firmware == null)
                "این مدل به Firmware نیاز دارد، اما بسته معتبر و دارای SHA-256 هنوز در کاتالوگ نیست؛ چاپ متوقف شد."
            else "ابتدا بسته تأییدشده همین مدل را از بخش Firmware دریافت و به پرینتر ارسال کنید."
            return
        }
        if (pages.isEmpty()) {
            status.text = "هیچ صفحه‌ای برای چاپ انتخاب نشده است."
            return
        }
        val portraitFeedLandscape = descriptor.requiresRotatedLandscapeFeed
        status.text = "در حال آماده‌سازی صفحات انتخاب‌شده..."
        worker.execute {
            val result = try {
                val rasterizer = PdfRasterizer(contentResolver, cacheDir)
                val engine = Foo2zjsEngine()
                val xqxEngine = if (profile.engine == PrinterProfileCatalog.Engine.FOO2XQX) Foo2xqxEngine() else null
                val pcl5eEncoder = if (profile.engine == PrinterProfileCatalog.Engine.PCL5E) Pcl5eRasterEncoder() else null
                val postScriptEncoder = if (profile.engine == PrinterProfileCatalog.Engine.POSTSCRIPT) PostScriptRasterEncoder() else null
                val jobDir = File(cacheDir, "usb-print-jobs").apply { mkdirs() }
                val report = StringBuilder("تعداد صفحات درخواستی: ${pages.size}\n")
                for (sourcePageNumber in pages) {
                    val raster = if (selectedImage) rasterizer.rasterizeImage(
                        uri, 600, forceLandscape, selectedImageCrop, portraitFeedLandscape
                    ) else rasterizer.rasterize(
                        uri, 600, sourcePageNumber, sourcePageNumber, forceLandscape, portraitFeedLandscape
                    )
                    val page = raster.pages.firstOrNull()
                        ?: throw IOException("رندر صفحه $sourcePageNumber خروجی نداشت.")
                    val extension = when (profile.engine) {
                        PrinterProfileCatalog.Engine.PCL5E -> "pcl"
                        PrinterProfileCatalog.Engine.POSTSCRIPT -> "ps"
                        else -> "prn"
                    }
                    val printData = File(jobDir, "page-$sourcePageNumber.$extension")
                    when (profile.engine) {
                        PrinterProfileCatalog.Engine.FOO2XQX -> xqxEngine!!.convertPbmToXqx(page.file, printData, page.width, page.height)
                        PrinterProfileCatalog.Engine.PCL5E -> pcl5eEncoder!!.convertPbm(page.file, printData, 600)
                        PrinterProfileCatalog.Engine.POSTSCRIPT -> postScriptEncoder!!.convertPbm(page.file, printData, 600)
                        else -> engine.convertPbmToZj(page.file, printData, page.width, page.height, if (profile.engine == PrinterProfileCatalog.Engine.FOO2ZJS_HP1020) "-z1" else profile.engineOption)
                    }
                    runOnUiThread { status.text = "صفحه $sourcePageNumber: در حال ارسال به پرینتر..." }
                    val sent = usb.sendPrintData(device, profile, printData) { bytes ->
                        runOnUiThread { status.text = "صفحه $sourcePageNumber: $bytes بایت ارسال شد..." }
                    }
                    report.append("صفحه $sourcePageNumber: $sent\n")
                    if (!PrintTransferStatus.isSuccessful(sent)) break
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
                selectedImageCrop = null
                rasterSummary = null
                val kind = if (selectedImage) "تصویر" else "PDF"
                status.text = "$kind انتخاب شد: ${queryDisplayName(uri) ?: uri.lastPathSegment}\nصفحه روی کاغذ A4 و بدون برش تنظیم می‌شود."
            } else {
                val profile = firmwarePickerProfile
                val device = selectedDevice?.takeIf {
                    profile != null && profile.vendorId == it.vendorId && profile.productId == it.productId
                }
                if (profile == null || (!firmwareImportOffline && device == null)) {
                    status.text = "مدل پرینتر معتبر نیست یا اتصال هنگام انتخاب فایل تغییر کرده است."
                    firmwarePickerProfile = null
                    firmwareImportOffline = false
                    return
                }
                val pickedName = queryDisplayName(uri)
                try {
                    if (profile.engine == PrinterProfileCatalog.Engine.FOO2ZJS_HP1020) {
                        if (pickedName == null || !pickedName.equals("sihp1020.dl", ignoreCase = true))
                            throw IOException("نام فایل باید دقیقاً sihp1020.dl باشد.")
                        savedFirmwareFile.parentFile?.mkdirs()
                        val temp = File(savedFirmwareFile.parentFile, "sihp1020.dl.import")
                        contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(temp).use { output -> input.copyTo(output); output.fd.sync() }
                        } ?: throw IOException("خواندن فایل انتخاب‌شده ناموفق بود")
                        val hpdlHeader = byteArrayOf(0x1b, 0x25, 0x2d, 0x31, 0x32, 0x33, 0x34, 0x35, 0x58, 0x40, 0x50, 0x4a, 0x4c)
                        val headerOk = FileInputStream(temp).use { input ->
                            val prefix = ByteArray(hpdlHeader.size)
                            input.read(prefix) == hpdlHeader.size && prefix.contentEquals(hpdlHeader)
                        }
                        if (temp.length() !in MIN_FIRMWARE_BYTES..MAX_FIRMWARE_BYTES || !headerOk) {
                            temp.delete()
                            throw IOException("اندازه یا سربرگ HPDL فایل Firmware معتبر نیست.")
                        }
                        if (savedFirmwareFile.exists()) savedFirmwareFile.delete()
                        if (!temp.renameTo(savedFirmwareFile)) throw IOException("ذخیره Firmware ناموفق بود.")
                        firmwareTransferredThisSession = false
                        status.text = "Firmware مدل 1020 ذخیره شد؛ پس از اتصال، ارسال آفلاین انجام می‌شود."
                        if (!firmwareImportOffline && device != null && usb.hasPermission(device)) maybeAutoUploadFirmware(device)
                    } else if (profile.vendorId == 0x03F0 && profile.productId == 0x1317) {
                        val isDl = pickedName?.equals("sihp1005.dl", ignoreCase = true) == true
                        val isImg = pickedName?.equals("sihp1005.img", ignoreCase = true) == true
                        if (!isDl && !isImg)
                            throw IOException("فقط فایل اصلی sihp1005.img یا فایل تبدیل‌شده sihp1005.dl مخصوص HP LaserJet 1005 پذیرفته می‌شود؛ P1005 و 1020 متفاوت‌اند.")
                        val directory = savedHp1005FirmwareFile.parentFile ?: throw IOException("مسیر ذخیره‌سازی نامعتبر است.")
                        if (!directory.exists() && !directory.mkdirs()) throw IOException("ساخت پوشه Firmware ناموفق بود.")
                        val tempDl = File(directory, "sihp1005.dl.import")
                        val tempImage = File(directory, "sihp1005.img.import")
                        try {
                            if (tempDl.exists()) tempDl.delete()
                            if (isImg) {
                                contentResolver.openInputStream(uri)?.use { input ->
                                    FileOutputStream(tempImage).use { output -> input.copyTo(output); output.fd.sync() }
                                } ?: throw IOException("خواندن فایل اصلی HP 1005 ناموفق بود.")
                                if (!Hp1005FirmwareFormat.isVerifiedImage(tempImage))
                                    throw IOException("فایل اصلی HP 1005 با اندازه 116892 بایت و SHA-256 رسمی مطابقت ندارد.")
                                Hp1005FirmwareConverter.convert(tempImage, tempDl)
                            } else {
                                contentResolver.openInputStream(uri)?.use { input ->
                                    FileOutputStream(tempDl).use { output -> input.copyTo(output); output.fd.sync() }
                                } ?: throw IOException("خواندن فایل HPDL انتخاب‌شده ناموفق بود.")
                            }
                            if (!Hp1005FirmwareFormat.isValidDownload(tempDl))
                                throw IOException("قالب HPDL، طول فایل یا checksum معتبر نیست.")
                            if (savedHp1005FirmwareFile.exists() && !savedHp1005FirmwareFile.delete())
                                throw IOException("جایگزینی Firmware قبلی ناموفق بود.")
                            if (!tempDl.renameTo(savedHp1005FirmwareFile))
                                throw IOException("ذخیره Firmware تبدیل‌شده ناموفق بود.")
                        } finally {
                            tempImage.delete()
                            tempDl.delete()
                        }
                        hp1005FirmwareTransferredThisSession = false
                        status.text = if (isImg)
                            "فایل اصلی HP 1005 با SHA-256 تأیید شد، به قالب رسمی HPDL تبدیل و برای استفاده آفلاین ذخیره شد."
                        else
                            "ساختار HPDL و checksum فایل sihp1005.dl تأیید و برای استفاده آفلاین ذخیره شد."
                        if (!firmwareImportOffline && device != null && usb.hasPermission(device)) maybeAutoUploadHp1005Firmware(device)
                    } else {
                        val asset = profile.firmware ?: throw IOException("برای این مدل Firmware معتبر تعریف نشده است.")
                        if (pickedName == null || !pickedName.equals(asset.fileName, ignoreCase = true))
                            throw IOException("نام فایل باید دقیقاً ${asset.fileName} باشد.")
                        val key = "%04X_%04X".format(profile.vendorId, profile.productId)
                        val directory = File(filesDir, "firmware/$key")
                        if (!directory.exists() && !directory.mkdirs()) throw IOException("ساخت پوشه Firmware ناموفق بود.")
                        val destination = File(directory, asset.fileName)
                        val temp = File(directory, asset.fileName + ".import")
                        contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(temp).use { output -> input.copyTo(output); output.fd.sync() }
                        } ?: throw IOException("خواندن فایل انتخاب‌شده ناموفق بود")
                        val digest = java.security.MessageDigest.getInstance("SHA-256")
                            .digest(temp.readBytes()).joinToString("") { "%02x".format(it) }
                        if (temp.length() !in asset.minBytes..asset.maxBytes || digest != asset.sha256) {
                            temp.delete()
                            throw IOException("اندازه یا SHA-256 فایل با Firmware تأییدشده ${profile.model} مطابقت ندارد.")
                        }
                        if (destination.exists() && !destination.delete()) {
                            temp.delete()
                            throw IOException("جایگزینی Firmware قبلی ناموفق بود.")
                        }
                        if (!temp.renameTo(destination)) throw IOException("ذخیره Firmware ناموفق بود.")
                        firmwareTransferredProfiles.remove(key)
                        status.text = "Firmware تأییدشده ${profile.model} ذخیره شد؛ از این پس ارسال آن بدون اینترنت انجام می‌شود."
                        if (!firmwareImportOffline && device != null && usb.hasPermission(device)) maybeAutoUploadProfileFirmware(device, profile)
                    }
                } catch (e: Exception) {
                    status.text = "واردکردن Firmware ناموفق بود: ${e.message ?: "خطای نامشخص"}"
                } finally {
                    firmwarePickerProfile = null
                    firmwareImportOffline = false
                }
            }
        } else if (requestCode == REQUEST_FIRMWARE) {
            firmwarePickerProfile = null
            firmwareImportOffline = false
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
