package com.github.kr328.clash.core.util

private val HEX_DIGITS = "0123456789ABCDEF".toCharArray()

private fun isUnreserved(b: Int): Boolean {
    return (b in 'A'.code..'Z'.code) ||
        (b in 'a'.code..'z'.code) ||
        (b in '0'.code..'9'.code) ||
        b == '-'.code ||
        b == '.'.code ||
        b == '_'.code ||
        b == '~'.code
}

private fun percentEncode(value: String): String {
    val bytes = value.encodeToByteArray()
    val sb = StringBuilder(bytes.size * 3)
    for (raw in bytes) {
        val b = raw.toInt() and 0xFF
        if (isUnreserved(b)) {
            sb.append(b.toChar())
        } else {
            sb.append('%')
            sb.append(HEX_DIGITS[b ushr 4])
            sb.append(HEX_DIGITS[b and 0x0F])
        }
    }
    return sb.toString()
}

fun encodePathSegment(value: String): String = percentEncode(value)

fun encodeQueryParam(value: String): String = percentEncode(value)
