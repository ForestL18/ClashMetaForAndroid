package com.github.kr328.clash.core.util

fun parseRfc3339ToEpochMillis(value: String): Long {
    if (value.length < 20) return 0L
    if (value[4] != '-' || value[7] != '-' ||
        (value[10] != 'T' && value[10] != 't' && value[10] != ' ') ||
        value[13] != ':' || value[16] != ':'
    ) {
        return 0L
    }

    val year = value.substring(0, 4).toIntOrNull() ?: return 0L
    if (year <= 1) return 0L
    val month = value.substring(5, 7).toIntOrNull() ?: return 0L
    val day = value.substring(8, 10).toIntOrNull() ?: return 0L
    val hour = value.substring(11, 13).toIntOrNull() ?: return 0L
    val minute = value.substring(14, 16).toIntOrNull() ?: return 0L
    val second = value.substring(17, 19).toIntOrNull() ?: return 0L

    if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..60) {
        return 0L
    }

    var idx = 19
    var millis = 0L
    if (idx < value.length && value[idx] == '.') {
        idx++
        var frac = 0
        var digits = 0
        val fracStart = idx
        while (idx < value.length && value[idx] in '0'..'9') {
            if (digits < 3) {
                frac = frac * 10 + (value[idx] - '0')
                digits++
            }
            idx++
        }
        if (idx == fracStart) return 0L
        while (digits < 3) {
            frac *= 10
            digits++
        }
        millis = frac.toLong()
    }

    if (idx >= value.length) return 0L

    val offsetSeconds: Long = when (val tz = value[idx]) {
        'Z', 'z' -> {
            idx++
            0L
        }
        '+', '-' -> {
            if (idx + 6 != value.length || value[idx + 3] != ':') return 0L
            val tzH = value.substring(idx + 1, idx + 3).toIntOrNull() ?: return 0L
            val tzM = value.substring(idx + 4, idx + 6).toIntOrNull() ?: return 0L
            if (tzH !in 0..23 || tzM !in 0..59) return 0L
            idx += 6
            val sign = if (tz == '+') 1L else -1L
            sign * (tzH * 3600L + tzM * 60L)
        }
        else -> return 0L
    }

    if (idx != value.length) return 0L

    val y = if (month <= 2) year - 1L else year.toLong()
    val era = if (y >= 0) y / 400L else (y - 399L) / 400L
    val yoe = y - era * 400L
    val m = month.toLong()
    val doy = (153L * (m + if (m > 2) -3L else 9L) + 2L) / 5L + day - 1L
    val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
    val daysSinceEpoch = era * 146097L + doe - 719468L

    val totalSeconds = daysSinceEpoch * 86400L + hour * 3600L + minute * 60L + second - offsetSeconds
    return totalSeconds * 1000L + millis
}
