package com.hsh.phoneinternet

import com.hsh.phoneinternet.core.DayWindow
import com.hsh.phoneinternet.core.TrafficCounters
import com.hsh.phoneinternet.core.UsageMath
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class UsageMathTest {

    @Test
    fun `세션 차이는 지금 값에서 기준 값을 뺀다`() {
        val delta = UsageMath.delta(
            TrafficCounters(2000, 3000),
            TrafficCounters(1000, 1000),
        )
        assertEquals(1000L, delta.rxBytes)
        assertEquals(2000L, delta.txBytes)
        assertEquals(3000L, delta.total)
    }

    @Test
    fun `카운터가 0부터 다시 쌓이면 현재 값을 그대로 쓴다`() {
        val delta = UsageMath.delta(
            TrafficCounters(500, 400),
            TrafficCounters(1000, 1000),
        )
        assertEquals(500L, delta.rxBytes)
        assertEquals(400L, delta.txBytes)
    }

    @Test
    fun `버킷이 없으면 0`() {
        assertEquals(0L, UsageMath.totalBytes(emptyList()))
    }

    @Test
    fun `STATE_ALL 버킷만 있으면 그 합`() {
        val total = UsageMath.totalBytes(
            listOf(
                UsageMath.BucketBytes(UsageMath.STATE_ALL, 100, 50),
                UsageMath.BucketBytes(UsageMath.STATE_ALL, 10, 5),
            ),
        )
        assertEquals(165L, total)
    }

    @Test
    fun `ALL 과 DEFAULT 가 같이 있으면 ALL 만 센다(이중 계산 금지)`() {
        val total = UsageMath.totalBytes(
            listOf(
                UsageMath.BucketBytes(UsageMath.STATE_ALL, 1000, 500),
                UsageMath.BucketBytes(UsageMath.STATE_DEFAULT, 1000, 500),
                UsageMath.BucketBytes(UsageMath.STATE_FOREGROUND, 300, 100),
            ),
        )
        assertEquals(1500L, total)
    }

    @Test
    fun `DEFAULT 만 있으면 DEFAULT 만 센다`() {
        val total = UsageMath.totalBytes(
            listOf(
                UsageMath.BucketBytes(UsageMath.STATE_DEFAULT, 200, 100),
                UsageMath.BucketBytes(UsageMath.STATE_FOREGROUND, 50, 10),
            ),
        )
        assertEquals(300L, total)
    }

    @Test
    fun `FOREGROUND 만 있으면 그것을 센다`() {
        val total = UsageMath.totalBytes(
            listOf(UsageMath.BucketBytes(UsageMath.STATE_FOREGROUND, 7, 3)),
        )
        assertEquals(10L, total)
    }

    @Test
    fun `음수 바이트는 0 으로 본다`() {
        val total = UsageMath.totalBytes(
            listOf(UsageMath.BucketBytes(UsageMath.STATE_ALL, -5, 10)),
        )
        assertEquals(10L, total)
    }

    @Test
    fun `오늘과 이번 달 시작은 한국 시간 자정 기준`() {
        val zone = ZoneId.of("Asia/Seoul")
        val now = Instant.parse("2026-12-02T19:46:00Z").toEpochMilli() // 12-03 04:46 KST
        assertEquals(
            Instant.parse("2026-12-02T15:00:00Z").toEpochMilli(),
            DayWindow.startOfDay(now, zone),
        )
        assertEquals(
            Instant.parse("2026-11-30T15:00:00Z").toEpochMilli(),
            DayWindow.startOfMonth(now, zone),
        )
    }
}
