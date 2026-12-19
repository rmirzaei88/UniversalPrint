package com.universalprint.app

/** Manufacturer-neutral print routing primitives. Vendor identity is separate from print language. */
enum class PrintDataFormat { PDF, IMAGE, RASTER, ZJSTREAM, PCL, POSTSCRIPT, PWG_RASTER, APPLE_RASTER }

data class PrinterIdentity(
    val vendorId: Int, val productId: Int,
    val manufacturer: String?, val model: String?, val serialNumber: String? = null
)

data class PrinterCapabilities(
    val acceptedFormats: Set<PrintDataFormat>,
    val usbBulkOut: Boolean,
    val color: Boolean? = null,
    val maxDpi: Int? = null,
    val evidence: String
)

data class PrintRouteRequest(
    val identity: PrinterIdentity,
    val capabilities: PrinterCapabilities,
    val inputFormat: PrintDataFormat
)

data class PrintRoute(
    val engine: PrinterProfileCatalog.Engine,
    val outputFormat: PrintDataFormat,
    val reason: String
)

/** Describes engines reviewed and shipped in the APK; remote catalog data cannot load executable code. */
data class PrintEngineDescriptor(
    val id: PrinterProfileCatalog.Engine,
    val acceptedInputs: Set<PrintDataFormat>,
    val emittedFormat: PrintDataFormat,
    val requiredPrinterFormats: Set<PrintDataFormat>,
    val requiresUsbBulkOut: Boolean
)

object PrintEngineRegistry {
    private val descriptors = listOf(
        PrintEngineDescriptor(PrinterProfileCatalog.Engine.FOO2ZJS_HP1020,
            setOf(PrintDataFormat.PDF, PrintDataFormat.IMAGE), PrintDataFormat.ZJSTREAM,
            setOf(PrintDataFormat.ZJSTREAM), true),
        PrintEngineDescriptor(PrinterProfileCatalog.Engine.FOO2ZJS,
            setOf(PrintDataFormat.PDF, PrintDataFormat.IMAGE), PrintDataFormat.ZJSTREAM,
            setOf(PrintDataFormat.ZJSTREAM), true),
        PrintEngineDescriptor(PrinterProfileCatalog.Engine.FOO2XQX,
            setOf(PrintDataFormat.PDF, PrintDataFormat.IMAGE), PrintDataFormat.RASTER,
            setOf(PrintDataFormat.RASTER), true),
        PrintEngineDescriptor(PrinterProfileCatalog.Engine.PCL,
            setOf(PrintDataFormat.PDF, PrintDataFormat.IMAGE), PrintDataFormat.PCL,
            setOf(PrintDataFormat.PCL), true),
        PrintEngineDescriptor(PrinterProfileCatalog.Engine.POSTSCRIPT,
            setOf(PrintDataFormat.PDF, PrintDataFormat.IMAGE), PrintDataFormat.POSTSCRIPT,
            setOf(PrintDataFormat.POSTSCRIPT), true)
    )

    fun find(id: PrinterProfileCatalog.Engine): PrintEngineDescriptor? =
        descriptors.firstOrNull { it.id == id }

    fun all(): List<PrintEngineDescriptor> = descriptors.toList()
}

/** Chooses only an engine whose input, output language and transport constraints match. */
object PrintRouteResolver {
    fun resolve(
        request: PrintRouteRequest,
        preferredEngine: PrinterProfileCatalog.Engine? = null
    ): PrintRoute? {
        val selected = PrintEngineRegistry.all()
            .filter { it.acceptedInputs.contains(request.inputFormat) }
            .filter { !it.requiresUsbBulkOut || request.capabilities.usbBulkOut }
            .filter { request.capabilities.acceptedFormats.containsAll(it.requiredPrinterFormats) }
            .sortedByDescending { if (it.id == preferredEngine) 1 else 0 }
            .firstOrNull() ?: return null

        return PrintRoute(
            engine = selected.id,
            outputFormat = selected.emittedFormat,
            reason = "Printer capabilities match the selected, preinstalled engine."
        )
    }
}
