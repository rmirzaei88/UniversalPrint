package com.universalprint.app

import org.junit.Assert.assertEquals
import org.junit.Test

class UniversalPrinterProtocolPlannerTest {
    @Test fun unknownPrinterIsNeverSentGuessedData() {
        val result = UniversalPrinterProtocolPlanner.plan(
            DiscoveredPrinter(0x1234, 0x5678, "Example", "Unknown", emptyList(), true)
        )
        assertEquals(Readiness.NO_VERIFIED_LANGUAGE, result.readiness)
        assertEquals(PrinterLanguage.UNKNOWN, result.language)
    }

    @Test fun noBulkOutIsNotPrintableEvenWithLanguageEvidence() {
        val result = UniversalPrinterProtocolPlanner.plan(
            DiscoveredPrinter(
                0x03F0, 0x0001, "HP", "Test",
                listOf(LanguageEvidence(PrinterLanguage.PCL5E, EvidenceSource.IEEE1284, "CMD:PCL5E", 100)),
                false
            )
        )
        assertEquals(Readiness.NO_USB_OUTPUT, result.readiness)
    }

    @Test fun explicitlyReportedButUnimplementedLanguageIsNotGuessedIntoAnotherEngine() {
        val result = UniversalPrinterProtocolPlanner.plan(
            DiscoveredPrinter(
                0x04A9, 0x1234, "Canon", "CAPT printer",
                listOf(LanguageEvidence(PrinterLanguage.CAPT, EvidenceSource.IEEE1284, "CMD:CAPT", 100)),
                true
            )
        )
        assertEquals(PrinterLanguage.CAPT, result.language)
        assertEquals(Readiness.ENGINE_NOT_INSTALLED, result.readiness)
    }

    @Test fun knownLanguageRequiresFurtherProfileAndFirmwareChecks() {
        val result = UniversalPrinterProtocolPlanner.plan(
            DiscoveredPrinter(
                0x03F0, 0x1005, "HP", "LaserJet",
                listOf(LanguageEvidence(PrinterLanguage.XQX, EvidenceSource.SIGNED_CATALOG, "reviewed profile", 100)),
                true
            )
        )
        assertEquals(PrinterLanguage.XQX, result.language)
        assertEquals(Readiness.NEEDS_PROFILE_REVIEW, result.readiness)
    }

    @Test fun weakEvidenceCannotActivateAnEngine() {
        val result = UniversalPrinterProtocolPlanner.plan(
            DiscoveredPrinter(
                0x03F0, 0x1005, "HP", "LaserJet",
                listOf(LanguageEvidence(PrinterLanguage.PCL5E, EvidenceSource.IEEE1284, "ambiguous", 50)),
                true
            )
        )
        assertEquals(Readiness.NO_VERIFIED_LANGUAGE, result.readiness)
    }
}
