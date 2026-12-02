package com.hsh.phoneinternet.core

/** 데이터 한도 입력 단위. */
enum class CapUnit(val label: String, val factorMb: Long) {
    MB("MB", 1L),
    GB("GB", 1024L);

    companion object {
        fun of(name: String?): CapUnit = if (name.equals("GB", ignoreCase = true)) GB else MB
    }
}

enum class CapLevel { OFF, SAFE, WARNING, EXCEEDED }

/** 하루 데이터 한도(모바일) 계산. */
object CapMath {

    const val WARN_RATIO = 0.8f

    /** "300", "1.5" 같은 입력을 MB 정수로. 비었거나 이상하면 null, 0 이면 한도 없음. */
    fun toMb(text: String, unit: CapUnit): Long? {
        val raw = text.trim().replace(",", "").replace(" ", "")
        if (raw.isEmpty()) return null
        if (!raw.matches(Regex("""\d{1,7}(\.\d{1,3})?"""))) return null
        val value = raw.toDoubleOrNull() ?: return null
        if (value < 0.0 || value.isNaN() || value.isInfinite()) return null
        return Math.round(value * unit.factorMb)
    }

    fun capBytes(capMb: Long): Long = if (capMb <= 0L) 0L else capMb * 1024L * 1024L

    fun ratio(usedBytes: Long, capMb: Long): Float {
        if (capMb <= 0L) return 0f
        val cap = capBytes(capMb).toDouble()
        if (cap <= 0.0) return 0f
        return (usedBytes.coerceAtLeast(0L) / cap).toFloat().coerceIn(0f, 1f)
    }

    fun level(usedBytes: Long, capMb: Long): CapLevel = when {
        capMb <= 0L -> CapLevel.OFF
        usedBytes >= capBytes(capMb) -> CapLevel.EXCEEDED
        ratio(usedBytes, capMb) >= WARN_RATIO -> CapLevel.WARNING
        else -> CapLevel.SAFE
    }

    /** 알림 문구에 쓸 남은 양. */
    fun remainingBytes(usedBytes: Long, capMb: Long): Long =
        (capBytes(capMb) - usedBytes.coerceAtLeast(0L)).coerceAtLeast(0L)
}
