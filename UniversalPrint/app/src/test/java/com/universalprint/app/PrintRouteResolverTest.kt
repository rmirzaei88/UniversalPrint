package com.universalprint.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrintRouteResolverTest {
    private fun request(
        manufacturer: String,
        formats: Set<PrintDataFormat>,
        usb: Boolean = true
    ) = PrintRouteRequest(
        identity = PrinterIdentity(0x1234, 0x5678, manufacturer, "Test printer"),
        capabilities = PrinterCapabilities(
            acceptedFormats = formats,
            usbBulkOut = usb,
            evidence = "unit-test capability fixture"
        ),
        inputFormat = PrintDataFormat.PDF
    )

    @Test
    fun onlyExplicitPcl5eCapabilityEnablesThePcl5eConverter() {
        assertEquals(PrintDataFormat.PCL5E,
            PrintEngineRegistry.find(PrinterProfileCatalog.Engine.PCL5E)?.emittedFormat)
        val route = PrintRouteResolver.resolve(request("HP", setOf(PrintDataFormat.PCL5E)))
        assertEquals(PrinterProfileCatalog.Engine.PCL5E, route?.engine)
        assertEquals(PrintDataFormat.PCL5E, route?.outputFormat)
    }

    @Test
    fun foo2xqxProducesDistinctXqxFormatAndResolvesOnlyForXqxPrinters() {
        val descriptor = PrintEngineRegistry.find(PrinterProfileCatalog.Engine.FOO2XQX)
        assertEquals(PrintDataFormat.XQX, descriptor?.emittedFormat)
        val route = PrintRouteResolver.resolve(request("HP", setOf(PrintDataFormat.XQX)))
        assertEquals(PrinterProfileCatalog.Engine.FOO2XQX, route?.engine)
        assertEquals(PrintDataFormat.XQX, route?.outputFormat)
    }

    @Test
    fun acceptsSuccessfulUsbTransferForEveryImplementedEngineFormat() {
        assertEquals(true, PrintTransferStatus.isSuccessful("داده XQX به طول 120 بایت از USB ارسال شد"))
        assertEquals(true, PrintTransferStatus.isSuccessful("داده ZJSTREAM به طول 120 بایت از USB ارسال شد"))
        assertEquals(false, PrintTransferStatus.isSuccessful("ارسال داده چاپ پس از 0 بایت متوقف شد"))
        assertEquals(false, PrintTransferStatus.isSuccessful("هیچ رابط دارای Bulk OUT پیدا نشد"))
    }

    @Test
    fun doesNotGuessWhenNoCompatibleLanguageIsAdvertised() {
        assertNull(PrintRouteResolver.resolve(request("Unknown", emptySet())))
    }

    @Test
    fun doesNotSelectUsbEngineWithoutBulkOut() {
        assertNull(PrintRouteResolver.resolve(
            request("Canon", setOf(PrintDataFormat.XQX), usb = false)
        ))
    }
    @Test
    fun recognitionOnlyProfilesNeverResolveToAPrintEngine() {
        val unsupported = PrinterProfileCatalog.Profile(
            vendorId = 0x04A9, productId = 0x2676, model = "Canon LBP2900",
            engine = PrinterProfileCatalog.Engine.UNSUPPORTED
        )
        val unimplementedPostScript = unsupported.copy(engine = PrinterProfileCatalog.Engine.POSTSCRIPT)
        val supportedPcl = unsupported.copy(engine = PrinterProfileCatalog.Engine.PCL5E)
        assertEquals(false, PrintEngineRegistry.canPrint(unsupported))
        assertEquals(true, PrintEngineRegistry.canPrint(unimplementedPostScript))
        assertEquals(true, PrintEngineRegistry.canPrint(supportedPcl))
        assertNull(PrintEngineRegistry.find(PrinterProfileCatalog.Engine.UNSUPPORTED))
    }


    @Test
    fun explicitPostScriptCapabilitySelectsPostScriptEngine() {
        val route = PrintRouteResolver.resolve(
            PrintRouteRequest(
                identity = PrinterIdentity(0x1234, 0x5678, "Test", "PostScript printer"),
                capabilities = PrinterCapabilities(
                    acceptedFormats = setOf(PrintDataFormat.POSTSCRIPT),
                    usbBulkOut = true,
                    evidence = "IEEE-1284 CMD:POSTSCRIPT"
                ),
                inputFormat = PrintDataFormat.PDF
            )
        )
        assertEquals(PrinterProfileCatalog.Engine.POSTSCRIPT, route?.engine)
        assertEquals(PrintDataFormat.POSTSCRIPT, route?.outputFormat)
    }

    @Test
    fun explicitQpdlCapabilityIsNotRoutableUntilDedicatedEncoderExists() {
        val route = PrintRouteResolver.resolve(request("Samsung", setOf(PrintDataFormat.QPDL)))
        assertNull(route)
        assertNull(PrintEngineRegistry.find(PrinterProfileCatalog.Engine.UNSUPPORTED))
    }


    @Test
    fun landscapeFeedRotationIsAnEngineCapabilityNotAPrinterModelCheck() {
        assertEquals(true, PrintEngineRegistry.find(PrinterProfileCatalog.Engine.FOO2ZJS_HP1020)?.requiresRotatedLandscapeFeed)
        assertEquals(false, PrintEngineRegistry.find(PrinterProfileCatalog.Engine.FOO2ZJS)?.requiresRotatedLandscapeFeed)
        assertEquals(false, PrintEngineRegistry.find(PrinterProfileCatalog.Engine.FOO2XQX)?.requiresRotatedLandscapeFeed)
        assertEquals(false, PrintEngineRegistry.find(PrinterProfileCatalog.Engine.PCL5E)?.requiresRotatedLandscapeFeed)
        assertEquals(false, PrintEngineRegistry.find(PrinterProfileCatalog.Engine.POSTSCRIPT)?.requiresRotatedLandscapeFeed)
    }
}
