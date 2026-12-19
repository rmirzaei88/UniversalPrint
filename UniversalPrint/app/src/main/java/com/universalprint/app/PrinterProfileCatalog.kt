package com.universalprint.app

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbConstants
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Model-specific USB printer catalog.
 *
 * A USB descriptor match is not enough to select a print language. Unknown
 * devices are discovered for diagnostics only until a reviewed profile maps
 * their VID/PID to a supported engine.
 */
object PrinterProfileCatalog {
    enum class Engine { FOO2ZJS_HP1020, PCL, POSTSCRIPT, UNSUPPORTED }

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
        val firmware: FirmwareAsset? = null,
        val source: String = "built-in"
    )

    private val builtIn = listOf(
        Profile(
            vendorId = 0x03F0,
            productId = 0x2B17,
            model = "HP LaserJet 1020",
            engine = Engine.FOO2ZJS_HP1020
        ),
        // Recognition-only profiles: keep the existing 1020 print pipeline untouched.
        Profile(
            vendorId = 0x03F0,
            productId = 0x3E17,
            model = "HP LaserJet P1006",
            engine = Engine.UNSUPPORTED
        ),
        Profile(
            vendorId = 0x03F0,
            productId = 0x5D17,
            model = "HP LaserJet P2035",
            engine = Engine.UNSUPPORTED
        ),
        Profile(
            vendorId = 0x03F0,
            productId = 0x002A,
            model = "HP LaserJet Pro P1102",
            engine = Engine.UNSUPPORTED
        )
    )

    @Volatile private var downloadedProfiles: List<Profile> = emptyList()

    fun find(device: UsbDevice): Profile? {
        val keyMatch = builtIn.firstOrNull {
            it.vendorId == device.vendorId && it.productId == device.productId
        }
        if (keyMatch != null) return keyMatch
        return downloadedProfiles.firstOrNull {
            it.vendorId == device.vendorId && it.productId == device.productId
        }
    }

    fun hasPrinterClass(device: UsbDevice): Boolean =
        (0 until device.interfaceCount).any {
            device.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_PRINTER
        }

    /**
     * Refreshes declarative profiles from this project's HTTPS catalog.
     * Only allowlisted engine identifiers are accepted. Firmware entries
     * require HTTPS and a SHA-256 digest; no executable driver is installed.
     */
    @Synchronized
    fun refreshFromNetwork(): Int {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(CATALOG_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 15000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "UniversalPrint-Android")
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
                    "PCL" -> Engine.PCL
                    "POSTSCRIPT" -> Engine.POSTSCRIPT
                    else -> Engine.UNSUPPORTED
                }
                if (vid !in 0..0xFFFF || pid !in 0..0xFFFF || model.isBlank() ||
                    engine == Engine.UNSUPPORTED) continue

                val firmwareJson = item.optJSONObject("firmware")
                val firmware = if (firmwareJson == null) null else {
                    val fileName = firmwareJson.optString("fileName")
                    val url = firmwareJson.optString("url")
                    val digest = firmwareJson.optString("sha256").lowercase()
                    val min = firmwareJson.optLong("minBytes", -1)
                    val max = firmwareJson.optLong("maxBytes", -1)
                    if (fileName.isBlank() || !url.startsWith("https://") ||
                        !digest.matches(Regex("[0-9a-f]{64}")) ||
                        min <= 0 || max < min || max > MAX_FIRMWARE_BYTES) continue
                    FirmwareAsset(fileName, url, digest, min, max)
                }
                // Built-in identities cannot be replaced by a remote catalog.
                if (builtIn.any { it.vendorId == vid && it.productId == pid }) continue
                parsed += Profile(vid, pid, model, engine, firmware, "remote")
            }
            downloadedProfiles = parsed.distinctBy { it.vendorId to it.productId }
        } catch (_: Exception) {
            // Keep the last known catalog if the network is unavailable.
        } finally {
            connection?.disconnect()
        }
        return downloadedProfiles.size
    }

    fun engineLabel(engine: Engine): String = when (engine) {
        Engine.FOO2ZJS_HP1020 -> "موتور foo2zjs مخصوص HP 1020"
        Engine.PCL -> "درایور PCL"
        Engine.POSTSCRIPT -> "درایور PostScript"
        Engine.UNSUPPORTED -> "بدون درایور تأییدشده"
    }

    private const val CATALOG_URL =
        "https://raw.githubusercontent.com/rmirzaei88/UniversalPrint/main/UniversalPrint/printer-catalog/catalog.json"
    private const val MAX_CATALOG_BYTES = 256 * 1024
    private const val MAX_FIRMWARE_BYTES = 8L * 1024L * 1024L
}
