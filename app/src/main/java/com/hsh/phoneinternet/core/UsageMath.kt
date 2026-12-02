package com.hsh.phoneinternet.core

import java.time.Instant
import java.time.ZoneId

/** 받은/보낸 바이트 한 쌍. */
data class TrafficCounters(val rxBytes: Long, val txBytes: Long) {
    val total: Long get() = (if (rxBytes > 0) rxBytes else 0L) + (if (txBytes > 0) txBytes else 0L)

    companion object {
        val ZERO = TrafficCounters(0L, 0L)
    }
}

/**
 * 사용량 계산에서 화면·서비스가 함께 쓰는 순수 함수들.
 * 안드로이드 API를 하나도 쓰지 않으므로 JVM 단위 테스트에서 그대로 검증한다.
 */
object UsageMath {

    /**
     * 기준점(baseline) 대비 늘어난 양.
     * 카운터가 0부터 다시 쌓였으면(재부팅·초기화) 현재 값을 그대로 쓴다.
     */
    fun delta(current: TrafficCounters, baseline: TrafficCounters): TrafficCounters {
        if (current.rxBytes < baseline.rxBytes || current.txBytes < baseline.txBytes) {
            return TrafficCounters(current.rxBytes.coerceAtLeast(0L), current.txBytes.coerceAtLeast(0L))
        }
        return TrafficCounters(current.rxBytes - baseline.rxBytes, current.txBytes - baseline.txBytes)
    }

    /** NetworkStats 버킷 하나를 옮긴 값. state 는 NetworkStats.Bucket.STATE_* 값. */
    data class BucketBytes(val state: Int, val rxBytes: Long, val txBytes: Long)

    /**
     * 버킷 목록의 합계.
     *
     * 안드로이드는 같은 사용량을 STATE_ALL, STATE_DEFAULT, STATE_FOREGROUND 세 가지로
     * 나눠 담을 수 있다. 셋을 다 더하면 같은 트래픽을 두세 번 세게 되므로,
     * 가장 넓은 범위(ALL → DEFAULT → 나머지) 하나만 골라 더한다.
     */
    fun totalBytes(buckets: List<BucketBytes>): Long {
        if (buckets.isEmpty()) return 0L
        val chosen = when {
            buckets.any { it.state == STATE_ALL } -> buckets.filter { it.state == STATE_ALL }
            buckets.any { it.state == STATE_DEFAULT } -> buckets.filter { it.state == STATE_DEFAULT }
            else -> buckets
        }
        return chosen.sumOf { it.rxBytes.coerceAtLeast(0L) + it.txBytes.coerceAtLeast(0L) }
    }

    const val STATE_ALL = 0
    const val STATE_DEFAULT = 1
    const val STATE_FOREGROUND = 2
}

/** 오늘·이번 달의 시작 시각(밀리초). 자정에 자동으로 새 구간이 시작된다. */
object DayWindow {

    fun startOfDay(nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
            .atStartOfDay(zone).toInstant().toEpochMilli()

    fun startOfMonth(nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
            .withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
}
