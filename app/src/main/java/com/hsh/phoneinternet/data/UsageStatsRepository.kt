package com.hsh.phoneinternet.data

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.os.Build
import android.os.Process
import com.hsh.phoneinternet.core.DayWindow
import com.hsh.phoneinternet.core.TrafficCounters
import com.hsh.phoneinternet.core.UsageMath

/**
 * 모바일 데이터 사용량을 읽는다.
 *
 * - 기기 전체·앱별 "오늘/이번 달"은 NetworkStatsManager(사용정보 접근 권한 필요)
 * - "앱을 연 뒤" 세션 값은 TrafficStats(권한 없이 바로 동작)
 *
 * 권한이 없거나 기기가 값을 주지 않으면 null 을 돌려주고, 화면은 "권한 필요"로 표시한다.
 */
class UsageStatsRepository(private val context: Context) {

    data class Report(
        val deviceTodayBytes: Long?,
        val deviceMonthBytes: Long?,
        val appTodayBytes: Long?,
        val appMonthBytes: Long?,
        val sessionDevice: TrafficCounters,
        val sessionApp: Long?,
        val usageAccess: Boolean,
        val queriedAtMillis: Long,
    )

    fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        if (mode == AppOpsManager.MODE_ALLOWED) return true
        if (mode == AppOpsManager.MODE_DEFAULT) {
            return context.checkCallingOrSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) ==
                PackageManager.PERMISSION_GRANTED
        }
        return false
    }

    /** 지금까지의 누적 카운터(부팅 이후). 세션 차이를 낼 때 쓴다. */
    fun trafficCounters(uid: Int?): Pair<TrafficCounters, Long?> {
        val device = TrafficCounters(safe(TrafficStats.getMobileRxBytes()), safe(TrafficStats.getMobileTxBytes()))
        val app = uid?.let { safe(TrafficStats.getUidRxBytes(it)) + safe(TrafficStats.getUidTxBytes(it)) }
        return device to app
    }

    fun snapshot(allowedPackage: String?, deviceBaseline: TrafficCounters, appBaseline: Long?): Report {
        val now = System.currentTimeMillis()
        val uid = allowedPackage?.let { packageUid(it) }
        val counters = trafficCounters(uid)
        val usageAccess = hasUsageAccess()

        val todayStart = DayWindow.startOfDay(now)
        val monthStart = DayWindow.startOfMonth(now)

        val deviceToday = if (usageAccess) queryDeviceBytes(todayStart, now) else null
        val deviceMonth = if (usageAccess) queryDeviceBytes(monthStart, now) else null
        val appToday = if (usageAccess && uid != null) queryUidBytes(uid, todayStart, now) else null
        val appMonth = if (usageAccess && uid != null) queryUidBytes(uid, monthStart, now) else null

        val deviceDelta = UsageMath.delta(counters.first, deviceBaseline)
        val appTotalNow = counters.second
        val appDelta: Long? = if (appBaseline != null && appTotalNow != null) {
            UsageMath.delta(TrafficCounters(appTotalNow, 0L), TrafficCounters(appBaseline, 0L)).total
        } else {
            null
        }

        return Report(
            deviceTodayBytes = deviceToday,
            deviceMonthBytes = deviceMonth,
            appTodayBytes = appToday,
            appMonthBytes = appMonth,
            sessionDevice = deviceDelta,
            sessionApp = appDelta,
            usageAccess = usageAccess,
            queriedAtMillis = now,
        )
    }

    fun packageUid(packageName: String): Int? = runCatching {
        context.packageManager.getApplicationInfo(packageName, 0).uid
    }.getOrNull()

    private fun queryDeviceBytes(start: Long, end: Long): Long? = runCatching {
        val manager = context.getSystemService(NetworkStatsManager::class.java) ?: return null
        val summary = manager.querySummaryForDevice(ConnectivityManager.TYPE_MOBILE, null, start, end)
        val rx = summary.rxBytes
        val tx = summary.txBytes
        if (rx < 0L || tx < 0L) null else rx + tx
    }.getOrNull()

    private fun queryUidBytes(uid: Int, start: Long, end: Long): Long? = runCatching {
        val manager = context.getSystemService(NetworkStatsManager::class.java) ?: return null
        val stats: NetworkStats = manager.queryDetailsForUid(
            ConnectivityManager.TYPE_MOBILE,
            null,
            start,
            end,
            uid,
        )
        val buckets = ArrayList<UsageMath.BucketBytes>()
        val bucket = NetworkStats.Bucket()
        try {
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                buckets += UsageMath.BucketBytes(bucket.state, bucket.rxBytes, bucket.txBytes)
            }
        } finally {
            runCatching { stats.close() }
        }
        UsageMath.totalBytes(buckets)
    }.getOrNull()

    /** TrafficStats 는 값을 못 주면 -1 을 돌려준다. */
    private fun safe(value: Long): Long = if (value > 0L) value else 0L
}
