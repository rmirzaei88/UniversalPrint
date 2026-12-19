package com.universalprint.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbPrinterDeviceIdReaderTest {
    @Test
    fun parsesManufacturerModelAndMultipleCommandSets() {
        val id = UsbPrinterDeviceIdReader.parse(
            "MFG:Brother;MDL:HL-L2350DW;CMD:PCL,POSTSCRIPT,PWG;DES:Office printer;"
        )
        assertEquals("Brother", id.manufacturer)
        assertEquals("HL-L2350DW", id.model)
        assertEquals(listOf("PCL", "POSTSCRIPT", "PWG"), id.commandSets)
        assertEquals("Office printer", id.description)
    }

    @Test
    fun acceptsLongFormFieldNamesAndIgnoresUnknownFields() {
        val id = UsbPrinterDeviceIdReader.parse(
            "MANUFACTURER:Canon;MODEL:i-SENSYS;FOO:bar;CMD:PCL5;"
        )
        assertEquals("Canon", id.manufacturer)
        assertEquals("i-SENSYS", id.model)
        assertTrue(id.commandSets.contains("PCL5"))
    }

    @Test
    fun missingFieldsRemainUnknownRatherThanInvented() {
        val id = UsbPrinterDeviceIdReader.parse("SN:12345;")
        assertEquals(null, id.manufacturer)
        assertEquals(null, id.model)
        assertTrue(id.commandSets.isEmpty())
    }
}
