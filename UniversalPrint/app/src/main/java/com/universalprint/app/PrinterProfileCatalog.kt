package com.universalprint.app

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbConstants
import org.json.JSONObject
import org.json.JSONArray
import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Remote, data-only printer catalog.
 *
 * New models can be added to catalog.json without changing the Android source.
 * Only print engines shipped and reviewed in this APK are selectable. Remote
 * packages are limited to model profiles and firmware/data assets; this class
 * never downloads executable code.
 */
object PrinterProfileCatalog {
    enum class Engine { FOO2ZJS_HP1020, FOO2ZJS, FOO2XQX, PCL5E, POSTSCRIPT, UNSUPPORTED }

    data class FirmwareAsset(
        val fileName: String,
        val url: String,
        val sha256: String,
        val minBytes: Long,
        val maxBytes: Long
    )

    data class Profile(
        val vendorId: Int,
        val productId: Int,
        val model: String,
        val engine: Engine,
        val engineOption: String = "",
        val firmware: FirmwareAsset? = null,
        val requiresFirmware: Boolean = firmware != null,
        val allowVendorSpecificBulkOut: Boolean = false,
        val source: String = "remote"
    )

    // Offline baseline: exact USB IDs and only reviewed engines/firmware metadata.
    // The online catalog may add newer profiles; these identities remain available
    // on a fresh install with no network connection.
    private val builtIn = listOf(
        Profile(0x03F0, 0x2B17, "HP LaserJet 1020", Engine.FOO2ZJS_HP1020, source = "built-in"),
        Profile(
            0x03F0, 0x3E17, "HP LaserJet P1006", Engine.FOO2XQX,
            firmware = FirmwareAsset(
                "sihpP1006.dl",
                "https://github.com/Abez-B/bureprint/releases/download/v0.2.1/sihpP1006.dl",
                "b9293c793ea8666b6ea9fd624c2bb1f00ef697c3e710cf1189396442df7ad2a2",
                222891L, 222891L
            ),
            source = "built-in"
        ),
        Profile(
            0x03F0, 0x3D17, "HP LaserJet P1005", Engine.FOO2XQX,
            firmware = FirmwareAsset(
                "sihpP1005.dl",
                "https://github.com/Abez-B/bureprint/releases/download/v0.2.1/sihpP1005.dl",
                "bee151ceaa27cb54e3bf632b01e66023b6ce3c9ff86c13f6699d4e4d796fde6a",
                222779L, 222779L
            ),
            source = "built-in"
        ),
        Profile(0x03F0, 0x5D17, "HP LaserJet P2035", Engine.FOO2ZJS,
            engineOption = "-z1", allowVendorSpecificBulkOut = true, source = "built-in"),
        Profile(0x03F0, 0x002A, "HP LaserJet Pro P1102", Engine.FOO2ZJS,
            engineOption = "-z2", source = "built-in"),
        Profile(0x03F0, 0x1317, "HP LaserJet 1005", Engine.FOO2ZJS,
            engineOption = "-z0", requiresFirmware = true,
            allowVendorSpecificBulkOut = true, source = "built-in"),
        Profile(0x03F0, 0x942A, "HP LaserJet Pro M12a", Engine.FOO2ZJS,
            engineOption = "-z2", allowVendorSpecificBulkOut = true, source = "built-in"),
        Profile(0x04A9, 0x18C3, "Canon PIXMA G3060", Engine.UNSUPPORTED, source = "built-in")
    )

    @Volatile private var downloadedProfiles: List<Profile> = emptyList()

    /** Restore the last successfully validated catalog so known printers remain usable offline. */
    @Synchronized
    fun loadCached(context: Context): Int {
        return try {
            val raw = context.getSharedPreferences("printer_catalog_cache", Context.MODE_PRIVATE)
                .getString("profiles", null) ?: return downloadedProfiles.size
            val array = JSONArray(raw)
            val restored = mutableListOf<Profile>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val vid = item.optInt("vendorId", -1)
                val pid = item.optInt("productId", -1)
                val model = item.optString("model").trim()
                val engine = runCatching { Engine.valueOf(item.optString("engine")) }.getOrNull() ?: continue
                if (vid !in 0..0xFFFF || pid !in 0..0xFFFF || model.isBlank() ||
                    engine == Engine.FOO2ZJS_HP1020 || builtIn.any { it.vendorId == vid && it.productId == pid }) continue
                val option = item.optString("engineOption").take(32)
                if (engine == Engine.FOO2ZJS && option !in setOf("-z0", "-z1", "-z2", "-z3")) continue
                if (engine != Engine.FOO2ZJS && option.isNotBlank()) continue
                val fw = item.optJSONObject("firmware")
                val asset = if (fw == null) null else {
                    val fileName = fw.optString("fileName")
                    val url = fw.optString("url")
                    val sha = fw.optString("sha256").lowercase()
                    val min = fw.optLong("minBytes", -1)
                    val max = fw.optLong("maxBytes", -1)
                    if (!fileName.matches(Regex("[A-Za-z0-9._-]{1,100}")) ||
                        !url.startsWith("https://") || !sha.matches(Regex("[0-9a-f]{64}")) ||
                        min <= 0 || max < min || max > MAX_FIRMWARE_BYTES) continue
                    FirmwareAsset(fileName, url, sha, min, max)
                }
                val allowVendor = item.optBoolean("allowVendorSpecificBulkOut", false)
                val known = setOf(0x03F0 to 0x1317, 0x03F0 to 0x5D17, 0x03F0 to 0x942A)
                if (allowVendor && (engine != Engine.FOO2ZJS || (vid to pid) !in known)) continue
                restored += Profile(vid, pid, model, engine, option, asset,
                    item.optBoolean("requiresFirmware", asset != null), allowVendor, "cached")
            }
            downloadedProfiles = restored.distinctBy { it.vendorId to it.productId }
            downloadedProfiles.size
        } catch (_: Exception) {
            downloadedProfiles.size
        }
    }

    private fun persistCache(context: Context) {
        val array = JSONArray()
        downloadedProfiles.forEach { p ->
            val item = JSONObject()
                .put("vendorId", p.vendorId).put("productId", p.productId)
                .put("model", p.model).put("engine", p.engine.name)
                .put("engineOption", p.engineOption)
                .put("requiresFirmware", p.requiresFirmware)
                .put("allowVendorSpecificBulkOut", p.allowVendorSpecificBulkOut)
            p.firmware?.let { fw ->
                item.put("firmware", JSONObject().put("fileName", fw.fileName)
                    .put("url", fw.url).put("sha256", fw.sha256)
                    .put("minBytes", fw.minBytes).put("maxBytes", fw.maxBytes))
            }
            array.put(item)
        }
        context.getSharedPreferences("printer_catalog_cache", Context.MODE_PRIVATE)
            .edit().putString("profiles", array.toString()).apply()
    }

    fun find(device: UsbDevice): Profile? {
        val vid = device.vendorId
        val pid = device.productId
        return builtIn.firstOrNull { it.vendorId == vid && it.productId == pid }
            ?: downloadedProfiles.firstOrNull { it.vendorId == vid && it.productId == pid }
    }

    /** Profiles for which this APK has a defined, model-specific firmware import path. */
    @Synchronized
    fun firmwareImportProfiles(): List<Profile> =
        (builtIn + downloadedProfiles)
            .distinctBy { it.vendorId to it.productId }
            .filter { profile ->
                profile.engine == Engine.FOO2ZJS_HP1020 ||
                    (profile.vendorId == 0x03F0 && profile.productId == 0x1317) ||
                    profile.firmware != null
            }
            .sortedBy { it.model.lowercase() }

    /**
     * Builds a temporary profile only when the printer explicitly reports a
     * language for which this APK ships a converter. No VID/PID mapping is persisted.
     */
    fun fromDeviceId(device: UsbDevice, deviceId: UsbPrinterDeviceIdReader.DeviceId): Profile? {
        val formats = PrinterCapabilityDetector.formatsFromCommandSets(deviceId.commandSets)
        val engine = when {
            PrintDataFormat.PCL5E in formats -> Engine.PCL5E
            PrintDataFormat.POSTSCRIPT in formats -> Engine.POSTSCRIPT
            else -> return null
        }
        val fallback = if (engine == Engine.PCL5E) "PCL5e" else "PostScript"
        val model = listOfNotNull(deviceId.manufacturer, deviceId.model)
            .joinToString(" ").trim().ifBlank { device.productName ?: "IEEE-1284 $fallback printer" }
        return Profile(
            vendorId = device.vendorId,
            productId = device.productId,
            model = model,
            engine = engine,
            source = "ieee1284"
        )
    }

    fun hasPrinterClass(device: UsbDevice): Boolean =
        (0 until device.interfaceCount).any {
            device.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_PRINTER
        }

    @Synchronized
    fun refreshFromNetwork(context: Context? = null): Int {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(CATALOG_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 15000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "UniversalPrint-Android")
                instanceFollowRedirects = true
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return downloadedProfiles.size
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_CATALOG_BYTES) { "Catalog is too large" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            val root = JSONObject(String(bytes, Charsets.UTF_8))
            require(root.optInt("schemaVersion") == 1) { "Unsupported catalog schema" }
            val entries = root.optJSONArray("profiles") ?: return downloadedProfiles.size
            val parsed = mutableListOf<Profile>()
            for (i in 0 until entries.length()) {
                val item = entries.optJSONObject(i) ?: continue
                val vid = item.optInt("vendorId", -1)
                val pid = item.optInt("productId", -1)
                val model = item.optString("model").trim()
                val engine = when (item.optString("engine")) {
                    "FOO2ZJS_HP1020" -> Engine.FOO2ZJS_HP1020
                    "FOO2ZJS" -> Engine.FOO2ZJS
                    "FOO2XQX" -> Engine.FOO2XQX
                    "PCL5E" -> Engine.PCL5E
                    "POSTSCRIPT" -> Engine.POSTSCRIPT
                    "UNSUPPORTED" -> Engine.UNSUPPORTED
                    else -> continue
                }
                // UNSUPPORTED is a deliberate recognition-only profile. It
                // identifies the exact printer but cannot enable printing.
                if (vid !in 0..0xFFFF || pid !in 0..0xFFFF || model.isBlank() ||
                    engine == Engine.FOO2ZJS_HP1020) continue

                val option = item.optString("engineOption").take(32)
                if (engine == Engine.FOO2ZJS && option !in setOf("-z0", "-z1", "-z2", "-z3")) continue
                if (engine != Engine.FOO2ZJS && option.isNotBlank()) continue
                val firmwareJson = item.optJSONObject("firmware")
                val firmware = if (firmwareJson == null) null else {
                    val fileName = firmwareJson.optString("fileName")
                    val url = firmwareJson.optString("url")
                    val digest = firmwareJson.optString("sha256").lowercase()
                    val min = firmwareJson.optLong("minBytes", -1)
                    val max = firmwareJson.optLong("maxBytes", -1)
                    if (!fileName.matches(Regex("[A-Za-z0-9._-]{1,100}")) ||
                        !url.startsWith("https://") ||
                        !digest.matches(Regex("[0-9a-f]{64}")) ||
                        min <= 0 || max < min || max > MAX_FIRMWARE_BYTES) continue
                    FirmwareAsset(fileName, url, digest, min, max)
                }
                if (builtIn.any { it.vendorId == vid && it.productId == pid }) continue
                val requiresFirmware = item.optBoolean("requiresFirmware", firmware != null)
                val allowVendorSpecificBulkOut = item.optBoolean("allowVendorSpecificBulkOut", false)
                val knownZjStreamUsbIds = setOf(0x03F0 to 0x1317, 0x03F0 to 0x5D17, 0x03F0 to 0x942A)
                if (allowVendorSpecificBulkOut && (engine != Engine.FOO2ZJS || (vid to pid) !in knownZjStreamUsbIds)) continue
                parsed += Profile(
                    vendorId = vid,
                    productId = pid,
                    model = model,
                    engine = engine,
                    engineOption = option,
                    firmware = firmware,
                    requiresFirmware = requiresFirmware,
                    allowVendorSpecificBulkOut = allowVendorSpecificBulkOut,
                    source = "remote"
                )
            }
            downloadedProfiles = parsed.distinctBy { it.vendorId to it.productId }
            context?.let { persistCache(it) }
        } catch (_: Exception) {
            // Preserve the last valid catalog if the network is unavailable.
        } finally {
            connection?.disconnect()
        }
        return downloadedProfiles.size
    }

    /** Downloads only catalog-declared firmware, then verifies size and SHA-256. */
    fun downloadFirmware(profile: Profile, directory: File): File {
        val asset = requireNotNull(profile.firmware) { "این مدل Firmware دانلودی ندارد." }
        require(asset.url.startsWith("https://")) { "آدرس Firmware امن نیست." }
        if (!directory.exists() && !directory.mkdirs()) error("ساخت پوشه Firmware ناموفق بود.")
        val destination = File(directory, asset.fileName)
        val temporary = File(directory, asset.fileName + ".part")
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(asset.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                // GitHub Release assets respond with HTTP 302 to a signed
                // release-assets.githubusercontent.com URL. Follow HTTPS redirects,
                // then validate the final host below before accepting any bytes.
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("Accept", "application/octet-stream")
                setRequestProperty("User-Agent", "UniversalPrint-Android")
            }
            require(connection.responseCode == HttpURLConnection.HTTP_OK) { "دریافت Firmware ناموفق بود." }
            val finalHost = connection.url.host.lowercase()
            require(finalHost == "github.com" ||
                finalHost == "release-assets.githubusercontent.com" ||
                finalHost.endsWith(".githubusercontent.com")) {
                "مقصد نهایی دریافت Firmware مجاز نیست."
            }
            var count = 0L
            FileOutputStream(temporary).use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        count += n
                        require(count <= asset.maxBytes) { "حجم Firmware بیش از حد مجاز است." }
                        output.write(buffer, 0, n)
                    }
                }
            }
            require(count in asset.minBytes..asset.maxBytes) { "اندازه Firmware معتبر نیست." }
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(temporary.readBytes()).joinToString("") { "%02x".format(it) }
            require(digest == asset.sha256) { "تأیید SHA-256 فایل Firmware ناموفق بود." }
            if (destination.exists() && !destination.delete()) error("جایگزینی Firmware قبلی ناموفق بود.")
            check(temporary.renameTo(destination)) { "ذخیره Firmware دانلودشده ناموفق بود." }
            return destination
        } finally {
            connection?.disconnect()
            temporary.delete()
        }
    }

    fun engineLabel(engine: Engine): String = when (engine) {
        Engine.FOO2ZJS_HP1020 -> "موتور foo2zjs مخصوص HP 1020"
        Engine.FOO2ZJS -> "موتور foo2zjs"
        Engine.FOO2XQX -> "موتور foo2xqx"
        Engine.PCL5E -> "موتور PCL5e"
        Engine.POSTSCRIPT -> "موتور PostScript"
        Engine.UNSUPPORTED -> "شناسایی شد؛ موتور چاپ هنوز پشتیبانی نمی‌شود"
    }

    private const val CATALOG_URL =
        "https://raw.githubusercontent.com/rmirzaei88/UniversalPrint/upgrade/0.18.2-requested-printers/UniversalPrint/printer-catalog/catalog.json"
    private const val MAX_CATALOG_BYTES = 256 * 1024
    private const val MAX_FIRMWARE_BYTES = 8L * 1024L * 1024L
}
