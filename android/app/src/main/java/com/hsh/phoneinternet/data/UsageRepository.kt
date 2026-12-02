package com.hsh.phoneinternet.data

import android.app.AppOpsManager
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.hsh.phoneinternet.core.UsageSnapshot
import java.time.LocalDate
import java.time.ZoneId

/** 사용량 읽기 결과. */
data class UsageResult(
    val snapshot: UsageSnapshot,
    val hasStatsPermission: Boolean,
    val source: String,
)

/**
 * 모바일 데이터 사용량.
 *
 * 1순위: `NetworkStatsManager` (오늘/이번 달, 앱별 UID별)
 * 2순위: `TrafficStats` (권한이 없을 때 부팅 후 누적값)
 *
 * 세션 사용량은 앱이 켜진 뒤의 모바일 트래픽 증가분이다.
 */
class UsageRepository(private val context: Context) {

    private val baselineMobile: Long = mobileTotal()

    fun hasUsageAccess(): Boolean {
        val appOps = ContextCompat.getSystemService(context, AppOpsManager::class.java) ?: return false
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun snapshot(allowedPackages: Set<String>): UsageResult {
        val sessionBytes = (mobileTotal() - baselineMobile).coerceAtLeast(0)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val todayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val monthStart = today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()

        val manager = ContextCompat.getSystemService(context, NetworkStatsManager::class.java)
            ?: return fallback(sessionBytes)

        return try {
            val todayBucket = manager.querySummaryForDevice(
                ConnectivityManager.TYPE_MOBILE, null, todayStart, now,
            )
            val monthBucket = manager.querySummaryForDevice(
                ConnectivityManager.TYPE_MOBILE, null, monthStart, now,
            )
            val allowedToday = allowedBytesToday(manager, allowedPackages, todayStart, now)
            UsageResult(
                snapshot = UsageSnapshot(
                    todayBytes = todayBucket.rxBytes + todayBucket.txBytes,
                    monthBytes = monthBucket.rxBytes + monthBucket.txBytes,
                    sessionBytes = sessionBytes,
                    allowedTodayBytes = allowedToday,
                ),
                hasStatsPermission = true,
                source = "NetworkStatsManager",
            )
        } catch (security: SecurityException) {
            fallback(sessionBytes)
        } catch (other: Throwable) {
            fallback(sessionBytes)
        }
    }

    private fun allowedBytesToday(
        manager: NetworkStatsManager,
        allowedPackages: Set<String>,
        start: Long,
        end: Long,
    ): Long {
        if (allowedPackages.isEmpty()) return 0
        val uids = allowedPackages.mapNotNull { packageName ->
            runCatching { context.packageManager.getApplicationInfo(packageName, 0).uid }.getOrNull()
        }.toSet()
        if (uids.isEmpty()) return 0
        var total = 0L
        val stats = manager.querySummary(ConnectivityManager.TYPE_MOBILE, null, start, end)
        stats.use {
            val bucket = android.app.usage.NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                if (bucket.uid in uids) {
                    total += bucket.rxBytes + bucket.txBytes
                }
            }
        }
        return total
    }

    private fun fallback(sessionBytes: Long): UsageResult {
        val total = mobileTotal()
        return UsageResult(
            snapshot = UsageSnapshot(
                todayBytes = total,
                monthBytes = total,
                sessionBytes = sessionBytes,
                allowedTodayBytes = 0,
            ),
            hasStatsPermission = false,
            source = "TrafficStats(부팅 후 누적)",
        )
    }

    private fun mobileTotal(): Long {
        val rx = TrafficStats.getMobileRxBytes()
        val tx = TrafficStats.getMobileTxBytes()
        if (rx < 0 || tx < 0) return 0
        return rx + tx
    }

    companion object {
        /** 사용량 접근 권한 설정 화면으로 보낸다. */
        fun usageAccessIntent(context: Context): android.content.Intent =
            android.content.Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
