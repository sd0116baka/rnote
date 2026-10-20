package org.rnote.android.export

/** Export preferences, mirroring the desktop export dialog defaults. */
data class ExportOptions(
    val withBackground: Boolean = true,
    val withPattern: Boolean = true,
    val optimizePrinting: Boolean = false,
)
