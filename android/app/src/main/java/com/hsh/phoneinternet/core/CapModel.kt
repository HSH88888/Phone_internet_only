package com.hsh.phoneinternet.core

import java.time.LocalDate

/** 한도 기준: 한 달(기본) 또는 하루. */
enum class CapPeriod(val key: String, val label: String) {
    MONTHLY("monthly", "한 달"),
    DAILY("daily", "하루");

    companion object {
        fun fromKey(key: String?): CapPeriod? = entries.firstOrNull { it.key == key }
    }
}

/** 용량 단위. 1 MB = 1,000,000 B, 1 GB = 1,000,000,000 B (통신사 요금 기준). */
enum class CapUnit(val key: String, val label: String, val bytesPerUnit: Long) {
    MB("mb", "MB", 1_000_000L),
    GB("gb", "GB", 1_000_000_000L);

    fun convert(amount: Double, to: CapUnit): Double =
        amount * bytesPerUnit.toDouble() / to.bytesPerUnit.toDouble()

    companion object {
        fun fromKey(key: String?): CapUnit? = entries.firstOrNull { it.key == key }
    }
}

data class DataCap(
    val period: CapPeriod,
    val amount: Double,
    val unit: CapUnit,
) {
    val limitBytes: Long get() = Math.round(amount * unit.bytesPerUnit)

    fun amountIn(unit: CapUnit): Double = this.unit.convert(amount, unit)

    val label: String get() = "${period.label} ${formatAmount(amount)} ${unit.label}"

    companion object {
        val DEFAULT = DataCap(CapPeriod.MONTHLY, 5.0, CapUnit.GB)

        fun create(period: CapPeriod, amount: Double, unit: CapUnit): DataCap? {
            if (!amount.isFinite() || amount <= 0.0) return null
            val gb = unit.convert(amount, CapUnit.GB)
            if (gb > 1024.0 * 1024.0) return null
            return DataCap(period, amount, unit)
        }

        fun parse(period: String?, amount: Double, unit: String?): DataCap? {
            val p = CapPeriod.fromKey(period) ?: return null
            val u = CapUnit.fromKey(unit) ?: return null
            return create(p, amount, u)
        }
    }
}

data class UsageSnapshot(
    val todayBytes: Long = 0,
    val monthBytes: Long = 0,
    val sessionBytes: Long = 0,
    val allowedTodayBytes: Long = 0,
)

enum class CapLevel(val key: String, val label: String) {
    UNSET("unset", "한도 없음"),
    OK("ok", "여유"),
    WARNING("warning", "주의"),
    CRITICAL("critical", "거의 다 씀"),
    EXCEEDED("exceeded", "한도 초과");

    companion object {
        fun fromPercent(percent: Double): CapLevel = when {
            percent.isNaN() -> UNSET
            percent >= 100.0 -> EXCEEDED
            percent >= 90.0 -> CRITICAL
            percent >= 70.0 -> WARNING
            else -> OK
        }

        fun fromKey(key: String?): CapLevel? = entries.firstOrNull { it.key == key }
    }
}

data class CapStatus(
    val period: CapPeriod?,
    val usedBytes: Long,
    val limitBytes: Long,
    val remainingBytes: Long,
    val percent: Double,
    val level: CapLevel,
    val daysInMonth: Int,
    val dayOfMonth: Int,
    val daysLeft: Int,
    val suggestedDailyBytes: Long,
    val allowedPerDayBytes: Long,
    val dailyAverageBytes: Long,
    val capLabel: String,
) {
    val hasCap: Boolean get() = limitBytes > 0L
    val fraction: Float get() = if (limitBytes <= 0) 0f else (percent / 100.0).toFloat().coerceIn(0f, 1f)

    companion object {
        /** Rust 엔진이 준 key=value 줄을 읽는다. 없으면 null. */
        fun fromKeyValues(values: Map<String, String>, cap: DataCap?): CapStatus? {
            val level = CapLevel.fromKey(values["level"]) ?: return null
            val period = CapPeriod.fromKey(values["period"])
            return CapStatus(
                period = period,
                usedBytes = values["used_bytes"]?.toLongOrNull() ?: 0,
                limitBytes = values["limit_bytes"]?.toLongOrNull() ?: 0,
                remainingBytes = values["remaining_bytes"]?.toLongOrNull() ?: 0,
                percent = values["percent"]?.toDoubleOrNull() ?: 0.0,
                level = level,
                daysInMonth = values["days_in_month"]?.toIntOrNull() ?: 30,
                dayOfMonth = values["day_of_month"]?.toIntOrNull() ?: 1,
                daysLeft = values["days_left"]?.toIntOrNull() ?: 1,
                suggestedDailyBytes = values["suggested_daily_bytes"]?.toLongOrNull() ?: 0,
                allowedPerDayBytes = values["allowed_per_day_bytes"]?.toLongOrNull() ?: 0,
                dailyAverageBytes = values["daily_average_bytes"]?.toLongOrNull() ?: 0,
                capLabel = values["cap_label"] ?: (cap?.label ?: "없음"),
            )
        }
    }
}

/**
 * Kotlin 쪽 계산기.
 *
 * Rust 엔진과 같은 규칙을 쓴다(월간이면 이번 달 사용량, 일간이면 오늘 사용량).
 * 엔진이 없는 환경(유닛 테스트, 라이브러리 로딩 실패)에서 미리보기를 만들 때 쓴다.
 */
object CapPlanner {

    fun evaluate(cap: DataCap?, usage: UsageSnapshot, year: Int, month: Int, day: Int): CapStatus {
        val days = daysInMonth(year, month)
        val dayOfMonth = day.coerceIn(1, days)
        val daysLeft = (days - dayOfMonth + 1).coerceAtLeast(1)

        if (cap == null) {
            return CapStatus(
                period = null,
                usedBytes = usage.monthBytes,
                limitBytes = 0,
                remainingBytes = 0,
                percent = 0.0,
                level = CapLevel.UNSET,
                daysInMonth = days,
                dayOfMonth = dayOfMonth,
                daysLeft = daysLeft,
                suggestedDailyBytes = 0,
                allowedPerDayBytes = 0,
                dailyAverageBytes = usage.monthBytes / dayOfMonth,
                capLabel = "없음",
            )
        }

        val used = if (cap.period == CapPeriod.MONTHLY) usage.monthBytes else usage.todayBytes
        val limit = cap.limitBytes
        val remaining = (limit - used).coerceAtLeast(0)
        val percent = if (limit <= 0) 0.0 else used.toDouble() * 100.0 / limit.toDouble()

        val suggestedDaily: Long
        val allowedPerDay: Long
        val dailyAverage: Long
        if (cap.period == CapPeriod.MONTHLY) {
            suggestedDaily = limit / days
            allowedPerDay = remaining / daysLeft
            dailyAverage = used / dayOfMonth
        } else {
            suggestedDaily = limit
            allowedPerDay = remaining
            dailyAverage = used
        }

        return CapStatus(
            period = cap.period,
            usedBytes = used,
            limitBytes = limit,
            remainingBytes = remaining,
            percent = percent,
            level = CapLevel.fromPercent(percent),
            daysInMonth = days,
            dayOfMonth = dayOfMonth,
            daysLeft = daysLeft,
            suggestedDailyBytes = suggestedDaily,
            allowedPerDayBytes = allowedPerDay,
            dailyAverageBytes = dailyAverage,
            capLabel = cap.label,
        )
    }

    fun evaluate(cap: DataCap?, usage: UsageSnapshot, date: LocalDate = LocalDate.now()): CapStatus =
        evaluate(cap, usage, date.year, date.monthValue, date.dayOfMonth)

    fun daysInMonth(year: Int, month: Int): Int {
        val date = LocalDate.of(year, month, 1)
        return date.lengthOfMonth()
    }
}

/** 한도 프리셋. 직접 입력도 할 수 있다. */
object CapPresets {
    private val mbValues = listOf(100.0, 300.0, 500.0)
    private val gbValues = listOf(1.0, 2.0, 5.0, 10.0, 20.0, 50.0)

    fun forUnit(unit: CapUnit): List<Double> = when (unit) {
        CapUnit.MB -> mbValues
        CapUnit.GB -> gbValues
    }

    fun chipLabel(amount: Double, unit: CapUnit): String = "${formatAmount(amount)} ${unit.label}"
}

/** 사람이 읽기 쉬운 바이트 표기(10진 단위). */
fun formatBytes(bytes: Long): String {
    if (bytes < 1_000L) return "$bytes B"
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1000.0 && index < units.lastIndex) {
        value /= 1000.0
        index++
    }
    return if (value >= 100.0) {
        "${Math.round(value)} ${units[index]}"
    } else {
        "${String.format("%.1f", value)} ${units[index]}"
    }
}

fun formatAmount(amount: Double): String = when {
    !amount.isFinite() -> "0"
    amount == Math.floor(amount) -> "${amount.toLong()}"
    else -> String.format("%.2f", amount).trimEnd('0').trimEnd('.')
}

/** 사용자가 입력한 글자("500", "1.5", "5 GB", "1,000")를 숫자로. */
fun parseAmountInput(text: String): Double? {
    val cleaned = text.filterNot { it.isWhitespace() || it == ',' }
        .filterNot { it in "MGBmKk gb" }
    if (cleaned.isEmpty()) return null
    val value = cleaned.toDoubleOrNull() ?: return null
    if (!value.isFinite() || value <= 0.0) return null
    return value
}

/** 기준/단위/입력 글자를 한 번에. */
fun parseCapInput(period: CapPeriod, amountText: String, unit: CapUnit): DataCap? {
    val amount = parseAmountInput(amountText) ?: return null
    return DataCap.create(period, amount, unit)
}
