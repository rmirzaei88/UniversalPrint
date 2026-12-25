package com.universalprint.app

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import java.io.InputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/** USB host discovery and a non-destructive interface/endpoint diagnostic layer. */
class UsbPrinterManager(context: Context) {
    private val appCacheDir = context.cacheDir
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager

    data class PrinterInfo(
        val device: UsbDevice,
        val displayName: String,
        val isHpLaserJet1020: Boolean,
        val bulkOutCount: Int
    )

    data class EndpointInfo(
        val interfaceId: Int,
        val interfaceClass: Int,
        val endpointAddress: Int,
        val direction: String,
        val type: String,
        val maxPacketSize: Int
    )

    fun findPrinters(): List<PrinterInfo> = usbManager.deviceList.values.mapNotNull { device ->
        val outCount = (0 until device.interfaceCount).sumOf { i ->
            val intf = device.getInterface(i)
            (0 until intf.endpointCount).count { e ->
                val ep = intf.getEndpoint(e)
                ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK && ep.direction == UsbConstants.USB_DIR_OUT
            }
        }
        val hp = device.vendorId == HP_VENDOR_ID && device.productId == HP_LASERJET_1020_PRODUCT_ID
        // Avoid treating arbitrary USB storage/HID devices as printers. HP 1020 is
        // explicitly accepted by VID/PID; other devices must expose Printer class 7.
        val hasPrinterClass = (0 until device.interfaceCount).any {
            device.getInterface(it).interfaceClass == USB_CLASS_PRINTER
        }
        // Some USB printers expose vendor-specific (0xFF) interfaces rather
        // than the standard Printer class. Include these as discovery candidates
        // for catalog lookup; do not send data until a reviewed profile exists.
        val hasVendorBulkOut = (0 until device.interfaceCount).any { i ->
            val intf = device.getInterface(i)
            intf.interfaceClass == USB_CLASS_VENDOR_SPECIFIC &&
                (0 until intf.endpointCount).any { e ->
                    val ep = intf.getEndpoint(e)
                    ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                        ep.direction == UsbConstants.USB_DIR_OUT
                }
        }
        if (outCount == 0 || (!hp && !hasPrinterClass && !hasVendorBulkOut)) return@mapNotNull null
        val name = device.productName?.takeIf { it.isNotBlank() }
            ?: "USB device (%04X:%04X)".format(device.vendorId, device.productId)
        PrinterInfo(device, name, hp, outCount)
    }

    fun hasPermission(device: UsbDevice): Boolean = usbManager.hasPermission(device)

    fun isPotentialPrinter(device: UsbDevice): Boolean {
        if ((0 until device.interfaceCount).any {
                device.getInterface(it).interfaceClass == USB_CLASS_PRINTER
            }) return true
        return (0 until device.interfaceCount).any { i ->
            val intf = device.getInterface(i)
            intf.interfaceClass == USB_CLASS_VENDOR_SPECIFIC &&
                (0 until intf.endpointCount).any { e ->
                    val ep = intf.getEndpoint(e)
                    ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                        ep.direction == UsbConstants.USB_DIR_OUT
                }
        }
    }

    fun open(device: UsbDevice): UsbDeviceConnection? {
        if (!hasPermission(device)) return null
        return usbManager.openDevice(device)
    }

    /** Reads descriptors exposed by Android. No print data is sent. */
    fun inspect(device: UsbDevice): List<EndpointInfo> {
        val result = mutableListOf<EndpointInfo>()
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            for (e in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(e)
                val direction = if (ep.direction == UsbConstants.USB_DIR_OUT) "OUT" else "IN"
                val type = when (ep.type) {
                    UsbConstants.USB_ENDPOINT_XFER_BULK -> "BULK"
                    UsbConstants.USB_ENDPOINT_XFER_INT -> "INTERRUPT"
                    UsbConstants.USB_ENDPOINT_XFER_ISOC -> "ISOCHRONOUS"
                    else -> "CONTROL"
                }
                result += EndpointInfo(intf.id, intf.interfaceClass, ep.address, direction, type, ep.maxPacketSize)
            }
        }
        return result
    }

    /** Claims and releases each interface to verify that Android can access it safely. */
    fun testInterfaceAccess(device: UsbDevice): String {
        val connection = open(device) ?: return "باز کردن دستگاه ناموفق بود؛ مجوز USB یا اتصال را بررسی کنید."
        try {
            if (device.interfaceCount == 0) return "دستگاه هیچ رابط USB قابل دسترسی ندارد."
            val results = mutableListOf<String>()
            for (i in 0 until device.interfaceCount) {
                val intf: UsbInterface = device.getInterface(i)
                val claimed = connection.claimInterface(intf, true)
                results += "رابط ${intf.id}: " + if (claimed) "دسترسی موفق" else "دسترسی ناموفق"
                if (claimed) connection.releaseInterface(intf)
            }
            return results.joinToString("\n")
        } finally {
            connection.close()
        }
    }

    /**
     * Selects a safe Bulk OUT route. Standard Printer Class is preferred.
     * Vendor-specific fallback is permitted only by an exact, reviewed catalog profile.
     * Ambiguous vendor-specific endpoints are rejected.
     */
    fun hasCompatibleBulkOut(device: UsbDevice, profile: PrinterProfileCatalog.Profile): Boolean =
        findBulkOutRoute(device, profile) != null

    private fun findBulkOutRoute(
        device: UsbDevice,
        profile: PrinterProfileCatalog.Profile
    ): Pair<UsbInterface, UsbEndpoint>? {
        if (profile.vendorId != device.vendorId || profile.productId != device.productId) return null
        val interfaces = (0 until device.interfaceCount).map { device.getInterface(it) }
        fun routeFor(intf: UsbInterface): Pair<UsbInterface, UsbEndpoint>? {
            for (e in 0 until intf.endpointCount) {
                val endpoint = intf.getEndpoint(e)
                if (endpoint.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                    endpoint.direction == UsbConstants.USB_DIR_OUT) return intf to endpoint
            }
            return null
        }
        interfaces.firstOrNull { it.interfaceClass == UsbConstants.USB_CLASS_PRINTER }
            ?.let { routeFor(it) }?.let { return it }

        if (!profile.allowVendorSpecificBulkOut || profile.engine != PrinterProfileCatalog.Engine.FOO2ZJS)
            return null
        val vendorRoutes = interfaces
            .filter { it.interfaceClass == USB_CLASS_VENDOR_SPECIFIC }
            .mapNotNull { routeFor(it) }
        // Never guess which of multiple vendor-specific output endpoints carries print data.
        return vendorRoutes.singleOrNull()
    }

    /** Backward-compatible name; routes the selected profile's actual output format over USB. */
    fun sendZjStream(device: UsbDevice, file: File, onProgress: (Long) -> Unit): String =
        sendPrintData(device, file, onProgress)

    /** Sends data produced by the selected preinstalled engine through a verified Bulk OUT endpoint. */
    fun sendPrintData(device: UsbDevice, file: File, onProgress: (Long) -> Unit): String =
        sendPrintData(device, PrinterProfileCatalog.find(device), file, onProgress)

    /** Sends data using a catalog profile or a temporary standards-verified profile. */
    fun sendPrintData(
        device: UsbDevice,
        profile: PrinterProfileCatalog.Profile?,
        file: File,
        onProgress: (Long) -> Unit
    ): String {
        if (profile == null)
            return "برای این پرینتر پروفایل تأییدشده‌ای وجود ندارد؛ ارسال متوقف شد."
        if (profile.vendorId != device.vendorId || profile.productId != device.productId)
            return "پروفایل با شناسه USB پرینتر مطابقت ندارد؛ ارسال متوقف شد."
        val descriptor = PrintEngineRegistry.find(profile.engine)
            ?: return "موتور چاپ این مدل در برنامه نصب نشده است."
        if (!file.isFile || file.length() <= 0L)
            return "فایل خروجی موتور چاپ خالی یا نامعتبر است."
        if (descriptor.emittedFormat == PrintDataFormat.XQX) {
            // foo2xqx emits a variable-length PJL preamble before the ,XQX chunk.
            // Reuse the same structural validator as the converter; checking byte 0
            // rejects every valid stream whose PJL preamble is present.
            val scanLength = minOf(file.length(), 64L * 1024L).toInt()
            if (scanLength < 12) return "سرآیند XQX ناقص است؛ ارسال USB متوقف شد."
            val header = ByteArray(scanLength)
            try {
                java.io.RandomAccessFile(file, "r").use { it.readFully(header) }
            } catch (e: java.io.IOException) {
                return "خواندن سرآیند XQX ناموفق بود: ${e.message ?: "خطای ورودی/خروجی"}"
            }
            if (!isValidXqxDocumentHeader(header))
                return "ساختار XQX خروجی موتور معتبر نیست؛ امضای ,XQX و سربرگ شروع سند بررسی نشدند."
        }
        if (descriptor.emittedFormat == PrintDataFormat.POSTSCRIPT) {
            val header = ByteArray(11)
            val read = FileInputStream(file).use { it.read(header) }
            val signature = "%!PS-Adobe".toByteArray(Charsets.US_ASCII)
            if (read < signature.size || !header.copyOf(signature.size).contentEquals(signature))
                return "سرآیند PostScript با خروجی موتور انتخاب‌شده مطابقت ندارد؛ ارسال USB متوقف شد."
        }

        val connection = open(device) ?: return "بازکردن USB ناموفق بود؛ مجوز اتصال را بررسی کنید."
        try {
            val route = findBulkOutRoute(device, profile)
                ?: return "مسیر Bulk OUT سازگار با پروفایل این پرینتر پیدا نشد؛ رابط USB مبهم یا تأییدنشده است و ارسال متوقف شد."
            val intf = route.first
            val endpoint = route.second
            if (!connection.claimInterface(intf, true)) return "گرفتن دسترسی رابط USB ناموفق بود."
            try {
                var sentTotal = 0L
                FileInputStream(file).buffered().use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        var offset = 0
                        while (offset < count) {
                            val sent = connection.bulkTransfer(endpoint, buffer, offset, count - offset, 30000)
                            if (sent <= 0)
                                return "ارسال داده چاپ پس از $sentTotal بایت متوقف شد (کد $sent). وضعیت چاپگر را بررسی کنید."
                            offset += sent
                            sentTotal += sent
                            onProgress(sentTotal)
                        }
                    }
                }
                return "داده ${descriptor.emittedFormat} به طول $sentTotal بایت از USB ارسال شد؛ این تأیید انتقال است، نه تأیید چاپ فیزیکی."
            } finally {
                connection.releaseInterface(intf)
            }
        } finally {
            connection.close()
        }
    }

    /** Sends only a catalog-declared, locally verified firmware asset to its matching USB printer. */
    fun uploadProfileFirmware(device: UsbDevice, profile: PrinterProfileCatalog.Profile, file: File, onProgress: (Long) -> Unit): String {
        val current = PrinterProfileCatalog.find(device)
        if (current == null || current.vendorId != profile.vendorId || current.productId != profile.productId)
            return "پروفایل با پرینتر متصل مطابقت ندارد؛ ارسال Firmware متوقف شد."
        val asset = profile.firmware ?: return "برای این مدل Firmware تعریف نشده است."
        if (file.name != asset.fileName || !file.isFile || file.length() !in asset.minBytes..asset.maxBytes)
            return "فایل Firmware با مشخصات کاتالوگ مطابقت ندارد."
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }
        if (digest != asset.sha256) return "اعتبارسنجی SHA-256 پیش از ارسال ناموفق بود."
        val connection = open(device) ?: return "مجوز یا اتصال USB در دسترس نیست."
        try {
            val route = findBulkOutRoute(device, profile)
                ?: return "مسیر Bulk OUT سازگار با پروفایل این پرینتر برای Firmware پیدا نشد؛ انتقال متوقف شد."
            val intf = route.first
            val endpoint = route.second
            if (!connection.claimInterface(intf, true)) return "دسترسی به رابط USB ناموفق بود."
            try {
                var total = 0L
                FileInputStream(file).buffered().use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        var offset = 0
                        while (offset < count) {
                            val sent = connection.bulkTransfer(endpoint, buffer, offset, count - offset, 30000)
                            if (sent <= 0) return "ارسال Firmware پس از $total بایت متوقف شد (کد $sent)."
                            offset += sent
                            total += sent
                            onProgress(total)
                        }
                    }
                }
                return "ارسال Firmware تأییدشده به پایان رسید: $total بایت. آماده‌بودن چاپگر باید با چاپ آزمایشی بررسی شود."
            } finally { connection.releaseInterface(intf) }
        } finally { connection.close() }
    }
    /** Uploads HP LaserJet 1005 firmware only to its exact reviewed USB identity. */
    fun uploadHp1005Firmware(device: UsbDevice, file: File, onProgress: (Long) -> Unit): String {
        if (device.vendorId != 0x03F0 || device.productId != 0x1317)
            return "Firmware HP 1005 فقط برای شناسه USB دقیق 03F0:1317 مجاز است."
        if (file.name != "sihp1005.dl" || !file.isFile || file.length() !in 100L * 1024L..256L * 1024L)
            return "فایل باید sihp1005.dl با اندازه معتبر باشد؛ انتقال متوقف شد."
        val signature = byteArrayOf(0x1b,0x25,0x2d,0x31,0x32,0x33,0x34,0x35,0x58,0x40,0x50,0x4a,0x4c)
        val prefix = ByteArray(signature.size)
        if (FileInputStream(file).use { it.read(prefix) != signature.size || !prefix.contentEquals(signature) })
            return "سربرگ HPDL فایل معتبر نیست؛ هیچ داده‌ای ارسال نشد."
        val profile = PrinterProfileCatalog.find(device)
            ?: return "پروفایل HP 1005 پیدا نشد؛ انتقال متوقف شد."
        val connection = open(device) ?: return "مجوز یا اتصال USB در دسترس نیست."
        try {
            val route = findBulkOutRoute(device, profile)
                ?: return "مسیر Bulk OUT تأییدشده برای HP 1005 پیدا نشد."
            val intf = route.first
            val endpoint = route.second
            if (!connection.claimInterface(intf, true)) return "دسترسی به رابط USB ناموفق بود."
            try {
                var total = 0L
                FileInputStream(file).buffered().use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        var offset = 0
                        while (offset < count) {
                            val sent = connection.bulkTransfer(endpoint, buffer, offset, count - offset, 30000)
                            if (sent <= 0) return "انتقال Firmware HP 1005 پس از $total بایت متوقف شد (کد $sent)."
                            offset += sent
                            total += sent
                            onProgress(total)
                        }
                    }
                }
                return "ارسال Firmware HP 1005 با موفقیت به پایان رسید: $total بایت؛ چاپ فیزیکی باید آزمایش شود."
            } finally { connection.releaseInterface(intf) }
        } finally { connection.close() }
    }

    /**
     * Stages and size-checks the complete firmware before touching the printer,
     * then streams it to the HP 1020 Bulk OUT endpoint.
     * A .dl extension alone does not prove that the file is valid for this model.
     */
    fun uploadHp1020Firmware(device: UsbDevice, fileName: String, input: InputStream, onProgress: (Long) -> Unit): String {
        // The official foo2zjs firmware filename for this model is sihp1020.dl.
        // Extension-only checks can accidentally send firmware for another printer.
        if (!fileName.substringAfterLast('/').equals("sihp1020.dl", ignoreCase = true)) {
            return "فقط Firmware رسمی مدل 1020 با نام sihp1020.dl پذیرفته می‌شود؛ هیچ داده‌ای ارسال نشد."
        }
        if (device.vendorId != HP_VENDOR_ID || device.productId != HP_LASERJET_1020_PRODUCT_ID) {
            return "برای جلوگیری از ارسال فایل اشتباه، فقط HP LaserJet 1020 پذیرفته می‌شود."
        }

        // Stage first: an unknown/oversized source must never leave a partial
        // firmware image on the printer merely because its size was unavailable.
        val stagedFirmware = File.createTempFile("hp1020-fw-", ".dl", appCacheDir)
        try {
            var stagedBytes = 0L
            FileOutputStream(stagedFirmware).buffered().use { output ->
                val stagingBuffer = ByteArray(16 * 1024)
                while (true) {
                    val count = input.read(stagingBuffer)
                    if (count < 0) break
                    if (count == 0) continue
                    if (stagedBytes + count > MAX_FIRMWARE_BYTES) {
                        return "حجم Firmware از حد مجاز ${MAX_FIRMWARE_BYTES} بایت بیشتر است؛ هیچ داده‌ای به چاپگر ارسال نشد."
                    }
                    output.write(stagingBuffer, 0, count)
                    stagedBytes += count
                }
            }
            if (stagedBytes == 0L) return "فایل Firmware خالی است؛ چیزی ارسال نشد."
            if (stagedBytes !in 100L * 1024L..256L * 1024L)
                return "اندازه Firmware مدل 1020 معتبر نیست؛ هیچ داده‌ای به چاپگر ارسال نشد."
            val hpdlHeader = byteArrayOf(
                0x1b, 0x25, 0x2d, 0x31, 0x32, 0x33, 0x34, 0x35, 0x58, 0x40, 0x50, 0x4a, 0x4c
            )
            val prefix = ByteArray(hpdlHeader.size)
            val headerOk = FileInputStream(stagedFirmware).use {
                it.read(prefix) == hpdlHeader.size && prefix.contentEquals(hpdlHeader)
            }
            if (!headerOk)
                return "سربرگ HPDL فایل Firmware مدل 1020 معتبر نیست؛ هیچ داده‌ای به چاپگر ارسال نشد."

            val connection = open(device) ?: return "باز کردن USB ناموفق بود؛ مجوز اتصال را بررسی کنید."
            try {
                var chosenInterface: UsbInterface? = null
                var chosenEndpoint: UsbEndpoint? = null
                val candidates = (0 until device.interfaceCount)
                    .map { device.getInterface(it) }
                    .filter { it.interfaceClass == USB_CLASS_PRINTER }
                search@ for (intf in candidates) {
                    for (e in 0 until intf.endpointCount) {
                        val endpoint = intf.getEndpoint(e)
                        if (endpoint.type == UsbConstants.USB_ENDPOINT_XFER_BULK &&
                            endpoint.direction == UsbConstants.USB_DIR_OUT) {
                            chosenInterface = intf
                            chosenEndpoint = endpoint
                            break@search
                        }
                    }
                }
                val intf = chosenInterface ?: return "رابط استاندارد Printer (کلاس ۷) دارای Bulk OUT پیدا نشد؛ برای جلوگیری از ارسال به رابط اشتباه، انتقال متوقف شد."
                val endpoint = chosenEndpoint ?: return "Endpoint خروجی USB پیدا نشد."
                if (!connection.claimInterface(intf, true)) return "گرفتن دسترسی رابط USB ناموفق بود."
                try {
                    var sentTotal = 0L
                    FileInputStream(stagedFirmware).buffered().use { firmware ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val count = firmware.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue
                            var offset = 0
                            while (offset < count) {
                                val sent = connection.bulkTransfer(endpoint, buffer, offset, count - offset, 10000)
                                if (sent <= 0) {
                                    return "انتقال Firmware در حدود $sentTotal بایت متوقف شد (کد: $sent). ممکن است Firmware ناقص به چاپگر رسیده باشد."
                                }
                                offset += sent
                                sentTotal += sent
                                onProgress(sentTotal)
                            }
                        }
                    }
                    return "ارسال $sentTotal بایت به پایان رسید. این فقط تأیید انتقال USB است؛ معتبر بودن Firmware و آماده‌شدن چاپگر هنوز باید روی دستگاه واقعی بررسی شود."
                } finally {
                    connection.releaseInterface(intf)
                }
            } finally {
                connection.close()
            }
        } finally {
            stagedFirmware.delete()
        }
    }

    companion object {
        const val HP_VENDOR_ID = 0x03F0
        const val HP_LASERJET_1020_PRODUCT_ID = 0x2B17
        private const val USB_CLASS_PRINTER = 7
        private const val USB_CLASS_VENDOR_SPECIFIC = 0xFF
        private const val MAX_FIRMWARE_BYTES = 8L * 1024L * 1024L
    }
}
