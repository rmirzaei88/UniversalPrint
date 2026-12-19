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
    fun sameVerifiedLanguageUsesSameEngineAcrossManufacturers() {
        val formats = setOf(PrintDataFormat.PCL)
        val hp = PrintRouteResolver.resolve(request("HP", formats))
        val canon = PrintRouteResolver.resolve(request("Canon", formats))
        val samsung = PrintRouteResolver.resolve(request("Samsung", formats))
        val brother = PrintRouteResolver.resolve(request("Brother", formats))

        assertEquals(PrinterProfileCatalog.Engine.PCL, hp?.engine)
        assertEquals(hp?.engine, canon?.engine)
        assertEquals(hp?.engine, samsung?.engine)
        assertEquals(hp?.engine, brother?.engine)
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
    fun acceptsSuccessfulUsbTransferForEveryEngineFormat() {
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
            request("Canon", setOf(PrintDataFormat.PCL), usb = false)
        ))
    }
}
