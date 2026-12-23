package com.universalprint.app

/**
 * Vendor-neutral protocol facts used by Universal Printer's new print planner.
 *
 * This layer deliberately does not infer a print language from a USB VID/PID,
 * product name, or the mere presence of a bulk OUT endpoint.
 */
enum class PrinterLanguage {
    ZJSTREAM, XQX, PCL5E, PCL6, POSTSCRIPT_LEVEL_2, POSTSCRIPT_LEVEL_3,
    PWG_RASTER, APPLE_RASTER, QPDL, CAPT, SPL, UNKNOWN
}

enum class EvidenceSource { IEEE1284, USB_CLASS, SIGNED_CATALOG, USER_CONFIRMED }

data class LanguageEvidence(
    val language: PrinterLanguage,
    val source: EvidenceSource,
    val detail: String,
    val confidence: Int
) {
    init {
        require(detail.isNotBlank())
        require(confidence in 0..100)
    }
}

data class DiscoveredPrinter(
    val vendorId: Int,
    val productId: Int,
    val manufacturer: String?,
    val model: String?,
    val evidence: List<LanguageEvidence>,
    val hasBulkOut: Boolean
) {
    init {
        require(vendorId in 0..0xFFFF)
        require(productId in 0..0xFFFF)
    }
}

enum class Readiness {
    READY,
    NEEDS_FIRMWARE,
    NEEDS_PROFILE_REVIEW,
    ENGINE_NOT_INSTALLED,
    NO_VERIFIED_LANGUAGE,
    NO_USB_OUTPUT
}

data class PlannedPrintPath(
    val language: PrinterLanguage,
    val readiness: Readiness,
    val explanation: String
)

/**
 * Conservative capability planner. It never silently downgrades to a guessed
 * language: a route is READY only when a shipped encoder and positive device
 * evidence are both present. Model-specific firmware requirements are supplied
 * by a validated catalog profile in a later integration layer.
 */
object UniversalPrinterProtocolPlanner {
    private val shippedLanguages = setOf(
        PrinterLanguage.ZJSTREAM,
        PrinterLanguage.XQX,
        PrinterLanguage.PCL5E,
        PrinterLanguage.POSTSCRIPT_LEVEL_2
    )

    fun plan(printer: DiscoveredPrinter): PlannedPrintPath {
        if (!printer.hasBulkOut) {
            return PlannedPrintPath(
                PrinterLanguage.UNKNOWN,
                Readiness.NO_USB_OUTPUT,
                "پرینتر شناسایی شد، اما رابط خروجی USB مناسب چاپ پیدا نشد."
            )
        }

        val supported = printer.evidence
            .filter { it.confidence >= 90 }
            .map { it.language }
            .distinct()

        val selected = supported.firstOrNull { it in shippedLanguages }
        if (selected != null) {
            return PlannedPrintPath(
                selected,
                Readiness.NEEDS_PROFILE_REVIEW,
                "زبان چاپ با شواهد معتبر شناسایی شد؛ پیش از ارسال باید پیش‌نیازهای مدل و موتور بررسی شوند."
            )
        }

        val knownButNotShipped = supported.firstOrNull()
        if (knownButNotShipped != null) {
            return PlannedPrintPath(
                knownButNotShipped,
                Readiness.ENGINE_NOT_INSTALLED,
                "زبان چاپ دستگاه مشخص است، اما مبدل آن هنوز در این نسخه نصب نشده است."
            )
        }

        return PlannedPrintPath(
            PrinterLanguage.UNKNOWN,
            Readiness.NO_VERIFIED_LANGUAGE,
            "پرینتر شناسایی شد، اما زبان چاپ قابل‌اعتماد گزارش نکرده است؛ ارسال آزمایشی داده متوقف شد."
        )
    }
}
