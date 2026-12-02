package com.hsh.phoneinternet.core

import java.util.Locale

/** 바이트를 사람이 읽기 좋은 단위(B·KB·MB·GB·TB)로 바꾼다. 1024 기준. */
object Bytes {

    private val UNITS = arrayOf("B", "KB", "MB", "GB", "TB")

    fun format(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1024.0 && unit < UNITS.size - 1) {
            value /= 1024.0
            unit++
        }
        if (unit == 0) return "$bytes B"
        val raw = if (unit >= 3) {
            String.format(Locale.US, "%.2f", value)
        } else {
            String.format(Locale.US, "%.1f", value)
        }
        return "${trimZeros(raw)} ${UNITS[unit]}"
    }

    /** 단위를 붙이지 않은 숫자만 (입력칸 채우기용). */
    fun number(bytes: Long, unit: Int): String {
        if (bytes <= 0L) return "0"
        val value = bytes.toDouble() / pow1024(unit)
        val raw = if (unit >= 3) String.format(Locale.US, "%.2f", value) else String.format(Locale.US, "%.1f", value)
        return trimZeros(raw)
    }

    fun pow1024(unit: Int): Double {
        var v = 1.0
        repeat(unit.coerceIn(0, 4)) { v *= 1024.0 }
        return v
    }

    private fun trimZeros(text: String): String =
        if (text.contains('.')) text.trimEnd('0').trimEnd('.') else text
}
