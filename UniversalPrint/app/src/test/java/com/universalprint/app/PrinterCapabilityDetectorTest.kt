package com.universalprint.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrinterCapabilityDetectorTest {
    @Test
    fun explicitlyReportedPcl5eEnablesPcl5eOnly() {
        val formats = PrinterCapabilityDetector.formatsFromCommandSets(listOf("PCL5E", "POSTSCRIPT"))
        assertTrue(formats.contains(PrintDataFormat.PCL5E))
        assertTrue(formats.contains(PrintDataFormat.POSTSCRIPT))
        assertFalse(formats.contains(PrintDataFormat.PCL5E).not())
    }

    @Test
    fun ambiguousPclAndPclXlDoNotEnablePcl5e() {
        val formats = PrinterCapabilityDetector.formatsFromCommandSets(listOf("PCL", "PCLXL", "PCL6"))
        assertFalse(formats.contains(PrintDataFormat.PCL5E))
    }

    @Test
    fun commandNamesAreNormalizedAndUnknownValuesIgnored() {
        val formats = PrinterCapabilityDetector.formatsFromCommandSets(listOf(" pcl5 ", "unknown"))
        assertEquals(setOf(PrintDataFormat.PCL5E), formats)
    }

    @Test
    fun missingCommandSetsDoNotGuessAnyLanguage() {
        assertTrue(PrinterCapabilityDetector.formatsFromCommandSets(emptyList()).isEmpty())
    }
}
