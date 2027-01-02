package com.github.kr328.clash.core.util

import java.util.Locale

private const val KIB = 1024L
private const val MIB = 1024L * KIB
private const val GIB = 1024L * MIB
private const val TIB = 1024L * GIB

fun Long.formatTraffic(): String {
    val bytes = coerceAtLeast(0L)
    return when {
        bytes >= TIB -> String.format(Locale.US, "%.2f TiB", bytes / TIB.toDouble())
        bytes >= GIB -> String.format(Locale.US, "%.2f GiB", bytes / GIB.toDouble())
        bytes >= MIB -> String.format(Locale.US, "%.2f MiB", bytes / MIB.toDouble())
        bytes >= KIB -> String.format(Locale.US, "%.2f KiB", bytes / KIB.toDouble())
        else -> "$bytes Bytes"
    }
}