package com.universalprint.app

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import java.nio.charset.Charset

/**
 * Reads the IEEE-1284 Device ID from USB Printer-Class interfaces.
 * This is identification only: it does not claim an interface or send print data.
 */
object UsbPrinterDeviceIdReader {
    data class DeviceId(
        val raw: String,
        val manufacturer: String?,
        val model: String?,
        val commandSets: List<String>,
        val description: String?
    )

    fun read(device: UsbDevice, usb: UsbPrinterManager): DeviceId? {
        val connection = usb.open(device) ?: return null
        try {
            for (index in 0 until device.interfaceCount) {
                val intf = device.getInterface(index)
                if (intf.interfaceClass != UsbConstants.USB_CLASS_PRINTER) continue

                // USB Printer Class GET_DEVICE_ID: bmRequestType=0xA1, bRequest=0.
                val header = ByteArray(2)
                val headerRead = connection.controlTransfer(
                    0xA1, 0x00, 0, intf.id, header, header.size, CONTROL_TIMEOUT_MS
                )
                if (headerRead != 2) continue

                val declaredLength = ((header[0].toInt() and 0xFF) shl 8) or
                    (header[1].toInt() and 0xFF)
                if (declaredLength !in 3..MAX_DEVICE_ID_BYTES) continue

                val payload = ByteArray(declaredLength - 2)
                val read = connection.controlTransfer(
                    0xA1, 0x00, 0, intf.id, payload, payload.size, CONTROL_TIMEOUT_MS
                )
                if (read <= 0) continue

                val raw = payload.copyOf(read).toString(ASCII).trimEnd('\u0000', ' ', '\n', '\r')
                return parse(raw)
            }
            return null
        } finally {
            connection.close()
        }
    }

    /** Parses the semicolon-delimited IEEE-1284 ID without assuming a vendor. */
    fun parse(raw: String): DeviceId {
        val fields = linkedMapOf<String, String>()
        raw.split(';').forEach { field ->
            val separator = field.indexOf(':')
            if (separator > 0) {
                val key = field.substring(0, separator).trim().uppercase()
                val value = field.substring(separator + 1).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) fields.putIfAbsent(key, value)
            }
        }
        val commands = fields["CMD"]
            ?.split(',', ' ', ':')
            ?.map { it.trim().uppercase() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        return DeviceId(
            raw = raw,
            manufacturer = fields["MFG"] ?: fields["MANUFACTURER"],
            model = fields["MDL"] ?: fields["MODEL"],
            commandSets = commands,
            description = fields["DES"] ?: fields["DESCRIPTION"]
        )
    }

    private val ASCII: Charset = Charsets.US_ASCII
    private const val CONTROL_TIMEOUT_MS = 1500
    private const val MAX_DEVICE_ID_BYTES = 4096
}
