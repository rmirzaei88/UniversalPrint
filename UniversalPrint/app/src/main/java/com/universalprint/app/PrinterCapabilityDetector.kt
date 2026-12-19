package com.universalprint.app

/**
 * Converts standards-reported IEEE-1284 command sets into conservative print capabilities.
 * Ambiguous names such as PCL, PCLXL, or PS are deliberately not promoted to a
 * concrete engine without an explicit language version.
 */
object PrinterCapabilityDetector {
    fun formatsFromCommandSets(commandSets: List<String>): Set<PrintDataFormat> {
        val commands = commandSets.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
        return buildSet {
            if (commands.any { it == "PCL5" || it == "PCL5E" }) add(PrintDataFormat.PCL5E)
            if (commands.any { it == "POSTSCRIPT" || it == "POSTSCRIPT3" || it == "POSTSCRIPT_LEVEL_2" || it == "POSTSCRIPT_LEVEL_3" || it == "PS2" || it == "PS3" })
                add(PrintDataFormat.POSTSCRIPT)
            if (commands.any { it == "PWG" || it == "PWGRASTER" || it == "PWG_RASTER" })
                add(PrintDataFormat.PWG_RASTER)
            if (commands.any { it == "URF" || it == "APPLE_RASTER" }) add(PrintDataFormat.APPLE_RASTER)
            // QPDL is recognized for diagnostics only until a dedicated Samsung-capable encoder is shipped.
            if (commands.any { it == "QPDL" }) add(PrintDataFormat.QPDL)
        }
    }

    fun supportsPcl5e(commandSets: List<String>): Boolean =
        PrintDataFormat.PCL5E in formatsFromCommandSets(commandSets)
}
