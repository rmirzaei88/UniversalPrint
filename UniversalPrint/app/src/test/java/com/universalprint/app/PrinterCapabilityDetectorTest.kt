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

    @Test
    fun explicitPostScriptAndRasterLanguagesAreRecognized() {
        val formats = PrinterCapabilityDetector.formatsFromCommandSets(
            listOf("POSTSCRIPT3", "PWG_RASTER", "URF")
        )
        assertTrue(formats.contains(PrintDataFormat.POSTSCRIPT))
        assertTrue(formats.contains(PrintDataFormat.PWG_RASTER))
        assertTrue(formats.contains(PrintDataFormat.APPLE_RASTER))
    }

    @Test
    fun genericPsDoesNotEnablePostScriptEngine() {
        val formats = PrinterCapabilityDetector.formatsFromCommandSets(listOf("PS", "PCL"))
        assertFalse(formats.contains(PrintDataFormat.POSTSCRIPT))
        assertFalse(formats.contains(PrintDataFormat.PCL5E))
    }

    @Test
    fun explicitQpdlIsRecognizedButNotGuessedFromGenericSpl() {
        val qpdl = PrinterCapabilityDetector.formatsFromCommandSets(listOf("QPDL"))
        assertTrue(qpdl.contains(PrintDataFormat.QPDL))
        val ambiguous = PrinterCapabilityDetector.formatsFromCommandSets(listOf("SPL", "SPL2"))
        assertFalse(ambiguous.contains(PrintDataFormat.QPDL))
    }

}
