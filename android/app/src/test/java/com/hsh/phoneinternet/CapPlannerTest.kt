package com.hsh.phoneinternet

import com.hsh.phoneinternet.core.CapLevel
import com.hsh.phoneinternet.core.CapPeriod
import com.hsh.phoneinternet.core.CapPlanner
import com.hsh.phoneinternet.core.CapUnit
import com.hsh.phoneinternet.core.DataCap
import com.hsh.phoneinternet.core.UsageSnapshot
import com.hsh.phoneinternet.core.formatAmount
import com.hsh.phoneinternet.core.formatBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rust `usage` 모듈 테스트와 같은 값으로 검증한다(두 계산이 어긋나지 않게). */
class CapPlannerTest {

    private fun snapshot(today: Long, month: Long) = UsageSnapshot(todayBytes = today, monthBytes = month)

    @Test
    fun monthlyCapUsesMonthUsage() {
        val cap = DataCap.create(CapPeriod.MONTHLY, 5.0, CapUnit.GB)!!
        val status = CapPlanner.evaluate(
            cap,
            snapshot(today = 200_000_000, month = 3_200_000_000),
            year = 2026,
            month = 12,
            day = 10,
        )

        assertEquals(3_200_000_000L, status.usedBytes)
        assertEquals(5_000_000_000L, status.limitBytes)
        assertEquals(1_800_000_000L, status.remainingBytes)
        assertEquals(64.0, status.percent, 0.01)
        assertEquals(CapLevel.OK, status.level)
        assertEquals(31, status.daysInMonth)
        assertEquals(22, status.daysLeft)
        assertEquals(5_000_000_000L / 31, status.suggestedDailyBytes)
        assertEquals(1_800_000_000L / 22, status.allowedPerDayBytes)
        assertEquals("한 달 5 GB", status.capLabel)
        assertFalse(status.level == CapLevel.EXCEEDED)
    }

    @Test
    fun dailyCapUsesTodayUsage() {
        val cap = DataCap.create(CapPeriod.DAILY, 500.0, CapUnit.MB)!!
        val status = CapPlanner.evaluate(
            cap,
            snapshot(today = 480_000_000, month = 9_000_000_000),
            year = 2026,
            month = 12,
            day = 10,
        )

        assertEquals(CapPeriod.DAILY, status.period)
        assertEquals(480_000_000L, status.usedBytes)
        assertEquals(500_000_000L, status.limitBytes)
        assertEquals(20_000_000L, status.remainingBytes)
        assertEquals(96.0, status.percent, 0.01)
        assertEquals(CapLevel.CRITICAL, status.level)
        assertEquals(500_000_000L, status.suggestedDailyBytes)
        assertEquals(20_000_000L, status.allowedPerDayBytes)
    }

    @Test
    fun monthlyAndDailyDifferForSameNumbers() {
        val monthCap = DataCap.create(CapPeriod.MONTHLY, 1.0, CapUnit.GB)!!
        val dayCap = DataCap.create(CapPeriod.DAILY, 1.0, CapUnit.GB)!!
        val usage = snapshot(today = 100_000_000, month = 900_000_000)

        val monthStatus = CapPlanner.evaluate(monthCap, usage, 2026, 12, 10)
        val dayStatus = CapPlanner.evaluate(dayCap, usage, 2026, 12, 10)

        assertEquals(90.0, monthStatus.percent, 0.01)
        assertEquals(10.0, dayStatus.percent, 0.01)
        assertEquals(CapLevel.CRITICAL, monthStatus.level)
        assertEquals(CapLevel.OK, dayStatus.level)
    }

    @Test
    fun mbGbConversion() {
        assertEquals(1_000_000L, CapUnit.MB.bytesPerUnit)
        assertEquals(1_000_000_000L, CapUnit.GB.bytesPerUnit)
        assertEquals(1_000.0, CapUnit.GB.convert(1.0, CapUnit.MB), 0.0001)
        assertEquals(0.5, CapUnit.MB.convert(500.0, CapUnit.GB), 0.0001)

        assertEquals(500_000_000L, DataCap.create(CapPeriod.MONTHLY, 500.0, CapUnit.MB)!!.limitBytes)
        assertEquals(1_500_000_000L, DataCap.create(CapPeriod.DAILY, 1.5, CapUnit.GB)!!.limitBytes)
        assertEquals(1_500.0, DataCap.create(CapPeriod.DAILY, 1.5, CapUnit.GB)!!.amountIn(CapUnit.MB), 0.0001)
    }

    @Test
    fun levelThresholds() {
        assertEquals(CapLevel.OK, CapLevel.fromPercent(0.0))
        assertEquals(CapLevel.OK, CapLevel.fromPercent(69.9))
        assertEquals(CapLevel.WARNING, CapLevel.fromPercent(70.0))
        assertEquals(CapLevel.WARNING, CapLevel.fromPercent(89.9))
        assertEquals(CapLevel.CRITICAL, CapLevel.fromPercent(90.0))
        assertEquals(CapLevel.CRITICAL, CapLevel.fromPercent(99.9))
        assertEquals(CapLevel.EXCEEDED, CapLevel.fromPercent(100.0))
    }

    @Test
    fun exceededCapHasNoRemaining() {
        val cap = DataCap.create(CapPeriod.DAILY, 100.0, CapUnit.MB)!!
        val status = CapPlanner.evaluate(cap, snapshot(150_000_000, 0), 2026, 1, 2)
        assertEquals(CapLevel.EXCEEDED, status.level)
        assertEquals(0L, status.remainingBytes)
        assertEquals(150.0, status.percent, 0.01)
    }

    @Test
    fun withoutCapOnlyShowsUsage() {
        val status = CapPlanner.evaluate(null, snapshot(10, 20), 2026, 2, 3)
        assertEquals(CapLevel.UNSET, status.level)
        assertEquals(0L, status.limitBytes)
        assertEquals(0.0, status.percent, 0.0)
        assertEquals(28, status.daysInMonth)
        assertEquals("없음", status.capLabel)
    }

    @Test
    fun leapYearAndMonthLengths() {
        assertEquals(29, CapPlanner.daysInMonth(2024, 2))
        assertEquals(28, CapPlanner.daysInMonth(2026, 2))
        assertEquals(30, CapPlanner.daysInMonth(2026, 4))
        assertEquals(31, CapPlanner.daysInMonth(2026, 12))
    }

    @Test
    fun dayIsClampedToMonthLength() {
        val cap = DataCap.create(CapPeriod.MONTHLY, 1.0, CapUnit.GB)!!
        val status = CapPlanner.evaluate(cap, snapshot(0, 0), 2026, 2, 31)
        assertEquals(28, status.dayOfMonth)
        assertEquals(1, status.daysLeft)
    }

    @Test
    fun byteFormatting() {
        assertEquals("0 B", formatBytes(0))
        assertEquals("999 B", formatBytes(999))
        assertEquals("1.5 KB", formatBytes(1_500))
        assertEquals("500 MB", formatBytes(500_000_000))
        assertEquals("1.5 GB", formatBytes(1_500_000_000))
        assertEquals("123 GB", formatBytes(123_000_000_000))
    }

    @Test
    fun amountFormatting() {
        assertEquals("5", formatAmount(5.0))
        assertEquals("1.5", formatAmount(1.5))
        assertEquals("500", formatAmount(500.0))
    }

    @Test
    fun capRejectsInvalidValues() {
        assertEquals(null, DataCap.create(CapPeriod.DAILY, 0.0, CapUnit.GB))
        assertEquals(null, DataCap.create(CapPeriod.DAILY, -1.0, CapUnit.GB))
        assertEquals(null, DataCap.create(CapPeriod.DAILY, Double.NaN, CapUnit.GB))
    }

    @Test
    fun defaultCapIsMonthly5Gb() {
        assertEquals(CapPeriod.MONTHLY, DataCap.DEFAULT.period)
        assertEquals(5_000_000_000L, DataCap.DEFAULT.limitBytes)
        assertEquals("한 달 5 GB", DataCap.DEFAULT.label)
        assertTrue(DataCap.DEFAULT.amount > 0)
    }
}
